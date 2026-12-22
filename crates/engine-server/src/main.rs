use std::net::SocketAddr;
use std::path::PathBuf;

use engine_data::db::Database;
use engine_data::idx_sidecar::IdxSidecarClient;
use engine_data::seed::seed_pilot_data;
use engine_server::state::AppState;
use engine_server::sync_worker::spawn_wib_scheduler;
use engine_server::build_router;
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
    let state = AppState::new(db, sidecar, api_token);

    spawn_wib_scheduler(state.clone());

    let app = build_router(state);
    let listener = tokio::net::TcpListener::bind(bind_addr)
        .await
        .expect("failed to bind TCP listener");
    info!("Stock Engine v4.0 listening on http://{bind_addr}");
    axum::serve(listener, app).await.expect("server error");
}
