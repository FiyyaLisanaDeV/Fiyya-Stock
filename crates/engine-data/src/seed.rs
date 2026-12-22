use chrono::{Duration, NaiveDate, Utc};
use engine_core::continuity::compute_continuity;
use engine_core::models::*;
use engine_core::technical::compute_technical_series;
use rusqlite::params;

use crate::db::{DataError, Database};

/// Idempotent initial seed per PRD v4.0 Section 5 + Bluechip Fortress screener universe.
pub fn seed_pilot_data(db: &Database) -> Result<(), DataError> {
    let conn = db.conn()?;
    let existing: i64 = conn.query_row("SELECT COUNT(*) FROM emitens", [], |r| r.get(0))?;
    if existing > 0 {
        return Ok(());
    }
    drop(conn);

    let now = Utc::now();

    // 1. Portfolio settings singleton
    {
        let conn = db.conn()?;
        conn.execute(
            "INSERT OR IGNORE INTO portfolio_settings
             (id, cash_buffer_target_pct, max_price_affordable, max_single_stock_pct, max_sector_pct, usdidr_apbn_2027, msci_deadline)
             VALUES (1, 15.0, 5000.0, 40.0, 50.0, 17500.0, '2027-06-30')",
            [],
        )?;
    }

    // 2. Emitens: Core (BMRI, ADRO) + Multi-sector Bluechip Fortress & Screener universe + Speculative test
    let emitens = vec![
        ("BMRI", "PT Bank Mandiri (Persero) Tbk", "Financials", MacroCluster::Banking, true, EmitenStatus::Core),
        ("ADRO", "PT Alamtri Resources Indonesia Tbk", "Energy", MacroCluster::EnergyExport, false, EmitenStatus::Core),
        ("BBRI", "PT Bank Rakyat Indonesia (Persero) Tbk", "Financials", MacroCluster::Banking, true, EmitenStatus::Watchlist),
        ("TLKM", "PT Telkom Indonesia (Persero) Tbk", "Infrastructure & Telco", MacroCluster::InfraTelco, false, EmitenStatus::Screener),
        ("ICBP", "PT Indofood CBP Sukses Makmur Tbk", "Consumer Non-Cyclicals", MacroCluster::ConsumerDomestic, false, EmitenStatus::Screener),
        ("INDF", "PT Indofood Sukses Makmur Tbk", "Consumer Non-Cyclicals", MacroCluster::ConsumerDomestic, false, EmitenStatus::Screener),
        ("ASII", "PT Astra International Tbk", "Industrials", MacroCluster::ConsumerDomestic, false, EmitenStatus::Screener),
        ("UNTR", "PT United Tractors Tbk", "Energy & Heavy Equipment", MacroCluster::EnergyExport, false, EmitenStatus::Screener),
        ("BBCA", "PT Bank Central Asia Tbk", "Financials", MacroCluster::Banking, true, EmitenStatus::Screener),
        ("SPEC", "PT Spekulasi Tanpa Dividen Tbk", "Technology", MacroCluster::Other, false, EmitenStatus::Screener),
    ];

    for (ticker, name, sector, cluster, is_bank, status) in emitens {
        db.upsert_emiten(&Emiten {
            ticker: ticker.into(),
            name: name.into(),
            sector: sector.into(),
            macro_cluster_2027: cluster,
            is_bank,
            status,
            created_at: now,
        })?;
    }

    // 3. Thesis Rules (BMRI & ADRO per PRD Section 5)
    db.upsert_thesis_rules(&ThesisRules {
        ticker: "BMRI".into(),
        thesis_summary: "Bank BUMN dominan dengan ROE > 18%, NPL < 1.5%, dividen tinggi konsisten.".into(),
        buy_rules: vec![
            MetricRule { field: "per".into(), op: "<".into(), value: 7.0, label: "PER < 7".into() },
            MetricRule { field: "roe".into(), op: ">".into(), value: 18.0, label: "ROE > 18%".into() },
            MetricRule { field: "npl".into(), op: "<".into(), value: 1.5, label: "NPL < 1.5%".into() },
        ],
        review_rules: vec![
            MetricRule { field: "npl".into(), op: ">".into(), value: 2.0, label: "NPL > 2.0%".into() },
            MetricRule { field: "net_income_yoy_pct".into(), op: "<".into(), value: -15.0, label: "Laba turun tajam".into() },
        ],
        target_weight_pct: 50.0,
        max_weight_pct: 60.0,
        updated_at: now,
    })?;

    db.upsert_thesis_rules(&ThesisRules {
        ticker: "ADRO".into(),
        thesis_summary: "Kas bersih tebal, dividen yield > 8%, leverage minimal, eksposur ekspor batu bara.".into(),
        buy_rules: vec![
            MetricRule { field: "per".into(), op: "<".into(), value: 8.0, label: "PER < 8".into() },
            MetricRule { field: "div_yield".into(), op: ">".into(), value: 8.0, label: "Div Yield > 8%".into() },
        ],
        review_rules: vec![
            MetricRule { field: "net_income_yoy_pct".into(), op: "<".into(), value: -20.0, label: "Laba inti turun > 20%".into() },
            MetricRule { field: "payout_ratio".into(), op: "<".into(), value: 25.0, label: "Rasio dividen dipangkas".into() },
        ],
        target_weight_pct: 50.0,
        max_weight_pct: 60.0,
        updated_at: now,
    })?;

    // 4. Financial snapshots (5Y annual for continuity + latest 2026Q3 verified/auto)
    type SeedFinRow<'a> = (&'a str, f64, f64, f64, f64, Option<f64>, Option<f64>, Option<f64>, f64, f64, f64);
    let seed_financials: Vec<SeedFinRow<'_>> = vec![
        // (ticker, per, pbv, roe, div_yield, npl, car, der, dps, payout, yoy)
        ("BMRI", 5.76, 1.25, 22.27, 14.48, Some(0.98), Some(21.4), None, 354.0, 83.28, 13.91),
        ("ADRO", 6.40, 1.05, 19.20, 10.50, None, None, Some(0.18), 260.0, 62.0, 5.4),
        ("BBRI", 7.80, 1.75, 19.50, 8.90, Some(1.35), Some(23.1), None, 319.0, 75.0, 6.2),
        ("TLKM", 10.80, 1.95, 17.80, 6.40, None, None, Some(0.42), 185.0, 72.0, 4.1),
        ("ICBP", 11.50, 2.30, 19.80, 5.20, None, None, Some(0.48), 460.0, 50.0, 9.5),
        ("INDF", 6.20, 0.92, 16.40, 6.10, None, None, Some(0.45), 390.0, 42.0, 7.8),
        ("ASII", 6.50, 1.02, 16.90, 8.80, None, None, Some(0.38), 420.0, 58.0, 4.9),
        ("UNTR", 5.40, 1.15, 21.30, 9.40, None, None, Some(0.22), 2250.0, 52.0, 6.1),
        ("BBCA", 17.50, 3.80, 21.80, 3.40, Some(0.60), Some(27.8), None, 270.0, 65.0, 11.2),
        ("SPEC", 95.00, 7.80, 4.20, 0.00, None, None, Some(2.40), 0.0, 0.0, -24.0),
    ];

    for (ticker, per, pbv, roe, dy, npl, car, der, dps, payout, yoy) in seed_financials {
        let mut annuals = Vec::new();
        for (idx, yr) in (2021..=2025).enumerate() {
            let growth_factor = 0.72 + (idx as f64) * 0.07;
            let ni = if ticker == "SPEC" { -50_000.0 } else { 15_000_000.0 * growth_factor };
            let ocf = if ticker == "SPEC" { -40_000.0 } else { ni * 1.12 };
            let fcf = if ticker == "SPEC" { -80_000.0 } else { ni * 0.85 };
            let snap = FinancialSnapshot {
                id: None,
                ticker: ticker.into(),
                period: format!("FY{yr}"),
                period_type: "ANNUAL".into(),
                period_end_date: NaiveDate::from_ymd_opt(yr, 12, 31).unwrap(),
                source: DataSource::IdxVerified,
                revenue: Some(ni * 3.1),
                net_income: Some(ni),
                core_net_income: Some(ni * 0.97),
                net_income_yoy_pct: Some(yoy),
                roe: Some(roe),
                ocf: Some(ocf),
                fcf: Some(fcf),
                dps: Some(dps * growth_factor),
                payout_ratio: Some(payout),
                per: Some(per),
                pbv: Some(pbv),
                div_yield: Some(dy),
                npl,
                car,
                nim: if npl.is_some() { Some(5.2) } else { None },
                der,
                buy_score: None,
                thesis_status: None,
                captured_at: now,
            };
            db.upsert_financial_snapshot(&snap)?;
            annuals.push(snap);
        }

        // Latest 2026Q3 snapshot
        let q3 = FinancialSnapshot {
            id: None,
            ticker: ticker.into(),
            period: "2026Q3".into(),
            period_type: "QUARTERLY".into(),
            period_end_date: NaiveDate::from_ymd_opt(2026, 9, 30).unwrap(),
            source: DataSource::IdxVerified,
            revenue: Some(52_000_000.0),
            net_income: Some(if ticker == "SPEC" { -60_000.0 } else { 18_500_000.0 }),
            core_net_income: Some(if ticker == "SPEC" { -60_000.0 } else { 18_000_000.0 }),
            net_income_yoy_pct: Some(yoy),
            roe: Some(roe),
            ocf: Some(if ticker == "SPEC" { -30_000.0 } else { 20_400_000.0 }),
            fcf: Some(if ticker == "SPEC" { -70_000.0 } else { 15_800_000.0 }),
            dps: Some(dps),
            payout_ratio: Some(payout),
            per: Some(per),
            pbv: Some(pbv),
            div_yield: Some(dy),
            npl,
            car,
            nim: if npl.is_some() { Some(5.25) } else { None },
            der,
            buy_score: None,
            thesis_status: None,
            captured_at: now,
        };
        db.upsert_financial_snapshot(&q3)?;

        let cont = compute_continuity(ticker, &annuals);
        db.upsert_continuity(&cont)?;
    }

    // 5. Seed OHLCV bars (220 trading days for BMRI & ADRO so MA200/EMA200 compute cleanly,
    //    and latest prices for screener candidates)
    let prices_seed = [
        ("BMRI", 3960.0, 220),
        ("ADRO", 2380.0, 220),
        ("BBRI", 3890.0, 120), // 120 bars => MA200/EMA200 = None (demonstrates Sample Guard!)
        ("TLKM", 2890.0, 60),
        ("ICBP", 9200.0, 60),
        ("INDF", 6400.0, 60),
        ("ASII", 4750.0, 60),
        ("UNTR", 24200.0, 60),
        ("BBCA", 8450.0, 60),
        ("SPEC", 1850.0, 60),
    ];
    let today = NaiveDate::from_ymd_opt(2026, 12, 22).unwrap();
    for (ticker, final_close, count) in prices_seed {
        let mut bars = Vec::with_capacity(count);
        for i in 0..count {
            let days_ago = (count - 1 - i) as i64;
            let d = today - Duration::days(days_ago);
            // Smooth deterministic oscillation ending at exact `final_close`
            let wave = ((i as f64) * 0.12).sin() * 0.04;
            let drift = -0.05 * (days_ago as f64 / (count as f64));
            let close = if i + 1 == count {
                final_close
            } else {
                (final_close * (1.0 + drift + wave)).round()
            };
            let bar = OhlcvBar {
                ticker: ticker.into(),
                trade_date: d,
                open: (close * 0.995).round(),
                high: (close * 1.012).round(),
                low: (close * 0.988).round(),
                close,
                volume: 45_000_000 + (i as i64 * 120_000),
            };
            db.upsert_ohlcv(&bar)?;
            bars.push(bar);
        }
        let tech = compute_technical_series(&bars);
        if let Some(last) = tech.last() {
            db.upsert_technical(last)?;
        }
    }

    // 6. Commodity mapping & prices (ADRO -> COAL_NEWCASTLE)
    {
        let conn = db.conn()?;
        conn.execute(
            "INSERT OR IGNORE INTO emiten_commodity_map (ticker, commodity_symbol, impact_type, notes)
             VALUES ('ADRO', 'COAL_NEWCASTLE', 'REVENUE_DRIVER', 'Harga acuan batu bara termal Newcastle')",
            [],
        )?;
        conn.execute(
            "INSERT OR IGNORE INTO emiten_commodity_map (ticker, commodity_symbol, impact_type, notes)
             VALUES ('UNTR', 'COAL_NEWCASTLE', 'REVENUE_DRIVER', 'Kontraktor pertambangan & penjualan alat berat')",
            [],
        )?;
        for (m, price) in [
            ("2026-07-01", 132.5),
            ("2026-08-01", 138.0),
            ("2026-09-01", 141.2),
            ("2026-10-01", 136.8),
            ("2026-11-01", 143.5),
            ("2026-12-22", 146.0),
        ] {
            conn.execute(
                "INSERT OR IGNORE INTO commodity_prices (symbol, price_date, price, unit, source)
                 VALUES ('COAL_NEWCASTLE', ?1, ?2, 'USD/MT', 'seed_market')",
                params![m, price],
            )?;
        }
    }

    // 7. Initial Event-Sourced Portfolio Ledger:
    //    Deposit Rp7.500.000 -> BMRI ~Rp5.14jt (13 lot @ 3950) & ADRO ~Rp1.19jt (5 lot @ 2380) + Cash buffer ~15%
    db.insert_cash_entry(&CashEntry {
        id: None,
        entry_date: NaiveDate::from_ymd_opt(2026, 11, 1).unwrap(),
        entry_type: CashEntryType::Deposit,
        amount_idr: 7_500_000.0,
        ticker: None,
        notes: "Modal awal pilot Stock Engine 2027".into(),
        created_at: now,
    })?;

    db.insert_trade_idempotent(&TradeRecord {
        id: None,
        ticker: "BMRI".into(),
        action: TradeAction::Buy,
        trade_date: NaiveDate::from_ymd_opt(2026, 11, 5).unwrap(),
        price: 3950.0,
        lots: 13,
        fee_idr: 7703.0,
        thesis_status_at_trade: ThesisStatus::OnThesis,
        decision_score: 88,
        reason_category: "THESIS_ACCUMULATION".into(),
        notes: "Posisi inti awal BMRI (pilot 2027)".into(),
        override_warning: false,
        client_request_id: None,
        created_at: now,
    })?;

    db.insert_trade_idempotent(&TradeRecord {
        id: None,
        ticker: "ADRO".into(),
        action: TradeAction::Buy,
        trade_date: NaiveDate::from_ymd_opt(2026, 11, 10).unwrap(),
        price: 2380.0,
        lots: 5,
        fee_idr: 1785.0,
        thesis_status_at_trade: ThesisStatus::OnThesis,
        decision_score: 84,
        reason_category: "THESIS_ACCUMULATION".into(),
        notes: "Posisi inti awal ADRO (pilot 2027)".into(),
        override_warning: false,
        client_request_id: None,
        created_at: now,
    })?;

    // 8. Macro benchmarks (90d baseline + current)
    db.upsert_macro_benchmark(&MacroBenchmark {
        record_date: NaiveDate::from_ymd_opt(2026, 10, 1).unwrap(),
        ust_10y: Some(4.15),
        ust_2y: Some(3.92),
        cds_5y: Some(74.0),
        cds_10y: Some(112.0),
        id_10y: Some(6.65),
        bi_rate: Some(6.0),
        fed_rate: Some(4.5),
        usdidr: Some(16150.0),
        source: "seed_macro".into(),
        is_stale: false,
        captured_at: now,
    })?;

    db.upsert_macro_benchmark(&MacroBenchmark {
        record_date: NaiveDate::from_ymd_opt(2026, 12, 22).unwrap(),
        ust_10y: Some(4.25),
        ust_2y: Some(3.98),
        cds_5y: Some(78.0),
        cds_10y: Some(116.0),
        id_10y: Some(6.85),
        bi_rate: Some(6.0),
        fed_rate: Some(4.5),
        usdidr: Some(16350.0),
        source: "seed_macro".into(),
        is_stale: false,
        captured_at: now,
    })?;

    // 9. Active macro issue + Non-Fundamental Drawdown tag on BMRI (MSCI)
    {
        let conn = db.conn()?;
        conn.execute(
            "INSERT INTO macro_issues (title, category, severity, affected_sectors_json, impact_direction, status, notes, updated_at)
             VALUES (?1, 'INDEX_FLOW', 'HIGH', '[\"BANKING\"]', 'NEGATIVE_SENTIMENT', 'ACTIVE', ?2, ?3)",
            params![
                "Konsultasi Rebalancing MSCI Indonesia (Tenggat 30 Jun 2027)",
                "Tekanan outflow asing jangka pendek pada big banks; fundamental NPL & ROE BMRI tetap solid.",
                now.to_rfc3339()
            ],
        )?;
    }

    db.insert_drawdown_tag(&DrawdownTag {
        id: None,
        ticker: "BMRI".into(),
        tagged_date: NaiveDate::from_ymd_opt(2026, 12, 18).unwrap(),
        drop_pct: -11.4,
        note: "Koreksi sentimen eksternal konsultasi MSCI (Non-Fundamental Drawdown)".into(),
        is_active: true,
    })?;

    // 10. Dividend Calendar & Corporate Review Events (PRD Section 5)
    {
        let conn = db.conn()?;
        let events = [
            (Some("BMRI"), "DIVIDEND", "2026-12-30", "Cum Date Dividen Interim II BMRI — Rp129/saham"),
            (Some("ADRO"), "DIVIDEND", "2027-01-12", "Estimasi Cum Date Dividen Interim ADRO — Rp140/saham"),
            (Some("BBRI"), "DIVIDEND", "2027-01-20", "Estimasi Cum Date Dividen Interim BBRI — Rp135/saham"),
            (Some("BMRI"), "EARNINGS", "2027-03-31", "Rilis Laporan Keuangan FY2026 (Verifikasi idx_verified)"),
            (Some("TLKM"), "RUPS", "2027-05-15", "RUPST TLKM & Penetapan Dividen Final FY2026"),
            (None, "MACRO_MSCI", "2027-06-30", "Tenggat Tinjauan & Keputusan MSCI Indonesia"),
        ];
        for (ticker, etype, edate, title) in events {
            conn.execute(
                "INSERT INTO review_events (ticker, event_type, event_date, title, is_completed)
                 VALUES (?1, ?2, ?3, ?4, 0)",
                params![ticker, etype, edate, title],
            )?;
        }
    }

    Ok(())
}
