package dev.fiyya.stockengine.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class HealthResponse(
    val status: String = "unknown",
    val version: String = "",
    @SerialName("sync_mode") val syncMode: String = "STALE",
    val sqlite: SqliteHealth = SqliteHealth(),
    val sidecar: SidecarHealthDto = SidecarHealthDto(),
    @SerialName("last_sync_at") val lastSyncAt: String? = null,
    @SerialName("last_exit_code") val lastExitCode: Int? = null,
    @SerialName("recent_sync_logs") val recentSyncLogs: List<SyncLogDto> = emptyList()
)

@Serializable
data class SqliteHealth(
    @SerialName("journal_mode") val journalMode: String = "",
    @SerialName("table_count") val tableCount: Int = 0,
    val tables: Map<String, Long> = emptyMap()
)

@Serializable
data class SidecarHealthDto(
    @SerialName("bin_path") val binPath: String = "",
    val available: Boolean = false,
    val version: String? = null,
    @SerialName("mock_mode") val mockMode: Boolean = false,
    @SerialName("fixtures_available") val fixturesAvailable: Boolean = false
)

@Serializable
data class SyncLogDto(
    val id: Long = 0,
    @SerialName("job_id") val jobId: String = "",
    val tier: String = "",
    val ticker: String? = null,
    val status: String = "",
    @SerialName("exit_code") val exitCode: Int? = null,
    val message: String = "",
    @SerialName("started_at") val startedAt: String = ""
)

@Serializable
data class EmitenDto(
    val ticker: String,
    val name: String,
    val sector: String,
    @SerialName("macro_cluster_2027") val macroCluster2027: String,
    @SerialName("is_bank") val isBank: Boolean = false,
    val status: String = "SCREENER"
)

@Serializable
data class PositionDto(
    val ticker: String,
    @SerialName("macro_cluster") val macroCluster: String = "",
    @SerialName("total_lots") val totalLots: Long = 0,
    @SerialName("avg_price_idr") val avgPriceIdr: Double = 0.0,
    @SerialName("current_price_idr") val currentPriceIdr: Double = 0.0,
    @SerialName("market_value_idr") val marketValueIdr: Double = 0.0,
    @SerialName("unrealized_pnl_idr") val unrealizedPnlIdr: Double = 0.0,
    @SerialName("unrealized_pnl_pct") val unrealizedPnlPct: Double = 0.0,
    @SerialName("actual_weight_pct") val actualWeightPct: Double = 0.0,
    @SerialName("equity_weight_pct") val equityWeightPct: Double = 0.0,
    @SerialName("annual_dps_idr") val annualDpsIdr: Double? = null,
    @SerialName("est_annual_dividend_idr") val estAnnualDividendIdr: Double = 0.0,
    @SerialName("yield_on_cost_pct") val yieldOnCostPct: Double = 0.0
)

@Serializable
data class PortfolioSummaryDto(
    @SerialName("total_equity_idr") val totalEquityIdr: Double = 0.0,
    @SerialName("cash_balance_idr") val cashBalanceIdr: Double = 0.0,
    @SerialName("total_portfolio_idr") val totalPortfolioIdr: Double = 0.0,
    @SerialName("cash_buffer_pct") val cashBufferPct: Double = 0.0,
    @SerialName("total_cost_idr") val totalCostIdr: Double = 0.0,
    @SerialName("unrealized_pnl_idr") val unrealizedPnlIdr: Double = 0.0,
    @SerialName("est_annual_dividend_idr") val estAnnualDividendIdr: Double = 0.0,
    @SerialName("portfolio_yoc_pct") val portfolioYocPct: Double = 0.0,
    val positions: List<PositionDto> = emptyList(),
    @SerialName("sector_weights_pct") val sectorWeightsPct: Map<String, Double> = emptyMap()
)

