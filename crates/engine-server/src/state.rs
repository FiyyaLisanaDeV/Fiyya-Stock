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

pub type ResearchCacheEntry = (DateTime<Utc>, serde_json::Value);
pub type ResearchCache = Arc<RwLock<HashMap<(String, String), ResearchCacheEntry>>>;

#[derive(Clone)]
pub struct AppState {
    pub db: Database,
    pub sidecar: IdxSidecarClient,
    pub api_token: String,
    pub jwt_secret: String,
    pub auth_username: String,
    pub auth_password: String,
    pub sync_jobs: Arc<RwLock<HashMap<String, SyncJobStatus>>>,
    pub research_cache: ResearchCache,
}

impl AppState {
    pub fn new(db: Database, sidecar: IdxSidecarClient, api_token: String) -> Self {
        Self::with_credentials(
            db,
            sidecar,
            api_token.clone(),
            api_token,
            "fiyya".to_string(),
            "change-me".to_string(),
        )
    }

    pub fn with_credentials(
        db: Database,
        sidecar: IdxSidecarClient,
        api_token: String,
        jwt_secret: String,
        auth_username: String,
        auth_password: String,
    ) -> Self {
        Self {
            db,
            sidecar,
            api_token,
            jwt_secret,
            auth_username: auth_username.trim().to_lowercase(),
            auth_password,
            sync_jobs: Arc::new(RwLock::new(HashMap::new())),
            research_cache: Arc::new(RwLock::new(HashMap::new())),
        }
    }
}
