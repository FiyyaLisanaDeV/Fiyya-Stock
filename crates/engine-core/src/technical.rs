use chrono::Utc;

use crate::models::{CrossSignal, OhlcvBar, TechnicalIndicator, TrendRegime};

/// Computes SMA for period `n` over an ascending slice of close prices.
/// Strict Sample Guard: returns `None` if `closes.len() < n` (never partial average).
pub fn sma_series(closes: &[f64], period: usize) -> Vec<Option<f64>> {
    let mut out = vec![None; closes.len()];
    if period == 0 || closes.len() < period {
        return out;
    }
    let mut sum = 0.0;
    for (i, &c) in closes.iter().enumerate() {
        sum += c;
        if i >= period {
            sum -= closes[i - period];
        }
        if i + 1 >= period {
            let val = sum / (period as f64);
            if val.is_finite() {
                out[i] = Some((val * 100.0).round() / 100.0);
            }
        }
    }
    out
}

/// Computes EMA for period `n` seeded by the initial N-bar SMA.
/// Strict Sample Guard: returns `None` for indices `< period - 1` (and all `None` if `closes.len() < period`).
pub fn ema_series(closes: &[f64], period: usize) -> Vec<Option<f64>> {
    let mut out = vec![None; closes.len()];
    if period == 0 || closes.len() < period {
        return out;
    }
    let k = 2.0 / (period as f64 + 1.0);
    let initial_sma: f64 = closes[..period].iter().sum::<f64>() / (period as f64);
    let mut prev = initial_sma;
    if prev.is_finite() {
        out[period - 1] = Some((prev * 100.0).round() / 100.0);
    }
    for i in period..closes.len() {
        prev = closes[i] * k + prev * (1.0 - k);
        if prev.is_finite() {
            out[i] = Some((prev * 100.0).round() / 100.0);
        }
    }
    out
}

/// Computes Full EMA & MA (`5, 10, 20, 50, 100, 200`), `TrendRegime`, `CrossSignal`, and `%` distances.
/// Input `bars_asc` MUST be sorted ascending by `trade_date`.
/// Technical indicators NEVER overwrite fundamental `ThesisStatus`.
pub fn compute_technical_series(bars_asc: &[OhlcvBar]) -> Vec<TechnicalIndicator> {
    if bars_asc.is_empty() {
        return Vec::new();
    }
    let closes: Vec<f64> = bars_asc.iter().map(|b| b.close).collect();

    let ma5 = sma_series(&closes, 5);
    let ma10 = sma_series(&closes, 10);
    let ma20 = sma_series(&closes, 20);
    let ma50 = sma_series(&closes, 50);
    let ma100 = sma_series(&closes, 100);
    let ma200 = sma_series(&closes, 200);

    let ema5 = ema_series(&closes, 5);
    let ema10 = ema_series(&closes, 10);
    let ema20 = ema_series(&closes, 20);
    let ema50 = ema_series(&closes, 50);
    let ema100 = ema_series(&closes, 100);
    let ema200 = ema_series(&closes, 200);

    let now = Utc::now();
    let mut result = Vec::with_capacity(bars_asc.len());

    for i in 0..bars_asc.len() {
        let close = closes[i];
        let m50 = ma50[i];
        let m200 = ma200[i];
        let e20 = ema20[i];
        let e50 = ema50[i];

        let trend_regime = match (m50, m200, e20) {
            (Some(v50), Some(v200), Some(ve20)) => {
                if close > ve20 && close > v50 && v50 > v200 {
                    TrendRegime::StrongUptrend
                } else if close >= v200 && v50 > v200 && close <= ve20 {
                    TrendRegime::PullbackInUptrend
                } else if close < v50 && v50 < v200 {
                    TrendRegime::Downtrend
                } else {
                    TrendRegime::Sideways
                }
            }
            (Some(v50), None, Some(ve20)) => {
                if close > ve20 && close > v50 {
                    TrendRegime::StrongUptrend
                } else if close < v50 && close < ve20 {
                    TrendRegime::Downtrend
                } else {
                    TrendRegime::Sideways
                }
            }
            _ => TrendRegime::InsufficientData,
        };

        let cross_signal = if i > 0 {
            match (ma50[i - 1], ma200[i - 1], m50, m200) {
                (Some(prev50), Some(prev200), Some(cur50), Some(cur200)) => {
                    if prev50 <= prev200 && cur50 > cur200 {
                        CrossSignal::GoldenCross50200
                    } else if prev50 >= prev200 && cur50 < cur200 {
                        CrossSignal::DeathCross50200
                    } else {
                        CrossSignal::None
                    }
                }
                _ => CrossSignal::None,
            }
        } else {
            CrossSignal::None
        };

        let dist_ma200_pct = m200.and_then(|v| {
            if v > 0.0 {
                Some((((close - v) / v) * 10000.0).round() / 100.0)
            } else {
                None
            }
        });
        let dist_ema50_pct = e50.and_then(|v| {
            if v > 0.0 {
                Some((((close - v) / v) * 10000.0).round() / 100.0)
            } else {
                None
            }
        });

        result.push(TechnicalIndicator {
            ticker: bars_asc[i].ticker.clone(),
            calc_date: bars_asc[i].trade_date,
            close_price: close,
            ma5: ma5[i],
            ma10: ma10[i],
            ma20: ma20[i],
            ma50: m50,
            ma100: ma100[i],
            ma200: m200,
            ema5: ema5[i],
            ema10: ema10[i],
            ema20: e20,
            ema50: e50,
            ema100: ema100[i],
            ema200: ema200[i],
            trend_regime,
            cross_signal,
            dist_ma200_pct,
            dist_ema50_pct,
            computed_at: now,
        });
    }

    result
}
