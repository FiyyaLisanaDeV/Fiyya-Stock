use axum::{
    extract::{Request, State},
    http::{header, StatusCode},
    middleware::Next,
    response::{IntoResponse, Response},
    Json,
};
use serde_json::json;
use subtle::ConstantTimeEq;

use crate::state::AppState;

/// Constant-time Bearer token authentication middleware for all `/api/v1/*` routes (UAT-H1).
pub async fn require_bearer_auth(
    State(state): State<AppState>,
    req: Request,
    next: Next,
) -> Response {
    let expected = state.api_token.as_bytes();
    let auth_header = req
        .headers()
        .get(header::AUTHORIZATION)
        .and_then(|v| v.to_str().ok());

    let authorized = match auth_header {
        Some(h) if h.starts_with("Bearer ") => {
            let provided = h.trim_start_matches("Bearer ").trim().as_bytes();
            provided.len() == expected.len() && bool::from(provided.ct_eq(expected))
        }
        _ => false,
    };

    if !authorized {
        return (
            StatusCode::UNAUTHORIZED,
            Json(json!({
                "error": "unauthorized",
                "message": "Token Bearer tidak valid atau tidak ditemukan."
            })),
        )
            .into_response();
    }

    next.run(req).await
}