@Serializable
data class BehavioralAuditDto(
    @SerialName("baseline_2026_buy_score") val baseline2026BuyScore: Int = 78,
    @SerialName("baseline_2026_sell_score") val baseline2026SellScore: Int = 51,
    @SerialName("target_2027_sell_score") val target2027SellScore: Int = 75,
    @SerialName("current_avg_buy_score") val currentAvgBuyScore: Double? = null,
    @SerialName("current_avg_sell_score") val currentAvgSellScore: Double? = null,
    @SerialName("total_buy_trades") val totalBuyTrades: Int = 0,
    @SerialName("total_sell_trades") val totalSellTrades: Int = 0,
    @SerialName("override_count") val overrideCount: Int = 0
)

@Serializable
data class MacroBenchmarkDto(
    @SerialName("record_date") val recordDate: String = "",
    @SerialName("ust_10y") val ust10y: Double? = null,
    @SerialName("ust_2y") val ust2y: Double? = null,
    @SerialName("cds_5y") val cds5y: Double? = null,
    @SerialName("cds_10y") val cds10y: Double? = null,
    @SerialName("id_10y") val id10y: Double? = null,
    @SerialName("bi_rate") val biRate: Double? = null,
    @SerialName("fed_rate") val fedRate: Double? = null,
    val usdidr: Double? = null,
    val source: String = "",
    @SerialName("is_stale") val isStale: Boolean = false
)

@Serializable
data class MacroRegimeDto(
    val regime: String = "NEUTRAL",
    @SerialName("recommended_cash_buffer_pct") val recommendedCashBufferPct: Double = 15.0,
    val rationale: String = ""
)

@Serializable
data class BuyScoreDto(
    @SerialName("total_score") val totalScore: Int = 0,
    val category: String = "WEAK",
    @SerialName("strategy_drift_warning") val strategyDriftWarning: Boolean = false,
    @SerialName("dividend_yield_spread_pct") val dividendYieldSpreadPct: Double? = null,
    @SerialName("earnings_yield_spread_pct") val earningsYieldSpreadPct: Double? = null,
    @SerialName("missing_fields") val missingFields: List<String> = emptyList(),
    @SerialName("needs_manual_verification") val needsManualVerification: Boolean = false
)

@Serializable
data class RuleEvalDto(
    val field: String,
    val label: String,
    val op: String,
    val threshold: Double,
    val actual: Double? = null,
    val state: String
)

@Serializable
data class DrawdownTagDto(
    val id: Long? = null,
    val ticker: String = "",
    @SerialName("tagged_date") val taggedDate: String = "",
    @SerialName("drop_pct") val dropPct: Double = 0.0,
    val note: String = ""
)

@Serializable
data class ThesisEvalDto(
    val status: String = "WATCH",
    @SerialName("is_stale_thesis") val isStaleThesis: Boolean = false,
    @SerialName("days_since_snapshot") val daysSinceSnapshot: Long = 0,
    @SerialName("non_fundamental_drawdown_detected") val nonFundamentalDrawdownDetected: Boolean = false,
    @SerialName("drawdown_10d_pct") val drawdown10dPct: Double? = null,
    @SerialName("active_drawdown_tag") val activeDrawdownTag: DrawdownTagDto? = null,
    @SerialName("buy_rule_checks") val buyRuleChecks: List<RuleEvalDto> = emptyList(),
    @SerialName("review_rule_checks") val reviewRuleChecks: List<RuleEvalDto> = emptyList(),
    @SerialName("triggered_reasons") val triggeredReasons: List<String> = emptyList()
)

@Serializable
data class FinancialSnapshotDto(
    val period: String = "",
    @SerialName("period_type") val periodType: String = "",
    @SerialName("period_end_date") val periodEndDate: String = "",
    val source: String = "idx_auto",
    val revenue: Double? = null,
    @SerialName("net_income") val netIncome: Double? = null,
    @SerialName("core_net_income") val coreNetIncome: Double? = null,
    @SerialName("net_income_yoy_pct") val netIncomeYoyPct: Double? = null,
    val roe: Double? = null,
    val ocf: Double? = null,
    val fcf: Double? = null,
    val dps: Double? = null,
    @SerialName("payout_ratio") val payoutRatio: Double? = null,
    val per: Double? = null,
    val pbv: Double? = null,
    @SerialName("div_yield") val divYield: Double? = null,
    val npl: Double? = null,
    val car: Double? = null,
    val nim: Double? = null,
    val der: Double? = null
)

