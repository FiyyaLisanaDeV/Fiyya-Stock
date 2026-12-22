use std::collections::BTreeMap;

use axum::{
    extract::{Path, Query, State},
    http::StatusCode,
    response::IntoResponse,
    Json,
};
use chrono::{NaiveDate, Utc};
use chrono_tz::Asia::Jakarta;
use engine_core::continuity::compute_monthly_seasonality;
use engine_core::guardrails::{
    evaluate_trade_guardrails, simulate_inflow_allocation, AllocationTarget, TradeGuardrailInput,
};
use engine_core::ledger::{compute_behavioral_audit, rebuild_portfolio, SHARES_PER_LOT};
use engine_core::macro_regime::evaluate_macro_regime;
use engine_core::models::*;
use engine_core::scoring::{
    compute_buy_score, matches_screener, BuyScoreInput, ScreenerCandidate, ScreenerFilter,
};
use engine_core::technical::compute_technical_series;
use engine_core::thesis::evaluate_thesis;
use engine_data::db::DataError;
use engine_data::tc_import::parse_tc_csv;
use serde::{Deserialize, Serialize};
use serde_json::json;
use uuid::Uuid;

use crate::state::{AppState, SyncJobStatus};
use crate::sync_worker::run_sync_job;

fn api_err(e: DataError) -> (StatusCode, Json<serde_json::Value>) {
    let status = match e {
        DataError::Validation(_) => StatusCode::BAD_REQUEST,
        DataError::NotFound(_) => StatusCode::NOT_FOUND,
        _ => StatusCode::INTERNAL_SERVER_ERROR,
    };
    (status, Json(json!({ "error": e.to_string() })))
}

fn today_wib() -> NaiveDate {
    Utc::now().with_timezone(&Jakarta).date_naive()
}

type PortfolioContext = (
    engine_core::ledger::PortfolioSummary,
    BTreeMap<String, f64>,
    BTreeMap<String, f64>,
    BTreeMap<String, MacroCluster>,
    f64,
    PortfolioSettings,
);

fn helper_portfolio_context(state: &AppState) -> Result<PortfolioContext, DataError> {
    let emitens = state.db.list_emitens(None)?;
    let prices = state.db.latest_prices_map()?;
    let mut dps_map = BTreeMap::new();
    let mut clusters = BTreeMap::new();
    for e in &emitens {
        clusters.insert(e.ticker.clone(), e.macro_cluster_2027);
        if let Some(fin) = state.db.get_effective_latest_financial(&e.ticker)? {
            if let Some(d) = fin.dps {
                dps_map.insert(e.ticker.clone(), d);
            }
        }
    }
    let trades = state.db.list_trades_asc()?;
    let cash = state.db.list_cash_ledger()?;
    let portfolio = rebuild_portfolio(&trades, &cash, &prices, &dps_map, &clusters);
    let macros = state.db.list_macro_benchmarks_asc()?;
    let id10y = macros.last().and_then(|m| m.id_10y).unwrap_or(6.85);
    let settings = state.db.get_settings()?;
    Ok((portfolio, prices, dps_map, clusters, id10y, settings))
}

// 1. GET /api/v1/health
pub async fn get_health(State(state): State<AppState>) -> impl IntoResponse {
    let journal_mode = state.db.journal_mode().unwrap_or_else(|_| "unknown".into());
    let table_counts = state.db.table_counts().unwrap_or_default();
    let sidecar = state.sidecar.health().await;
    let recent_logs = state.db.list_sync_logs(None, 10).unwrap_or_default();
    let last_sync = recent_logs.first().map(|l| l.started_at.clone());
    let last_exit_code = recent_logs.first().and_then(|l| l.exit_code);
    let sync_mode = if sidecar.mock_mode {
        "MOCK"
    } else if !sidecar.available || last_exit_code.is_some_and(|c| c != 0) {
        "STALE"
    } else {
        "LIVE"
    };

    Json(json!({
        "status": "ok",
        "version": env!("CARGO_PKG_VERSION"),
        "sync_mode": sync_mode,
        "sqlite": {
            "journal_mode": journal_mode,
            "table_count": table_counts.len(),
            "tables": table_counts
        },
        "sidecar": sidecar,
        "last_sync_at": last_sync,
        "last_exit_code": last_exit_code,
        "recent_sync_logs": recent_logs
    }))
}

