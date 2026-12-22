use serde::{Deserialize, Serialize};

use crate::ledger::SHARES_PER_LOT;
use crate::models::{ThesisStatus, TradeAction};

pub const DEFAULT_BUY_FEE_RATE: f64 = 0.0015;
pub const DEFAULT_SELL_FEE_RATE: f64 = 0.0025;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AllocationTarget {
    pub ticker: String,
    pub thesis_status: ThesisStatus,
    pub current_value_idr: f64,
    pub target_weight_pct: f64,
    pub max_weight_pct: f64,
    pub current_price_idr: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LotAllocationItem {
    pub ticker: String,
    pub current_weight_pct: f64,
    pub target_weight_pct: f64,
    pub deficit_idr: f64,
    pub recommended_lots: i64,
    pub est_cost_idr: f64,
    pub price_used_idr: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AllocationSimulation {
    pub deposit_idr: f64,
    pub cash_buffer_target_pct: f64,
    pub reserved_cash_buffer_idr: f64,
    pub investable_idr: f64,
    pub total_allocated_idr: f64,
    pub leftover_cash_idr: f64,
    pub recommendations: Vec<LotAllocationItem>,
}

/// Simulates new cash deposit allocation: reserves `cash_buffer_target_pct` (10–20%),
/// then allocates whole lots (`100 shares/lot`) to underweight `ON_THESIS` stocks (UAT-F2).
pub fn simulate_inflow_allocation(
    deposit_idr: f64,
    cash_buffer_target_pct: f64,
    current_total_equity_idr: f64,
    targets: &[AllocationTarget],
) -> AllocationSimulation {
    let deposit = deposit_idr.max(0.0);
    let buf_pct = cash_buffer_target_pct.clamp(0.0, 50.0);
    let reserved = (deposit * (buf_pct / 100.0)).round();
    let investable = (deposit - reserved).max(0.0);
    let projected_equity = current_total_equity_idr + investable;

    // Rank underweight ON_THESIS emitens by largest IDR deficit
    let mut ranked: Vec<(&AllocationTarget, f64, f64)> = targets
        .iter()
        .filter(|t| t.thesis_status == ThesisStatus::OnThesis && t.current_price_idr > 0.0)
        .map(|t| {
            let cur_wt = if current_total_equity_idr > 0.0 {
                (t.current_value_idr / current_total_equity_idr) * 100.0
            } else {
                0.0
            };
            let desired_val = projected_equity * (t.target_weight_pct / 100.0);
            let deficit = (desired_val - t.current_value_idr).max(0.0);
            (t, cur_wt, deficit)
        })
        .filter(|(_, _, deficit)| *deficit > 0.0)
        .collect();

    ranked.sort_by(|a, b| b.2.partial_cmp(&a.2).unwrap_or(std::cmp::Ordering::Equal));

    let mut remaining = investable;
    let mut recommendations = Vec::new();
    let mut total_allocated = 0.0;

    for (target, cur_wt, deficit) in ranked {
        let lot_cost = target.current_price_idr * (SHARES_PER_LOT as f64);
        if lot_cost <= 0.0 || remaining < lot_cost {
            continue;
        }
        let budget_for_ticker = deficit.min(remaining);
        let lots = (budget_for_ticker / lot_cost).floor() as i64;
        if lots > 0 {
            let est_cost = (lots as f64) * lot_cost;
            remaining -= est_cost;
            total_allocated += est_cost;
            recommendations.push(LotAllocationItem {
                ticker: target.ticker.clone(),
                current_weight_pct: (cur_wt * 100.0).round() / 100.0,
                target_weight_pct: target.target_weight_pct,
                deficit_idr: deficit.round(),
                recommended_lots: lots,
                est_cost_idr: est_cost.round(),
                price_used_idr: target.current_price_idr,
            });
        }
    }

    AllocationSimulation {
        deposit_idr: deposit.round(),
        cash_buffer_target_pct: buf_pct,
        reserved_cash_buffer_idr: reserved,
        investable_idr: investable.round(),
        total_allocated_idr: total_allocated.round(),
        leftover_cash_idr: (remaining + reserved).round(),
        recommendations,
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TradeGuardrailInput {
    pub ticker: String,
    pub action: TradeAction,
    pub price: f64,
    pub lots: i64,
    pub reason_category: String,
    pub notes: String,
    pub override_warning: bool,
    pub buy_score: i32,
    pub thesis_status: ThesisStatus,
    pub current_owned_lots: i64,
    pub current_weight_pct: f64,
    pub max_weight_pct: f64,
    pub annual_dps_idr: Option<f64>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum GuardrailSeverity {
    Aligned,
    Warning,
    Blocked,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TradeGuardrailResult {
    pub severity: GuardrailSeverity,
    pub can_submit: bool,
    pub requires_override: bool,
    pub decision_score: i32,
    pub default_fee_idr: f64,
    pub suggested_max_sell_lots: Option<i64>,
    pub est_lost_annual_dividend_idr: Option<f64>,
    pub warnings: Vec<String>,
}

/// Pre-Trade Decision Gate (PRD Section 4.5, UAT-F3 & UAT-F4).
pub fn evaluate_trade_guardrails(input: &TradeGuardrailInput) -> TradeGuardrailResult {
    let gross = (input.lots.max(0) as f64) * (SHARES_PER_LOT as f64) * input.price.max(0.0);
    let fee_rate = match input.action {
        TradeAction::Buy => DEFAULT_BUY_FEE_RATE,
        TradeAction::Sell => DEFAULT_SELL_FEE_RATE,
    };
    let default_fee_idr = (gross * fee_rate).round();
    let mut warnings = Vec::new();
    let mut requires_override = false;
    let mut can_submit = true;
    let mut severity = GuardrailSeverity::Aligned;
    let mut suggested_max_sell_lots = None;
    let mut est_lost_annual_dividend_idr = None;

    let decision_score = match input.action {
        TradeAction::Buy => {
            if input.buy_score < 65 {
                severity = GuardrailSeverity::Blocked;
                requires_override = true;
                warnings.push(format!(
                    "Strategy Drift Warning: Buy Score {} (< 65). Wajib centang override & isi alasan minimal 15 karakter.",
                    input.buy_score
                ));
                if !input.override_warning || input.notes.trim().len() < 15 {
                    can_submit = false;
                }
            } else if input.current_weight_pct >= input.max_weight_pct {
                severity = GuardrailSeverity::Warning;
                warnings.push(format!(
                    "Konsentrasi tinggi: bobot aktual {:.1}% sudah mencapai/melewati batas {:.1}%.",
                    input.current_weight_pct, input.max_weight_pct
                ));
            }
            input.buy_score
        }
        TradeAction::Sell => {
            if input.lots > input.current_owned_lots {
                severity = GuardrailSeverity::Blocked;
                can_submit = false;
                warnings.push(format!(
                    "Jumlah lot jual ({}) melebihi kepemilikan saat ini ({} lot).",
                    input.lots, input.current_owned_lots
                ));
            }

            let lost_div = input
                .annual_dps_idr
                .filter(|d| d.is_finite() && *d > 0.0)
                .map(|d| (d * ((input.lots.max(0) * SHARES_PER_LOT) as f64)).round());
            est_lost_annual_dividend_idr = lost_div;

            if input.thesis_status == ThesisStatus::OnThesis
                && input.current_weight_pct <= input.max_weight_pct
            {
                if severity != GuardrailSeverity::Blocked {
                    severity = GuardrailSeverity::Warning;
                }
                warnings.push(
                    "Tesis masih hijau (ON_THESIS) dan bobot belum melewati batas maksimal."
                        .to_string(),
                );
                if input.reason_category.eq_ignore_ascii_case("PROFIT_TAKE_MAX_1_3") {
                    let cap_lots = (input.current_owned_lots / 3).max(1);
                    suggested_max_sell_lots = Some(cap_lots);
                    if input.lots > cap_lots {
                        warnings.push(format!(
                            "Aturan Profit Take Maks 1/3 (33%): disarankan maksimal {} lot dari {} lot.",
                            cap_lots, input.current_owned_lots
                        ));
                    }
                }
                if let Some(lost) = lost_div {
                    warnings.push(format!(
                        "Estimasi dividen tahunan yang hilang: Rp{:.0}.",
                        lost
                    ));
                }
                // Selling ON_THESIS without cap discipline lowers sell decision score
                if input.reason_category.eq_ignore_ascii_case("PROFIT_TAKE_MAX_1_3")
                    && input.lots <= (input.current_owned_lots / 3).max(1)
                {
                    78
                } else {
                    48
                }
            } else if input.thesis_status == ThesisStatus::Broken {
                90
            } else {
                80
            }
        }
    };

    TradeGuardrailResult {
        severity,
        can_submit,
        requires_override,
        decision_score,
        default_fee_idr,
        suggested_max_sell_lots,
        est_lost_annual_dividend_idr,
        warnings,
    }
}
