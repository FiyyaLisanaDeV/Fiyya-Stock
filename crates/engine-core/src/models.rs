use chrono::{DateTime, NaiveDate, Utc};
use serde::{Deserialize, Serialize};
use uuid::Uuid;

/// 2027 macroeconomic sector clusters (PRD Section 1 & 5)
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum MacroCluster {
    Banking,
    EnergyExport,
    ConsumerDomestic,
    InfraTelco,
    Other,
}

impl MacroCluster {
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Banking => "BANKING",
            Self::EnergyExport => "ENERGY_EXPORT",
            Self::ConsumerDomestic => "CONSUMER_DOMESTIC",
            Self::InfraTelco => "INFRA_TELCO",
            Self::Other => "OTHER",
        }
    }

    pub fn parse(s: &str) -> Self {
        match s.trim().to_uppercase().as_str() {
            "BANKING" => Self::Banking,
            "ENERGY_EXPORT" => Self::EnergyExport,
            "CONSUMER_DOMESTIC" => Self::ConsumerDomestic,
            "INFRA_TELCO" => Self::InfraTelco,
            _ => Self::Other,
        }
    }
}

/// Emiten portfolio membership status
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum EmitenStatus {
    Core,
    Watchlist,
    Screener,
    Archived,
}

impl EmitenStatus {
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Core => "CORE",
            Self::Watchlist => "WATCHLIST",
            Self::Screener => "SCREENER",
            Self::Archived => "ARCHIVED",
        }
    }

    pub fn parse(s: &str) -> Self {
        match s.trim().to_uppercase().as_str() {
            "CORE" => Self::Core,
            "WATCHLIST" => Self::Watchlist,
            "ARCHIVED" => Self::Archived,
            _ => Self::Screener,
        }
    }
}

/// Two-Layer Truth provenance (PRD Section 3.2)
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum DataSource {
    IdxAuto,
    IdxVerified,
}

impl DataSource {
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::IdxAuto => "idx_auto",
            Self::IdxVerified => "idx_verified",
        }
    }

    pub fn parse(s: &str) -> Self {
        match s.trim().to_lowercase().as_str() {
            "idx_verified" => Self::IdxVerified,
            _ => Self::IdxAuto,
        }
    }
}

/// Fundamental thesis status — NEVER overwritten by technical indicators (PRD Section 4.4)
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum ThesisStatus {
    OnThesis,
    Watch,
    Broken,
}

impl ThesisStatus {
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::OnThesis => "ON_THESIS",
            Self::Watch => "WATCH",
            Self::Broken => "BROKEN",
        }
    }

    pub fn parse(s: &str) -> Self {
        match s.trim().to_uppercase().as_str() {
            "ON_THESIS" => Self::OnThesis,
            "BROKEN" => Self::Broken,
            _ => Self::Watch,
        }
    }
}

/// Buy Score category (PRD Section 4.3)
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum ScoreCategory {
    Strong,
    Good,
    Weak,
    Speculative,
}