@Serializable
data class ContinuityDto(
    @SerialName("profit_streak_years") val profitStreakYears: Int = 0,
    @SerialName("div_streak_years") val divStreakYears: Int = 0,
    @SerialName("eps_cagr_5y") val epsCagr5y: Double? = null,
    @SerialName("roe_std_5y") val roeStd5y: Double? = null,
    @SerialName("ocf_to_ni_avg_3y") val ocfToNiAvg3y: Double? = null,
    @SerialName("continuity_score") val continuityScore: Int = 0
)

@Serializable
data class TechnicalDto(
    @SerialName("calc_date") val calcDate: String = "",
    @SerialName("close_price") val closePrice: Double = 0.0,
    val ma5: Double? = null,
    val ma10: Double? = null,
    val ma20: Double? = null,
    val ma50: Double? = null,
    val ma100: Double? = null,
    val ma200: Double? = null,
    val ema5: Double? = null,
    val ema10: Double? = null,
    val ema20: Double? = null,
    val ema50: Double? = null,
    val ema100: Double? = null,
    val ema200: Double? = null,
    @SerialName("trend_regime") val trendRegime: String = "INSUFFICIENT_DATA",
    @SerialName("cross_signal") val crossSignal: String = "NONE",
    @SerialName("dist_ma200_pct") val distMa200Pct: Double? = null,
    @SerialName("dist_ema50_pct") val distEma50Pct: Double? = null
)

@Serializable
data class OhlcvDto(
    @SerialName("trade_date") val tradeDate: String = "",
    val open: Double = 0.0,
    val high: Double = 0.0,
    val low: Double = 0.0,
    val close: Double = 0.0,
    val volume: Long = 0
)

@Serializable
data class SeasonalityStatDto(
    val dimension: String = "",
    @SerialName("period_index") val periodIndex: Int = 1,
    @SerialName("avg_value") val avgValue: Double = 0.0,
    @SerialName("win_rate") val winRate: Double = 0.0,
    @SerialName("sample_years") val sampleYears: Int = 0
)

@Serializable
data class SeasonalityReportDto(
    @SerialName("sample_years") val sampleYears: Int = 0,
    @SerialName("insufficient_history") val insufficientHistory: Boolean = true,
    @SerialName("monthly_returns") val monthlyReturns: List<SeasonalityStatDto> = emptyList()
)

@Serializable
data class ThesisCardDto(
    val emiten: EmitenDto,
    val price: Double? = null,
    val position: PositionDto? = null,
    @SerialName("latest_financial") val latestFinancial: FinancialSnapshotDto? = null,
    @SerialName("buy_score") val buyScore: BuyScoreDto? = null,
    @SerialName("thesis_evaluation") val thesisEvaluation: ThesisEvalDto? = null
)

@Serializable
data class ActionQueueItemDto(
    val type: String = "",
    val ticker: String? = null,
    val title: String = "",
    @SerialName("action_label") val actionLabel: String = ""
)

@Serializable
data class NextDividendEventDto(
    val id: Long = 0,
    val ticker: String? = null,
    @SerialName("event_date") val eventDate: String = "",
    @SerialName("days_until") val daysUntil: Long = 0,
    val title: String = "",
    @SerialName("owned_lots") val ownedLots: Long = 0,
    @SerialName("est_dividend_payout_idr") val estDividendPayoutIdr: Double? = null
)

@Serializable
data class OverviewResponse(
    @SerialName("as_of_date") val asOfDate: String = "",
    val portfolio: PortfolioSummaryDto = PortfolioSummaryDto(),
    val audit: BehavioralAuditDto = BehavioralAuditDto(),
    @SerialName("macro_latest") val macroLatest: MacroBenchmarkDto? = null,
    @SerialName("macro_regime") val macroRegime: MacroRegimeDto = MacroRegimeDto(),
    @SerialName("next_dividend_event") val nextDividendEvent: NextDividendEventDto? = null,
    @SerialName("thesis_cards") val thesisCards: List<ThesisCardDto> = emptyList(),
    @SerialName("action_queue") val actionQueue: List<ActionQueueItemDto> = emptyList()
)

@Serializable
data class EmitenListItemDto(
    val emiten: EmitenDto,
    val price: Double? = null
)

