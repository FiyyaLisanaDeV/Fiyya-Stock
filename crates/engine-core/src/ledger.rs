use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};

use crate::models::{CashEntry, MacroCluster, TradeAction, TradeRecord};

pub const SHARES_PER_LOT: i64 = 100;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PositionState {
    pub ticker: String,
    pub macro_cluster: MacroCluster,
    pub total_lots: i64,
    pub total_shares: i64,
    pub avg_price_idr: f64,
    pub total_cost_idr: f64,
    pub current_price_idr: f64,
    pub market_value_idr: f64,
    pub unrealized_pnl_idr: f64,
    pub unrealized_pnl_pct: f64,
    pub actual_weight_pct: f64,
    pub equity_weight_pct: f64,
    pub annual_dps_idr: Option<f64>,
    pub est_annual_dividend_idr: f64,
    pub yield_on_cost_pct: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PortfolioSummary {
    pub total_equity_idr: f64,
    pub cash_balance_idr: f64,
    pub total_portfolio_idr: f64,
    pub cash_buffer_pct: f64,
    pub total_cost_idr: f64,
    pub unrealized_pnl_idr: f64,
    pub est_annual_dividend_idr: f64,
    pub portfolio_yoc_pct: f64,
    pub positions: Vec<PositionState>,
    pub sector_weights_pct: BTreeMap<String, f64>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BehavioralAuditSummary {
    pub baseline_2026_buy_score: i32,
    pub baseline_2026_sell_score: i32,
    pub target_2027_sell_score: i32,
    pub current_avg_buy_score: Option<f64>,
    pub current_avg_sell_score: Option<f64>,
    pub total_buy_trades: usize,
    pub total_sell_trades: usize,
    pub override_count: usize,
}

/// Recomputes entire portfolio state strictly from event-sourced `trade_journal` + `cash_ledger`.
/// Never allows direct balance edits (PRD Section 4.1, UAT-F1).
pub fn rebuild_portfolio(
    trades_asc: &[TradeRecord],
    cash_entries: &[CashEntry],
    latest_prices: &BTreeMap<String, f64>,
    annual_dps: &BTreeMap<String, f64>,
    clusters: &BTreeMap<String, MacroCluster>,
) -> PortfolioSummary {
    struct Acc {
        shares: i64,
        total_cost: f64,
    }

    let mut accs: BTreeMap<String, Acc> = BTreeMap::new();

    for t in trades_asc {
        let entry = accs.entry(t.ticker.clone()).or_insert(Acc {
            shares: 0,
            total_cost: 0.0,
        });
        let trade_shares = t.lots.saturating_mul(SHARES_PER_LOT);
        match t.action {
            TradeAction::Buy => {
                let gross = (trade_shares as f64) * t.price;
                entry.shares += trade_shares;
                entry.total_cost += gross + t.fee_idr.max(0.0);
            }
            TradeAction::Sell => {
                if entry.shares > 0 {
                    let sell_shares = trade_shares.min(entry.shares);
                    let avg_cost = entry.total_cost / (entry.shares as f64);
                    entry.shares -= sell_shares;
                    entry.total_cost = (entry.total_cost - avg_cost * (sell_shares as f64)).max(0.0);
                }
            }
        }
    }

    let cash_balance_idr: f64 = cash_entries
        .iter()
        .map(|c| c.amount_idr)
        .filter(|v| v.is_finite())
        .sum();

    let mut positions = Vec::new();
    let mut total_equity_idr = 0.0;
    let mut total_cost_idr = 0.0;
    let mut est_annual_dividend_idr = 0.0;

    for (ticker, acc) in accs {
        if acc.shares <= 0 {
            continue;
        }
        let avg_price = acc.total_cost / (acc.shares as f64);
        let cur_price = latest_prices.get(&ticker).copied().unwrap_or(avg_price);
        let market_val = (acc.shares as f64) * cur_price;
        let pnl = market_val - acc.total_cost;
        let pnl_pct = if acc.total_cost > 0.0 {
            (pnl / acc.total_cost) * 100.0
        } else {
            0.0
        };
        let dps = annual_dps.get(&ticker).copied().filter(|v| v.is_finite() && *v > 0.0);
        let est_div = dps.map(|d| d * (acc.shares as f64)).unwrap_or(0.0);
        let yoc = if acc.total_cost > 0.0 {
            (est_div / acc.total_cost) * 100.0
        } else {
            0.0
        };

        total_equity_idr += market_val;
        total_cost_idr += acc.total_cost;
        est_annual_dividend_idr += est_div;

        positions.push(PositionState {
            ticker: ticker.clone(),
            macro_cluster: clusters.get(&ticker).copied().unwrap_or(MacroCluster::Other),
            total_lots: acc.shares / SHARES_PER_LOT,
            total_shares: acc.shares,
            avg_price_idr: (avg_price * 100.0).round() / 100.0,
            total_cost_idr: acc.total_cost.round(),
            current_price_idr: cur_price,
            market_value_idr: market_val.round(),
            unrealized_pnl_idr: pnl.round(),
            unrealized_pnl_pct: (pnl_pct * 100.0).round() / 100.0,
            actual_weight_pct: 0.0,
            equity_weight_pct: 0.0,
            annual_dps_idr: dps,
            est_annual_dividend_idr: est_div.round(),
            yield_on_cost_pct: (yoc * 100.0).round() / 100.0,
        });
    }

    let total_portfolio_idr = (total_equity_idr + cash_balance_idr).max(0.0);
    let mut sector_weights_pct: BTreeMap<String, f64> = BTreeMap::new();

    for p in &mut positions {
        if total_portfolio_idr > 0.0 {
            p.actual_weight_pct =
                ((p.market_value_idr / total_portfolio_idr) * 10000.0).round() / 100.0;
        }
        if total_equity_idr > 0.0 {
            p.equity_weight_pct =
                ((p.market_value_idr / total_equity_idr) * 10000.0).round() / 100.0;
        }
        *sector_weights_pct
            .entry(p.macro_cluster.as_str().to_string())
            .or_insert(0.0) += p.actual_weight_pct;
    }

    for w in sector_weights_pct.values_mut() {
        *w = (*w * 100.0).round() / 100.0;
    }

    let cash_buffer_pct = if total_portfolio_idr > 0.0 {
        ((cash_balance_idr / total_portfolio_idr) * 10000.0).round() / 100.0
    } else {
        0.0
    };
    let portfolio_yoc_pct = if total_cost_idr > 0.0 {
        ((est_annual_dividend_idr / total_cost_idr) * 10000.0).round() / 100.0
    } else {
        0.0
    };

    PortfolioSummary {
        total_equity_idr: total_equity_idr.round(),
        cash_balance_idr: cash_balance_idr.round(),
        total_portfolio_idr: total_portfolio_idr.round(),
        cash_buffer_pct,
        total_cost_idr: total_cost_idr.round(),
        unrealized_pnl_idr: (total_equity_idr - total_cost_idr).round(),
        est_annual_dividend_idr: est_annual_dividend_idr.round(),
        portfolio_yoc_pct,
        positions,
        sector_weights_pct,
    }
}

pub fn compute_behavioral_audit(trades: &[TradeRecord]) -> BehavioralAuditSummary {
    let buys: Vec<f64> = trades
        .iter()
        .filter(|t| t.action == TradeAction::Buy)
        .map(|t| t.decision_score as f64)
        .collect();
    let sells: Vec<f64> = trades
        .iter()
        .filter(|t| t.action == TradeAction::Sell)
        .map(|t| t.decision_score as f64)
        .collect();

    let avg = |xs: &[f64]| -> Option<f64> {
        if xs.is_empty() {
            None
        } else {
            Some(((xs.iter().sum::<f64>() / (xs.len() as f64)) * 10.0).round() / 10.0)
        }
    };

    BehavioralAuditSummary {
        baseline_2026_buy_score: 78,
        baseline_2026_sell_score: 51,
        target_2027_sell_score: 75,
        current_avg_buy_score: avg(&buys),
        current_avg_sell_score: avg(&sells),
        total_buy_trades: buys.len(),
        total_sell_trades: sells.len(),
        override_count: trades.iter().filter(|t| t.override_warning).count(),
    }
}
