use std::collections::BTreeMap;

use chrono::{Datelike, Utc};
use serde::{Deserialize, Serialize};

use crate::models::{ContinuityMetrics, FinancialSnapshot, OhlcvBar, SeasonalityStat};

/// Computes multi-year continuity & durability metrics from annual financial snapshots (sorted ascending).
pub fn compute_continuity(ticker: &str, annual_asc: &[FinancialSnapshot]) -> ContinuityMetrics {
    let mut profit_streak = 0i32;
    for snap in annual_asc.iter().rev() {
        if snap.net_income.is_some_and(|ni| ni > 0.0) {
            profit_streak += 1;
        } else {
            break;
        }
    }

    let mut div_streak = 0i32;
    for snap in annual_asc.iter().rev() {
        let paid = snap.dps.is_some_and(|d| d > 0.0) || snap.div_yield.is_some_and(|y| y > 0.0);
        if paid {
            div_streak += 1;
        } else {
            break;
        }
    }

    // 5Y Net Income / EPS CAGR
    let eps_cagr_5y = if annual_asc.len() >= 2 {
        let start_idx = annual_asc.len().saturating_sub(6);
        let first = annual_asc[start_idx].net_income;
        let last = annual_asc.last().and_then(|s| s.net_income);
        let years = (annual_asc.len() - 1 - start_idx) as f64;
        match (first, last) {
            (Some(a), Some(b)) if a > 0.0 && b > 0.0 && years >= 1.0 => {
                let cagr = ((b / a).powf(1.0 / years) - 1.0) * 100.0;
                if cagr.is_finite() {
                    Some((cagr * 100.0).round() / 100.0)
                } else {
                    None
                }
            }
            _ => None,
        }
    } else {
        None
    };

    // 5Y ROE standard deviation
    let roes: Vec<f64> = annual_asc
        .iter()
        .rev()
        .take(5)
        .filter_map(|s| s.roe.filter(|v| v.is_finite()))
        .collect();
    let roe_std_5y = if roes.len() >= 2 {
        let mean = roes.iter().sum::<f64>() / (roes.len() as f64);
        let var = roes.iter().map(|r| (r - mean).powi(2)).sum::<f64>() / (roes.len() as f64);
        let std = var.sqrt();
        if std.is_finite() {
            Some((std * 100.0).round() / 100.0)
        } else {
            None
        }
    } else {
        None
    };

    // 3Y avg OCF / Net Income
    let ratios: Vec<f64> = annual_asc
        .iter()
        .rev()
        .take(3)
        .filter_map(|s| match (s.ocf, s.net_income) {
            (Some(o), Some(n)) if o.is_finite() && n > 0.0 => Some(o / n),
            _ => None,
        })
        .collect();
    let ocf_to_ni_avg_3y = if !ratios.is_empty() {
        let avg = ratios.iter().sum::<f64>() / (ratios.len() as f64);
        if avg.is_finite() {
            Some((avg * 100.0).round() / 100.0)
        } else {
            None
        }
    } else {
        None
    };

    // Continuity score (0..100)
    let mut score = 0i32;
    score += (profit_streak.min(10) * 3).min(30);
    score += (div_streak.min(10) * 3).min(30);
    if let Some(cagr) = eps_cagr_5y {
        if cagr >= 10.0 {
            score += 15;
        } else if cagr > 0.0 {
            score += 10;
        }
    }
    if let Some(std) = roe_std_5y {
        if std <= 3.0 {
            score += 10;
        } else if std <= 6.0 {
            score += 6;
        }
    }
    if let Some(r) = ocf_to_ni_avg_3y {
        if r >= 1.0 {
            score += 15;
        } else if r >= 0.8 {
            score += 10;
        } else if r >= 0.5 {
            score += 5;
        }
    }

    ContinuityMetrics {
        ticker: ticker.to_string(),
        profit_streak_years: profit_streak,
        div_streak_years: div_streak,
        eps_cagr_5y,
        roe_std_5y,
        ocf_to_ni_avg_3y,
        continuity_score: score.clamp(0, 100),
        computed_at: Utc::now(),
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SeasonalityReport {
    pub ticker: String,
    pub sample_years: i32,
    pub insufficient_history: bool,
    pub monthly_returns: Vec<SeasonalityStat>,
    pub quarterly_earnings: Vec<SeasonalityStat>,
}

/// Computes Jan–Dec monthly return seasonality with Sample Guard (< 3 years => `insufficient_history = true`).
pub fn compute_monthly_seasonality(ticker: &str, bars_asc: &[OhlcvBar]) -> SeasonalityReport {
    let mut by_ym: BTreeMap<(i32, u32), (f64, f64)> = BTreeMap::new();
    let mut years_seen = std::collections::BTreeSet::new();

    for bar in bars_asc {
        let ym = (bar.trade_date.year(), bar.trade_date.month());
        years_seen.insert(bar.trade_date.year());
        by_ym
            .entry(ym)
            .and_modify(|e| e.1 = bar.close)
            .or_insert((bar.open, bar.close));
    }

    let sample_years = years_seen.len() as i32;
    if sample_years < 3 {
        return SeasonalityReport {
            ticker: ticker.to_string(),
            sample_years,
            insufficient_history: true,
            monthly_returns: Vec::new(),
            quarterly_earnings: Vec::new(),
        };
    }

    let mut per_month: BTreeMap<u32, Vec<f64>> = BTreeMap::new();
    for ((_, month), (first_open, last_close)) in by_ym {
        if first_open > 0.0 && last_close > 0.0 {
            let ret = ((last_close - first_open) / first_open) * 100.0;
            if ret.is_finite() {
                per_month.entry(month).or_default().push(ret);
            }
        }
    }

    let now = Utc::now();
    let mut monthly_returns = Vec::new();
    for m in 1..=12u32 {
        if let Some(vals) = per_month.get(&m) {
            if !vals.is_empty() {
                let avg = vals.iter().sum::<f64>() / (vals.len() as f64);
                let wins = vals.iter().filter(|&&v| v > 0.0).count() as f64;
                let win_rate = (wins / (vals.len() as f64)) * 100.0;
                monthly_returns.push(SeasonalityStat {
                    ticker: ticker.to_string(),
                    dimension: "MONTHLY_RETURN".to_string(),
                    period_index: m as i32,
                    avg_value: (avg * 100.0).round() / 100.0,
                    win_rate: (win_rate * 100.0).round() / 100.0,
                    sample_years: vals.len() as i32,
                    computed_at: now,
                });
            }
        }
    }

    SeasonalityReport {
        ticker: ticker.to_string(),
        sample_years,
        insufficient_history: false,
        monthly_returns,
        quarterly_earnings: Vec::new(),
    }
}