@Serializable
data class EmitenListResponse(
    val items: List<EmitenListItemDto> = emptyList()
)

@Serializable
data class EmitenDetailResponse(
    val emiten: EmitenDto,
    val price: Double? = null,
    @SerialName("id_10y_pct") val id10yPct: Double = 6.85,
    val position: PositionDto? = null,
    @SerialName("thesis_evaluation") val thesisEvaluation: ThesisEvalDto? = null,
    @SerialName("buy_score") val buyScore: BuyScoreDto? = null,
    @SerialName("effective_financial") val effectiveFinancial: FinancialSnapshotDto? = null,
    @SerialName("financial_history") val financialHistory: List<FinancialSnapshotDto> = emptyList(),
    val continuity: ContinuityDto? = null,
    val seasonality: SeasonalityReportDto? = null,
    val ohlcv: List<OhlcvDto> = emptyList(),
    @SerialName("technical_latest") val technicalLatest: TechnicalDto? = null
)

@Serializable
data class ScreenerItemDto(
    val emiten: EmitenDto,
    val price: Double? = null,
    @SerialName("buy_score") val buyScore: BuyScoreDto,
    val financial: FinancialSnapshotDto,
    val continuity: ContinuityDto? = null,
    @SerialName("fills_sector_gap") val fillsSectorGap: Boolean = false
)

@Serializable
data class ScreenerResponse(
    @SerialName("missing_sector_clusters") val missingSectorClusters: List<String> = emptyList(),
    val total: Int = 0,
    val items: List<ScreenerItemDto> = emptyList()
)

@Serializable
data class CalendarEventDto(
    val id: Long,
    val ticker: String? = null,
    @SerialName("event_type") val eventType: String = "",
    @SerialName("event_date") val eventDate: String = "",
    @SerialName("days_until") val daysUntil: Long = 0,
    val title: String = "",
    @SerialName("is_completed") val isCompleted: Boolean = false,
    @SerialName("owned_lots") val ownedLots: Long = 0,
    @SerialName("annual_dps_idr") val annualDpsIdr: Double? = null,
    @SerialName("est_dividend_payout_idr") val estDividendPayoutIdr: Double? = null
)

@Serializable
data class CalendarResponse(
    @SerialName("as_of_date") val asOfDate: String = "",
    val items: List<CalendarEventDto> = emptyList()
)

@Serializable
data class AllocationRequest(
    @SerialName("deposit_idr") val depositIdr: Double,
    @SerialName("cash_buffer_target_pct") val cashBufferTargetPct: Double
)

@Serializable
data class LotAllocationDto(
    val ticker: String,
    @SerialName("current_weight_pct") val currentWeightPct: Double,
    @SerialName("target_weight_pct") val targetWeightPct: Double,
    @SerialName("recommended_lots") val recommendedLots: Long,
    @SerialName("est_cost_idr") val estCostIdr: Double,
    @SerialName("price_used_idr") val priceUsedIdr: Double
)

@Serializable
data class AllocationResponse(
    @SerialName("deposit_idr") val depositIdr: Double = 0.0,
    @SerialName("reserved_cash_buffer_idr") val reservedCashBufferIdr: Double = 0.0,
    @SerialName("investable_idr") val investableIdr: Double = 0.0,
    @SerialName("total_allocated_idr") val totalAllocatedIdr: Double = 0.0,
    @SerialName("leftover_cash_idr") val leftoverCashIdr: Double = 0.0,
    val recommendations: List<LotAllocationDto> = emptyList()
)

@Serializable
data class TradeRequest(
    val ticker: String,
    val action: String, // "BUY" | "SELL"
    val price: Double,
    val lots: Long,
    @SerialName("fee_idr") val feeIdr: Double? = null,
    @SerialName("reason_category") val reasonCategory: String,
    val notes: String = "",
    @SerialName("override_warning") val overrideWarning: Boolean = false,
    @SerialName("client_request_id") val clientRequestId: String? = null
)

