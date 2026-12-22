use chrono::{Datelike, NaiveDate, Timelike, Utc};
use chrono_tz::Asia::Jakarta;
use engine_core::models::{DataSource, EmitenStatus, FinancialSnapshot, OhlcvBar};
use engine_core::technical::compute_technical_series;
use tracing::{info, warn};
use uuid::Uuid;

use crate::state::{AppState, SyncJobStatus};

/// Runs a tiered sync job asynchronously, recording all outcomes in `sync_log`.
/// Strictly preserves Two-Layer Truth: only writes `source = 'idx_auto'`.
pub async fn run_sync_job(state: AppState, job_id: String, scope: String) {
    let emitens = match state.db.list_emitens(None) {
        Ok(list) => list
            .into_iter()
            .filter(|e| {
                matches!(e.status, EmitenStatus::Core | EmitenStatus::Watchlist)
                    || scope.eq_ignore_ascii_case("ALL")
            })
            .take(20)
            .collect::<Vec<_>>(),
        Err(e) => {
            warn!("sync job {job_id} failed listing emitens: {e}");
            let mut jobs = state.sync_jobs.write().await;
            if let Some(j) = jobs.get_mut(&job_id) {
                j.status = "FAILED".into();
                j.finished_at = Some(Utc::now());
                j.warnings.push(e.to_string());
            }
            return;
        }
    };

    let total = emitens.len();
    {
        let mut jobs = state.sync_jobs.write().await;
        if let Some(j) = jobs.get_mut(&job_id) {
            j.total = total;
        }
    }

    let mut warnings = Vec::new();
    let today_wib = Utc::now().with_timezone(&Jakarta).date_naive();

    for (idx, emiten) in emitens.iter().enumerate() {
        let ticker = &emiten.ticker;

        // Tier 1: Quote & OHLCV + recompute Full EMA/MA
        if matches!(scope.as_str(), "TIER1" | "ALL") {
            let q = state.sidecar.fetch_quote(ticker).await;
            let _ = state.db.insert_sync_log(
                &job_id,
                "TIER1",
                Some(ticker),
                if q.exit_code == 0 { "OK" } else { "STALE" },
                Some(q.exit_code),
                &q.warnings.join("; "),
            );
            if let Some(item) = q.data {
                if let Some(price) = item.price.filter(|p| p.is_finite() && *p > 0.0) {
                    let bar = OhlcvBar {
                        ticker: ticker.clone(),
                        trade_date: today_wib,
                        open: item.open.unwrap_or(price),
                        high: item.day_high.unwrap_or(price),
                        low: item.day_low.unwrap_or(price),
                        close: price,
                        volume: item.volume.unwrap_or(0),
                    };
                    let _ = state.db.upsert_ohlcv(&bar);
                    if let Ok(bars) = state.db.list_ohlcv_asc(ticker, 260) {
                        let tech = compute_technical_series(&bars);
                        if let Some(last) = tech.last() {
                            let _ = state.db.upsert_technical(last);
                        }
                    }
                }
            } else if !q.warnings.is_empty() {
                warnings.push(format!("{ticker} quote (exit {}): {}", q.exit_code, q.warnings.join(", ")));
            }
        }

        // Tier 2 / Tier 4: Fundamental ratios & Dividend ex-date (`idx_auto` ONLY)
        if matches!(scope.as_str(), "TIER2" | "TIER4" | "ALL") {
            let f = state.sidecar.fetch_fundamental(ticker).await;
            let _ = state.db.insert_sync_log(
                &job_id,
                "TIER2",
                Some(ticker),
                if f.exit_code == 0 { "OK" } else { "STALE" },
                Some(f.exit_code),
                &f.warnings.join("; "),
            );
            if let Some(data) = f.data {
                let period = format!("{}Q{}", today_wib.year(), ((today_wib.month() - 1) / 3) + 1);
                let snap = FinancialSnapshot {
                    id: None,
                    ticker: ticker.clone(),
                    period,
                    period_type: "QUARTERLY".into(),
                    period_end_date: today_wib,
                    source: DataSource::IdxAuto, // NEVER overwrites idx_verified
                    revenue: None,
                    net_income: None,
                    core_net_income: None,
                    net_income_yoy_pct: data.growth.as_ref().and_then(|g| g.earnings_growth_pct),
                    roe: data.profitability.as_ref().and_then(|p| p.roe_pct),
                    ocf: None,
                    fcf: None,
                    dps: None,
                    payout_ratio: data.dividend.as_ref().and_then(|d| d.payout_ratio_pct),
                    per: data.valuation.as_ref().and_then(|v| v.pe_trailing),
                    pbv: data.valuation.as_ref().and_then(|v| v.price_to_book),
                    div_yield: data.dividend.as_ref().and_then(|d| d.yield_pct),
                    npl: None, // Explicitly null in idx_auto
                    car: None,
                    nim: None,
                    der: data.health.as_ref().and_then(|h| h.debt_to_equity),
                    buy_score: None,
                    thesis_status: None,
                    captured_at: Utc::now(),
                };
                let _ = state.db.upsert_financial_snapshot(&snap);

                // Enrich Dividend Calendar automatically when ex_dividend_date is present
                if let Some(ex_str) = data.dividend.as_ref().and_then(|d| d.ex_dividend_date.as_deref()) {
                    if let Ok(ex_date) = NaiveDate::parse_from_str(ex_str, "%Y-%m-%d") {
                        let _ = state.db.upsert_dividend_event(
                            ticker,
                            ex_date,
                            &format!("Ex Date Dividen {} (idx_auto)", ticker),
                        );
                    }
                }
            } else if !f.warnings.is_empty() {
                warnings.push(format!("{ticker} fundamental (exit {}): {}", f.exit_code, f.warnings.join(", ")));
            }
        }

        let mut jobs = state.sync_jobs.write().await;
        if let Some(j) = jobs.get_mut(&job_id) {
            j.processed = idx + 1;
        }
    }

    let mut jobs = state.sync_jobs.write().await;
    if let Some(j) = jobs.get_mut(&job_id) {
        j.status = if warnings.is_empty() {
            "COMPLETED".into()
        } else {
            "COMPLETED_WITH_WARNINGS".into()
        };
        j.warnings = warnings;
        j.finished_at = Some(Utc::now());
    }
    info!("sync job {job_id} ({scope}) finished");
}

