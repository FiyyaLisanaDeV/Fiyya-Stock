pub mod db;
pub mod idx_sidecar;
pub mod repo;
pub mod seed;
pub mod tc_import;

#[cfg(test)]
mod tests {
    use std::path::PathBuf;

    use chrono::{NaiveDate, Utc};
    use engine_core::models::*;
    use uuid::Uuid;

    use crate::db::{Database, ALL_TABLES};
    use crate::idx_sidecar::{IdxSidecarClient, SidecarErrorKind};
    use crate::seed::seed_pilot_data;

    #[test]
    fn uat_a1_and_a4_17_tables_and_two_layer_truth_protection() {
        let db = Database::open_in_memory().unwrap();
        seed_pilot_data(&db).unwrap();

        let counts = db.table_counts().unwrap();
        assert_eq!(counts.len(), ALL_TABLES.len());
        assert_eq!(counts.len(), 17);
        assert!(*counts.get("emitens").unwrap() >= 2);

        // Save manual idx_verified for BMRI 2026Q3
        let mut verified = db.get_effective_latest_financial("BMRI").unwrap().unwrap();
        verified.source = DataSource::IdxVerified;
        verified.npl = Some(0.98);
        verified.roe = Some(24.3);
        db.upsert_financial_snapshot(&verified).unwrap();

        // Now simulate idx_auto sync for the SAME period with null NPL & different ROE
        let mut auto = verified.clone();
        auto.source = DataSource::IdxAuto;
        auto.npl = None;
        auto.roe = Some(21.0);
        db.upsert_financial_snapshot(&auto).unwrap();

        // Effective snapshot MUST preserve idx_verified (UAT-A4)
        let eff = db.get_effective_latest_financial("BMRI").unwrap().unwrap();
        assert_eq!(eff.source, DataSource::IdxVerified);
        assert_eq!(eff.npl, Some(0.98));
        assert_eq!(eff.roe, Some(24.3));
    }

    #[test]
    fn uat_h3_trade_idempotency_and_h5_backup_restore() {
        let dir = std::env::temp_dir().join(format!("stock_engine_test_{}", Uuid::new_v4()));
        std::fs::create_dir_all(&dir).unwrap();
        let db_path = dir.join("main.db");
        let backup_path = dir.join("backup.db");

        let db = Database::open(&db_path).unwrap();
        assert_eq!(db.journal_mode().unwrap().to_lowercase(), "wal");
        seed_pilot_data(&db).unwrap();

        let req_id = Uuid::new_v4();
        let trade = TradeRecord {
            id: None,
            ticker: "ADRO".into(),
            action: TradeAction::Buy,
            trade_date: NaiveDate::from_ymd_opt(2026, 12, 22).unwrap(),
            price: 2400.0,
            lots: 2,
            fee_idr: 720.0,
            thesis_status_at_trade: ThesisStatus::OnThesis,
            decision_score: 85,
            reason_category: "REBALANCE_INFLOW".into(),
            notes: "Test idempotency".into(),
            override_warning: false,
            client_request_id: Some(req_id),
            created_at: Utc::now(),
        };

        let (id1, created1) = db.insert_trade_idempotent(&trade).unwrap();
        let (id2, created2) = db.insert_trade_idempotent(&trade).unwrap();
        assert!(created1);
        assert!(!created2);
        assert_eq!(id1, id2);

        // UAT-H5: hot online backup & restore verification
        db.backup_to(&backup_path).unwrap();
        let restored = Database::open(&backup_path).unwrap();
        assert_eq!(
            db.list_trades_asc().unwrap().len(),
            restored.list_trades_asc().unwrap().len()
        );
        assert_eq!(
            db.list_cash_ledger().unwrap().len(),
            restored.list_cash_ledger().unwrap().len()
        );

        let _ = std::fs::remove_dir_all(&dir);
    }

    #[tokio::test]
    async fn uat_a2_sidecar_exit_codes_and_mock_fixtures() {
        assert_eq!(IdxSidecarClient::map_exit_code(0), None);
        assert_eq!(IdxSidecarClient::map_exit_code(2), Some(SidecarErrorKind::UsageError));
        assert_eq!(IdxSidecarClient::map_exit_code(3), Some(SidecarErrorKind::NetworkProvider));
        assert_eq!(IdxSidecarClient::map_exit_code(4), Some(SidecarErrorKind::NotFound));
        assert_eq!(IdxSidecarClient::map_exit_code(5), Some(SidecarErrorKind::OfflineCacheMiss));
        assert_eq!(IdxSidecarClient::map_exit_code(6), Some(SidecarErrorKind::ConfigError));

        // Missing binary degrades gracefully without crashing
        let broken = IdxSidecarClient::new(
            "/nonexistent/idx_bin".into(),
            PathBuf::from("/nonexistent"),
            false,
        )
        .without_jitter();
        let res = broken.fetch_quote("BMRI").await;
        assert!(res.data.is_none());
        assert!(res.stale);
        assert_eq!(res.error_kind, Some(SidecarErrorKind::BinaryMissing));

        // Real VPS fixtures load cleanly in mock mode
        let fixtures = PathBuf::from(env!("CARGO_MANIFEST_DIR"))
            .join("../../tests/fixtures/idx");
        let mock_client = IdxSidecarClient::new("idx".into(), fixtures, true).without_jitter();
        let q = mock_client.fetch_quote("BMRI").await;
        assert_eq!(q.exit_code, 0);
        assert_eq!(q.data.as_ref().unwrap().symbol, "BMRI");
        assert!(q.data.as_ref().unwrap().price.unwrap() > 0.0);

        let f = mock_client.fetch_fundamental("BMRI").await;
        assert_eq!(f.exit_code, 0);
        assert_eq!(f.data.as_ref().unwrap().symbol, "BMRI");
    }
}