@Serializable
data class GuardrailResultDto(
    val severity: String = "ALIGNED",
    @SerialName("can_submit") val canSubmit: Boolean = true,
    @SerialName("requires_override") val requiresOverride: Boolean = false,
    @SerialName("decision_score") val decisionScore: Int = 75,
    @SerialName("default_fee_idr") val defaultFeeIdr: Double = 0.0,
    @SerialName("suggested_max_sell_lots") val suggestedMaxSellLots: Long? = null,
    @SerialName("est_lost_annual_dividend_idr") val estLostAnnualDividendIdr: Double? = null,
    val warnings: List<String> = emptyList()
)

@Serializable
data class TradeEvaluateResponse(
    @SerialName("buy_score") val buyScore: Int = 0,
    @SerialName("thesis_status") val thesisStatus: String = "WATCH",
    @SerialName("current_owned_lots") val currentOwnedLots: Long = 0,
    val guardrail: GuardrailResultDto = GuardrailResultDto()
)

@Serializable
data class VerifiedInputRequest(
    val ticker: String,
    val period: String,
    @SerialName("period_type") val periodType: String = "QUARTERLY",
    @SerialName("period_end_date") val periodEndDate: String,
    val roe: Double? = null,
    val npl: Double? = null,
    val car: Double? = null,
    val nim: Double? = null,
    val der: Double? = null,
    val fcf: Double? = null,
    val dps: Double? = null,
    @SerialName("core_net_income") val coreNetIncome: Double? = null
)

@Serializable
data class MacroUpdateRequest(
    @SerialName("id_10y") val id10y: Double? = null,
    @SerialName("ust_10y") val ust10y: Double? = null,
    @SerialName("ust_2y") val ust2y: Double? = null,
    @SerialName("cds_5y") val cds5y: Double? = null,
    @SerialName("cds_10y") val cds10y: Double? = null,
    @SerialName("bi_rate") val biRate: Double? = null,
    val usdidr: Double? = null
)

@Serializable
data class DrawdownTagRequest(
    val ticker: String,
    @SerialName("drop_pct") val dropPct: Double,
    val note: String
)

@Serializable
data class ReconcileRequest(
    @SerialName("actual_rdn_balance_idr") val actualRdnBalanceIdr: Double,
    val notes: String = "Rekonsiliasi saldo RDN"
)

@Serializable
data class PatchEventRequest(
    @SerialName("is_completed") val isCompleted: Boolean
)

@Serializable
data class SyncRunRequest(
    val scope: String = "ALL"
)

@Serializable
data class SyncJobDto(
    @SerialName("job_id") val jobId: String = "",
    val scope: String = "",
    val status: String = "",
    val processed: Int = 0,
    val total: Int = 0,
    val warnings: List<String> = emptyList()
)

@Serializable
data class WatchlistRequest(
    val ticker: String
)

@Serializable
data class AuditScoresResponse(
    val summary: BehavioralAuditDto = BehavioralAuditDto()
)

@Serializable
data class PingResponse(
    val status: String = "ok",
    val service: String = "stock-engine",
    val version: String = ""
)

@Serializable
data class PasswordLoginRequest(
    val username: String,
    val password: String
)

@Serializable
data class AuthTokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("token_type") val tokenType: String = "Bearer",
    @SerialName("expires_in") val expiresIn: Long = 0,
    val username: String = ""
)

@Serializable
data class CashEntryRequest(
    @SerialName("entry_type") val entryType: String,
    @SerialName("amount_idr") val amountIdr: Double,
    val ticker: String? = null,
    val notes: String = ""
)

@Serializable
data class InitialHoldingInput(
    val ticker: String,
    val lots: Long,
    @SerialName("avg_price_idr") val avgPriceIdr: Double
)

@Serializable
data class ResetPortfolioRequest(
    @SerialName("cash_balance_idr") val cashBalanceIdr: Double,
    val holdings: List<InitialHoldingInput>
)

// ==================== Universal Research Terminal (v4.3) ====================

@Serializable
data class ResearchEnvelopeDto(
    val ticker: String = "",
    val lens: String = "",
    val provider: String = "",
    @SerialName("fetched_at") val fetchedAt: String = "",
    val cached: Boolean = false,
    val stale: Boolean = false,
    @SerialName("exit_code") val exitCode: Int = 0,
    val warnings: List<String> = emptyList(),
    @SerialName("in_portfolio") val inPortfolio: Boolean = false,
    @SerialName("owned_lots") val ownedLots: Long = 0,
    val data: kotlinx.serialization.json.JsonObject? = null
)