// 2. GET /api/v1/overview
pub async fn get_overview(State(state): State<AppState>) -> impl IntoResponse {
    let (portfolio, prices, _, _, id10y, settings) = match helper_portfolio_context(&state) {
        Ok(v) => v,
        Err(e) => return api_err(e).into_response(),
    };
    let macros = state.db.list_macro_benchmarks_asc().unwrap_or_default();
    let macro_regime = evaluate_macro_regime(&macros);
    let latest_macro = macros.last().cloned();
    let issues = state.db.list_macro_issues().unwrap_or_default();
    let trades = state.db.list_trades_asc().unwrap_or_default();
    let audit = compute_behavioral_audit(&trades);
    let emitens = state.db.list_emitens(None).unwrap_or_default();
    let events = state.db.list_events(None).unwrap_or_default();
    let today = today_wib();

    let mut thesis_cards = Vec::new();
    let mut action_queue = Vec::new();

    for e in emitens
        .iter()
        .filter(|x| matches!(x.status, EmitenStatus::Core | EmitenStatus::Watchlist))
    {
        let pos = portfolio.positions.iter().find(|p| p.ticker == e.ticker);
        let fin = state
            .db
            .get_effective_latest_financial(&e.ticker)
            .ok()
            .flatten();
        let rules = state.db.get_thesis_rules(&e.ticker).ok().flatten();
        let cont = state.db.get_continuity(&e.ticker).ok().flatten();
        let bars = state.db.list_ohlcv_asc(&e.ticker, 15).unwrap_or_default();
        let dd_tag = state.db.get_active_drawdown_tag(&e.ticker).ok().flatten();
        let price = prices.get(&e.ticker).copied();

        let (score_opt, eval_opt) = match (&fin, &rules) {
            (Some(s), Some(r)) => {
                let sc = compute_buy_score(&BuyScoreInput {
                    is_bank: e.is_bank,
                    macro_cluster: e.macro_cluster_2027,
                    price,
                    current_weight_pct: pos.map(|p| p.actual_weight_pct).unwrap_or(0.0),
                    max_weight_pct: r.max_weight_pct,
                    snapshot: s,
                    continuity: cont.as_ref(),
                    id_10y_pct: id10y,
                    settings: &settings,
                });
                let ev = evaluate_thesis(r, s, &bars, dd_tag, today);
                (Some(sc), Some(ev))
            }
            (Some(s), None) => {
                let sc = compute_buy_score(&BuyScoreInput {
                    is_bank: e.is_bank,
                    macro_cluster: e.macro_cluster_2027,
                    price,
                    current_weight_pct: pos.map(|p| p.actual_weight_pct).unwrap_or(0.0),
                    max_weight_pct: settings.max_single_stock_pct,
                    snapshot: s,
                    continuity: cont.as_ref(),
                    id_10y_pct: id10y,
                    settings: &settings,
                });
                (Some(sc), None)
            }
            _ => (None, None),
        };

        if let Some(ref ev) = eval_opt {
            if ev.is_stale_thesis {
                action_queue.push(json!({
                    "type": "STALE_FINANCIALS",
                    "ticker": e.ticker,
                    "title": format!("{} — Tesis Perlu Verifikasi LK Terbaru ({} hari)", e.ticker, ev.days_since_snapshot),
                    "action_label": "Verifikasi"
                }));
            }
            if ev.status == ThesisStatus::OnThesis
                && score_opt.as_ref().is_some_and(|s| s.total_score >= 80)
                && pos.is_some_and(|p| p.actual_weight_pct < rules.as_ref().map(|r| r.target_weight_pct).unwrap_or(40.0))
            {
                action_queue.push(json!({
                    "type": "BUY_ZONE_TRIGGERED",
                    "ticker": e.ticker,
                    "title": format!("{} berada di Buy Zone (Skor {}) & underweight", e.ticker, score_opt.as_ref().unwrap().total_score),
                    "action_label": "Hitung Lot"
                }));
            }
        }
        if let (Some(p), Some(r)) = (pos, &rules) {
            if p.equity_weight_pct > r.max_weight_pct {
                action_queue.push(json!({
                    "type": "CONCENTRATION_BREACH",
                    "ticker": e.ticker,
                    "title": format!("{} porsi saham {:.1}% melewati batas {:.0}%", e.ticker, p.equity_weight_pct, r.max_weight_pct),
                    "action_label": "Atur Alokasi"
                }));
            }
        }

        thesis_cards.push(json!({
            "emiten": e,
            "price": price,
            "position": pos,
            "latest_financial": fin,
            "buy_score": score_opt,
            "thesis_evaluation": eval_opt
        }));
    }

    // Upcoming dividend cum date within 14 days + closest next dividend for Card 2
    let mut next_dividend_event: Option<serde_json::Value> = None;
    for ev in events
        .iter()
        .filter(|e| e.event_type == "DIVIDEND" && !e.is_completed)
    {
        let days = (ev.event_date - today).num_days();
        if days >= 0 && next_dividend_event.is_none() {
            let owned_lots = ev
                .ticker
                .as_ref()
                .and_then(|t| portfolio.positions.iter().find(|p| &p.ticker == t))
                .map(|p| p.total_lots)
                .unwrap_or(0);
            let dps = ev
                .ticker
                .as_ref()
                .and_then(|t| state.db.get_effective_latest_financial(t).ok().flatten())
                .and_then(|f| f.dps);
            let est_payout = if owned_lots > 0 {
                dps.map(|d| (d * ((owned_lots * SHARES_PER_LOT) as f64)).round())
            } else {
                None
            };
            next_dividend_event = Some(json!({
                "id": ev.id,
                "ticker": ev.ticker,
                "event_date": ev.event_date,
                "days_until": days,
                "title": ev.title,
                "owned_lots": owned_lots,
                "est_dividend_payout_idr": est_payout
            }));
        }
        if (0..=14).contains(&days) {
            action_queue.push(json!({
                "type": "UPCOMING_CUM_DATE",
                "ticker": ev.ticker,
                "title": format!("H-{days}: {}", ev.title),
                "event_date": ev.event_date,
                "action_label": "Lihat Jadwal"
            }));
        }
    }

    Json(json!({
        "as_of_date": today,
        "portfolio": portfolio,
        "audit": audit,
        "macro_latest": latest_macro,
        "macro_regime": macro_regime,
        "macro_issues": issues,
        "next_dividend_event": next_dividend_event,
        "thesis_cards": thesis_cards,
        "action_queue": action_queue
    }))
    .into_response()
}

// 3. GET /api/v1/emitens
#[derive(Deserialize)]
pub struct EmitenListQuery {
    pub q: Option<String>,
}

pub async fn list_emitens(
    State(state): State<AppState>,
    Query(query): Query<EmitenListQuery>,
) -> impl IntoResponse {
    let emitens = match state.db.list_emitens(query.q.as_deref()) {
        Ok(list) => list,
        Err(e) => return api_err(e).into_response(),
    };
    let prices = state.db.latest_prices_map().unwrap_or_default();
    let items: Vec<_> = emitens
        .into_iter()
        .map(|e| {
            let price = prices.get(&e.ticker).copied();
            json!({
                "emiten": e,
                "price": price
            })
        })
        .collect();
    Json(json!({ "items": items })).into_response()
}

