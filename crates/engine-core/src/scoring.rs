use serde::{Deserialize, Serialize};

use crate::models::{
    ContinuityMetrics, FinancialSnapshot, MacroCluster, PortfolioSettings, ScoreCategory,
};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BuyScoreBreakdown {
    pub total_score: i32,
    pub category: ScoreCategory,
    pub strategy_drift_warning: bool,
    pub profitability_pts: i32, // max 30
    pub balance_sheet_pts: i32, // max 15
    pub valuation_pts: i32,     // max 20
    pub dividend_pts: i32,      // max 20
    pub strategy_pts: i32,      // max 15
    pub dividend_yield_spread_pct: Option<f64>,
    pub earnings_yield_spread_pct: Option<f64>,
    pub missing_fields: Vec<String>,
    pub needs_manual_verification: bool,
}

#[derive(Debug, Clone)]
pub struct BuyScoreInput<'a> {
    pub is_bank: bool,
    pub macro_cluster: MacroCluster,
    pub price: Option<f64>,
    pub current_weight_pct: f64,
    pub max_weight_pct: f64,
    pub snapshot: &'a FinancialSnapshot,
    pub continuity: Option<&'a ContinuityMetrics>,
    pub id_10y_pct: f64,
    pub settings: &'a PortfolioSettings,
}

fn finite(v: Option<f64>) -> Option<f64> {
    v.filter(|x| x.is_finite())
}

