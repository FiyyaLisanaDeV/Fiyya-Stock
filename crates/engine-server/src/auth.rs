use axum::{
    extract::{Request, State},
    http::{header, StatusCode},
    middleware::Next,
    response::{IntoResponse, Response},
    Json,
};
use chrono::Utc;
use jsonwebtoken::{decode, encode, Algorithm, DecodingKey, EncodingKey, Header, Validation};
use serde::{Deserialize, Serialize};
use serde_json::json;
use subtle::ConstantTimeEq;

use crate::state::AppState;

const SESSION_TTL_SECS: i64 = 30 * 24 * 60 * 60; // 30 days

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SessionClaims {
    pub sub: String,
    pub iss: String,
    pub iat: usize,
    pub exp: usize,
}

#[derive(Debug, Clone)]
pub struct AuthPrincipal {
    pub subject: String,
    pub auth_method: &'static str,
}

#[derive(Debug, Deserialize)]
pub struct PasswordLoginRequest {
    pub username: String,
    pub password: String,
}

pub fn issue_session_jwt(
    username: &str,
    jwt_secret: &str,
) -> Result<String, jsonwebtoken::errors::Error> {
    let now = Utc::now().timestamp();
    let claims = SessionClaims {
        sub: username.trim().to_lowercase(),
        iss: "stock-engine-vps".to_string(),
        iat: now as usize,
        exp: (now + SESSION_TTL_SECS) as usize,
    };
    encode(
        &Header::new(Algorithm::HS256),
        &claims,
        &EncodingKey::from_secret(jwt_secret.as_bytes()),
    )
}

pub fn verify_session_jwt(token: &str, state: &AppState) -> Option<SessionClaims> {
    let mut validation = Validation::new(Algorithm::HS256);
    validation.set_issuer(&["stock-engine-vps"]);
    let data = decode::<SessionClaims>(
        token,
        &DecodingKey::from_secret(state.jwt_secret.as_bytes()),
        &validation,
    )
    .ok()?;
    if data.claims.sub.trim().to_lowercase() == state.auth_username {
        Some(data.claims)
    } else {
        None
    }
}

fn ct_eq_str(a: &str, b: &str) -> bool {
    let ab = a.as_bytes();
    let bb = b.as_bytes();
    ab.len() == bb.len() && bool::from(ab.ct_eq(bb))
}

/// Public ping endpoint (`GET /api/v1/ping`) so Login screen can verify server reachability without 401.
pub async fn get_ping() -> impl IntoResponse {
    Json(json!({
        "status": "ok",
        "service": "stock-engine",
        "version": env!("CARGO_PKG_VERSION")
    }))
}

/// Public login endpoint (`POST /api/v1/auth/login`) using constant-time username + password check.
pub async fn post_password_login(
    State(state): State<AppState>,
    Json(req): Json<PasswordLoginRequest>,
) -> impl IntoResponse {
    let user_ok = ct_eq_str(&req.username.trim().to_lowercase(), &state.auth_username);
    let pass_ok = ct_eq_str(&req.password, &state.auth_password);

    if !(user_ok && pass_ok) {
        return (
            StatusCode::UNAUTHORIZED,
            Json(json!({
                "error": "invalid_credentials",
                "message": "Username atau password salah."
            })),
        )
            .into_response();
    }

    match issue_session_jwt(&state.auth_username, &state.jwt_secret) {
        Ok(access_token) => Json(json!({
            "access_token": access_token,
            "token_type": "Bearer",
            "expires_in": SESSION_TTL_SECS,
            "username": state.auth_username
        }))
        .into_response(),
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(json!({ "error": "jwt_issue_failed", "message": e.to_string() })),
        )
            .into_response(),
    }
}

/// Accepts either static `API_TOKEN` (constant-time) OR a valid 30-day Session JWT from `/api/v1/auth/login`.
pub async fn require_bearer_auth(
    State(state): State<AppState>,
    mut req: Request,
    next: Next,
) -> Response {
    let auth_header = req
        .headers()
        .get(header::AUTHORIZATION)
        .and_then(|v| v.to_str().ok());

    let Some(raw_token) = auth_header
        .filter(|h| h.starts_with("Bearer "))
        .map(|h| h.trim_start_matches("Bearer ").trim())
    else {
        return (
            StatusCode::UNAUTHORIZED,
            Json(json!({
                "error": "unauthorized",
                "message": "Sesi belum aktif. Silakan masuk terlebih dahulu."
            })),
        )
            .into_response();
    };

    if ct_eq_str(raw_token, &state.api_token) {
        req.extensions_mut().insert(AuthPrincipal {
            subject: "api_token".to_string(),
            auth_method: "static_bearer",
        });
        return next.run(req).await;
    }

    if let Some(claims) = verify_session_jwt(raw_token, &state) {
        req.extensions_mut().insert(AuthPrincipal {
            subject: claims.sub,
            auth_method: "password_jwt",
        });
        return next.run(req).await;
    }

    (
        StatusCode::UNAUTHORIZED,
        Json(json!({
            "error": "unauthorized",
            "message": "Sesi tidak valid atau sudah kedaluwarsa. Silakan masuk kembali."
        })),
    )
        .into_response()
}

/// Protected endpoint: `GET /api/v1/auth/me`
pub async fn get_auth_me(
    axum::Extension(principal): axum::Extension<AuthPrincipal>,
) -> impl IntoResponse {
    Json(json!({
        "subject": principal.subject,
        "auth_method": principal.auth_method
    }))
}
