use std::collections::BTreeMap;

use chrono::{DateTime, NaiveDate, Utc};
use engine_core::models::*;
use rusqlite::{params, OptionalExtension};
use serde::{Deserialize, Serialize};
use uuid::Uuid;

use crate::db::{DataError, Database};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SyncLogEntry {
    pub id: i64,
    pub job_id: String,
    pub tier: String,
    pub ticker: Option<String>,
    pub status: String,
    pub exit_code: Option<i32>,
    pub message: String,
    pub started_at: String,
    pub finished_at: Option<String>,
}

fn parse_dt(s: &str) -> DateTime<Utc> {
    DateTime::parse_from_rfc3339(s)
        .map(|d| d.with_timezone(&Utc))
        .unwrap_or_else(|_| Utc::now())
}

fn parse_date(s: &str) -> NaiveDate {
    NaiveDate::parse_from_str(s, "%Y-%m-%d").unwrap_or_else(|_| Utc::now().date_naive())
}

impl Database {
    pub fn list_emitens(&self, query: Option<&str>) -> Result<Vec<Emiten>, DataError> {
        let conn = self.conn()?;
        let mut stmt = conn.prepare(
            "SELECT ticker, name, sector, macro_cluster_2027, is_bank, status, created_at
             FROM emitens ORDER BY CASE status WHEN 'CORE' THEN 0 WHEN 'WATCHLIST' THEN 1 ELSE 2 END, ticker ASC",
        )?;
        let q = query.map(|s| s.trim().to_lowercase());
        let rows = stmt
            .query_map([], |r| {
                Ok(Emiten {
                    ticker: r.get(0)?,
                    name: r.get(1)?,
                    sector: r.get(2)?,
                    macro_cluster_2027: MacroCluster::parse(&r.get::<_, String>(3)?),
                    is_bank: r.get::<_, i64>(4)? != 0,
                    status: EmitenStatus::parse(&r.get::<_, String>(5)?),
                    created_at: parse_dt(&r.get::<_, String>(6)?),
                })
            })?
            .collect::<Result<Vec<_>, _>>()?;

        Ok(match q {
            Some(ref needle) if !needle.is_empty() => rows
                .into_iter()
                .filter(|e| {
                    e.ticker.to_lowercase().contains(needle)
                        || e.name.to_lowercase().contains(needle)
                        || e.sector.to_lowercase().contains(needle)
                })
                .collect(),
            _ => rows,
        })
    }

    pub fn get_emiten(&self, ticker: &str) -> Result<Option<Emiten>, DataError> {
        let conn = self.conn()?;
        let t = ticker.trim().to_uppercase();
        conn.query_row(
            "SELECT ticker, name, sector, macro_cluster_2027, is_bank, status, created_at
             FROM emitens WHERE ticker = ?1",
            params![t],
            |r| {
                Ok(Emiten {
                    ticker: r.get(0)?,
                    name: r.get(1)?,
                    sector: r.get(2)?,
                    macro_cluster_2027: MacroCluster::parse(&r.get::<_, String>(3)?),
                    is_bank: r.get::<_, i64>(4)? != 0,
                    status: EmitenStatus::parse(&r.get::<_, String>(5)?),
                    created_at: parse_dt(&r.get::<_, String>(6)?),
                })
            },
        )
        .optional()
        .map_err(DataError::from)
    }

    pub fn upsert_emiten(&self, emiten: &Emiten) -> Result<(), DataError> {
        let conn = self.conn()?;
        conn.execute(
            "INSERT INTO emitens (ticker, name, sector, macro_cluster_2027, is_bank, status, created_at)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)
             ON CONFLICT(ticker) DO UPDATE SET
               name = excluded.name,
               sector = excluded.sector,
               macro_cluster_2027 = excluded.macro_cluster_2027,
               is_bank = excluded.is_bank,
               status = excluded.status",
            params![
                emiten.ticker.trim().to_uppercase(),
                emiten.name,
                emiten.sector,
                emiten.macro_cluster_2027.as_str(),
                if emiten.is_bank { 1 } else { 0 },
                emiten.status.as_str(),
                emiten.created_at.to_rfc3339()
            ],
        )?;
        Ok(())
    }

    pub fn get_thesis_rules(&self, ticker: &str) -> Result<Option<ThesisRules>, DataError> {
        let conn = self.conn()?;
        let t = ticker.trim().to_uppercase();
        conn.query_row(
            "SELECT ticker, thesis_summary, buy_rules_json, review_rules_json,
                    target_weight_pct, max_weight_pct, updated_at
             FROM thesis_rules WHERE ticker = ?1",
            params![t],
            |r| {
                let buy_json: String = r.get(2)?;
                let rev_json: String = r.get(3)?;
                Ok(ThesisRules {
                    ticker: r.get(0)?,
                    thesis_summary: r.get(1)?,
                    buy_rules: serde_json::from_str(&buy_json).unwrap_or_default(),
                    review_rules: serde_json::from_str(&rev_json).unwrap_or_default(),
                    target_weight_pct: r.get(4)?,
                    max_weight_pct: r.get(5)?,
                    updated_at: parse_dt(&r.get::<_, String>(6)?),
                })
            },
        )
        .optional()
        .map_err(DataError::from)
    }