/// Deterministic Buy Score Engine (0–100) per PRD v4.0 Section 4.3.
/// Strictly preserves `None` (never treats `null` as `0`) and guarantees no `NaN`.
pub fn compute_buy_score(input: &BuyScoreInput<'_>) -> BuyScoreBreakdown {
    let s = input.snapshot;
    let id10y = if input.id_10y_pct.is_finite() {
        input.id_10y_pct
    } else {
        6.5
    };
    let mut missing = Vec::new();

    // 1. Profitability, Growth & Continuity (max 30)
    let mut prof_pts = 0i32;
    match finite(s.roe) {
        Some(roe) => {
            let high_bar = if input.is_bank { 18.0 } else { 15.0 };
            if roe >= high_bar {
                prof_pts += 14;
            } else if roe >= 12.0 {
                prof_pts += 9;
            } else if roe >= 8.0 {
                prof_pts += 4;
            }
        }
        None => missing.push("roe".to_string()),
    }

    match finite(s.net_income_yoy_pct) {
        Some(yoy) => {
            if yoy >= 10.0 {
                prof_pts += 8;
            } else if yoy > 0.0 {
                prof_pts += 5;
            } else if yoy >= -10.0 {
                prof_pts += 2;
            }
        }
        None => missing.push("net_income_yoy_pct".to_string()),
    }

    if let Some(cont) = input.continuity {
        if cont.profit_streak_years >= 5 {
            prof_pts += 8;
        } else if cont.profit_streak_years >= 3 {
            prof_pts += 5;
        } else if cont.profit_streak_years >= 1 {
            prof_pts += 2;
        }
    } else if finite(s.net_income).is_some_and(|ni| ni > 0.0) {
        prof_pts += 4;
    }
    prof_pts = prof_pts.clamp(0, 30);

    // 2. Balance Sheet & Asset Quality (max 15)
    let mut bs_pts = 0i32;
    if input.is_bank {
        match finite(s.npl) {
            Some(npl) => {
                if npl < 1.5 {
                    bs_pts += 9;
                } else if npl <= 2.0 {
                    bs_pts += 5;
                } else if npl <= 3.0 {
                    bs_pts += 2;
                }
            }
            None => missing.push("npl".to_string()),
        }
        match finite(s.car) {
            Some(car) => {
                if car >= 18.0 {
                    bs_pts += 6;
                } else if car >= 14.0 {
                    bs_pts += 3;
                }
            }
            None => missing.push("car".to_string()),
        }
    } else {
        match finite(s.der) {
            Some(der) => {
                if der <= 0.5 {
                    bs_pts += 8;
                } else if der < 1.0 {
                    bs_pts += 5;
                } else if der <= 1.5 {
                    bs_pts += 2;
                }
            }
            None => missing.push("der".to_string()),
        }
        match finite(s.fcf) {
            Some(fcf) => {
                if fcf > 0.0 {
                    bs_pts += 7;
                }
            }
            None => missing.push("fcf".to_string()),
        }
    }
    bs_pts = bs_pts.clamp(0, 15);

    // 3. Valuation & Dynamic 10Y Hurdle (max 20)
    let mut val_pts = 0i32;
    let earnings_yield_spread = match finite(s.per) {
        Some(per) if per > 0.0 => {
            if per < 7.0 {
                val_pts += 8;
            } else if per < 10.0 {
                val_pts += 6;
            } else if per <= 14.0 {
                val_pts += 3;
            }
            let ey = 100.0 / per;
            let spread = ey - id10y;
            let spread_pts = ((spread + 1.0) * 1.15).round() as i32;
            val_pts += spread_pts.clamp(0, 8);
            Some((spread * 100.0).round() / 100.0)
        }
        Some(_) => None,
        None => {
            missing.push("per".to_string());
            None
        }
    };

    match finite(s.pbv) {
        Some(pbv) if pbv > 0.0 => {
            if pbv <= 1.5 {
                val_pts += 4;
            } else if pbv <= 2.5 {
                val_pts += 2;
            }
        }
        Some(_) => {}
        None => missing.push("pbv".to_string()),
    }
    val_pts = val_pts.clamp(0, 20);

    // 4. Dividend (Yield Spread vs ID10Y, Payout Streak, FCF Coverage) (max 20)
    let mut div_pts = 0i32;
    let dividend_yield_spread = match finite(s.div_yield) {
        Some(dy) => {
            let spread = dy - id10y;
            if dy > 0.0 {
                let base = if dy >= 8.0 {
                    8
                } else if dy >= 6.0 {
                    6
                } else if dy >= 4.0 {
                    4
                } else {
                    1
                };
                let spread_bonus = ((spread + 1.5) * 1.35).round() as i32;
                div_pts += (base + spread_bonus.clamp(0, 4)).clamp(0, 12);
            }
            Some((spread * 100.0).round() / 100.0)
        }
        None => {
            missing.push("div_yield".to_string());
            None
        }
    };

    if let Some(cont) = input.continuity {
        if cont.div_streak_years >= 5 {
            div_pts += 5;
        } else if cont.div_streak_years >= 3 {
            div_pts += 3;
        } else if cont.div_streak_years >= 1 {
            div_pts += 1;
        }
    }

    if finite(s.fcf).is_some_and(|fcf| fcf > 0.0)
        || (input.is_bank && finite(s.payout_ratio).is_some_and(|p| p > 0.0 && p <= 90.0))
    {
        div_pts += 3;
    }
    div_pts = div_pts.clamp(0, 20);

    // 5. Strategy & Macro 2027 Alignment (max 15)
    let mut strat_pts = 0i32;
    match finite(input.price) {
        Some(price) if price > 0.0 => {
            if price <= input.settings.max_price_affordable {
                strat_pts += 6;
            } else if price <= input.settings.max_price_affordable * 1.5 {
                strat_pts += 3;
            }
        }
        _ => missing.push("price".to_string()),
    }

    if matches!(
        input.macro_cluster,
        MacroCluster::Banking
            | MacroCluster::EnergyExport
            | MacroCluster::ConsumerDomestic
            | MacroCluster::InfraTelco
    ) {
        strat_pts += 5;
    }

    if input.current_weight_pct < input.max_weight_pct {
        strat_pts += 4;
    }
    strat_pts = strat_pts.clamp(0, 15);

    let total_score = (prof_pts + bs_pts + val_pts + div_pts + strat_pts).clamp(0, 100);
    let category = ScoreCategory::from_score(total_score);
    let strategy_drift_warning = category == ScoreCategory::Speculative || total_score < 65;
    let needs_manual_verification = !missing.is_empty();

    BuyScoreBreakdown {
        total_score,
        category,
        strategy_drift_warning,
        profitability_pts: prof_pts,
        balance_sheet_pts: bs_pts,
        valuation_pts: val_pts,
        dividend_pts: div_pts,
        strategy_pts: strat_pts,
        dividend_yield_spread_pct: dividend_yield_spread,
        earnings_yield_spread_pct: earnings_yield_spread,
        missing_fields: missing,
        needs_manual_verification,
    }
}

/// Screener filter criteria supporting both `2027_DIVIDEND_AFFORDABLE` and `BLUECHIP_FORTRESS`.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct ScreenerFilter {
    pub preset: Option<String>,
    pub min_div_yield: Option<f64>,
    pub min_div_streak: Option<i32>,
    pub max_price: Option<f64>,
    pub max_per: Option<f64>,
    pub max_pbv: Option<f64>,
    pub min_roe: Option<f64>,
    pub max_der: Option<f64>,
    pub require_solid_cash: bool,
    pub macro_cluster: Option<String>,
    pub sector_gap_only: bool,
}

impl ScreenerFilter {
    pub fn dividend_affordable_2027() -> Self {
        Self {
            preset: Some("2027_DIVIDEND_AFFORDABLE".to_string()),
            min_div_yield: Some(6.0),
            min_div_streak: Some(3),
            max_price: Some(5000.0),
            max_per: Some(10.0),
            max_pbv: None,
            min_roe: Some(15.0),
            max_der: None,
            require_solid_cash: false,
            macro_cluster: None,
            sector_gap_only: false,
        }
    }

