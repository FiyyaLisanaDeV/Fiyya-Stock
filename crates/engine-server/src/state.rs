use std::collections::HashMap;
use std::sync::Arc;

use chrono::{DateTime, Utc};
use engine_data::db::Database;
use engine_data::idx_sidecar::IdxSidecarClient;
use serde::{Deserialize, Serialize};
use tokio::sync::RwLock;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SyncJobStatus {
    pub job_id: String,
    pub scope: String,
    pub status: String, // "RUNNING" | "COMPLETED" | "COMPLETED_WITH_WARNINGS" | "FAILED"
    pub started_at: DateTime<Utc>,
    pub finished_at: Option<DateTime<Utc>>,
    pub processed: usize,
    pub total: usize,
    pub warnings: Vec<String>,
}

#[derive(Clone)]
pub struct AppState {
    pub db: Database,
    pub sidecar: IdxSidecarClient,
    pub api_token: String,
    pub sync_jobs: Arc<RwLock<HashMap<String, SyncJobStatus>>>,
}

impl AppState {
    pub fn new(db: Database, sidecar: IdxSidecarClient, api_token: String) -> Self {
        Self {
            db,
            sidecar,
            api_token,
            sync_jobs: Arc::new(RwLock::new(HashMap::new())),
        }
    }
}