@Serializable
data class ResearchQuoteData(
    val symbol: String = "",
    val name: String = "",
    val price: Double? = null,
    val change: Double? = null,
    @SerialName("change_pct") val changePct: Double? = null,
    @SerialName("previous_close") val previousClose: Double? = null,
    val open: Double? = null,
    @SerialName("day_high") val dayHigh: Double? = null,
    @SerialName("day_low") val dayLow: Double? = null,
    val volume: Long? = null,
    @SerialName("market_cap") val marketCap: Double? = null,
    @SerialName("week52_high") val week52High: Double? = null,
    @SerialName("week52_low") val week52Low: Double? = null
)

@Serializable
data class ResearchValuationMetrics(
    @SerialName("pe_trailing") val peTrailing: Double? = null,
    @SerialName("pe_forward") val peForward: Double? = null,
    val peg: Double? = null,
    @SerialName("price_to_book") val priceToBook: Double? = null,
    @SerialName("price_to_sales") val priceToSales: Double? = null,
    @SerialName("ev_to_ebitda") val evToEbitda: Double? = null,
    @SerialName("ev_to_revenue") val evToRevenue: Double? = null
)

@Serializable
data class ResearchProfitabilityMetrics(
    val roe: Double? = null,
    val roa: Double? = null,
    @SerialName("gross_margin") val grossMargin: Double? = null,
    @SerialName("operating_margin") val operatingMargin: Double? = null,
    @SerialName("net_margin") val netMargin: Double? = null,
    @SerialName("ebitda_margin") val ebitdaMargin: Double? = null
)

@Serializable
data class ResearchHealthMetrics(
    @SerialName("debt_to_equity") val debtToEquity: Double? = null,
    @SerialName("current_ratio") val currentRatio: Double? = null,
    @SerialName("quick_ratio") val quickRatio: Double? = null,
    @SerialName("cash_per_share") val cashPerShare: Double? = null
)

@Serializable
data class ResearchGrowthMetrics(
    @SerialName("revenue_growth") val revenueGrowth: Double? = null,
    @SerialName("earnings_growth") val earningsGrowth: Double? = null,
    @SerialName("revenue_cagr_5y") val revenueCagr5y: Double? = null,
    @SerialName("eps_growth_3y") val epsGrowth3y: Double? = null
)

@Serializable
data class ResearchDividendMetrics(
    @SerialName("yield_pct") val yieldPct: Double? = null,
    @SerialName("payout_ratio") val payoutRatio: Double? = null,
    @SerialName("annual_rate") val annualRate: Double? = null
)

@Serializable
data class ResearchPerShareMetrics(
    @SerialName("eps_ttm") val epsTtm: Double? = null,
    @SerialName("book_value") val bookValue: Double? = null,
    @SerialName("revenue_per_share") val revenuePerShare: Double? = null
)

@Serializable
data class ResearchAnalystData(
    val recommendation: String? = null,
    @SerialName("target_mean") val targetMean: Double? = null,
    @SerialName("target_high") val targetHigh: Double? = null,
    @SerialName("target_low") val targetLow: Double? = null,
    val analysts: Int? = null
)

@Serializable
data class ResearchVerdictData(
    val label: String = "",
    val score: Double? = null,
    val reasons: List<String> = emptyList(),
    @SerialName("inputs_available") val inputsAvailable: Int? = null
)

@Serializable
data class ResearchFundamentalsData(
    val symbol: String = "",
    val name: String = "",
    val sector: String? = null,
    val industry: String? = null,
    val price: Double? = null,
    @SerialName("market_cap") val marketCap: Double? = null,
    val valuation: ResearchValuationMetrics? = null,
    val profitability: ResearchProfitabilityMetrics? = null,
    val health: ResearchHealthMetrics? = null,
    val growth: ResearchGrowthMetrics? = null,
    val dividend: ResearchDividendMetrics? = null,
    @SerialName("per_share") val perShare: ResearchPerShareMetrics? = null,
    val analyst: ResearchAnalystData? = null,
    val verdict: ResearchVerdictData? = null
)