    /// Bluechip Fundamental Solid: kas solid (FCF > 0 & OCF/NI >= 0.8), rutin dividen (streak >= 3),
    /// utang minimal (DER <= 0.5x non-bank / Bank CAR >= 18% & NPL < 1.5%), PER/PBV/ROE superior, multi-sektor.
    pub fn bluechip_fortress() -> Self {
        Self {
            preset: Some("BLUECHIP_FORTRESS".to_string()),
            min_div_yield: Some(5.0),
            min_div_streak: Some(3),
            max_price: None,
            max_per: Some(12.0),
            max_pbv: Some(2.5),
            min_roe: Some(15.0),
            max_der: Some(0.5),
            require_solid_cash: true,
            macro_cluster: None,
            sector_gap_only: false,
        }
    }

    pub fn with_preset_defaults(mut self) -> Self {
        if let Some(ref p) = self.preset {
            let base = match p.to_uppercase().as_str() {
                "2027_DIVIDEND_AFFORDABLE" => Some(Self::dividend_affordable_2027()),
                "BLUECHIP_FORTRESS" => Some(Self::bluechip_fortress()),
                _ => None,
            };
            if let Some(b) = base {
                self.min_div_yield = self.min_div_yield.or(b.min_div_yield);
                self.min_div_streak = self.min_div_streak.or(b.min_div_streak);
                self.max_price = self.max_price.or(b.max_price);
                self.max_per = self.max_per.or(b.max_per);
                self.max_pbv = self.max_pbv.or(b.max_pbv);
                self.min_roe = self.min_roe.or(b.min_roe);
                self.max_der = self.max_der.or(b.max_der);
                if b.require_solid_cash {
                    self.require_solid_cash = true;
                }
            }
        }
        self
    }
}

pub struct ScreenerCandidate<'a> {
    pub is_bank: bool,
    pub macro_cluster: MacroCluster,
    pub price: Option<f64>,
    pub snapshot: &'a FinancialSnapshot,
    pub continuity: Option<&'a ContinuityMetrics>,
}

pub fn matches_screener(
    candidate: &ScreenerCandidate<'_>,
    filter: &ScreenerFilter,
    owned_clusters: &[MacroCluster],
) -> bool {
    let s = candidate.snapshot;

    if filter.sector_gap_only && owned_clusters.contains(&candidate.macro_cluster) {
        return false;
    }

    if let Some(ref cluster) = filter.macro_cluster {
        let up = cluster.trim().to_uppercase();
        if !up.is_empty() && up != "ALL" && candidate.macro_cluster.as_str() != up {
            return false;
        }
    }

    if let Some(min_dy) = filter.min_div_yield {
        if finite(s.div_yield).is_none_or(|v| v < min_dy) {
            return false;
        }
    }

    if let Some(min_streak) = filter.min_div_streak {
        let streak = candidate.continuity.map(|c| c.div_streak_years).unwrap_or(0);
        if streak < min_streak {
            return false;
        }
    }

    if let Some(max_p) = filter.max_price {
        if finite(candidate.price).is_none_or(|v| v > max_p) {
            return false;
        }
    }

    if let Some(max_per) = filter.max_per {
        if finite(s.per).is_none_or(|v| v <= 0.0 || v > max_per) {
            return false;
        }
    }

    if let Some(max_pbv) = filter.max_pbv {
        if finite(s.pbv).is_none_or(|v| v <= 0.0 || v > max_pbv) {
            return false;
        }
    }

    if let Some(min_roe) = filter.min_roe {
        let req_roe = if candidate.is_bank && min_roe >= 15.0 && filter.preset.as_deref() == Some("BLUECHIP_FORTRESS") {
            18.0
        } else {
            min_roe
        };
        if finite(s.roe).is_none_or(|v| v < req_roe) {
            return false;
        }
    }

    if let Some(max_der) = filter.max_der {
        if candidate.is_bank {
            // For banks, minimal debt maps to healthy asset quality & capital adequacy
            if let Some(npl) = finite(s.npl) {
                if npl >= 1.5 {
                    return false;
                }
            }
            if let Some(car) = finite(s.car) {
                if car < 18.0 {
                    return false;
                }
            }
        } else if finite(s.der).is_none_or(|v| v > max_der) {
            return false;
        }
    }

    if filter.require_solid_cash {
        if !candidate.is_bank {
            if finite(s.fcf).is_none_or(|v| v <= 0.0) {
                return false;
            }
            if let Some(ocf_ni) = candidate.continuity.and_then(|c| finite(c.ocf_to_ni_avg_3y)) {
                if ocf_ni < 0.8 {
                    return false;
                }
            }
        } else if let Some(ocf) = finite(s.ocf) {
            if ocf <= 0.0 {
                return false;
            }
        }
    }

    true
}
