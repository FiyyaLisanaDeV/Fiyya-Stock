pub mod auth;
pub mod routes;
pub mod state;
pub mod sync_worker;

use axum::{
    middleware,
    routing::{get, patch, post, put},
    Router,
};
use tower_http::trace::TraceLayer;

use crate::auth::{get_auth_me, get_ping, post_password_login, require_bearer_auth};
use crate::state::AppState;

pub fn build_router(state: AppState) -> Router {
    let public_routes = Router::new()
        .route("/ping", get(get_ping))
        .route("/auth/login", post(post_password_login));

    let protected_api = Router::new()
        .route("/auth/me", get(get_auth_me))
        .route("/health", get(routes::get_health))
        .route("/overview", get(routes::get_overview))
        .route("/emitens", get(routes::list_emitens))
        .route("/emitens/:ticker", get(routes::get_emiten_detail))
        .route("/emitens/:ticker/rules", put(routes::update_emiten_rules))
        .route("/research/:ticker/:lens", get(routes::get_research_lens))
        .route("/verified", post(routes::post_verified_financial))
        .route("/screener", get(routes::get_screener))
        .route("/watchlist", post(routes::post_watchlist))
        .route("/allocation/simulate", post(routes::post_allocation_simulate))
        .route("/ledger/trades/evaluate", post(routes::post_trade_evaluate))
        .route("/ledger/trades", post(routes::post_trade_create))
        .route("/ledger/cash", post(routes::post_cash_entry))
        .route("/ledger/reconcile", post(routes::post_reconcile))
        .route("/portfolio/reset-initial", post(routes::post_reset_initial_portfolio))
        .route("/ledger/import/preview", post(routes::post_import_preview))
        .route("/ledger/import/confirm", post(routes::post_import_confirm))
        .route("/macro/update", post(routes::post_macro_update))
        .route("/calendar", get(routes::get_calendar))
        .route("/events/:id", patch(routes::patch_event))
        .route("/audit/scores", get(routes::get_audit_scores))
        .route("/drawdown-tags", post(routes::post_drawdown_tag))
        .route("/sync/run", post(routes::post_sync_run))
        .route("/sync/jobs/:id", get(routes::get_sync_job))
        .route("/export", get(routes::get_export))
        .layer(middleware::from_fn_with_state(
            state.clone(),
            require_bearer_auth,
        ));

    Router::new()
        .nest("/api/v1", public_routes.merge(protected_api))
        .layer(TraceLayer::new_for_http())
        .with_state(state)
}

#[cfg(test)]
mod tests {
    use std::path::PathBuf;

    use axum::{
        body::Body,
        http::{Request, StatusCode},
    };
    use engine_data::db::Database;
    use engine_data::idx_sidecar::IdxSidecarClient;
    use engine_data::seed::seed_pilot_data;
    use tower::ServiceExt;

    use crate::{auth::issue_session_jwt, build_router, state::AppState};

    fn test_app() -> axum::Router {
        let db = Database::open_in_memory().unwrap();
        seed_pilot_data(&db).unwrap();
        let fixtures = PathBuf::from(env!("CARGO_MANIFEST_DIR"))
            .join("../../tests/fixtures/idx");
        let sidecar = IdxSidecarClient::new("idx".into(), fixtures, true).without_jitter();
        let state = AppState::with_credentials(
            db,
            sidecar,
            "secret-test-token".into(),
            "jwt-secret-key".into(),
            "fiyya".into(),
            "test-password-123".into(),
        );
        build_router(state)
    }

    #[tokio::test]
    async fn uat_h1_requires_bearer_token_and_serves_core_endpoints() {
        let app = test_app();

        // Public ping works without auth
        let ping = app
            .clone()
            .oneshot(Request::builder().uri("/api/v1/ping").body(Body::empty()).unwrap())
            .await
            .unwrap();
        assert_eq!(ping.status(), StatusCode::OK);

        // Missing token on protected route => 401
        let res = app
            .clone()
            .oneshot(
                Request::builder()
                    .uri("/api/v1/health")
                    .body(Body::empty())
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(res.status(), StatusCode::UNAUTHORIZED);

        // Valid static token => 200 on core endpoints
        for uri in [
            "/api/v1/auth/me",
            "/api/v1/health",
            "/api/v1/overview",
            "/api/v1/emitens/BMRI",
            "/api/v1/screener?preset=BLUECHIP_FORTRESS&sector_gap_only=true",
            "/api/v1/calendar?type=DIVIDEND",
            "/api/v1/audit/scores",
            "/api/v1/export",
        ] {
            let ok = app
                .clone()
                .oneshot(
                    Request::builder()
                        .uri(uri)
                        .header("Authorization", "Bearer secret-test-token")
                        .body(Body::empty())
                        .unwrap(),
                )
                .await
                .unwrap();
            assert_eq!(ok.status(), StatusCode::OK, "failed on {uri}");
        }
    }

    #[tokio::test]
    async fn password_login_and_session_jwt_work() {
        let app = test_app();

        // Valid username + password => 200 OK
        let ok_login = app
            .clone()
            .oneshot(
                Request::builder()
                    .method("POST")
                    .uri("/api/v1/auth/login")
                    .header("Content-Type", "application/json")
                    .body(Body::from(r#"{"username":"fiyya","password":"test-password-123"}"#))
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(ok_login.status(), StatusCode::OK);

        // Wrong password => 401
        let bad_login = app
            .clone()
            .oneshot(
                Request::builder()
                    .method("POST")
                    .uri("/api/v1/auth/login")
                    .header("Content-Type", "application/json")
                    .body(Body::from(r#"{"username":"fiyya","password":"wrong"}"#))
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(bad_login.status(), StatusCode::UNAUTHORIZED);

        // Issued JWT grants access
        let jwt = issue_session_jwt("fiyya", "jwt-secret-key").unwrap();
        let me = app
            .clone()
            .oneshot(
                Request::builder()
                    .uri("/api/v1/auth/me")
                    .header("Authorization", format!("Bearer {jwt}"))
                    .body(Body::empty())
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(me.status(), StatusCode::OK);
    }

    #[tokio::test]
    async fn research_lens_endpoint_validates_and_serves_fixture() {
        let app = test_app();

        // Valid lens using local fixture => 200 OK
        let ok = app
            .clone()
            .oneshot(
                Request::builder()
                    .uri("/api/v1/research/BMRI/fundamental")
                    .header("Authorization", "Bearer secret-test-token")
                    .body(Body::empty())
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(ok.status(), StatusCode::OK);

        // Invalid lens => 400 Bad Request
        let bad_lens = app
            .clone()
            .oneshot(
                Request::builder()
                    .uri("/api/v1/research/BMRI/invalid_lens")
                    .header("Authorization", "Bearer secret-test-token")
                    .body(Body::empty())
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(bad_lens.status(), StatusCode::BAD_REQUEST);

        // Invalid ticker => 400 Bad Request
        let bad_ticker = app
            .clone()
            .oneshot(
                Request::builder()
                    .uri("/api/v1/research/BAD_TICKER_12345/brief")
                    .header("Authorization", "Bearer secret-test-token")
                    .body(Body::empty())
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(bad_ticker.status(), StatusCode::BAD_REQUEST);
    }
}
