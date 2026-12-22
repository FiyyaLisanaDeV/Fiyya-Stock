pub mod continuity;
pub mod guardrails;
pub mod ledger;
pub mod macro_regime;
pub mod models;
pub mod scoring;
pub mod technical;
pub mod thesis;

#[cfg(test)]
mod tests {
    use std::collections::BTreeMap;

    use chrono::{NaiveDate, Utc};

    use crate::continuity::compute_monthly_seasonality;
    use crate::guardrails::{
        evaluate_trade_guardrails, simulate_inflow_allocation, AllocationTarget, GuardrailSeverity,
        TradeGuardrailInput,
    };
    use crate::ledger::rebuild_portfolio;
    use crate::macro_regime::evaluate_macro_regime;
    use crate::models::*;
    use crate::scoring::{
        compute_buy_score, matches_screener, BuyScoreInput, ScreenerCandidate, ScreenerFilter,
    };
    use crate::technical::compute_technical_series;
    use crate::thesis::evaluate_thesis;

    fn sample_snapshot(ticker: &str, per: Option<f64>, roe: Option<f64>, npl: Option<f64>, div_yield: Option<f64>) -> FinancialSnapshot {
        FinancialSnapshot {
            id: None,
            ticker: ticker.to_string(),
            period: "2026Q3".to_string(),
            period_type: "QUARTERLY".to_string(),
            period_end_date: NaiveDate::from_ymd_opt(2026, 9, 30).unwrap(),
            source: DataSource::IdxVerified,
            revenue: Some(100_000.0),
            net_income: Some(40_000.0),
            core_net_income: Some(39_000.0),
            net_income_yoy_pct: Some(12.0),
            roe,
            ocf: Some(45_000.0),
            fcf: Some(30_000.0),
            dps: Some(350.0),
            payout_ratio: Some(60.0),
            per,
            pbv: Some(1.3),
            div_yield,
            npl,
            car: Some(21.0),
            nim: Some(5.2),
            der: Some(0.35),
            buy_score: None,
            thesis_status: None,
            captured_at: Utc::now(),
        }
    }

    #[test]
    fn uat_e1_strong_vs_speculative_and_a3_null_safety() {
        let settings = PortfolioSettings::default();
        let cont = ContinuityMetrics {
            ticker: "BMRI".to_string(),
            profit_streak_years: 8,
            div_streak_years: 8,
            eps_cagr_5y: Some(14.0),
            roe_std_5y: Some(2.0),
            ocf_to_ni_avg_3y: Some(1.1),
            continuity_score: 92,
            computed_at: Utc::now(),
        };

        let strong_snap = sample_snapshot("BMRI", Some(6.5), Some(22.0), Some(1.0), Some(9.0));
        let strong = compute_buy_score(&BuyScoreInput {
            is_bank: true,
            macro_cluster: MacroCluster::Banking,
            price: Some(4200.0),
            current_weight_pct: 25.0,
            max_weight_pct: 40.0,
            snapshot: &strong_snap,
            continuity: Some(&cont),
            id_10y_pct: 6.5,
            settings: &settings,
        });
        assert!(strong.total_score >= 80, "expected >= 80, got {}", strong.total_score);
        assert_eq!(strong.category, ScoreCategory::Strong);

        // Speculative expensive non-dividend stock
        let mut spec_snap = sample_snapshot("SPEC", Some(95.0), Some(4.0), None, Some(0.0));
        spec_snap.pbv = Some(8.0);
        spec_snap.der = Some(2.5);
        spec_snap.fcf = Some(-100.0);
        spec_snap.net_income_yoy_pct = Some(-25.0);
        let spec = compute_buy_score(&BuyScoreInput {
            is_bank: false,
            macro_cluster: MacroCluster::Other,
            price: Some(9000.0),
            current_weight_pct: 0.0,
            max_weight_pct: 40.0,
            snapshot: &spec_snap,
            continuity: None,
            id_10y_pct: 6.5,
            settings: &settings,
        });
        assert!(spec.total_score < 45, "expected < 45, got {}", spec.total_score);
        assert_eq!(spec.category, ScoreCategory::Speculative);
        assert!(spec.strategy_drift_warning);

        // UAT-A3: Null safety — NPL & CAR null must stay missing, never NaN
        let mut null_snap = sample_snapshot("BMRI", Some(6.5), Some(22.0), None, Some(9.0));
        null_snap.car = None;
        let null_res = compute_buy_score(&BuyScoreInput {
            is_bank: true,
            macro_cluster: MacroCluster::Banking,
            price: Some(4200.0),
            current_weight_pct: 25.0,
            max_weight_pct: 40.0,
            snapshot: &null_snap,
            continuity: Some(&cont),
            id_10y_pct: 6.5,
            settings: &settings,
        });
        assert!(null_res.needs_manual_verification);
        assert!(null_res.missing_fields.contains(&"npl".to_string()));
        assert!(null_res.missing_fields.contains(&"car".to_string()));
    }