// 4. GET /api/v1/emitens/:ticker
pub async fn get_emiten_detail(
    State(state): State<AppState>,
    Path(ticker): Path<String>,
) -> impl IntoResponse {
    let t = ticker.trim().to_uppercase();
    let emiten = match state.db.get_emiten(&t) {
        Ok(Some(e)) => e,
        Ok(None) => return api_err(DataError::NotFound(format!("Emiten {t} tidak ditemukan"))).into_response(),
        Err(e) => return api_err(e).into_response(),
    };
    let (portfolio, prices, _, _, id10y, settings) = match helper_portfolio_context(&state) {
        Ok(v) => v,
        Err(e) => return api_err(e).into_response(),
    };
    let pos = portfolio.positions.into_iter().find(|p| p.ticker == t);
    let rules = state.db.get_thesis_rules(&t).ok().flatten();
    let history = state.db.list_financial_history(&t).unwrap_or_default();
    let effective_fin = state.db.get_effective_latest_financial(&t).ok().flatten();
    let continuity = state.db.get_continuity(&t).ok().flatten();
    let bars = state.db.list_ohlcv_asc(&t, 260).unwrap_or_default();
    let technical_series = compute_technical_series(&bars);
    let latest_technical = technical_series.last().cloned();
    let seasonality = compute_monthly_seasonality(&t, &bars);
    let dd_tag = state.db.get_active_drawdown_tag(&t).ok().flatten();
    let price = prices.get(&t).copied();
    let today = today_wib();

    let buy_score = effective_fin.as_ref().map(|s| {
        compute_buy_score(&BuyScoreInput {
            is_bank: emiten.is_bank,
            macro_cluster: emiten.macro_cluster_2027,
            price,
            current_weight_pct: pos.as_ref().map(|p| p.actual_weight_pct).unwrap_or(0.0),
            max_weight_pct: rules
                .as_ref()
                .map(|r| r.max_weight_pct)
                .unwrap_or(settings.max_single_stock_pct),
            snapshot: s,
            continuity: continuity.as_ref(),
            id_10y_pct: id10y,
            settings: &settings,
        })
    });

    let thesis_evaluation = match (&rules, &effective_fin) {
        (Some(r), Some(s)) => Some(evaluate_thesis(r, s, &bars, dd_tag, today)),
        _ => None,
    };

    let commodity_maps = state.db.list_commodity_mappings(&t).unwrap_or_default();
    let mut commodities = Vec::new();
    for m in commodity_maps {
        let series = state
            .db
            .list_commodity_prices_asc(&m.commodity_symbol)
            .unwrap_or_default();
        commodities.push(json!({
            "mapping": m,
            "prices": series
        }));
    }

    Json(json!({
        "emiten": emiten,
        "price": price,
        "id_10y_pct": id10y,
        "position": pos,
        "thesis_rules": rules,
        "thesis_evaluation": thesis_evaluation,
        "buy_score": buy_score,
        "effective_financial": effective_fin,
        "financial_history": history,
        "continuity": continuity,
        "seasonality": seasonality,
        "commodities": commodities,
        "ohlcv": bars,
        "technical_latest": latest_technical,
        "technical_series": technical_series
    }))
    .into_response()
}

// 5. PUT /api/v1/emitens/:ticker/rules
#[derive(Deserialize)]
pub struct UpdateRulesRequest {
    pub thesis_summary: String,
    pub buy_rules: Vec<MetricRule>,
    pub review_rules: Vec<MetricRule>,
    pub target_weight_pct: f64,
    pub max_weight_pct: f64,
}

pub async fn update_emiten_rules(
    State(state): State<AppState>,
    Path(ticker): Path<String>,
    Json(req): Json<UpdateRulesRequest>,
) -> impl IntoResponse {
    let rules = ThesisRules {
        ticker: ticker.trim().to_uppercase(),
        thesis_summary: req.thesis_summary,
        buy_rules: req.buy_rules,
        review_rules: req.review_rules,
        target_weight_pct: req.target_weight_pct,
        max_weight_pct: req.max_weight_pct,
        updated_at: Utc::now(),
    };
    match state.db.upsert_thesis_rules(&rules) {
        Ok(()) => Json(json!({ "status": "saved", "rules": rules })).into_response(),
        Err(e) => api_err(e).into_response(),
    }
}

// 6. POST /api/v1/verified (Two-Layer Truth manual IDX verified input)
#[derive(Deserialize)]
pub struct VerifiedFinancialRequest {
    pub ticker: String,
    pub period: String,
    pub period_type: Option<String>,
    pub period_end_date: NaiveDate,
    pub revenue: Option<f64>,
    pub net_income: Option<f64>,
    pub core_net_income: Option<f64>,
    pub net_income_yoy_pct: Option<f64>,
    pub roe: Option<f64>,
    pub ocf: Option<f64>,
    pub fcf: Option<f64>,
    pub dps: Option<f64>,
    pub payout_ratio: Option<f64>,
    pub per: Option<f64>,
    pub pbv: Option<f64>,
    pub div_yield: Option<f64>,
    pub npl: Option<f64>,
    pub car: Option<f64>,
    pub nim: Option<f64>,
    pub der: Option<f64>,
}

pub async fn post_verified_financial(
    State(state): State<AppState>,
    Json(req): Json<VerifiedFinancialRequest>,
) -> impl IntoResponse {
    let t = req.ticker.trim().to_uppercase();
    let snap = FinancialSnapshot {
        id: None,
        ticker: t.clone(),
        period: req.period,
        period_type: req.period_type.unwrap_or_else(|| "QUARTERLY".into()),
        period_end_date: req.period_end_date,
        source: DataSource::IdxVerified,
        revenue: req.revenue,
        net_income: req.net_income,
        core_net_income: req.core_net_income,
        net_income_yoy_pct: req.net_income_yoy_pct,
        roe: req.roe,
        ocf: req.ocf,
        fcf: req.fcf,
        dps: req.dps,
        payout_ratio: req.payout_ratio,
        per: req.per,
        pbv: req.pbv,
        div_yield: req.div_yield,
        npl: req.npl,
        car: req.car,
        nim: req.nim,
        der: req.der,
        buy_score: None,
        thesis_status: None,
        captured_at: Utc::now(),
    };

    if let Err(e) = state.db.upsert_financial_snapshot(&snap) {
        return api_err(e).into_response();
    }

    // Recompute Buy Score & Thesis Status immediately
    let detail_resp = get_emiten_detail(State(state), Path(t)).await;
    detail_resp.into_response()
}