    pub fn upsert_thesis_rules(&self, rules: &ThesisRules) -> Result<(), DataError> {
        if !(rules.target_weight_pct > 0.0
            && rules.target_weight_pct <= rules.max_weight_pct
            && rules.max_weight_pct <= 100.0)
        {
            return Err(DataError::Validation(
                "Rentang bobot tidak valid: wajib 0 < target_weight_pct <= max_weight_pct <= 100"
                    .into(),
            ));
        }
        let conn = self.conn()?;
        conn.execute(
            "INSERT INTO thesis_rules (ticker, thesis_summary, buy_rules_json, review_rules_json,
                                       target_weight_pct, max_weight_pct, updated_at)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)
             ON CONFLICT(ticker) DO UPDATE SET
               thesis_summary = excluded.thesis_summary,
               buy_rules_json = excluded.buy_rules_json,
               review_rules_json = excluded.review_rules_json,
               target_weight_pct = excluded.target_weight_pct,
               max_weight_pct = excluded.max_weight_pct,
               updated_at = excluded.updated_at",
            params![
                rules.ticker.trim().to_uppercase(),
                rules.thesis_summary,
                serde_json::to_string(&rules.buy_rules)?,
                serde_json::to_string(&rules.review_rules)?,
                rules.target_weight_pct,
                rules.max_weight_pct,
                rules.updated_at.to_rfc3339()
            ],
        )?;
        Ok(())
    }

    /// Upsert financial snapshot strictly respecting Two-Layer Truth (PRD Section 3.2, UAT-A4):
    /// `idx_auto` writes ONLY to `source = 'idx_auto'` and NEVER touches `source = 'idx_verified'`.
    pub fn upsert_financial_snapshot(&self, s: &FinancialSnapshot) -> Result<(), DataError> {
        let conn = self.conn()?;
        conn.execute(
            "INSERT INTO financial_history (
                ticker, period, period_type, period_end_date, source,
                revenue, net_income, core_net_income, net_income_yoy_pct, roe,
                ocf, fcf, dps, payout_ratio, per, pbv, div_yield,
                npl, car, nim, der, buy_score, thesis_status, captured_at
             ) VALUES (
                ?1, ?2, ?3, ?4, ?5,
                ?6, ?7, ?8, ?9, ?10,
                ?11, ?12, ?13, ?14, ?15, ?16, ?17,
                ?18, ?19, ?20, ?21, ?22, ?23, ?24
             )
             ON CONFLICT(ticker, period, source) DO UPDATE SET
                period_type = excluded.period_type,
                period_end_date = excluded.period_end_date,
                revenue = excluded.revenue,
                net_income = excluded.net_income,
                core_net_income = excluded.core_net_income,
                net_income_yoy_pct = excluded.net_income_yoy_pct,
                roe = excluded.roe,
                ocf = excluded.ocf,
                fcf = excluded.fcf,
                dps = excluded.dps,
                payout_ratio = excluded.payout_ratio,
                per = excluded.per,
                pbv = excluded.pbv,
                div_yield = excluded.div_yield,
                npl = excluded.npl,
                car = excluded.car,
                nim = excluded.nim,
                der = excluded.der,
                buy_score = excluded.buy_score,
                thesis_status = excluded.thesis_status,
                captured_at = excluded.captured_at",
            params![
                s.ticker.trim().to_uppercase(),
                s.period,
                s.period_type,
                s.period_end_date.format("%Y-%m-%d").to_string(),
                s.source.as_str(),
                s.revenue,
                s.net_income,
                s.core_net_income,
                s.net_income_yoy_pct,
                s.roe,
                s.ocf,
                s.fcf,
                s.dps,
                s.payout_ratio,
                s.per,
                s.pbv,
                s.div_yield,
                s.npl,
                s.car,
                s.nim,
                s.der,
                s.buy_score,
                s.thesis_status.map(|t| t.as_str().to_string()),
                s.captured_at.to_rfc3339()
            ],
        )?;
        Ok(())
    }

    pub fn list_financial_history(&self, ticker: &str) -> Result<Vec<FinancialSnapshot>, DataError> {
        let conn = self.conn()?;
        let t = ticker.trim().to_uppercase();
        let mut stmt = conn.prepare(
            "SELECT id, ticker, period, period_type, period_end_date, source,
                    revenue, net_income, core_net_income, net_income_yoy_pct, roe,
                    ocf, fcf, dps, payout_ratio, per, pbv, div_yield,
                    npl, car, nim, der, buy_score, thesis_status, captured_at
             FROM financial_history
             WHERE ticker = ?1
             ORDER BY period_end_date DESC, CASE source WHEN 'idx_verified' THEN 0 ELSE 1 END",
        )?;
        let rows = stmt
            .query_map(params![t], |r| {
                let ts_opt: Option<String> = r.get(23)?;
                Ok(FinancialSnapshot {
                    id: Some(r.get(0)?),
                    ticker: r.get(1)?,
                    period: r.get(2)?,
                    period_type: r.get(3)?,
                    period_end_date: parse_date(&r.get::<_, String>(4)?),
                    source: DataSource::parse(&r.get::<_, String>(5)?),
                    revenue: r.get(6)?,
                    net_income: r.get(7)?,
                    core_net_income: r.get(8)?,
                    net_income_yoy_pct: r.get(9)?,
                    roe: r.get(10)?,
                    ocf: r.get(11)?,
                    fcf: r.get(12)?,
                    dps: r.get(13)?,
                    payout_ratio: r.get(14)?,
                    per: r.get(15)?,
                    pbv: r.get(16)?,
                    div_yield: r.get(17)?,
                    npl: r.get(18)?,
                    car: r.get(19)?,
                    nim: r.get(20)?,
                    der: r.get(21)?,
                    buy_score: r.get(22)?,
                    thesis_status: ts_opt.map(|s| ThesisStatus::parse(&s)),
                    captured_at: parse_dt(&r.get::<_, String>(24)?),
                })
            })?
            .collect::<Result<Vec<_>, _>>()?;
        Ok(rows)
    }

    /// Returns the latest effective financial snapshot prioritizing `idx_verified` over `idx_auto`
    /// for the most recent period (merging non-null fields from `idx_auto` only when `idx_verified` leaves them null).
    pub fn get_effective_latest_financial(
        &self,
        ticker: &str,
    ) -> Result<Option<FinancialSnapshot>, DataError> {
        let all = self.list_financial_history(ticker)?;
        let Some(first) = all.first() else {
            return Ok(None);
        };
        let target_period = first.period.clone();
        let verified = all
            .iter()
            .find(|s| s.period == target_period && s.source == DataSource::IdxVerified);
        let auto = all
            .iter()
            .find(|s| s.period == target_period && s.source == DataSource::IdxAuto);

        Ok(match (verified, auto) {
            (Some(v), Some(a)) => {
                let mut merged = v.clone();
                merged.revenue = v.revenue.or(a.revenue);
                merged.net_income = v.net_income.or(a.net_income);
                merged.core_net_income = v.core_net_income.or(a.core_net_income);
                merged.net_income_yoy_pct = v.net_income_yoy_pct.or(a.net_income_yoy_pct);
                merged.roe = v.roe.or(a.roe);
                merged.ocf = v.ocf.or(a.ocf);
                merged.fcf = v.fcf.or(a.fcf);
                merged.dps = v.dps.or(a.dps);
                merged.payout_ratio = v.payout_ratio.or(a.payout_ratio);
                merged.per = v.per.or(a.per);
                merged.pbv = v.pbv.or(a.pbv);
                merged.div_yield = v.div_yield.or(a.div_yield);
                merged.npl = v.npl.or(a.npl);
                merged.car = v.car.or(a.car);
                merged.nim = v.nim.or(a.nim);
                merged.der = v.der.or(a.der);
                Some(merged)
            }
            (Some(v), None) => Some(v.clone()),
            (None, Some(a)) => Some(a.clone()),
            (None, None) => Some(first.clone()),
        })
    }

    pub fn upsert_continuity(&self, c: &ContinuityMetrics) -> Result<(), DataError> {
        let conn = self.conn()?;
        conn.execute(
            "INSERT INTO continuity_metrics (
                ticker, profit_streak_years, div_streak_years, eps_cagr_5y,
                roe_std_5y, ocf_to_ni_avg_3y, continuity_score, computed_at
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)
             ON CONFLICT(ticker) DO UPDATE SET
                profit_streak_years = excluded.profit_streak_years,
                div_streak_years = excluded.div_streak_years,
                eps_cagr_5y = excluded.eps_cagr_5y,
                roe_std_5y = excluded.roe_std_5y,
                ocf_to_ni_avg_3y = excluded.ocf_to_ni_avg_3y,
                continuity_score = excluded.continuity_score,
                computed_at = excluded.computed_at",
            params![
                c.ticker.trim().to_uppercase(),
                c.profit_streak_years,
                c.div_streak_years,
                c.eps_cagr_5y,
                c.roe_std_5y,
                c.ocf_to_ni_avg_3y,
                c.continuity_score,
                c.computed_at.to_rfc3339()
            ],
        )?;
        Ok(())
    }

    pub fn get_continuity(&self, ticker: &str) -> Result<Option<ContinuityMetrics>, DataError> {
        let conn = self.conn()?;
        conn.query_row(
            "SELECT ticker, profit_streak_years, div_streak_years, eps_cagr_5y,
                    roe_std_5y, ocf_to_ni_avg_3y, continuity_score, computed_at
             FROM continuity_metrics WHERE ticker = ?1",
            params![ticker.trim().to_uppercase()],
            |r| {
                Ok(ContinuityMetrics {
                    ticker: r.get(0)?,
                    profit_streak_years: r.get(1)?,
                    div_streak_years: r.get(2)?,
                    eps_cagr_5y: r.get(3)?,
                    roe_std_5y: r.get(4)?,
                    ocf_to_ni_avg_3y: r.get(5)?,
                    continuity_score: r.get(6)?,
                    computed_at: parse_dt(&r.get::<_, String>(7)?),
                })
            },
        )
        .optional()
        .map_err(DataError::from)
    }

    pub fn upsert_ohlcv(&self, bar: &OhlcvBar) -> Result<(), DataError> {
        let conn = self.conn()?;
        conn.execute(
            "INSERT INTO daily_ohlcv (ticker, trade_date, open, high, low, close, volume)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)
             ON CONFLICT(ticker, trade_date) DO UPDATE SET
               open = excluded.open,
               high = excluded.high,
               low = excluded.low,
               close = excluded.close,
               volume = excluded.volume",
            params![
                bar.ticker.trim().to_uppercase(),
                bar.trade_date.format("%Y-%m-%d").to_string(),
                bar.open,
                bar.high,
                bar.low,
                bar.close,
                bar.volume
            ],
        )?;
        Ok(())
    }

    pub fn list_ohlcv_asc(&self, ticker: &str, limit: usize) -> Result<Vec<OhlcvBar>, DataError> {
        let conn = self.conn()?;
        let t = ticker.trim().to_uppercase();
        let mut stmt = conn.prepare(
            "SELECT ticker, trade_date, open, high, low, close, volume
             FROM (
               SELECT ticker, trade_date, open, high, low, close, volume
               FROM daily_ohlcv WHERE ticker = ?1
               ORDER BY trade_date DESC LIMIT ?2
             ) ORDER BY trade_date ASC",
        )?;
        let rows = stmt
            .query_map(params![t, limit as i64], |r| {
                Ok(OhlcvBar {
                    ticker: r.get(0)?,
                    trade_date: parse_date(&r.get::<_, String>(1)?),
                    open: r.get(2)?,
                    high: r.get(3)?,
                    low: r.get(4)?,
                    close: r.get(5)?,
                    volume: r.get(6)?,
                })
            })?
            .collect::<Result<Vec<_>, _>>()?;
        Ok(rows)
    }

    pub fn latest_prices_map(&self) -> Result<BTreeMap<String, f64>, DataError> {
        let conn = self.conn()?;
        let mut stmt = conn.prepare(
            "SELECT d.ticker, d.close
             FROM daily_ohlcv d
             INNER JOIN (
               SELECT ticker, MAX(trade_date) AS max_dt
               FROM daily_ohlcv GROUP BY ticker
             ) m ON d.ticker = m.ticker AND d.trade_date = m.max_dt",
        )?;
        let mut map = BTreeMap::new();
        let mut rows = stmt.query([])?;
        while let Some(r) = rows.next()? {
            map.insert(r.get::<_, String>(0)?, r.get::<_, f64>(1)?);
        }
        Ok(map)
    }

    pub fn upsert_technical(&self, t: &TechnicalIndicator) -> Result<(), DataError> {
        let conn = self.conn()?;
        conn.execute(
            "INSERT INTO technical_indicators (
                ticker, calc_date, close_price,
                ma5, ma10, ma20, ma50, ma100, ma200,
                ema5, ema10, ema20, ema50, ema100, ema200,
                trend_regime, cross_signal, dist_ma200_pct, dist_ema50_pct, computed_at
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15, ?16, ?17, ?18, ?19, ?20)
             ON CONFLICT(ticker, calc_date) DO UPDATE SET
                close_price = excluded.close_price,
                ma5 = excluded.ma5, ma10 = excluded.ma10, ma20 = excluded.ma20,
                ma50 = excluded.ma50, ma100 = excluded.ma100, ma200 = excluded.ma200,
                ema5 = excluded.ema5, ema10 = excluded.ema10, ema20 = excluded.ema20,
                ema50 = excluded.ema50, ema100 = excluded.ema100, ema200 = excluded.ema200,
                trend_regime = excluded.trend_regime,
                cross_signal = excluded.cross_signal,
                dist_ma200_pct = excluded.dist_ma200_pct,
                dist_ema50_pct = excluded.dist_ema50_pct,
                computed_at = excluded.computed_at",
            params![
                t.ticker.trim().to_uppercase(),
                t.calc_date.format("%Y-%m-%d").to_string(),
                t.close_price,
                t.ma5, t.ma10, t.ma20, t.ma50, t.ma100, t.ma200,
                t.ema5, t.ema10, t.ema20, t.ema50, t.ema100, t.ema200,
                serde_json::to_string(&t.trend_regime)?.trim_matches('"'),
                serde_json::to_string(&t.cross_signal)?.trim_matches('"'),
                t.dist_ma200_pct,
                t.dist_ema50_pct,
                t.computed_at.to_rfc3339()
            ],
        )?;
        Ok(())
    }

    pub fn list_trades_asc(&self) -> Result<Vec<TradeRecord>, DataError> {
        let conn = self.conn()?;
        let mut stmt = conn.prepare(
            "SELECT id, ticker, action, trade_date, price, lots, fee_idr,
                    thesis_status_at_trade, decision_score, reason_category,
                    notes, override_warning, client_request_id, created_at
             FROM trade_journal ORDER BY trade_date ASC, id ASC",
        )?;
        let rows = stmt
            .query_map([], |r| {
                let req_id: Option<String> = r.get(12)?;
                Ok(TradeRecord {
                    id: Some(r.get(0)?),
                    ticker: r.get(1)?,
                    action: TradeAction::parse(&r.get::<_, String>(2)?),
                    trade_date: parse_date(&r.get::<_, String>(3)?),
                    price: r.get(4)?,
                    lots: r.get(5)?,
                    fee_idr: r.get(6)?,
                    thesis_status_at_trade: ThesisStatus::parse(&r.get::<_, String>(7)?),
                    decision_score: r.get(8)?,
                    reason_category: r.get(9)?,
                    notes: r.get(10)?,
                    override_warning: r.get::<_, i64>(11)? != 0,
                    client_request_id: req_id.and_then(|s| Uuid::parse_str(&s).ok()),
                    created_at: parse_dt(&r.get::<_, String>(13)?),
                })
            })?
            .collect::<Result<Vec<_>, _>>()?;
        Ok(rows)
    }

    /// Idempotently inserts a trade and its matching cash settlement entry (UAT-H3).
    /// Returns `(trade_id, created_new)`.
    pub fn insert_trade_idempotent(&self, trade: &TradeRecord) -> Result<(i64, bool), DataError> {
        let mut conn = self.conn()?;
        let tx = conn.transaction()?;

        if let Some(req_id) = trade.client_request_id {
            let existing: Option<i64> = tx
                .query_row(
                    "SELECT id FROM trade_journal WHERE client_request_id = ?1",
                    params![req_id.to_string()],
                    |r| r.get(0),
                )
                .optional()?;
            if let Some(id) = existing {
                tx.commit()?;
                return Ok((id, false));
            }
        }

        let ticker = trade.ticker.trim().to_uppercase();
        tx.execute(
            "INSERT INTO trade_journal (
                ticker, action, trade_date, price, lots, fee_idr,
                thesis_status_at_trade, decision_score, reason_category,
                notes, override_warning, client_request_id, created_at
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13)",
            params![
                ticker,
                trade.action.as_str(),
                trade.trade_date.format("%Y-%m-%d").to_string(),
                trade.price,
                trade.lots,
                trade.fee_idr,
                trade.thesis_status_at_trade.as_str(),
                trade.decision_score,
                trade.reason_category,
                trade.notes,
                if trade.override_warning { 1 } else { 0 },
                trade.client_request_id.map(|u| u.to_string()),
                trade.created_at.to_rfc3339()
            ],
        )?;
        let trade_id = tx.last_insert_rowid();

        let gross = (trade.lots as f64) * 100.0 * trade.price;
        let (entry_type, cash_delta) = match trade.action {
            TradeAction::Buy => (CashEntryType::BuySettlement, -(gross + trade.fee_idr)),
            TradeAction::Sell => (CashEntryType::SellSettlement, gross - trade.fee_idr),
        };
        tx.execute(
            "INSERT INTO cash_ledger (entry_date, entry_type, amount_idr, ticker, notes, created_at)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6)",
            params![
                trade.trade_date.format("%Y-%m-%d").to_string(),
                entry_type.as_str(),
                cash_delta,
                ticker,
                format!("{} {} {} lot @ {:.0}", trade.action.as_str(), ticker, trade.lots, trade.price),
                trade.created_at.to_rfc3339()
            ],
        )?;

        tx.commit()?;
        Ok((trade_id, true))
    }

    pub fn list_cash_ledger(&self) -> Result<Vec<CashEntry>, DataError> {
        let conn = self.conn()?;
        let mut stmt = conn.prepare(
            "SELECT id, entry_date, entry_type, amount_idr, ticker, notes, created_at
             FROM cash_ledger ORDER BY entry_date ASC, id ASC",
        )?;
        let rows = stmt
            .query_map([], |r| {
                Ok(CashEntry {
                    id: Some(r.get(0)?),
                    entry_date: parse_date(&r.get::<_, String>(1)?),
                    entry_type: CashEntryType::parse(&r.get::<_, String>(2)?),
                    amount_idr: r.get(3)?,
                    ticker: r.get(4)?,
                    notes: r.get(5)?,
                    created_at: parse_dt(&r.get::<_, String>(6)?),
                })
            })?
            .collect::<Result<Vec<_>, _>>()?;
        Ok(rows)
    }

    pub fn insert_cash_entry(&self, entry: &CashEntry) -> Result<i64, DataError> {
        let conn = self.conn()?;
        conn.execute(
            "INSERT INTO cash_ledger (entry_date, entry_type, amount_idr, ticker, notes, created_at)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6)",
            params![
                entry.entry_date.format("%Y-%m-%d").to_string(),
                entry.entry_type.as_str(),
                entry.amount_idr,
                entry.ticker.as_ref().map(|t| t.trim().to_uppercase()),
                entry.notes,
                entry.created_at.to_rfc3339()
            ],
        )?;
        Ok(conn.last_insert_rowid())
    }

    pub fn list_macro_benchmarks_asc(&self) -> Result<Vec<MacroBenchmark>, DataError> {
        let conn = self.conn()?;
        let mut stmt = conn.prepare(
            "SELECT record_date, ust_10y, ust_2y, cds_5y, cds_10y, id_10y,
                    bi_rate, fed_rate, usdidr, source, is_stale, captured_at
             FROM macro_benchmarks ORDER BY record_date ASC",
        )?;
        let rows = stmt
            .query_map([], |r| {
                Ok(MacroBenchmark {
                    record_date: parse_date(&r.get::<_, String>(0)?),
                    ust_10y: r.get(1)?,
                    ust_2y: r.get(2)?,
                    cds_5y: r.get(3)?,
                    cds_10y: r.get(4)?,
                    id_10y: r.get(5)?,
                    bi_rate: r.get(6)?,
                    fed_rate: r.get(7)?,
                    usdidr: r.get(8)?,
                    source: r.get(9)?,
                    is_stale: r.get::<_, i64>(10)? != 0,
                    captured_at: parse_dt(&r.get::<_, String>(11)?),
                })
            })?
            .collect::<Result<Vec<_>, _>>()?;
        Ok(rows)
    }

    pub fn upsert_macro_benchmark(&self, m: &MacroBenchmark) -> Result<(), DataError> {
        let conn = self.conn()?;
        conn.execute(
            "INSERT INTO macro_benchmarks (
                record_date, ust_10y, ust_2y, cds_5y, cds_10y, id_10y,
                bi_rate, fed_rate, usdidr, source, is_stale, captured_at
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12)
             ON CONFLICT(record_date) DO UPDATE SET
                ust_10y = COALESCE(excluded.ust_10y, macro_benchmarks.ust_10y),
                ust_2y = COALESCE(excluded.ust_2y, macro_benchmarks.ust_2y),
                cds_5y = COALESCE(excluded.cds_5y, macro_benchmarks.cds_5y),
                cds_10y = COALESCE(excluded.cds_10y, macro_benchmarks.cds_10y),
                id_10y = COALESCE(excluded.id_10y, macro_benchmarks.id_10y),
                bi_rate = COALESCE(excluded.bi_rate, macro_benchmarks.bi_rate),
                fed_rate = COALESCE(excluded.fed_rate, macro_benchmarks.fed_rate),
                usdidr = COALESCE(excluded.usdidr, macro_benchmarks.usdidr),
                source = excluded.source,
                is_stale = excluded.is_stale,
                captured_at = excluded.captured_at",
            params![
                m.record_date.format("%Y-%m-%d").to_string(),
                m.ust_10y,
                m.ust_2y,
                m.cds_5y,
                m.cds_10y,
                m.id_10y,
                m.bi_rate,
                m.fed_rate,
                m.usdidr,
                m.source,
                if m.is_stale { 1 } else { 0 },
                m.captured_at.to_rfc3339()
            ],
        )?;
        Ok(())
    }

    pub fn list_macro_issues(&self) -> Result<Vec<MacroIssue>, DataError> {
        let conn = self.conn()?;
        let mut stmt = conn.prepare(
            "SELECT id, title, category, severity, affected_sectors_json,
                    impact_direction, status, notes, updated_at
             FROM macro_issues ORDER BY id DESC",
        )?;
        let rows = stmt
            .query_map([], |r| {
                let sec_json: String = r.get(4)?;
                Ok(MacroIssue {
                    id: r.get(0)?,
                    title: r.get(1)?,
                    category: r.get(2)?,
                    severity: r.get(3)?,
                    affected_sectors: serde_json::from_str(&sec_json).unwrap_or_default(),
                    impact_direction: r.get(5)?,
                    status: r.get(6)?,
                    notes: r.get(7)?,
                    updated_at: parse_dt(&r.get::<_, String>(8)?),
                })
            })?
            .collect::<Result<Vec<_>, _>>()?;
        Ok(rows)
    }

    pub fn get_settings(&self) -> Result<PortfolioSettings, DataError> {
        let conn = self.conn()?;
        let opt = conn
            .query_row(
                "SELECT cash_buffer_target_pct, max_price_affordable, max_single_stock_pct,
                        max_sector_pct, usdidr_apbn_2027, msci_deadline
                 FROM portfolio_settings WHERE id = 1",
                [],
                |r| {
                    Ok(PortfolioSettings {
                        cash_buffer_target_pct: r.get(0)?,
                        max_price_affordable: r.get(1)?,
                        max_single_stock_pct: r.get(2)?,
                        max_sector_pct: r.get(3)?,
                        usdidr_apbn_2027: r.get(4)?,
                        msci_deadline: parse_date(&r.get::<_, String>(5)?),
                    })
                },
            )
            .optional()?;
        Ok(opt.unwrap_or_default())
    }

    pub fn list_events(&self, event_type: Option<&str>) -> Result<Vec<ReviewEvent>, DataError> {
        let conn = self.conn()?;
        let mut stmt = conn.prepare(
            "SELECT id, ticker, event_type, event_date, title, is_completed
             FROM review_events ORDER BY event_date ASC, id ASC",
        )?;
        let filter = event_type.map(|s| s.trim().to_uppercase());
        let rows = stmt
            .query_map([], |r| {
                Ok(ReviewEvent {
                    id: r.get(0)?,
                    ticker: r.get(1)?,
                    event_type: r.get(2)?,
                    event_date: parse_date(&r.get::<_, String>(3)?),
                    title: r.get(4)?,
                    is_completed: r.get::<_, i64>(5)? != 0,
                })
            })?
            .collect::<Result<Vec<_>, _>>()?;

        Ok(match filter {
            Some(ref f) if !f.is_empty() && f != "ALL" => rows
                .into_iter()
                .filter(|e| e.event_type.eq_ignore_ascii_case(f))
                .collect(),
            _ => rows,
        })
    }

    pub fn set_event_completed(&self, id: i64, is_completed: bool) -> Result<bool, DataError> {
        let conn = self.conn()?;
        let changed = conn.execute(
            "UPDATE review_events SET is_completed = ?1 WHERE id = ?2",
            params![if is_completed { 1 } else { 0 }, id],
        )?;
        Ok(changed > 0)
    }

    pub fn upsert_dividend_event(
        &self,
        ticker: &str,
        event_date: NaiveDate,
        title: &str,
    ) -> Result<(), DataError> {
        let conn = self.conn()?;
        let t = ticker.trim().to_uppercase();
        let d = event_date.format("%Y-%m-%d").to_string();
        let exists: Option<i64> = conn
            .query_row(
                "SELECT id FROM review_events WHERE ticker = ?1 AND event_type = 'DIVIDEND' AND event_date = ?2",
                params![t, d],
                |r| r.get(0),
            )
            .optional()?;
        if exists.is_none() {
            conn.execute(
                "INSERT INTO review_events (ticker, event_type, event_date, title, is_completed)
                 VALUES (?1, 'DIVIDEND', ?2, ?3, 0)",
                params![t, d, title],
            )?;
        }
        Ok(())
    }

    pub fn insert_drawdown_tag(&self, tag: &DrawdownTag) -> Result<i64, DataError> {
        let conn = self.conn()?;
        conn.execute(
            "INSERT INTO drawdown_tags (ticker, tagged_date, drop_pct, note, is_active)
             VALUES (?1, ?2, ?3, ?4, ?5)",
            params![
                tag.ticker.trim().to_uppercase(),
                tag.tagged_date.format("%Y-%m-%d").to_string(),
                tag.drop_pct,
                tag.note,
                if tag.is_active { 1 } else { 0 }
            ],
        )?;
        Ok(conn.last_insert_rowid())
    }

    pub fn get_active_drawdown_tag(&self, ticker: &str) -> Result<Option<DrawdownTag>, DataError> {
        let conn = self.conn()?;
        conn.query_row(
            "SELECT id, ticker, tagged_date, drop_pct, note, is_active
             FROM drawdown_tags WHERE ticker = ?1 AND is_active = 1
             ORDER BY tagged_date DESC, id DESC LIMIT 1",
            params![ticker.trim().to_uppercase()],
            |r| {
                Ok(DrawdownTag {
                    id: Some(r.get(0)?),
                    ticker: r.get(1)?,
                    tagged_date: parse_date(&r.get::<_, String>(2)?),
                    drop_pct: r.get(3)?,
                    note: r.get(4)?,
                    is_active: r.get::<_, i64>(5)? != 0,
                })
            },
        )
        .optional()
        .map_err(DataError::from)
    }

    pub fn list_commodity_mappings(&self, ticker: &str) -> Result<Vec<CommodityMapping>, DataError> {
        let conn = self.conn()?;
        let mut stmt = conn.prepare(
            "SELECT ticker, commodity_symbol, impact_type, notes
             FROM emiten_commodity_map WHERE ticker = ?1",
        )?;
        let rows = stmt
            .query_map(params![ticker.trim().to_uppercase()], |r| {
                Ok(CommodityMapping {
                    ticker: r.get(0)?,
                    commodity_symbol: r.get(1)?,
                    impact_type: r.get(2)?,
                    notes: r.get(3)?,
                })
            })?
            .collect::<Result<Vec<_>, _>>()?;
        Ok(rows)
    }

    pub fn list_commodity_prices_asc(&self, symbol: &str) -> Result<Vec<CommodityPrice>, DataError> {
        let conn = self.conn()?;
        let mut stmt = conn.prepare(
            "SELECT symbol, price_date, price, unit, source
             FROM commodity_prices WHERE symbol = ?1 ORDER BY price_date ASC",
        )?;
        let rows = stmt
            .query_map(params![symbol.trim().to_uppercase()], |r| {
                Ok(CommodityPrice {
                    symbol: r.get(0)?,
                    price_date: parse_date(&r.get::<_, String>(1)?),
                    price: r.get(2)?,
                    unit: r.get(3)?,
                    source: r.get(4)?,
                })
            })?
            .collect::<Result<Vec<_>, _>>()?;
        Ok(rows)
    }

    pub fn insert_sync_log(
        &self,
        job_id: &str,
        tier: &str,
        ticker: Option<&str>,
        status: &str,
        exit_code: Option<i32>,
        message: &str,
    ) -> Result<i64, DataError> {
        let conn = self.conn()?;
        let now = Utc::now().to_rfc3339();
        let finished = if status != "RUNNING" {
            Some(now.clone())
        } else {
            None
        };
        conn.execute(
            "INSERT INTO sync_log (job_id, tier, ticker, status, exit_code, message, started_at, finished_at)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)",
            params![job_id, tier, ticker, status, exit_code, message, now, finished],
        )?;
        Ok(conn.last_insert_rowid())
    }

    pub fn list_sync_logs(&self, job_id: Option<&str>, limit: usize) -> Result<Vec<SyncLogEntry>, DataError> {
        let conn = self.conn()?;
        let mut out = Vec::new();
        if let Some(jid) = job_id {
            let mut stmt = conn.prepare(
                "SELECT id, job_id, tier, ticker, status, exit_code, message, started_at, finished_at
                 FROM sync_log WHERE job_id = ?1 ORDER BY id DESC LIMIT ?2",
            )?;
            let rows = stmt.query_map(params![jid, limit as i64], |r| {
                Ok(SyncLogEntry {
                    id: r.get(0)?,
                    job_id: r.get(1)?,
                    tier: r.get(2)?,
                    ticker: r.get(3)?,
                    status: r.get(4)?,
                    exit_code: r.get(5)?,
                    message: r.get(6)?,
                    started_at: r.get(7)?,
                    finished_at: r.get(8)?,
                })
            })?;
            for r in rows {
                out.push(r?);
            }
        } else {
            let mut stmt = conn.prepare(
                "SELECT id, job_id, tier, ticker, status, exit_code, message, started_at, finished_at
                 FROM sync_log ORDER BY id DESC LIMIT ?1",
            )?;
            let rows = stmt.query_map(params![limit as i64], |r| {
                Ok(SyncLogEntry {
                    id: r.get(0)?,
                    job_id: r.get(1)?,
                    tier: r.get(2)?,
                    ticker: r.get(3)?,
                    status: r.get(4)?,
                    exit_code: r.get(5)?,
                    message: r.get(6)?,
                    started_at: r.get(7)?,
                    finished_at: r.get(8)?,
                })
            })?;
            for r in rows {
                out.push(r?);
            }
        }
        Ok(out)
    }

    /// Atomically replaces pilot/existing ledger with the user's actual initial cash & holdings
    /// while remaining 100% event-sourced (`DEPOSIT` + initial `BUY` entries).
    pub fn reset_initial_portfolio(
        &self,
        cash_balance_idr: f64,
        holdings: &[(String, i64, f64)],
        as_of: NaiveDate,
    ) -> Result<(), DataError> {
        let mut conn = self.conn()?;
        let tx = conn.transaction()?;
        let now_str = Utc::now().to_rfc3339();
        let date_str = as_of.format("%Y-%m-%d").to_string();

        tx.execute("DELETE FROM trade_journal", [])?;
        tx.execute("DELETE FROM cash_ledger", [])?;

        let holdings_cost: f64 = holdings
            .iter()
            .filter(|(_, lots, price)| *lots > 0 && *price > 0.0)
            .map(|(_, lots, price)| (*lots as f64) * 100.0 * (*price))
            .sum();
        let initial_deposit = (cash_balance_idr.max(0.0) + holdings_cost).round();

        if initial_deposit > 0.0 {
            tx.execute(
                "INSERT INTO cash_ledger (entry_date, entry_type, amount_idr, ticker, notes, created_at)
                 VALUES (?1, 'DEPOSIT', ?2, NULL, 'Modal & saldo awal portofolio', ?3)",
                params![date_str, initial_deposit, now_str],
            )?;
        }

        for (raw_ticker, lots, avg_price) in holdings {
            let ticker = raw_ticker.trim().to_uppercase();
            if ticker.is_empty() || *lots <= 0 || *avg_price <= 0.0 {
                continue;
            }
            let exists: Option<String> = tx
                .query_row(
                    "SELECT ticker FROM emitens WHERE ticker = ?1",
                    params![ticker],
                    |r| r.get(0),
                )
                .optional()?;
            if exists.is_none() {
                tx.execute(
                    "INSERT INTO emitens (ticker, name, sector, macro_cluster_2027, is_bank, status, created_at)
                     VALUES (?1, ?2, 'IDX Equity', 'OTHER', 0, 'CORE', ?3)",
                    params![ticker, format!("PT {ticker} Tbk"), now_str],
                )?;
            } else {
                tx.execute(
                    "UPDATE emitens SET status = 'CORE' WHERE ticker = ?1",
                    params![ticker],
                )?;
            }

            tx.execute(
                "INSERT INTO trade_journal (
                    ticker, action, trade_date, price, lots, fee_idr,
                    thesis_status_at_trade, decision_score, reason_category,
                    notes, override_warning, client_request_id, created_at
                 ) VALUES (?1, 'BUY', ?2, ?3, ?4, 0.0, 'ON_THESIS', 85, 'THESIS_ACCUMULATION', 'Posisi awal portofolio', 0, NULL, ?5)",
                params![ticker, date_str, avg_price, lots, now_str],
            )?;

            let gross = (*lots as f64) * 100.0 * (*avg_price);
            tx.execute(
                "INSERT INTO cash_ledger (entry_date, entry_type, amount_idr, ticker, notes, created_at)
                 VALUES (?1, 'BUY_SETTLEMENT', ?2, ?3, 'Posisi awal portofolio', ?4)",
                params![date_str, -gross, ticker, now_str],
            )?;
        }

        tx.commit()?;
        Ok(())
    }
}
