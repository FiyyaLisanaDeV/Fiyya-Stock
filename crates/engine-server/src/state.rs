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
    pub jwt_secret: String,
    pub google_client_id: Option<String>,
    pub allowed_google_emails: Vec<String>,
    pub http_client: reqwest::Client,
    pub sync_jobs: Arc<RwLock<HashMap<String, SyncJobStatus>>>,
}

impl AppState {
    pub fn new(db: Database, sidecar: IdxSidecarClient, api_token: String) -> Self {
        Self::with_sso(
            db,
            sidecar,
            api_token.clone(),
            api_token,
            None,
            vec!["mulyadymustamin@gmail.com".to_string()],
        )
    }

    pub fn with_sso(
        db: Database,
        sidecar: IdxSidecarClient,
        api_token: String,
        jwt_secret: String,
        google_client_id: Option<String>,
        allowed_google_emails: Vec<String>,
    ) -> Self {
        let normalized_emails = allowed_google_emails
            .into_iter()
            .map(|e| e.trim().to_lowercase())
            .filter(|e| !e.is_empty())
            .collect();

        Self {
            db,
            sidecar,
            api_token,
            jwt_secret,
            google_client_id: google_client_id.filter(|s| !s.trim().is_empty()),
            allowed_google_emails: normalized_emails,
            http_client: reqwest::Client::new(),
            sync_jobs: Arc::new(RwLock::new(HashMap::new())),
        }
    }
}