impl ScoreCategory {
    pub fn from_score(score: i32) -> Self {
        if score >= 80 {
            Self::Strong
        } else if score >= 65 {
            Self::Good
        } else if score >= 45 {
            Self::Weak
        } else {
            Self::Speculative
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Emiten {
    pub ticker: String,
    pub name: String,
    pub sector: String,
    pub macro_cluster_2027: MacroCluster,
    pub is_bank: bool,
    pub status: EmitenStatus,
    pub created_at: DateTime<Utc>,
}

/// Structured buy/review threshold rule stored in JSON
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MetricRule {
    pub field: String,
    /// One of "<", "<=", ">", ">="
    pub op: String,
    pub value: f64,
    pub label: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ThesisRules {
    pub ticker: String,
    pub thesis_summary: String,
    pub buy_rules: Vec<MetricRule>,
    pub review_rules: Vec<MetricRule>,
    pub target_weight_pct: f64,
    pub max_weight_pct: f64,
    pub updated_at: DateTime<Utc>,
}

/// Financial snapshot with strict null safety (Option<f64>, NEVER default null -> 0)
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FinancialSnapshot {
    pub id: Option<i64>,
    pub ticker: String,
    pub period: String,
    pub period_type: String, // "ANNUAL" | "QUARTERLY" | "TTM"
    pub period_end_date: NaiveDate,
    pub source: DataSource,
    pub revenue: Option<f64>,
    pub net_income: Option<f64>,
    pub core_net_income: Option<f64>,
    pub net_income_yoy_pct: Option<f64>,
    pub roe: Option<f64>,
    pub ocf: Option<f64>,
    pub fcf: Option<f64>,
    pub dps: Option<f64>,
    pub payout_ratio: Option<f64>,
    pub per: Option<f64>,
    pub pbv: Option<f64>,
    pub div_yield: Option<f64>,
    pub npl: Option<f64>,
    pub car: Option<f64>,
    pub nim: Option<f64>,
    pub der: Option<f64>,
    pub buy_score: Option<i32>,
    pub thesis_status: Option<ThesisStatus>,
    pub captured_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ContinuityMetrics {
    pub ticker: String,
    pub profit_streak_years: i32,
    pub div_streak_years: i32,
    pub eps_cagr_5y: Option<f64>,
    pub roe_std_5y: Option<f64>,
    pub ocf_to_ni_avg_3y: Option<f64>,
    pub continuity_score: i32,
    pub computed_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SeasonalityStat {
    pub ticker: String,
    pub dimension: String, // "MONTHLY_RETURN" | "QUARTERLY_EARNINGS"
    pub period_index: i32, // 1..12 or 1..4
    pub avg_value: f64,
    pub win_rate: f64,
    pub sample_years: i32,
    pub computed_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct OhlcvBar {
    pub ticker: String,
    pub trade_date: NaiveDate,
    pub open: f64,
    pub high: f64,
    pub low: f64,
    pub close: f64,
    pub volume: i64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum TrendRegime {
    StrongUptrend,
    PullbackInUptrend,
    Sideways,
    Downtrend,
    InsufficientData,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum CrossSignal {
    GoldenCross50200,
    DeathCross50200,
    None,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TechnicalIndicator {
    pub ticker: String,
    pub calc_date: NaiveDate,
    pub close_price: f64,
    pub ma5: Option<f64>,
    pub ma10: Option<f64>,
    pub ma20: Option<f64>,
    pub ma50: Option<f64>,
    pub ma100: Option<f64>,
    pub ma200: Option<f64>,
    pub ema5: Option<f64>,
    pub ema10: Option<f64>,
    pub ema20: Option<f64>,
    pub ema50: Option<f64>,
    pub ema100: Option<f64>,
    pub ema200: Option<f64>,
    pub trend_regime: TrendRegime,
    pub cross_signal: CrossSignal,
    pub dist_ma200_pct: Option<f64>,
    pub dist_ema50_pct: Option<f64>,
    pub computed_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MacroBenchmark {
    pub record_date: NaiveDate,
    pub ust_10y: Option<f64>,
    pub ust_2y: Option<f64>,
    pub cds_5y: Option<f64>,
    pub cds_10y: Option<f64>,
    pub id_10y: Option<f64>,
    pub bi_rate: Option<f64>,
    pub fed_rate: Option<f64>,
    pub usdidr: Option<f64>,
    pub source: String,
    pub is_stale: bool,
    pub captured_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum MacroRegime {
    RiskOn,
    Neutral,
    RiskOff,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MacroIssue {
    pub id: i64,
    pub title: String,
    pub category: String,
    pub severity: String,
    pub affected_sectors: Vec<String>,
    pub impact_direction: String,
    pub status: String,
    pub notes: String,
    pub updated_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PortfolioSettings {
    pub cash_buffer_target_pct: f64,
    pub max_price_affordable: f64,
    pub max_single_stock_pct: f64,
    pub max_sector_pct: f64,
    pub usdidr_apbn_2027: f64,
    pub msci_deadline: NaiveDate,
}

impl Default for PortfolioSettings {
    fn default() -> Self {
        Self {
            cash_buffer_target_pct: 15.0,
            max_price_affordable: 5000.0,
            max_single_stock_pct: 40.0,
            max_sector_pct: 50.0,
            usdidr_apbn_2027: 17500.0,
            msci_deadline: NaiveDate::from_ymd_opt(2027, 6, 30).unwrap(),
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum TradeAction {
    Buy,
    Sell,
}

impl TradeAction {
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Buy => "BUY",
            Self::Sell => "SELL",
        }
    }

    pub fn parse(s: &str) -> Self {
        match s.trim().to_uppercase().as_str() {
            "SELL" => Self::Sell,
            _ => Self::Buy,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TradeRecord {
    pub id: Option<i64>,
    pub ticker: String,
    pub action: TradeAction,
    pub trade_date: NaiveDate,
    pub price: f64,
    pub lots: i64,
    pub fee_idr: f64,
    pub thesis_status_at_trade: ThesisStatus,
    pub decision_score: i32,
    pub reason_category: String,
    pub notes: String,
    pub override_warning: bool,
    pub client_request_id: Option<Uuid>,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum CashEntryType {
    Deposit,
    Withdraw,
    Dividend,
    BuySettlement,
    SellSettlement,
    Adjustment,
}

impl CashEntryType {
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Deposit => "DEPOSIT",
            Self::Withdraw => "WITHDRAW",
            Self::Dividend => "DIVIDEND",
            Self::BuySettlement => "BUY_SETTLEMENT",
            Self::SellSettlement => "SELL_SETTLEMENT",
            Self::Adjustment => "ADJUSTMENT",
        }
    }

    pub fn parse(s: &str) -> Self {
        match s.trim().to_uppercase().as_str() {
            "DEPOSIT" => Self::Deposit,
            "WITHDRAW" => Self::Withdraw,
            "DIVIDEND" => Self::Dividend,
            "BUY_SETTLEMENT" => Self::BuySettlement,
            "SELL_SETTLEMENT" => Self::SellSettlement,
            _ => Self::Adjustment,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CashEntry {
    pub id: Option<i64>,
    pub entry_date: NaiveDate,
    pub entry_type: CashEntryType,
    pub amount_idr: f64,
    pub ticker: Option<String>,
    pub notes: String,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DrawdownTag {
    pub id: Option<i64>,
    pub ticker: String,
    pub tagged_date: NaiveDate,
    pub drop_pct: f64,
    pub note: String,
    pub is_active: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ReviewEvent {
    pub id: i64,
    pub ticker: Option<String>,
    pub event_type: String, // "DIVIDEND" | "EARNINGS" | "RUPS" | "MACRO_MSCI"
    pub event_date: NaiveDate,
    pub title: String,
    pub is_completed: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CommodityMapping {
    pub ticker: String,
    pub commodity_symbol: String,
    pub impact_type: String, // "REVENUE_DRIVER" | "COST_DRIVER"
    pub notes: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CommodityPrice {
    pub symbol: String,
    pub price_date: NaiveDate,
    pub price: f64,
    pub unit: String,
    pub source: String,
}
