use serde::{Deserialize, Serialize};

use crate::models::{MacroBenchmark, MacroRegime};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MacroRegimeSummary {
    pub regime: MacroRegime,
    pub recommended_cash_buffer_pct: f64,
    pub rationale: String,
    pub ust_10y_vs_90d_avg: Option<f64>,
    pub cds_5y_vs_90d_avg: Option<f64>,
    pub id_10y_current: Option<f64>,
}

/// Evaluates `RISK_ON` / `NEUTRAL` / `RISK_OFF` based on latest `UST 10Y` and `CDS 5Y/10Y`
/// compared to their 90-day moving average (UAT-B2).
/// Input `history_asc` must be ordered ascending by `record_date`.
pub fn evaluate_macro_regime(history_asc: &[MacroBenchmark]) -> MacroRegimeSummary {
    let Some(latest) = history_asc.last() else {
        return MacroRegimeSummary {
            regime: MacroRegime::Neutral,
            recommended_cash_buffer_pct: 15.0,
            rationale: "Belum ada data makro; gunakan cash buffer standar 15%.".to_string(),
            ust_10y_vs_90d_avg: None,
            cds_5y_vs_90d_avg: None,
            id_10y_current: None,
        };
    };

    let window = &history_asc[history_asc.len().saturating_sub(90)..];
    let avg_of = |f: fn(&MacroBenchmark) -> Option<f64>| -> Option<f64> {
        let vals: Vec<f64> = window
            .iter()
            .filter_map(f)
            .filter(|v| v.is_finite())
            .collect();
        if vals.is_empty() {
            None
        } else {
            Some(vals.iter().sum::<f64>() / (vals.len() as f64))
        }
    };

    let ust_avg = avg_of(|m| m.ust_10y);
    let cds5_avg = avg_of(|m| m.cds_5y);

    let ust_diff = match (latest.ust_10y, ust_avg) {
        (Some(cur), Some(avg)) => Some(((cur - avg) * 100.0).round() / 100.0),
        _ => None,
    };
    let cds_diff = match (latest.cds_5y, cds5_avg) {
        (Some(cur), Some(avg)) => Some(((cur - avg) * 100.0).round() / 100.0),
        _ => None,
    };

    // High stress / RISK_OFF: both UST 10Y and CDS 5Y above 90d avg, or absolute thresholds breached
    let ust_elevated = ust_diff.is_some_and(|d| d > 0.15) || latest.ust_10y.is_some_and(|v| v >= 4.75);
    let cds_elevated = cds_diff.is_some_and(|d| d > 5.0) || latest.cds_5y.is_some_and(|v| v >= 95.0);
    let ust_calm = ust_diff.is_some_and(|d| d < -0.15) && latest.ust_10y.is_some_and(|v| v < 4.25);
    let cds_calm = cds_diff.is_some_and(|d| d < -5.0) && latest.cds_5y.is_some_and(|v| v < 75.0);

    let (regime, buffer, rationale) = if ust_elevated && cds_elevated {
        (
            MacroRegime::RiskOff,
            20.0,
            "UST 10Y & CDS 5Y naik di atas rata-rata 90 hari — tahan Cash Buffer di batas atas 20%."
                .to_string(),
        )
    } else if ust_calm && cds_calm {
        (
            MacroRegime::RiskOn,
            10.0,
            "Yield global & risiko CDS mereda — ruang akumulasi lebih longgar (Cash Buffer 10%)."
                .to_string(),
        )
    } else {
        (
            MacroRegime::Neutral,
            15.0,
            "Kondisi makro berimbang — pertahankan Cash Buffer disiplin di 15%.".to_string(),
        )
    };

    MacroRegimeSummary {
        regime,
        recommended_cash_buffer_pct: buffer,
        rationale,
        ust_10y_vs_90d_avg: ust_diff,
        cds_5y_vs_90d_avg: cds_diff,
        id_10y_current: latest.id_10y,
    }
}