    #[test]
    fn uat_e2_id10y_sensitivity() {
        let settings = PortfolioSettings::default();
        let snap = sample_snapshot("ADRO", Some(8.5), Some(19.0), None, Some(7.5));
        let low_id10y = compute_buy_score(&BuyScoreInput {
            is_bank: false,
            macro_cluster: MacroCluster::EnergyExport,
            price: Some(2500.0),
            current_weight_pct: 15.0,
            max_weight_pct: 40.0,
            snapshot: &snap,
            continuity: None,
            id_10y_pct: 6.5,
            settings: &settings,
        });
        let high_id10y = compute_buy_score(&BuyScoreInput {
            is_bank: false,
            macro_cluster: MacroCluster::EnergyExport,
            price: Some(2500.0),
            current_weight_pct: 15.0,
            max_weight_pct: 40.0,
            snapshot: &snap,
            continuity: None,
            id_10y_pct: 8.0,
            settings: &settings,
        });
        assert!(high_id10y.total_score < low_id10y.total_score);
        assert!(high_id10y.dividend_yield_spread_pct.unwrap() < low_id10y.dividend_yield_spread_pct.unwrap());
    }

    #[test]
    fn uat_c1_and_c2_thesis_transition_and_stale() {
        let rules = ThesisRules {
            ticker: "BMRI".to_string(),
            thesis_summary: "Bank BUMN dividen tinggi".to_string(),
            buy_rules: vec![
                MetricRule { field: "per".into(), op: "<".into(), value: 7.0, label: "PER < 7".into() },
                MetricRule { field: "roe".into(), op: ">".into(), value: 18.0, label: "ROE > 18%".into() },
                MetricRule { field: "npl".into(), op: "<".into(), value: 1.5, label: "NPL < 1.5%".into() },
            ],
            review_rules: vec![
                MetricRule { field: "npl".into(), op: ">".into(), value: 2.0, label: "NPL > 2.0%".into() },
            ],
            target_weight_pct: 50.0,
            max_weight_pct: 60.0,
            updated_at: Utc::now(),
        };

        let ok_snap = sample_snapshot("BMRI", Some(6.0), Some(22.0), Some(0.98), Some(9.0));
        let eval_ok = evaluate_thesis(
            &rules,
            &ok_snap,
            &[],
            None,
            NaiveDate::from_ymd_opt(2026, 12, 22).unwrap(),
        );
        assert_eq!(eval_ok.status, ThesisStatus::OnThesis);
        assert!(!eval_ok.is_stale_thesis);

        let broken_snap = sample_snapshot("BMRI", Some(6.0), Some(22.0), Some(2.2), Some(9.0));
        let eval_broken = evaluate_thesis(
            &rules,
            &broken_snap,
            &[],
            None,
            NaiveDate::from_ymd_opt(2027, 2, 15).unwrap(), // > 100 days from 2026-09-30
        );
        assert_eq!(eval_broken.status, ThesisStatus::Broken);
        assert!(eval_broken.is_stale_thesis);
        assert!(!eval_broken.triggered_reasons.is_empty());
    }

    #[test]
    fn uat_d1_d2_ema_ma_sample_guard() {
        let start = NaiveDate::from_ymd_opt(2026, 1, 1).unwrap();
        let bars: Vec<OhlcvBar> = (0..120)
            .map(|i| OhlcvBar {
                ticker: "BMRI".to_string(),
                trade_date: start + chrono::Duration::days(i),
                open: 4000.0 + i as f64,
                high: 4050.0 + i as f64,
                low: 3950.0 + i as f64,
                close: 4000.0 + i as f64,
                volume: 10_000_000,
            })
            .collect();

        let series = compute_technical_series(&bars);
        let last = series.last().unwrap();
        assert!(last.ma5.is_some());
        assert!(last.ma100.is_some());
        assert!(last.ema100.is_some());
        // Strict sample guard: 120 bars < 200 => MUST be None
        assert!(last.ma200.is_none());
        assert!(last.ema200.is_none());
    }