/// Spawns a background Asia/Jakarta (WIB) tiered scheduler (PRD Section 3.3).
pub fn spawn_wib_scheduler(state: AppState) {
    tokio::spawn(async move {
        let mut last_slot = String::new();
        loop {
            tokio::time::sleep(std::time::Duration::from_secs(30)).await;
            let now_wib = Utc::now().with_timezone(&Jakarta);
            let weekday = now_wib.weekday();
            let hh = now_wib.hour();
            let mm = now_wib.minute();
            let date_key = now_wib.format("%Y-%m-%d").to_string();

            let is_weekday = !matches!(weekday, chrono::Weekday::Sat | chrono::Weekday::Sun);
            let trigger_scope = if is_weekday && ((hh == 9 && mm == 30) || (hh == 12 && mm == 15) || (hh == 16 && mm == 30)) {
                Some(("TIER1", format!("{date_key}-{hh:02}:{mm:02}-T1")))
            } else if is_weekday && hh == 18 && mm == 0 {
                Some(("TIER2", format!("{date_key}-18:00-T2")))
            } else if weekday == chrono::Weekday::Sat && hh == 8 && mm == 0 {
                Some(("ALL", format!("{date_key}-08:00-ALL")))
            } else {
                None
            };

            if let Some((scope, slot_key)) = trigger_scope {
                if slot_key != last_slot {
                    last_slot = slot_key;
                    let job_id = format!("sched-{}", Uuid::new_v4());
                    let status = SyncJobStatus {
                        job_id: job_id.clone(),
                        scope: scope.to_string(),
                        status: "RUNNING".into(),
                        started_at: Utc::now(),
                        finished_at: None,
                        processed: 0,
                        total: 0,
                        warnings: Vec::new(),
                    };
                    state.sync_jobs.write().await.insert(job_id.clone(), status);
                    let st = state.clone();
                    tokio::spawn(run_sync_job(st, job_id, scope.to_string()));
                }
            }
        }
    });
}