// 7. GET /api/v1/screener (Supports 2027_DIVIDEND_AFFORDABLE & BLUECHIP_FORTRESS)
#[derive(Deserialize)]
pub struct ScreenerQuery {
    pub preset: Option<String>,
    pub min_div_yield: Option<f64>,
    pub min_div_streak: Option<i32>,
    pub max_price: Option<f64>,
    pub max_per: Option<f64>,
    pub max_pbv: Option<f64>,
    pub min_roe: Option<f64>,
    pub max_der: Option<f64>,
    pub require_solid_cash: Option<bool>,
    pub macro_cluster: Option<String>,
    pub sector_gap_only: Option<bool>,
}

pub async fn get_screener(
    State(state): State<AppState>,
    Query(q): Query<ScreenerQuery>,
) -> impl IntoResponse {
    let filter = ScreenerFilter {
        preset: q.preset,
        min_div_yield: q.min_div_yield,
        min_div_streak: q.min_div_streak,
        max_price: q.max_price,
        max_per: q.max_per,
        max_pbv: q.max_pbv,
        min_roe: q.min_roe,
        max_der: q.max_der,
        require_solid_cash: q.require_solid_cash.unwrap_or(false),
        macro_cluster: q.macro_cluster,
        sector_gap_only: q.sector_gap_only.unwrap_or(false),
    }
    .with_preset_defaults();

    let (portfolio, prices, _, _, id10y, settings) = match helper_portfolio_context(&state) {
        Ok(v) => v,
        Err(e) => return api_err(e).into_response(),
    };
    let owned_clusters: Vec<MacroCluster> = portfolio
        .positions
        .iter()
        .map(|p| p.macro_cluster)
        .collect();
    let all_clusters = [
        MacroCluster::Banking,
        MacroCluster::EnergyExport,
        MacroCluster::ConsumerDomestic,
        MacroCluster::InfraTelco,
    ];
    let missing_clusters: Vec<&str> = all_clusters
        .iter()
        .filter(|c| !owned_clusters.contains(c))
        .map(|c| c.as_str())
        .collect();

    let emitens = state.db.list_emitens(None).unwrap_or_default();
    let mut results = Vec::new();

    for e in emitens {
        let Some(fin) = state
            .db
            .get_effective_latest_financial(&e.ticker)
            .ok()
            .flatten()
        else {
            continue;
        };
        let cont = state.db.get_continuity(&e.ticker).ok().flatten();
        let price = prices.get(&e.ticker).copied();
        let cand = ScreenerCandidate {
            is_bank: e.is_bank,
            macro_cluster: e.macro_cluster_2027,
            price,
            snapshot: &fin,
            continuity: cont.as_ref(),
        };
        if !matches_screener(&cand, &filter, &owned_clusters) {
            continue;
        }
        let score = compute_buy_score(&BuyScoreInput {
            is_bank: e.is_bank,
            macro_cluster: e.macro_cluster_2027,
            price,
            current_weight_pct: 0.0,
            max_weight_pct: settings.max_single_stock_pct,
            snapshot: &fin,
            continuity: cont.as_ref(),
            id_10y_pct: id10y,
            settings: &settings,
        });
        results.push((
            score.total_score,
            json!({
                "emiten": e,
                "price": price,
                "buy_score": score,
                "financial": fin,
                "continuity": cont,
                "fills_sector_gap": !owned_clusters.contains(&e.macro_cluster_2027)
            }),
        ));
    }

    results.sort_by_key(|a| std::cmp::Reverse(a.0));
    let items: Vec<_> = results.into_iter().map(|(_, v)| v).collect();

    Json(json!({
        "applied_filter": filter,
        "missing_sector_clusters": missing_clusters,
        "total": items.len(),
        "items": items
    }))
    .into_response()
}

// 8. POST /api/v1/watchlist
#[derive(Deserialize)]
pub struct AddWatchlistRequest {
    pub ticker: String,
    pub name: Option<String>,
    pub sector: Option<String>,
    pub macro_cluster_2027: Option<String>,
    pub is_bank: Option<bool>,
}

pub async fn post_watchlist(
    State(state): State<AppState>,
    Json(req): Json<AddWatchlistRequest>,
) -> impl IntoResponse {
    let t = req.ticker.trim().to_uppercase();
    if t.is_empty() {
        return api_err(DataError::Validation("Ticker tidak boleh kosong".into())).into_response();
    }
    let existing = state.db.get_emiten(&t).ok().flatten();
    let emiten = match existing {
        Some(mut e) => {
            if e.status != EmitenStatus::Core {
                e.status = EmitenStatus::Watchlist;
            }
            e
        }
        None => Emiten {
            ticker: t.clone(),
            name: req.name.unwrap_or_else(|| format!("PT {t} Tbk")),
            sector: req.sector.unwrap_or_else(|| "Unknown".into()),
            macro_cluster_2027: req
                .macro_cluster_2027
                .as_deref()
                .map(MacroCluster::parse)
                .unwrap_or(MacroCluster::Other),
            is_bank: req.is_bank.unwrap_or(false),
            status: EmitenStatus::Watchlist,
            created_at: Utc::now(),
        },
    };
    if let Err(e) = state.db.upsert_emiten(&emiten) {
        return api_err(e).into_response();
    }
    Json(json!({ "status": "added_to_watchlist", "emiten": emiten })).into_response()
}

// 9. POST /api/v1/allocation/simulate
#[derive(Deserialize)]
pub struct SimulateAllocationRequest {
    pub deposit_idr: f64,
    pub cash_buffer_target_pct: Option<f64>,
}