    #[test]
    fn uat_f1_f2_f3_f4_ledger_and_guardrails() {
        let t1 = TradeRecord {
            id: Some(1),
            ticker: "BMRI".into(),
            action: TradeAction::Buy,
            trade_date: NaiveDate::from_ymd_opt(2026, 1, 10).unwrap(),
            price: 4000.0,
            lots: 10,
            fee_idr: 6000.0,
            thesis_status_at_trade: ThesisStatus::OnThesis,
            decision_score: 85,
            reason_category: "THESIS_ACCUMULATION".into(),
            notes: "Akumulasi bank dividen".into(),
            override_warning: false,
            client_request_id: None,
            created_at: Utc::now(),
        };
        let t2 = TradeRecord {
            id: Some(2),
            ticker: "BMRI".into(),
            action: TradeAction::Buy,
            trade_date: NaiveDate::from_ymd_opt(2026, 2, 10).unwrap(),
            price: 4200.0,
            lots: 10,
            fee_idr: 6300.0,
            thesis_status_at_trade: ThesisStatus::OnThesis,
            decision_score: 82,
            reason_category: "THESIS_ACCUMULATION".into(),
            notes: "Tambah posisi".into(),
            override_warning: false,
            client_request_id: None,
            created_at: Utc::now(),
        };
        let cash = vec![
            CashEntry {
                id: Some(1),
                entry_date: NaiveDate::from_ymd_opt(2026, 1, 1).unwrap(),
                entry_type: CashEntryType::Deposit,
                amount_idr: 10_000_000.0,
                ticker: None,
                notes: "Modal awal".into(),
                created_at: Utc::now(),
            },
            CashEntry {
                id: Some(2),
                entry_date: NaiveDate::from_ymd_opt(2026, 1, 10).unwrap(),
                entry_type: CashEntryType::BuySettlement,
                amount_idr: -4_006_000.0,
                ticker: Some("BMRI".into()),
                notes: "Beli BMRI".into(),
                created_at: Utc::now(),
            },
            CashEntry {
                id: Some(3),
                entry_date: NaiveDate::from_ymd_opt(2026, 2, 10).unwrap(),
                entry_type: CashEntryType::BuySettlement,
                amount_idr: -4_206_300.0,
                ticker: Some("BMRI".into()),
                notes: "Beli BMRI".into(),
                created_at: Utc::now(),
            },
            CashEntry {
                id: Some(4),
                entry_date: NaiveDate::from_ymd_opt(2026, 5, 1).unwrap(),
                entry_type: CashEntryType::Dividend,
                amount_idr: 700_000.0,
                ticker: Some("BMRI".into()),
                notes: "Dividen FY25".into(),
                created_at: Utc::now(),
            },
        ];

        let mut prices = BTreeMap::new();
        prices.insert("BMRI".to_string(), 4300.0);
        let mut dps = BTreeMap::new();
        dps.insert("BMRI".to_string(), 350.0);
        let mut clusters = BTreeMap::new();
        clusters.insert("BMRI".to_string(), MacroCluster::Banking);

        let summary = rebuild_portfolio(&[t1, t2], &cash, &prices, &dps, &clusters);
        assert_eq!(summary.positions.len(), 1);
        assert_eq!(summary.positions[0].total_lots, 20);
        assert!((summary.positions[0].avg_price_idr - 4106.15).abs() < 0.05);
        assert!(summary.positions[0].yield_on_cost_pct > 8.0);

        // UAT-F2: Inflow simulator Rp3.000.000, buffer 15% => Rp450.000 cash, Rp2.550.000 to underweight ADRO
        let sim = simulate_inflow_allocation(
            3_000_000.0,
            15.0,
            6_330_000.0,
            &[
                AllocationTarget {
                    ticker: "BMRI".into(),
                    thesis_status: ThesisStatus::OnThesis,
                    current_value_idr: 5_140_000.0,
                    target_weight_pct: 50.0,
                    max_weight_pct: 60.0,
                    current_price_idr: 4000.0,
                },
                AllocationTarget {
                    ticker: "ADRO".into(),
                    thesis_status: ThesisStatus::OnThesis,
                    current_value_idr: 1_190_000.0,
                    target_weight_pct: 50.0,
                    max_weight_pct: 60.0,
                    current_price_idr: 2500.0,
                },
            ],
        );
        assert_eq!(sim.reserved_cash_buffer_idr, 450_000.0);
        assert_eq!(sim.investable_idr, 2_550_000.0);
        assert_eq!(sim.recommendations[0].ticker, "ADRO");
        assert_eq!(sim.recommendations[0].recommended_lots, 10); // 10 lots * 250,000 = 2,500,000

        // UAT-F3: Buy < 65 blocked without override + 15 chars
        let blocked = evaluate_trade_guardrails(&TradeGuardrailInput {
            ticker: "SPEC".into(),
            action: TradeAction::Buy,
            price: 1000.0,
            lots: 10,
            reason_category: "OTHER".into(),
            notes: "short".into(),
            override_warning: false,
            buy_score: 40,
            thesis_status: ThesisStatus::Watch,
            current_owned_lots: 0,
            current_weight_pct: 0.0,
            max_weight_pct: 40.0,
            annual_dps_idr: None,
        });
        assert_eq!(blocked.severity, GuardrailSeverity::Blocked);
        assert!(!blocked.can_submit);

        // UAT-F4: Sell 100% ON_THESIS with PROFIT_TAKE_MAX_1_3 => warns & suggests 1/3 cap + lost div
        let sell_warn = evaluate_trade_guardrails(&TradeGuardrailInput {
            ticker: "BMRI".into(),
            action: TradeAction::Sell,
            price: 4300.0,
            lots: 30,
            reason_category: "PROFIT_TAKE_MAX_1_3".into(),
            notes: "Ambil untung".into(),
            override_warning: false,
            buy_score: 85,
            thesis_status: ThesisStatus::OnThesis,
            current_owned_lots: 30,
            current_weight_pct: 35.0,
            max_weight_pct: 60.0,
            annual_dps_idr: Some(350.0),
        });
        assert_eq!(sell_warn.severity, GuardrailSeverity::Warning);
        assert_eq!(sell_warn.suggested_max_sell_lots, Some(10));
        assert_eq!(sell_warn.est_lost_annual_dividend_idr, Some(1_050_000.0));
    }

