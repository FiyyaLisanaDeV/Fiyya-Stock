use axum::{
    extract::{Request, State},
    http::{header, StatusCode},
    middleware::Next,
    response::{IntoResponse, Response},
    Json,
};
use chrono::Utc;
use jsonwebtoken::{decode, decode_header, encode, Algorithm, DecodingKey, EncodingKey, Header, Validation};
use serde::{Deserialize, Serialize};
use serde_json::json;
use subtle::ConstantTimeEq;

use crate::state::AppState;

const GOOGLE_JWKS_URL: &str = "https://www.googleapis.com/oauth2/v3/certs";
const SESSION_TTL_SECS: i64 = 30 * 24 * 60 * 60; // 30 days

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SessionClaims {
    pub sub: String,
    pub name: Option<String>,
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
struct GoogleJwks {
    keys: Vec<GoogleJwk>,
}

#[derive(Debug, Deserialize)]
struct GoogleJwk {
    kid: String,
    n: String,
    e: String,
}

#[derive(Debug, Deserialize)]
struct GoogleIdTokenClaims {
    email: Option<String>,
    email_verified: Option<bool>,
    name: Option<String>,
    iss: String,
    #[allow(dead_code)]
    exp: usize,
}

#[derive(Debug, Deserialize)]
pub struct GoogleLoginRequest {
    pub id_token: String,
}

pub fn issue_session_jwt(
    email: &str,
    name: Option<String>,
    jwt_secret: &str,
) -> Result<String, jsonwebtoken::errors::Error> {
    let now = Utc::now().timestamp();
    let claims = SessionClaims {
        sub: email.to_lowercase(),
        name,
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
    let email = data.claims.sub.trim().to_lowercase();
    if state.allowed_google_emails.contains(&email) {
        Some(data.claims)
    } else {
        None
    }
}

/// Accepts either static `API_TOKEN` (constant-time) OR a valid Google-SSO-issued Session JWT.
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
                "message": "Token Bearer tidak ditemukan."
            })),
        )
            .into_response();
    };

    // 1. Check static API_TOKEN (constant-time)
    let expected = state.api_token.as_bytes();
    let provided = raw_token.as_bytes();
    if provided.len() == expected.len() && bool::from(provided.ct_eq(expected)) {
        req.extensions_mut().insert(AuthPrincipal {
            subject: "api_token".to_string(),
            auth_method: "static_bearer",
        });
        return next.run(req).await;
    }

    // 2. Check Google-SSO-issued Session JWT
    if let Some(claims) = verify_session_jwt(raw_token, &state) {
        req.extensions_mut().insert(AuthPrincipal {
            subject: claims.sub,
            auth_method: "google_sso_jwt",
        });
        return next.run(req).await;
    }

    (
        StatusCode::UNAUTHORIZED,
        Json(json!({
            "error": "unauthorized",
            "message": "Token Bearer atau sesi Google SSO tidak valid / kedaluwarsa."
        })),
    )
        .into_response()
}

/// Public endpoint: `POST /api/v1/auth/google`
/// Verifies Google ID Token against Google's official RS256 JWKS, enforces `ALLOWED_GOOGLE_EMAILS`,
/// and issues a 30-day Session JWT.
pub async fn post_google_login(
    State(state): State<AppState>,
    Json(req): Json<GoogleLoginRequest>,
) -> impl IntoResponse {
    let Some(client_id) = state.google_client_id.as_deref() else {
        return (
            StatusCode::SERVICE_UNAVAILABLE,
            Json(json!({
                "error": "google_sso_not_configured",
                "message": "GOOGLE_CLIENT_ID belum diatur di server VPS (/opt/stock-engine/.env)."
            })),
        )
            .into_response();
    };

    let header = match decode_header(&req.id_token) {
        Ok(h) => h,
        Err(_) => {
            return (
                StatusCode::UNAUTHORIZED,
                Json(json!({ "error": "invalid_id_token", "message": "Format Google ID Token tidak valid." })),
            )
                .into_response();
        }
    };
    let Some(kid) = header.kid else {
        return (
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "missing_kid", "message": "Google ID Token tidak memiliki key id (kid)." })),
        )
            .into_response();
    };

    let jwks: GoogleJwks = match state
        .http_client
        .get(GOOGLE_JWKS_URL)
        .send()
        .await
        .and_then(|r| r.error_for_status())
    {
        Ok(resp) => match resp.json::<GoogleJwks>().await {
            Ok(j) => j,
            Err(_) => {
                return (
                    StatusCode::BAD_GATEWAY,
                    Json(json!({ "error": "jwks_parse_error", "message": "Gagal membaca Google JWKS." })),
                )
                    .into_response();
            }
        },
        Err(_) => {
            return (
                StatusCode::BAD_GATEWAY,
                Json(json!({ "error": "jwks_fetch_error", "message": "Gagal menghubungi server kunci Google." })),
            )
                .into_response();
        }
    };

    let Some(jwk) = jwks.keys.into_iter().find(|k| k.kid == kid) else {
        return (
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "unknown_kid", "message": "Kunci tanda tangan Google tidak dikenali." })),
        )
            .into_response();
    };

    let decoding_key = match DecodingKey::from_rsa_components(&jwk.n, &jwk.e) {
        Ok(k) => k,
        Err(_) => {
            return (
                StatusCode::UNAUTHORIZED,
                Json(json!({ "error": "invalid_jwk", "message": "Kunci RSA Google tidak valid." })),
            )
                .into_response();
        }
    };

    let mut validation = Validation::new(Algorithm::RS256);
    validation.set_audience(&[client_id]);
    validation.set_issuer(&["https://accounts.google.com", "accounts.google.com"]);

    let token_data = match decode::<GoogleIdTokenClaims>(&req.id_token, &decoding_key, &validation) {
        Ok(d) => d,
        Err(e) => {
            return (
                StatusCode::UNAUTHORIZED,
                Json(json!({
                    "error": "google_token_verification_failed",
                    "message": format!("Verifikasi Google ID Token gagal: {e}")
                })),
            )
                .into_response();
        }
    };

    let claims = token_data.claims;
    if claims.iss != "https://accounts.google.com" && claims.iss != "accounts.google.com" {
        return (
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "invalid_issuer", "message": "Issuer token bukan Google." })),
        )
            .into_response();
    }
    if claims.email_verified != Some(true) {
        return (
            StatusCode::FORBIDDEN,
            Json(json!({ "error": "email_unverified", "message": "Email Google belum terverifikasi." })),
        )
            .into_response();
    }

    let email = claims.email.unwrap_or_default().trim().to_lowercase();
    if !state.allowed_google_emails.contains(&email) {
        return (
            StatusCode::FORBIDDEN,
            Json(json!({
                "error": "email_not_allowed",
                "message": format!("Akun {} tidak terdaftar dalam allowlist Stock Engine.", email)
            })),
        )
            .into_response();
    }

    match issue_session_jwt(&email, claims.name.clone(), &state.jwt_secret) {
        Ok(access_token) => Json(json!({
            "access_token": access_token,
            "token_type": "Bearer",
            "expires_in": SESSION_TTL_SECS,
            "email": email,
            "name": claims.name
        }))
        .into_response(),
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(json!({ "error": "jwt_issue_failed", "message": e.to_string() })),
        )
            .into_response(),
    }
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
