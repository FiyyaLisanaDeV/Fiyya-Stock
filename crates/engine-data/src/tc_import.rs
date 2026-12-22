use chrono::NaiveDate;
use engine_core::guardrails::{DEFAULT_BUY_FEE_RATE, DEFAULT_SELL_FEE_RATE};
use engine_core::models::TradeAction;
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ImportedTradePreview {
    pub ticker: String,
    pub action: TradeAction,
    pub trade_date: NaiveDate,
    pub price: f64,
    pub lots: i64,
    pub fee_idr: f64,
    pub notes: String,
    pub valid: bool,
    pub error: Option<String>,
}

/// Parses CSV Trade Confirmation (columns: `trade_date,ticker,action,price,lots,fee_idr,notes`).
pub fn parse_tc_csv(csv_text: &str) -> Vec<ImportedTradePreview> {
    let mut reader = csv::ReaderBuilder::new()
        .flexible(true)
        .trim(csv::Trim::All)
        .from_reader(csv_text.as_bytes());

    let mut out = Vec::new();
    for rec in reader.records().flatten() {
        let date_str = rec.get(0).unwrap_or("").trim();
        let ticker = rec.get(1).unwrap_or("").trim().to_uppercase();
        let action_str = rec.get(2).unwrap_or("BUY").trim();
        let price: f64 = rec.get(3).unwrap_or("0").parse().unwrap_or(0.0);
        let lots: i64 = rec.get(4).unwrap_or("0").parse().unwrap_or(0);
        let action = TradeAction::parse(action_str);
        let default_fee = ((lots.max(0) as f64)
            * 100.0
            * price.max(0.0)
            * if action == TradeAction::Buy {
                DEFAULT_BUY_FEE_RATE
            } else {
                DEFAULT_SELL_FEE_RATE
            })
        .round();
        let fee_idr: f64 = rec
            .get(5)
            .and_then(|s| s.parse().ok())
            .unwrap_or(default_fee);
        let notes = rec
            .get(6)
            .map(|s| s.to_string())
            .unwrap_or_else(|| "Impor TC".to_string());

        let parsed_date = NaiveDate::parse_from_str(date_str, "%Y-%m-%d");
        let (trade_date, valid, error) = match parsed_date {
            Ok(d) if !ticker.is_empty() && price > 0.0 && lots > 0 => (d, true, None),
            Ok(d) => (
                d,
                false,
                Some("Ticker, harga, atau lot tidak valid".to_string()),
            ),
            Err(_) => (
                chrono::Utc::now().date_naive(),
                false,
                Some(format!("Format tanggal tidak valid: '{date_str}' (wajib YYYY-MM-DD)")),
            ),
        };

        out.push(ImportedTradePreview {
            ticker,
            action,
            trade_date,
            price,
            lots,
            fee_idr,
            notes,
            valid,
            error,
        });
    }
    out
}