@Serializable
data class ResearchNewsItem(
    val title: String = "",
    val url: String = "",
    val source: String = "",
    val published: String = "",
    val summary: String? = null,
    val scope: String? = null,
    val sentiment: String? = null
)

@Serializable
data class ResearchNewsSummary(
    @SerialName("company_matches") val companyMatches: Int = 0,
    val sentiment: String? = null,
    val score: Double? = null,
    val headlines: List<ResearchNewsItem> = emptyList()
)

@Serializable
data class ResearchBriefData(
    val symbol: String = "",
    val name: String = "",
    @SerialName("generated_at") val generatedAt: String = "",
    @SerialName("key_points") val keyPoints: List<String> = emptyList(),
    val quote: ResearchQuoteData? = null,
    val fundamentals: ResearchFundamentalsData? = null,
    val news: ResearchNewsSummary? = null
)

@Serializable
data class ResearchReadingData(
    val label: String = "",
    val score: Double? = null,
    @SerialName("inputs_available") val inputsAvailable: Int? = null,
    val rules: List<String> = emptyList(),
    val notes: List<String> = emptyList()
)

@Serializable
data class ResearchValuationLens(
    val price: Double? = null,
    @SerialName("pe_trailing") val peTrailing: Double? = null,
    @SerialName("pe_forward") val peForward: Double? = null,
    val peg: Double? = null,
    @SerialName("price_to_book") val priceToBook: Double? = null,
    @SerialName("price_to_sales") val priceToSales: Double? = null,
    @SerialName("ev_to_ebitda") val evToEbitda: Double? = null,
    @SerialName("ev_to_revenue") val evToRevenue: Double? = null,
    val reading: ResearchReadingData? = null
)

@Serializable
data class ResearchGrowthLens(
    @SerialName("revenue_growth_pct") val revenueGrowthPct: Double? = null,
    @SerialName("earnings_growth_pct") val earningsGrowthPct: Double? = null,
    @SerialName("revenue_cagr_5y_pct") val revenueCagr5yPct: Double? = null,
    @SerialName("eps_growth_3y_pct") val epsGrowth3yPct: Double? = null,
    @SerialName("eps_ttm") val epsTtm: Double? = null,
    val reading: ResearchReadingData? = null
)

@Serializable
data class ResearchRiskLens(
    @SerialName("debt_to_equity") val debtToEquity: Double? = null,
    @SerialName("current_ratio") val currentRatio: Double? = null,
    @SerialName("quick_ratio") val quickRatio: Double? = null,
    @SerialName("net_margin_pct") val netMarginPct: Double? = null,
    @SerialName("eps_ttm") val epsTtm: Double? = null,
    val reading: ResearchReadingData? = null
)

@Serializable
data class ResearchInsightItem(
    val category: String = "",
    val name: String = "",
    val statement: String = "",
    @SerialName("short_statement") val shortStatement: String = "",
    val status: String = "",
    val criteria: String? = null,
    val value: Double? = null,
    @SerialName("benchmark_value") val benchmarkValue: Double? = null
)

@Serializable
data class ResearchInsightsLens(
    val good: Int = 0,
    val bad: Int = 0,
    val neutral: Int = 0,
    @SerialName("not_rated") val notRated: Int = 0,
    val peers: List<String> = emptyList(),
    val insights: List<ResearchInsightItem> = emptyList()
)

@Serializable
data class ResearchNewsLens(
    @SerialName("company_matches") val companyMatches: Int = 0,
    val scanned: Int = 0,
    val items: List<ResearchNewsItem> = emptyList()
)

@Serializable
data class ResearchSentimentLens(
    val label: String = "",
    val score: Double? = null,
    val positive: Int = 0,
    val negative: Int = 0,
    val neutral: Int = 0,
    @SerialName("top_positive_terms") val topPositiveTerms: List<String> = emptyList(),
    @SerialName("top_negative_terms") val topNegativeTerms: List<String> = emptyList(),
    val headlines: List<ResearchNewsItem> = emptyList()
)
