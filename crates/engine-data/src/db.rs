use std::collections::BTreeMap;
use std::path::Path;
use std::time::Duration;

use r2d2::{CustomizeConnection, Pool};
use r2d2_sqlite::SqliteConnectionManager;
use rusqlite::{backup::Backup, Connection};
use thiserror::Error;

const INITIAL_SCHEMA: &str = include_str!("../migrations/001_initial_schema.sql");

pub const ALL_TABLES: [&str; 17] = [
    "emitens",
    "thesis_rules",
    "financial_history",
    "continuity_metrics",
    "seasonality_stats",
    "daily_ohlcv",
    "technical_indicators",
    "emiten_commodity_map",
    "commodity_prices",
    "trade_journal",
    "cash_ledger",
    "review_events",
    "macro_benchmarks",
    "macro_issues",
    "portfolio_settings",
    "sync_log",
    "drawdown_tags",
];

#[derive(Debug, Error)]
pub enum DataError {
    #[error("sqlite error: {0}")]
    Sqlite(#[from] rusqlite::Error),
    #[error("pool error: {0}")]
    Pool(#[from] r2d2::Error),
    #[error("serialization error: {0}")]
    Serde(#[from] serde_json::Error),
    #[error("io error: {0}")]
    Io(#[from] std::io::Error),
    #[error("validation error: {0}")]
    Validation(String),
    #[error("not found: {0}")]
    NotFound(String),
}

#[derive(Debug)]
struct SqlitePragmaCustomizer;

impl CustomizeConnection<Connection, rusqlite::Error> for SqlitePragmaCustomizer {
    fn on_acquire(&self, conn: &mut Connection) -> Result<(), rusqlite::Error> {
        conn.pragma_update(None, "foreign_keys", "ON")?;
        conn.pragma_update(None, "journal_mode", "WAL")?;
        conn.pragma_update(None, "busy_timeout", 5000)?;
        Ok(())
    }
}

#[derive(Clone)]
pub struct Database {
    pool: Pool<SqliteConnectionManager>,
}

impl Database {
    pub fn open<P: AsRef<Path>>(path: P) -> Result<Self, DataError> {
        if let Some(parent) = path.as_ref().parent() {
            if !parent.as_os_str().is_empty() {
                std::fs::create_dir_all(parent)?;
            }
        }
        let manager = SqliteConnectionManager::file(path);
        let pool = Pool::builder()
            .max_size(8)
            .connection_customizer(Box::new(SqlitePragmaCustomizer))
            .build(manager)?;
        let db = Self { pool };
        db.run_migrations()?;
        Ok(db)
    }

    pub fn open_in_memory() -> Result<Self, DataError> {
        let manager = SqliteConnectionManager::memory();
        let pool = Pool::builder()
            .max_size(1)
            .connection_customizer(Box::new(SqlitePragmaCustomizer))
            .build(manager)?;
        let db = Self { pool };
        db.run_migrations()?;
        Ok(db)
    }

    pub fn conn(&self) -> Result<r2d2::PooledConnection<SqliteConnectionManager>, DataError> {
        Ok(self.pool.get()?)
    }

    fn run_migrations(&self) -> Result<(), DataError> {
        let conn = self.conn()?;
        conn.execute_batch(INITIAL_SCHEMA)?;
        Ok(())
    }

    pub fn journal_mode(&self) -> Result<String, DataError> {
        let conn = self.conn()?;
        let mode: String = conn.pragma_query_value(None, "journal_mode", |r| r.get(0))?;
        Ok(mode)
    }

    pub fn table_counts(&self) -> Result<BTreeMap<String, i64>, DataError> {
        let conn = self.conn()?;
        let mut map = BTreeMap::new();
        for table in ALL_TABLES {
            let sql = format!("SELECT COUNT(*) FROM {table}");
            let count: i64 = conn.query_row(&sql, [], |r| r.get(0))?;
            map.insert(table.to_string(), count);
        }
        Ok(map)
    }

    /// Performs a hot online SQLite backup using SQLite's native Backup API (UAT-H5).
    pub fn backup_to<P: AsRef<Path>>(&self, dest_path: P) -> Result<(), DataError> {
        let src = self.conn()?;
        let mut dst = Connection::open(dest_path)?;
        let backup = Backup::new(&src, &mut dst)?;
        backup.run_to_completion(100, Duration::from_millis(10), None)?;
        Ok(())
    }
}