pub async fn post_allocation_simulate(
    State(state): State<AppState>,
    Json(req): Json<SimulateAllocationRequest>,
) -> impl IntoResponse {
    let (portfolio, prices, _, _, _, settings) = match helper_portfolio_context(&state) {
        Ok(v) => v,
        Err(e) => return api_err(e).into_response(),
    };
    let emitens = state.db.list_emitens(None).unwrap_or_default();
    let today = today_wib();
    let mut targets = Vec::new();

    for e in emitens.iter().filter(|x| x.status == EmitenStatus::Core) {
        let Some(rules) = state.db.get_thesis_rules(&e.ticker).ok().flatten() else {
            continue;
        };
        let Some(fin) = state
            .db
            .get_effective_latest_financial(&e.ticker)
            .ok()
            .flatten()
        else {
            continue;
        };
        let bars = state.db.list_ohlcv_asc(&e.ticker, 15).unwrap_or_default();
        let dd = state.db.get_active_drawdown_tag(&e.ticker).ok().flatten();
        let eval = evaluate_thesis(&rules, &fin, &bars, dd, today);
        let cur_val = portfolio
            .positions
            .iter()
            .find(|p| p.ticker == e.ticker)
            .map(|p| p.market_value_idr)
            .unwrap_or(0.0);
        let cur_price = prices.get(&e.ticker).copied().unwrap_or(0.0);
        targets.push(AllocationTarget {
            ticker: e.ticker.clone(),
            thesis_status: eval.status,
            current_value_idr: cur_val,
            target_weight_pct: rules.target_weight_pct,
            max_weight_pct: rules.max_weight_pct,
            current_price_idr: cur_price,
        });
    }

    let sim = simulate_inflow_allocation(
        req.deposit_idr,
        req.cash_buffer_target_pct
            .unwrap_or(settings.cash_buffer_target_pct),
        portfolio.total_equity_idr,
        &targets,
    );
    Json(sim).into_response()
}

// 10 & 11. POST /api/v1/ledger/trades/evaluate & POST /api/v1/ledger/trades
#[derive(Deserialize)]
pub struct TradeSubmitRequest {
    pub ticker: String,
    pub action: TradeAction,
    pub trade_date: Option<NaiveDate>,
    pub price: f64,
    pub lots: i64,
    pub fee_idr: Option<f64>,
    pub reason_category: String,
    pub notes: Option<String>,
    pub override_warning: Option<bool>,
    pub client_request_id: Option<Uuid>,
}

fn build_guardrail_input(
    state: &AppState,
    req: &TradeSubmitRequest,
) -> Result<TradeGuardrailInput, DataError> {
    let t = req.ticker.trim().to_uppercase();
    let emiten = state
        .db
        .get_emiten(&t)?
        .ok_or_else(|| DataError::NotFound(format!("Emiten {t} tidak ditemukan")))?;
    let (portfolio, prices, dps_map, _, id10y, settings) = helper_portfolio_context(state)?;
    let pos = portfolio.positions.iter().find(|p| p.ticker == t);
    let fin = state.db.get_effective_latest_financial(&t)?;
    let rules = state.db.get_thesis_rules(&t)?;
    let cont = state.db.get_continuity(&t)?;
    let bars = state.db.list_ohlcv_asc(&t, 15)?;
    let dd = state.db.get_active_drawdown_tag(&t)?;

    let buy_score = fin
        .as_ref()
        .map(|s| {
            compute_buy_score(&BuyScoreInput {
                is_bank: emiten.is_bank,
                macro_cluster: emiten.macro_cluster_2027,
                price: Some(req.price).or_else(|| prices.get(&t).copied()),
                current_weight_pct: pos.map(|p| p.actual_weight_pct).unwrap_or(0.0),
                max_weight_pct: rules
                    .as_ref()
                    .map(|r| r.max_weight_pct)
                    .unwrap_or(settings.max_single_stock_pct),
                snapshot: s,
                continuity: cont.as_ref(),
                id_10y_pct: id10y,
                settings: &settings,
            })
            .total_score
        })
        .unwrap_or(40);

    let thesis_status = match (&rules, &fin) {
        (Some(r), Some(s)) => evaluate_thesis(r, s, &bars, dd, today_wib()).status,
        _ => ThesisStatus::Watch,
    };

    Ok(TradeGuardrailInput {
        ticker: t.clone(),
        action: req.action,
        price: req.price,
        lots: req.lots,
        reason_category: req.reason_category.clone(),
        notes: req.notes.clone().unwrap_or_default(),
        override_warning: req.override_warning.unwrap_or(false),
        buy_score,
        thesis_status,
        current_owned_lots: pos.map(|p| p.total_lots).unwrap_or(0),
        current_weight_pct: pos.map(|p| p.actual_weight_pct).unwrap_or(0.0),
        max_weight_pct: rules
            .as_ref()
            .map(|r| r.max_weight_pct)
            .unwrap_or(settings.max_single_stock_pct),
        annual_dps_idr: dps_map.get(&t).copied(),
    })
}

pub async fn post_trade_evaluate(
    State(state): State<AppState>,
    Json(req): Json<TradeSubmitRequest>,
) -> impl IntoResponse {
    match build_guardrail_input(&state, &req) {
        Ok(input) => {
            let res = evaluate_trade_guardrails(&input);
            Json(json!({
                "buy_score": input.buy_score,
                "thesis_status": input.thesis_status,
                "current_owned_lots": input.current_owned_lots,
                "guardrail": res
            }))
            .into_response()
        }
        Err(e) => api_err(e).into_response(),
    }
}

pub async fn post_trade_create(
    State(state): State<AppState>,
    Json(req): Json<TradeSubmitRequest>,
) -> impl IntoResponse {
    let input = match build_guardrail_input(&state, &req) {
        Ok(i) => i,
        Err(e) => return api_err(e).into_response(),
    };
    let eval = evaluate_trade_guardrails(&input);
    if !eval.can_submit {
        return (
            StatusCode::UNPROCESSABLE_ENTITY,
            Json(json!({
                "error": "guardrail_blocked",
                "guardrail": eval
            })),
        )
            .into_response();
    }

    let record = TradeRecord {
        id: None,
        ticker: input.ticker.clone(),
        action: req.action,
        trade_date: req.trade_date.unwrap_or_else(today_wib),
        price: req.price,
        lots: req.lots,
        fee_idr: req.fee_idr.unwrap_or(eval.default_fee_idr),
        thesis_status_at_trade: input.thesis_status,
        decision_score: eval.decision_score,
        reason_category: req.reason_category,
        notes: req.notes.unwrap_or_default(),
        override_warning: req.override_warning.unwrap_or(false),
        client_request_id: req.client_request_id,
        created_at: Utc::now(),
    };

    match state.db.insert_trade_idempotent(&record) {
        Ok((id, created)) => {
            let (portfolio, _, _, _, _, _) = match helper_portfolio_context(&state) {
                Ok(v) => v,
                Err(e) => return api_err(e).into_response(),
            };
            (
                if created { StatusCode::CREATED } else { StatusCode::OK },
                Json(json!({
                    "id": id,
                    "created": created,
                    "guardrail": eval,
                    "portfolio": portfolio
                })),
            )
                .into_response()
        }
        Err(e) => api_err(e).into_response(),
    }
}

