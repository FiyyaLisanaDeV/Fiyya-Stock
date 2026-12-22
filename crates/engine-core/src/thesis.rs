use chrono::NaiveDate;
use serde::{Deserialize, Serialize};

use crate::models::{DrawdownTag, FinancialSnapshot, MetricRule, OhlcvBar, ThesisRules, ThesisStatus};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum RuleCheckState {
    Pass,
    Fail,
    Missing,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RuleEvaluation {
    pub field: String,
    pub label: String,
    pub op: String,
    pub threshold: f64,
    pub actual: Option<f64>,
    pub state: RuleCheckState,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ThesisEvaluation {
    pub status: ThesisStatus,
    pub is_stale_thesis: bool,
    pub days_since_snapshot: i64,
    pub non_fundamental_drawdown_detected: bool,
    pub drawdown_10d_pct: Option<f64>,
    pub active_drawdown_tag: Option<DrawdownTag>,
    pub buy_rule_checks: Vec<RuleEvaluation>,
    pub review_rule_checks: Vec<RuleEvaluation>,
    pub triggered_reasons: Vec<String>,
}

fn extract_metric(snapshot: &FinancialSnapshot, field: &str) -> Option<f64> {
    let val = match field.trim().to_lowercase().as_str() {
        "per" => snapshot.per,
        "pbv" => snapshot.pbv,
        "roe" => snapshot.roe,
        "div_yield" => snapshot.div_yield,
        "npl" => snapshot.npl,
        "car" => snapshot.car,
        "nim" => snapshot.nim,
        "der" => snapshot.der,
        "fcf" => snapshot.fcf,
        "ocf" => snapshot.ocf,
        "dps" => snapshot.dps,
        "payout_ratio" => snapshot.payout_ratio,
        "net_income_yoy_pct" => snapshot.net_income_yoy_pct,
        "core_net_income" => snapshot.core_net_income,
        _ => None,
    };
    val.filter(|x| x.is_finite())
}

fn eval_op(actual: f64, op: &str, threshold: f64) -> bool {
    match op.trim() {
        "<" => actual < threshold,
        "<=" => actual <= threshold,
        ">" => actual > threshold,
        ">=" => actual >= threshold,
        _ => false,
    }
}

fn evaluate_rule_list(rules: &[MetricRule], snapshot: &FinancialSnapshot) -> Vec<RuleEvaluation> {
    rules
        .iter()
        .map(|r| {
            let actual = extract_metric(snapshot, &r.field);
            let state = match actual {
                Some(v) => {
                    if eval_op(v, &r.op, r.value) {
                        RuleCheckState::Pass
                    } else {
                        RuleCheckState::Fail
                    }
                }
                None => RuleCheckState::Missing,
            };
            RuleEvaluation {
                field: r.field.clone(),
                label: r.label.clone(),
                op: r.op.clone(),
                threshold: r.value,
                actual,
                state,
            }
        })
        .collect()
}

/// Evaluates thesis health (`ON_THESIS` / `WATCH` / `BROKEN`), >100-day freshness flag,
/// and Non-Fundamental Drawdown detector (>10% drop in 10 trading days without new report).
pub fn evaluate_thesis(
    rules: &ThesisRules,
    snapshot: &FinancialSnapshot,
    recent_bars_asc: &[OhlcvBar],
    active_drawdown_tag: Option<DrawdownTag>,
    as_of: NaiveDate,
) -> ThesisEvaluation {
    let buy_checks = evaluate_rule_list(&rules.buy_rules, snapshot);
    let review_checks = evaluate_rule_list(&rules.review_rules, snapshot);

    let mut triggered_reasons = Vec::new();
    let mut review_triggered = false;
    let mut has_missing_critical = false;

    // Review rules describe conditions that BREAK / trigger thesis review when true (Pass)
    for rc in &review_checks {
        match rc.state {
            RuleCheckState::Pass => {
                review_triggered = true;
                triggered_reasons.push(format!(
                    "{} ({:.2} {} {:.2})",
                    rc.label,
                    rc.actual.unwrap_or(0.0),
                    rc.op,
                    rc.threshold
                ));
            }
            RuleCheckState::Missing => {
                has_missing_critical = true;
            }
            RuleCheckState::Fail => {}
        }
    }

    let buy_missing = buy_checks.iter().any(|c| c.state == RuleCheckState::Missing);
    let buy_failed = buy_checks.iter().any(|c| c.state == RuleCheckState::Fail);

    let status = if review_triggered {
        ThesisStatus::Broken
    } else if has_missing_critical || buy_missing || buy_failed {
        ThesisStatus::Watch
    } else {
        ThesisStatus::OnThesis
    };

    let days_since_snapshot = (as_of - snapshot.period_end_date).num_days();
    let is_stale_thesis = days_since_snapshot > 100;

    // Non-Fundamental Drawdown: >10% drop within last 10 trading days without a newer financial report
    let drawdown_10d_pct = if recent_bars_asc.len() >= 2 {
        let window_start = recent_bars_asc.len().saturating_sub(11);
        let window = &recent_bars_asc[window_start..];
        let peak = window
            .iter()
            .map(|b| b.close)
            .fold(f64::NEG_INFINITY, f64::max);
        let latest = window.last().map(|b| b.close).unwrap_or(0.0);
        if peak > 0.0 && latest > 0.0 {
            let pct = ((latest - peak) / peak) * 100.0;
            Some((pct * 100.0).round() / 100.0)
        } else {
            None
        }
    } else {
        None
    };

    let no_new_report_in_window = days_since_snapshot > 14;
    let non_fundamental_drawdown_detected = active_drawdown_tag.is_some()
        || (status != ThesisStatus::Broken
            && no_new_report_in_window
            && drawdown_10d_pct.is_some_and(|d| d <= -10.0));

    ThesisEvaluation {
        status,
        is_stale_thesis,
        days_since_snapshot,
        non_fundamental_drawdown_detected,
        drawdown_10d_pct,
        active_drawdown_tag,
        buy_rule_checks: buy_checks,
        review_rule_checks: review_checks,
        triggered_reasons,
    }
}
