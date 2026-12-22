use std::path::PathBuf;
use std::sync::Arc;
use std::time::Duration;

use chrono::{DateTime, Utc};
use rand::Rng;
use serde::{Deserialize, Serialize};
use tokio::process::Command;
use tokio::sync::Semaphore;
use tokio::time::timeout;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum SidecarErrorKind {
    UsageError,       // exit 2 - do NOT retry
    NetworkProvider,  // exit 3 - bounded backoff, then stale cache
    NotFound,         // exit 4
    OfflineCacheMiss, // exit 5
    ConfigError,      // exit 6
    BinaryMissing,
    Timeout,
    ParseError,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SidecarOutcome<T> {
    pub data: Option<T>,
    pub provider: String,
    pub fetched_at: DateTime<Utc>,
    pub cached: bool,
    pub stale: bool,
    pub exit_code: i32,
    pub error_kind: Option<SidecarErrorKind>,
    pub warnings: Vec<String>,
}

/// Real `idx.quotes.v1` envelope verified from `fzn0x/idx v0.8.6` on VPS
#[derive(Debug, Clone, Deserialize)]
pub struct IdxQuoteEnvelope {
    pub schema: Option<String>,
    pub provider: Option<String>,
    pub fetched_at: Option<String>,
    pub cached: Option<bool>,
    pub stale: Option<bool>,
    pub data: Vec<IdxQuoteItem>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct IdxQuoteItem {
    pub symbol: String,
    pub name: Option<String>,
    pub price: Option<f64>,
    pub previous_close: Option<f64>,
    pub open: Option<f64>,
    pub day_high: Option<f64>,
    pub day_low: Option<f64>,
    pub volume: Option<i64>,
    pub market_time: Option<String>,
}

/// Real `idx.fundamentals.v1` envelope verified from `fzn0x/idx v0.8.6` on VPS
#[derive(Debug, Clone, Deserialize)]
pub struct IdxFundamentalEnvelope {
    pub schema: Option<String>,
    pub provider: Option<String>,
    pub fetched_at: Option<String>,
    pub cached: Option<bool>,
    pub stale: Option<bool>,
    pub data: IdxFundamentalData,
}

#[derive(Debug, Clone, Deserialize)]
pub struct IdxFundamentalData {
    pub symbol: String,
    pub name: Option<String>,
    pub sector: Option<String>,
    pub price: Option<f64>,
    pub valuation: Option<IdxValuation>,
    pub profitability: Option<IdxProfitability>,
    pub health: Option<IdxHealth>,
    pub growth: Option<IdxGrowth>,
    pub dividend: Option<IdxDividend>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct IdxValuation {
    pub pe_trailing: Option<f64>,
    pub price_to_book: Option<f64>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct IdxProfitability {
    pub roe_pct: Option<f64>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct IdxHealth {
    pub debt_to_equity: Option<f64>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct IdxGrowth {
    pub earnings_growth_pct: Option<f64>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct IdxDividend {
    pub yield_pct: Option<f64>,
    pub payout_ratio_pct: Option<f64>,
    pub ex_dividend_date: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SidecarHealth {
    pub bin_path: String,
    pub available: bool,
    pub version: Option<String>,
    pub mock_mode: bool,
    pub fixtures_available: bool,
}

#[derive(Clone)]
pub struct IdxSidecarClient {
    bin_path: String,
    fixtures_dir: PathBuf,
    mock_mode: bool,
    semaphore: Arc<Semaphore>,
    cmd_timeout: Duration,
    jitter_enabled: bool,
}

impl IdxSidecarClient {
    pub fn new(bin_path: String, fixtures_dir: PathBuf, mock_mode: bool) -> Self {
        Self {
            bin_path,
            fixtures_dir,
            mock_mode,
            semaphore: Arc::new(Semaphore::new(2)), // max 2 concurrent idx processes
            cmd_timeout: Duration::from_secs(25),
            jitter_enabled: true,
        }
    }

    pub fn without_jitter(mut self) -> Self {
        self.jitter_enabled = false;
        self
    }

    pub fn map_exit_code(code: i32) -> Option<SidecarErrorKind> {
        match code {
            0 => None,
            2 => Some(SidecarErrorKind::UsageError),
            3 => Some(SidecarErrorKind::NetworkProvider),
            4 => Some(SidecarErrorKind::NotFound),
            5 => Some(SidecarErrorKind::OfflineCacheMiss),
            6 => Some(SidecarErrorKind::ConfigError),
            _ => Some(SidecarErrorKind::NetworkProvider),
        }
    }

    pub async fn health(&self) -> SidecarHealth {
        let fixtures_available = self.fixtures_dir.join("bmri_quote.json").exists();
        let output = timeout(
            Duration::from_secs(5),
            Command::new(&self.bin_path).arg("--version").output(),
        )
        .await;

        match output {
            Ok(Ok(out)) if out.status.success() => SidecarHealth {
                bin_path: self.bin_path.clone(),
                available: true,
                version: Some(String::from_utf8_lossy(&out.stdout).trim().to_string()),
                mock_mode: self.mock_mode,
                fixtures_available,
            },
            _ => SidecarHealth {
                bin_path: self.bin_path.clone(),
                available: false,
                version: None,
                mock_mode: self.mock_mode,
                fixtures_available,
            },
        }
    }

    async fn pace(&self) {
        if self.jitter_enabled {
            let ms = rand::thread_rng().gen_range(1000..=2500);
            tokio::time::sleep(Duration::from_millis(ms)).await;
        }
    }

    /// Runs `idx` strictly using argument array (`Command::new(&bin).args(args)`), never shell interpolation.
    pub async fn run_raw(&self, args: &[&str]) -> Result<(i32, String, String), SidecarErrorKind> {
        let _permit = self
            .semaphore
            .acquire()
            .await
            .map_err(|_| SidecarErrorKind::ConfigError)?;
        self.pace().await;

        let fut = Command::new(&self.bin_path)
            .args(["-q", "-o", "json"])
            .args(args)
            .output();

        let output = match timeout(self.cmd_timeout, fut).await {
            Ok(Ok(out)) => out,
            Ok(Err(_)) => return Err(SidecarErrorKind::BinaryMissing),
            Err(_) => return Err(SidecarErrorKind::Timeout),
        };

        let code = output.status.code().unwrap_or(1);
        let stdout = String::from_utf8_lossy(&output.stdout).to_string();
        let stderr = String::from_utf8_lossy(&output.stderr).to_string();
        Ok((code, stdout, stderr))
    }

    pub async fn fetch_quote(&self, ticker: &str) -> SidecarOutcome<IdxQuoteItem> {
        let t_upper = ticker.trim().to_uppercase();
        if self.mock_mode {
            let path = self
                .fixtures_dir
                .join(format!("{}_quote.json", t_upper.to_lowercase()));
            if let Ok(raw) = std::fs::read_to_string(&path) {
                if let Ok(env) = serde_json::from_str::<IdxQuoteEnvelope>(&raw) {
                    return SidecarOutcome {
                        data: env.data.into_iter().next(),
                        provider: env.provider.unwrap_or_else(|| "mock_fixture".into()),
                        fetched_at: Utc::now(),
                        cached: true,
                        stale: false,
                        exit_code: 0,
                        error_kind: None,
                        warnings: vec!["MOCK MODE (fixture)".into()],
                    };
                }
            }
        }

        // Bounded backoff on exit 3 (max 2 attempts)
        let mut last_code = 3;
        let mut last_err = String::new();
        for attempt in 0..2 {
            match self.run_raw(&["stocks", "quote", &t_upper]).await {
                Ok((0, stdout, _)) => match serde_json::from_str::<IdxQuoteEnvelope>(&stdout) {
                    Ok(env) => {
                        return SidecarOutcome {
                            data: env.data.into_iter().next(),
                            provider: env.provider.unwrap_or_else(|| "idx".into()),
                            fetched_at: Utc::now(),
                            cached: env.cached.unwrap_or(false),
                            stale: env.stale.unwrap_or(false),
                            exit_code: 0,
                            error_kind: None,
                            warnings: Vec::new(),
                        };
                    }
                    Err(e) => {
                        return SidecarOutcome {
                            data: None,
                            provider: "idx".into(),
                            fetched_at: Utc::now(),
                            cached: false,
                            stale: true,
                            exit_code: 1,
                            error_kind: Some(SidecarErrorKind::ParseError),
                            warnings: vec![format!("JSON parse error: {e}")],
                        };
                    }
                },
                Ok((code, _, stderr)) => {
                    last_code = code;
                    last_err = stderr;
                    let kind = Self::map_exit_code(code);
                    if kind != Some(SidecarErrorKind::NetworkProvider) || attempt == 1 {
                        return SidecarOutcome {
                            data: None,
                            provider: "idx".into(),
                            fetched_at: Utc::now(),
                            cached: true,
                            stale: true,
                            exit_code: code,
                            error_kind: kind,
                            warnings: vec![last_err],
                        };
                    }
                    tokio::time::sleep(Duration::from_millis(800)).await;
                }
                Err(kind) => {
                    return SidecarOutcome {
                        data: None,
                        provider: "idx".into(),
                        fetched_at: Utc::now(),
                        cached: true,
                        stale: true,
                        exit_code: if kind == SidecarErrorKind::BinaryMissing { 5 } else { 3 },
                        error_kind: Some(kind),
                        warnings: vec![format!("Sidecar unavailable: {:?}", kind)],
                    };
                }
            }
        }

        SidecarOutcome {
            data: None,
            provider: "idx".into(),
            fetched_at: Utc::now(),
            cached: true,
            stale: true,
            exit_code: last_code,
            error_kind: Self::map_exit_code(last_code),
            warnings: vec![last_err],
        }
    }

    pub async fn fetch_fundamental(&self, ticker: &str) -> SidecarOutcome<IdxFundamentalData> {
        let t_upper = ticker.trim().to_uppercase();
        if self.mock_mode {
            let path = self
                .fixtures_dir
                .join(format!("{}_fundamental.json", t_upper.to_lowercase()));
            if let Ok(raw) = std::fs::read_to_string(&path) {
                if let Ok(env) = serde_json::from_str::<IdxFundamentalEnvelope>(&raw) {
                    return SidecarOutcome {
                        data: Some(env.data),
                        provider: env.provider.unwrap_or_else(|| "mock_fixture".into()),
                        fetched_at: Utc::now(),
                        cached: true,
                        stale: false,
                        exit_code: 0,
                        error_kind: None,
                        warnings: vec!["MOCK MODE (fixture)".into()],
                    };
                }
            }
        }

        match self.run_raw(&["stocks", "fundamental", &t_upper]).await {
            Ok((0, stdout, _)) => match serde_json::from_str::<IdxFundamentalEnvelope>(&stdout) {
                Ok(env) => SidecarOutcome {
                    data: Some(env.data),
                    provider: env.provider.unwrap_or_else(|| "idx".into()),
                    fetched_at: Utc::now(),
                    cached: env.cached.unwrap_or(false),
                    stale: env.stale.unwrap_or(false),
                    exit_code: 0,
                    error_kind: None,
                    warnings: Vec::new(),
                },
                Err(e) => SidecarOutcome {
                    data: None,
                    provider: "idx".into(),
                    fetched_at: Utc::now(),
                    cached: false,
                    stale: true,
                    exit_code: 1,
                    error_kind: Some(SidecarErrorKind::ParseError),
                    warnings: vec![format!("JSON parse error: {e}")],
                },
            },
            Ok((code, _, stderr)) => SidecarOutcome {
                data: None,
                provider: "idx".into(),
                fetched_at: Utc::now(),
                cached: true,
                stale: true,
                exit_code: code,
                error_kind: Self::map_exit_code(code),
                warnings: vec![stderr],
            },
            Err(kind) => SidecarOutcome {
                data: None,
                provider: "idx".into(),
                fetched_at: Utc::now(),
                cached: true,
                stale: true,
                exit_code: if kind == SidecarErrorKind::BinaryMissing { 5 } else { 3 },
                error_kind: Some(kind),
                warnings: vec![format!("Sidecar unavailable: {:?}", kind)],
            },
        }
    }

    pub const ALLOWED_LENSES: [&'static str; 8] = [
        "brief",
        "fundamental",
        "valuation",
        "growth",
        "risk",
        "insights",
        "news",
        "sentiment",
    ];

    /// Fetches any allowlisted `idx stocks <lens> <ticker>` JSON envelope on demand.
    pub async fn fetch_lens_json(&self, lens: &str, ticker: &str) -> SidecarOutcome<serde_json::Value> {
        let lens_lower = lens.trim().to_lowercase();
        let t_upper = ticker.trim().to_uppercase();
        if !Self::ALLOWED_LENSES.contains(&lens_lower.as_str()) {
            return SidecarOutcome {
                data: None,
                provider: "idx".into(),
                fetched_at: Utc::now(),
                cached: false,
                stale: true,
                exit_code: 2,
                error_kind: Some(SidecarErrorKind::UsageError),
                warnings: vec![format!("Unsupported research lens: {lens_lower}")],
            };
        }

        if self.mock_mode {
            let path = self
                .fixtures_dir
                .join(format!("{}_{}.json", t_upper.to_lowercase(), lens_lower));
            if let Ok(raw) = std::fs::read_to_string(&path) {
                if let Ok(val) = serde_json::from_str::<serde_json::Value>(&raw) {
                    return SidecarOutcome {
                        data: val.get("data").cloned().or(Some(val)),
                        provider: "mock_fixture".into(),
                        fetched_at: Utc::now(),
                        cached: true,
                        stale: false,
                        exit_code: 0,
                        error_kind: None,
                        warnings: vec!["MOCK MODE (fixture)".into()],
                    };
                }
            }
            return SidecarOutcome {
                data: Some(serde_json::json!({ "symbol": t_upper, "lens": lens_lower })),
                provider: "mock_fixture".into(),
                fetched_at: Utc::now(),
                cached: true,
                stale: false,
                exit_code: 0,
                error_kind: None,
                warnings: vec!["MOCK MODE (synthetic)".into()],
            };
        }

        match self.run_raw(&["stocks", &lens_lower, &t_upper]).await {
            Ok((0, stdout, _)) => match serde_json::from_str::<serde_json::Value>(&stdout) {
                Ok(env) => {
                    let provider = env
                        .get("provider")
                        .and_then(|v| v.as_str())
                        .unwrap_or("idx")
                        .to_string();
                    let cached = env.get("cached").and_then(|v| v.as_bool()).unwrap_or(false);
                    let stale = env.get("stale").and_then(|v| v.as_bool()).unwrap_or(false);
                    let warnings = env
                        .get("warnings")
                        .and_then(|v| v.as_array())
                        .map(|arr| {
                            arr.iter()
                                .filter_map(|x| x.as_str().map(|s| s.to_string()))
                                .collect()
                        })
                        .unwrap_or_default();
                    let data = env.get("data").cloned();
                    SidecarOutcome {
                        data,
                        provider,
                        fetched_at: Utc::now(),
                        cached,
                        stale,
                        exit_code: 0,
                        error_kind: None,
                        warnings,
                    }
                }
                Err(e) => SidecarOutcome {
                    data: None,
                    provider: "idx".into(),
                    fetched_at: Utc::now(),
                    cached: false,
                    stale: true,
                    exit_code: 1,
                    error_kind: Some(SidecarErrorKind::ParseError),
                    warnings: vec![format!("JSON parse error: {e}")],
                },
            },
            Ok((code, _, stderr)) => SidecarOutcome {
                data: None,
                provider: "idx".into(),
                fetched_at: Utc::now(),
                cached: true,
                stale: true,
                exit_code: code,
                error_kind: Self::map_exit_code(code),
                warnings: vec![stderr],
            },
            Err(kind) => SidecarOutcome {
                data: None,
                provider: "idx".into(),
                fetched_at: Utc::now(),
                cached: true,
                stale: true,
                exit_code: if kind == SidecarErrorKind::BinaryMissing { 5 } else { 3 },
                error_kind: Some(kind),
                warnings: vec![format!("Sidecar unavailable: {:?}", kind)],
            },
        }
    }
}