// 12. POST /api/v1/ledger/reconcile
#[derive(Deserialize)]
pub struct ReconcileRequest {
    pub actual_rdn_balance_idr: f64,
    pub notes: Option<String>,
}

pub async fn post_reconcile(
    State(state): State<AppState>,
    Json(req): Json<ReconcileRequest>,
) -> impl IntoResponse {
    let cash = match state.db.list_cash_ledger() {
        Ok(c) => c,
        Err(e) => return api_err(e).into_response(),
    };
    let current_cash: f64 = cash.iter().map(|c| c.amount_idr).sum();
    let diff = (req.actual_rdn_balance_idr - current_cash).round();

    let entry = CashEntry {
        id: None,
        entry_date: today_wib(),
        entry_type: CashEntryType::Adjustment,
        amount_idr: diff,
        ticker: None,
        notes: req
            .notes
            .unwrap_or_else(|| "Rekonsiliasi saldo RDN bulanan".into()),
        created_at: Utc::now(),
    };
    match state.db.insert_cash_entry(&entry) {
        Ok(id) => Json(json!({
            "id": id,
            "previous_balance_idr": current_cash.round(),
            "adjustment_idr": diff,
            "new_balance_idr": req.actual_rdn_balance_idr.round()
        }))
        .into_response(),
        Err(e) => api_err(e).into_response(),
    }
}

// 13 & 14. POST /api/v1/ledger/import/preview & /confirm
#[derive(Deserialize)]
pub struct ImportPreviewRequest {
    pub csv_text: String,
}

pub async fn post_import_preview(Json(req): Json<ImportPreviewRequest>) -> impl IntoResponse {
    let rows = parse_tc_csv(&req.csv_text);
    let valid_count = rows.iter().filter(|r| r.valid).count();
    Json(json!({
        "total": rows.len(),
        "valid_count": valid_count,
        "rows": rows
    }))
}

#[derive(Deserialize)]
pub struct ImportConfirmRequest {
    pub rows: Vec<engine_data::tc_import::ImportedTradePreview>,
}

pub async fn post_import_confirm(
    State(state): State<AppState>,
    Json(req): Json<ImportConfirmRequest>,
) -> impl IntoResponse {
    let mut imported = 0usize;
    for r in req.rows.into_iter().filter(|x| x.valid) {
        if state.db.get_emiten(&r.ticker).ok().flatten().is_none() {
            let _ = state.db.upsert_emiten(&Emiten {
                ticker: r.ticker.clone(),
                name: format!("PT {} Tbk", r.ticker),
                sector: "Unknown".into(),
                macro_cluster_2027: MacroCluster::Other,
                is_bank: false,
                status: EmitenStatus::Watchlist,
                created_at: Utc::now(),
            });
        }
        let rec = TradeRecord {
            id: None,
            ticker: r.ticker,
            action: r.action,
            trade_date: r.trade_date,
            price: r.price,
            lots: r.lots,
            fee_idr: r.fee_idr,
            thesis_status_at_trade: ThesisStatus::Watch,
            decision_score: 75,
            reason_category: "OTHER".into(),
            notes: r.notes,
            override_warning: false,
            client_request_id: None,
            created_at: Utc::now(),
        };
        if state.db.insert_trade_idempotent(&rec).is_ok() {
            imported += 1;
        }
    }
    Json(json!({ "imported": imported }))
}

// 15. POST /api/v1/macro/update
#[derive(Deserialize)]
pub struct MacroUpdateRequest {
    pub record_date: Option<NaiveDate>,
    pub id_10y: Option<f64>,
    pub ust_10y: Option<f64>,
    pub ust_2y: Option<f64>,
    pub cds_5y: Option<f64>,
    pub cds_10y: Option<f64>,
    pub bi_rate: Option<f64>,
    pub fed_rate: Option<f64>,
    pub usdidr: Option<f64>,
}

pub async fn post_macro_update(
    State(state): State<AppState>,
    Json(req): Json<MacroUpdateRequest>,
) -> impl IntoResponse {
    let bm = MacroBenchmark {
        record_date: req.record_date.unwrap_or_else(today_wib),
        ust_10y: req.ust_10y,
        ust_2y: req.ust_2y,
        cds_5y: req.cds_5y,
        cds_10y: req.cds_10y,
        id_10y: req.id_10y,
        bi_rate: req.bi_rate,
        fed_rate: req.fed_rate,
        usdidr: req.usdidr,
        source: "manual_quick_update".into(),
        is_stale: false,
        captured_at: Utc::now(),
    };
    if let Err(e) = state.db.upsert_macro_benchmark(&bm) {
        return api_err(e).into_response();
    }
    let history = state.db.list_macro_benchmarks_asc().unwrap_or_default();
    let regime = evaluate_macro_regime(&history);
    Json(json!({
        "saved": bm,
        "macro_regime": regime
    }))
    .into_response()
}

// 16 & 17. GET /api/v1/calendar & PATCH /api/v1/events/:id
#[derive(Deserialize)]
pub struct CalendarQuery {
    #[serde(rename = "type")]
    pub event_type: Option<String>,
}

#[derive(Serialize)]
pub struct EnrichedCalendarEvent {
    pub id: i64,
    pub ticker: Option<String>,
    pub event_type: String,
    pub event_date: NaiveDate,
    pub days_until: i64,
    pub title: String,
    pub is_completed: bool,
    pub owned_lots: i64,
    pub annual_dps_idr: Option<f64>,
    pub est_dividend_payout_idr: Option<f64>,
}

