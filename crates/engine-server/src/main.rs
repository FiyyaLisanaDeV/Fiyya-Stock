use std::net::SocketAddr;
use std::path::PathBuf;

use engine_data::db::Database;
use engine_data::idx_sidecar::IdxSidecarClient;
use engine_data::seed::seed_pilot_data;
use engine_server::build_router;
use engine_server::state::AppState;
use engine_server::sync_worker::spawn_wib_scheduler;
use tracing::info;
use tracing_subscriber::EnvFilter;

#[tokio::main]
async fn main() {
    tracing_subscriber::fmt()
        .with_env_filter(
            EnvFilter::try_from_default_env().unwrap_or_else(|_| EnvFilter::new("info")),
        )
        .init();

    let bind_addr: SocketAddr = std::env::var("BIND_ADDR")
        .unwrap_or_else(|_| "0.0.0.0:8080".into())
        .parse()
        .expect("invalid BIND_ADDR");
    let db_path = std::env::var("DATABASE_PATH").unwrap_or_else(|_| "data/stock_engine.db".into());
    let api_token = std::env::var("API_TOKEN").expect("API_TOKEN environment variable is required");
    let jwt_secret = std::env::var("JWT_SECRET").unwrap_or_else(|_| api_token.clone());
    let google_client_id = std::env::var("GOOGLE_CLIENT_ID").ok();
    let allowed_emails: Vec<String> = std::env::var("ALLOWED_GOOGLE_EMAILS")
        .unwrap_or_else(|_| "mulyadymustamin@gmail.com".into())
        .split(',')
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
        .collect();
    let idx_bin = std::env::var("IDX_BIN_PATH").unwrap_or_else(|_| "idx".into());
    let fixtures_dir = PathBuf::from(
        std::env::var("IDX_FIXTURES_DIR").unwrap_or_else(|_| "tests/fixtures/idx".into()),
    );
    let mock_mode = std::env::var("IDX_MOCK_MODE")
        .map(|v| v == "1" || v.eq_ignore_ascii_case("true"))
        .unwrap_or(false);

    let db = Database::open(&db_path).expect("failed to open SQLite database");
    seed_pilot_data(&db).expect("failed to seed pilot data");

    let sidecar = IdxSidecarClient::new(idx_bin, fixtures_dir, mock_mode);
    let state = AppState::with_sso(
        db,
        sidecar,
        api_token,
        jwt_secret,
        google_client_id.clone(),
        allowed_emails.clone(),
    );

    spawn_wib_scheduler(state.clone());

    let app = build_router(state);
    let listener = tokio::net::TcpListener::bind(bind_addr)
        .await
        .expect("failed to bind TCP listener");
    info!(
        "Stock Engine v4.0 listening on http://{bind_addr} (Google SSO configured={}, allowlist={:?})",
        google_client_id.is_some(),
        allowed_emails
    );
    axum::serve(listener, app).await.expect("server error");
}