    #[test]
    fn uat_b2_macro_risk_off_and_c5_seasonality_and_bluechip_screener() {
        let base = MacroBenchmark {
            record_date: NaiveDate::from_ymd_opt(2026, 10, 1).unwrap(),
            ust_10y: Some(4.1),
            ust_2y: Some(3.9),
            cds_5y: Some(72.0),
            cds_10y: Some(110.0),
            id_10y: Some(6.5),
            bi_rate: Some(6.0),
            fed_rate: Some(4.5),
            usdidr: Some(16100.0),
            source: "manual".into(),
            is_stale: false,
            captured_at: Utc::now(),
        };
        let mut spike = base.clone();
        spike.record_date = NaiveDate::from_ymd_opt(2026, 12, 22).unwrap();
        spike.ust_10y = Some(4.9);
        spike.cds_5y = Some(105.0);
        let regime = evaluate_macro_regime(&[base, spike]);
        assert_eq!(regime.regime, MacroRegime::RiskOff);
        assert_eq!(regime.recommended_cash_buffer_pct, 20.0);

        // UAT-C5: < 3 years => insufficient history
        let report = compute_monthly_seasonality("NEWCO", &[]);
        assert!(report.insufficient_history);

        // Bluechip Fortress screener check
        let snap = sample_snapshot("TLKM", Some(11.0), Some(18.5), None, Some(6.2));
        let cont = ContinuityMetrics {
            ticker: "TLKM".into(),
            profit_streak_years: 10,
            div_streak_years: 10,
            eps_cagr_5y: Some(5.0),
            roe_std_5y: Some(1.5),
            ocf_to_ni_avg_3y: Some(1.2),
            continuity_score: 90,
            computed_at: Utc::now(),
        };
        let mut filter = ScreenerFilter::bluechip_fortress();
        filter.sector_gap_only = true;
        let ok = matches_screener(
            &ScreenerCandidate {
                is_bank: false,
                macro_cluster: MacroCluster::InfraTelco,
                price: Some(3100.0),
                snapshot: &snap,
                continuity: Some(&cont),
            },
            &filter,
            &[MacroCluster::Banking, MacroCluster::EnergyExport],
        );
        assert!(ok);
    }
}