pub async fn get_calendar(
    State(state): State<AppState>,
    Query(q): Query<CalendarQuery>,
) -> impl IntoResponse {
    let events = match state.db.list_events(q.event_type.as_deref()) {
        Ok(v) => v,
        Err(e) => return api_err(e).into_response(),
    };
    let (portfolio, _, dps_map, _, _, _) = match helper_portfolio_context(&state) {
        Ok(v) => v,
        Err(e) => return api_err(e).into_response(),
    };
    let today = today_wib();

    let enriched: Vec<EnrichedCalendarEvent> = events
        .into_iter()
        .map(|ev| {
            let owned_lots = ev
                .ticker
                .as_ref()
                .and_then(|t| portfolio.positions.iter().find(|p| &p.ticker == t))
                .map(|p| p.total_lots)
                .unwrap_or(0);
            let dps = ev.ticker.as_ref().and_then(|t| dps_map.get(t).copied());
            let est_payout = if ev.event_type == "DIVIDEND" && owned_lots > 0 {
                dps.map(|d| (d * ((owned_lots * SHARES_PER_LOT) as f64)).round())
            } else {
                None
            };
            EnrichedCalendarEvent {
                id: ev.id,
                ticker: ev.ticker,
                event_type: ev.event_type,
                event_date: ev.event_date,
                days_until: (ev.event_date - today).num_days(),
                title: ev.title,
                is_completed: ev.is_completed,
                owned_lots,
                annual_dps_idr: dps,
                est_dividend_payout_idr: est_payout,
            }
        })
        .collect();

    Json(json!({
        "as_of_date": today,
        "items": enriched
    }))
    .into_response()
}

#[derive(Deserialize)]
pub struct PatchEventRequest {
    pub is_completed: bool,
}

pub async fn patch_event(
    State(state): State<AppState>,
    Path(id): Path<i64>,
    Json(req): Json<PatchEventRequest>,
) -> impl IntoResponse {
    match state.db.set_event_completed(id, req.is_completed) {
        Ok(true) => Json(json!({ "id": id, "is_completed": req.is_completed })).into_response(),
        Ok(false) => api_err(DataError::NotFound(format!("Event {id} tidak ditemukan"))).into_response(),
        Err(e) => api_err(e).into_response(),
    }
}

// 18. GET /api/v1/audit/scores
pub async fn get_audit_scores(State(state): State<AppState>) -> impl IntoResponse {
    let trades = match state.db.list_trades_asc() {
        Ok(t) => t,
        Err(e) => return api_err(e).into_response(),
    };
    let summary = compute_behavioral_audit(&trades);
    Json(json!({
        "summary": summary,
        "recent_trades": trades.into_iter().rev().take(20).collect::<Vec<_>>()
    }))
    .into_response()
}

// 19. POST /api/v1/drawdown-tags
#[derive(Deserialize)]
pub struct CreateDrawdownTagRequest {
    pub ticker: String,
    pub drop_pct: f64,
    pub note: String,
    pub tagged_date: Option<NaiveDate>,
}

pub async fn post_drawdown_tag(
    State(state): State<AppState>,
    Json(req): Json<CreateDrawdownTagRequest>,
) -> impl IntoResponse {
    let tag = DrawdownTag {
        id: None,
        ticker: req.ticker.trim().to_uppercase(),
        tagged_date: req.tagged_date.unwrap_or_else(today_wib),
        drop_pct: req.drop_pct,
        note: req.note,
        is_active: true,
    };
    match state.db.insert_drawdown_tag(&tag) {
        Ok(id) => (StatusCode::CREATED, Json(json!({ "id": id, "tag": tag }))).into_response(),
        Err(e) => api_err(e).into_response(),
    }
}

// 20 & 21. POST /api/v1/sync/run & GET /api/v1/sync/jobs/:id
#[derive(Deserialize)]
pub struct SyncRunRequest {
    pub scope: Option<String>, // "TIER1" | "TIER2" | "TIER4" | "ALL"
}

pub async fn post_sync_run(
    State(state): State<AppState>,
    Json(req): Json<SyncRunRequest>,
) -> impl IntoResponse {
    let scope = req
        .scope
        .unwrap_or_else(|| "ALL".into())
        .trim()
        .to_uppercase();
    let job_id = format!("job-{}", Uuid::new_v4());
    let status = SyncJobStatus {
        job_id: job_id.clone(),
        scope: scope.clone(),
        status: "RUNNING".into(),
        started_at: Utc::now(),
        finished_at: None,
        processed: 0,
        total: 0,
        warnings: Vec::new(),
    };
    state
        .sync_jobs
        .write()
        .await
        .insert(job_id.clone(), status.clone());
    let st = state.clone();
    let jid = job_id.clone();
    tokio::spawn(run_sync_job(st, jid, scope));

    (StatusCode::ACCEPTED, Json(status))
}

pub async fn get_sync_job(
    State(state): State<AppState>,
    Path(id): Path<String>,
) -> impl IntoResponse {
    let job = state.sync_jobs.read().await.get(&id).cloned();
    let logs = state.db.list_sync_logs(Some(&id), 50).unwrap_or_default();
    match job {
        Some(j) => Json(json!({ "job": j, "logs": logs })).into_response(),
        None => api_err(DataError::NotFound(format!("Sync job {id} tidak ditemukan"))).into_response(),
    }
}

// 22. GET /api/v1/export
pub async fn get_export(State(state): State<AppState>) -> impl IntoResponse {
    let emitens = state.db.list_emitens(None).unwrap_or_default();
    let trades = state.db.list_trades_asc().unwrap_or_default();
    let cash_ledger = state.db.list_cash_ledger().unwrap_or_default();
    let macro_benchmarks = state.db.list_macro_benchmarks_asc().unwrap_or_default();
    let events = state.db.list_events(None).unwrap_or_default();
    let settings = state.db.get_settings().unwrap_or_default();
    let mut thesis_rules = Vec::new();
    for e in &emitens {
        if let Ok(Some(r)) = state.db.get_thesis_rules(&e.ticker) {
            thesis_rules.push(r);
        }
    }

    Json(json!({
        "exported_at": Utc::now().to_rfc3339(),
        "version": env!("CARGO_PKG_VERSION"),
        "settings": settings,
        "emitens": emitens,
        "thesis_rules": thesis_rules,
        "trade_journal": trades,
        "cash_ledger": cash_ledger,
        "macro_benchmarks": macro_benchmarks,
        "review_events": events
    }))
}

// 23. POST /api/v1/ledger/cash (DEPOSIT, WITHDRAW, DIVIDEND directly from Card 1)
#[derive(Deserialize)]
pub struct CashEntryRequest {
    pub entry_type: String,
    pub amount_idr: f64,
    pub ticker: Option<String>,
    pub notes: Option<String>,
}

pub async fn post_cash_entry(
    State(state): State<AppState>,
    Json(req): Json<CashEntryRequest>,
) -> impl IntoResponse {
    if !req.amount_idr.is_finite() || req.amount_idr <= 0.0 {
        return api_err(DataError::Validation(
            "Nominal harus lebih besar dari 0".into(),
        ))
        .into_response();
    }
    let etype = CashEntryType::parse(&req.entry_type);
    let signed_amount = match etype {
        CashEntryType::Withdraw => -req.amount_idr.abs().round(),
        _ => req.amount_idr.abs().round(),
    };
    let entry = CashEntry {
        id: None,
        entry_date: today_wib(),
        entry_type: etype,
        amount_idr: signed_amount,
        ticker: req
            .ticker
            .map(|t| t.trim().to_uppercase())
            .filter(|t| !t.is_empty()),
        notes: req
            .notes
            .unwrap_or_else(|| format!("Catat {}", etype.as_str())),
        created_at: Utc::now(),
    };
    match state.db.insert_cash_entry(&entry) {
        Ok(id) => {
            let (portfolio, _, _, _, _, _) = match helper_portfolio_context(&state) {
                Ok(v) => v,
                Err(e) => return api_err(e).into_response(),
            };
            (
                StatusCode::CREATED,
                Json(json!({ "id": id, "portfolio": portfolio })),
            )
                .into_response()
        }
        Err(e) => api_err(e).into_response(),
    }
}

// 24. POST /api/v1/portfolio/reset-initial (Setup user's actual portfolio)
#[derive(Deserialize)]
pub struct InitialHoldingInput {
    pub ticker: String,
    pub lots: i64,
    pub avg_price_idr: f64,
}

#[derive(Deserialize)]
pub struct ResetPortfolioRequest {
    pub cash_balance_idr: f64,
    pub holdings: Vec<InitialHoldingInput>,
}

pub async fn post_reset_initial_portfolio(
    State(state): State<AppState>,
    Json(req): Json<ResetPortfolioRequest>,
) -> impl IntoResponse {
    if !req.cash_balance_idr.is_finite() || req.cash_balance_idr < 0.0 {
        return api_err(DataError::Validation("Saldo kas RDN tidak valid".into())).into_response();
    }
    let tuples: Vec<(String, i64, f64)> = req
        .holdings
        .into_iter()
        .map(|h| (h.ticker, h.lots, h.avg_price_idr))
        .collect();
    if let Err(e) = state
        .db
        .reset_initial_portfolio(req.cash_balance_idr, &tuples, today_wib())
    {
        return api_err(e).into_response();
    }
    match helper_portfolio_context(&state) {
        Ok((portfolio, _, _, _, _, _)) => {
            Json(json!({ "status": "reset_ok", "portfolio": portfolio })).into_response()
        }
        Err(e) => api_err(e).into_response(),
    }
}

// 25. GET /api/v1/research/:ticker/:lens (Universal ~950 IDX ticker research via local idx sidecar)
#[derive(Deserialize)]
pub struct ResearchQuery {
    pub refresh: Option<bool>,
}

pub async fn get_research_lens(
    State(state): State<AppState>,
    Path((ticker, lens)): Path<(String, String)>,
    Query(q): Query<ResearchQuery>,
) -> impl IntoResponse {
    let t = ticker.trim().to_uppercase();
    let l = lens.trim().to_lowercase();

    if t.len() < 2 || t.len() > 6 || !t.chars().all(|c| c.is_ascii_alphanumeric()) {
        return api_err(DataError::Validation(format!("Kode ticker tidak valid: {t}")))
            .into_response();
    }
    if !engine_data::idx_sidecar::IdxSidecarClient::ALLOWED_LENSES.contains(&l.as_str()) {
        return api_err(DataError::Validation(format!(
            "Lens tidak didukung: {l} (gunakan brief, fundamental, valuation, growth, risk, insights, news, sentiment)"
        )))
        .into_response();
    }

    let owned_lots = helper_portfolio_context(&state)
        .ok()
        .and_then(|(p, _, _, _, _, _)| p.positions.into_iter().find(|pos| pos.ticker == t))
        .map(|pos| pos.total_lots)
        .unwrap_or(0);

    let cache_key = (t.clone(), l.clone());
    let force_refresh = q.refresh.unwrap_or(false);
    let ttl_secs = if l == "news" || l == "sentiment" { 600 } else { 900 };

    if !force_refresh {
        let guard = state.research_cache.read().await;
        if let Some((ts, cached_val)) = guard.get(&cache_key) {
            if (Utc::now() - *ts).num_seconds() < ttl_secs {
                let mut payload = cached_val.clone();
                if let Some(obj) = payload.as_object_mut() {
                    obj.insert("cached".into(), json!(true));
                    obj.insert("in_portfolio".into(), json!(owned_lots > 0));
                    obj.insert("owned_lots".into(), json!(owned_lots));
                }
                return Json(payload).into_response();
            }
        }
    }

    let outcome = state.sidecar.fetch_lens_json(&l, &t).await;
    let payload = json!({
        "ticker": t,
        "lens": l,
        "provider": outcome.provider,
        "fetched_at": outcome.fetched_at.to_rfc3339(),
        "cached": outcome.cached,
        "stale": outcome.stale,
        "exit_code": outcome.exit_code,
        "warnings": outcome.warnings,
        "in_portfolio": owned_lots > 0,
        "owned_lots": owned_lots,
        "data": outcome.data
    });

    if outcome.exit_code == 0 && outcome.data.is_some() {
        state
            .research_cache
            .write()
            .await
            .insert(cache_key, (Utc::now(), payload.clone()));
    }

    Json(payload).into_response()
}
