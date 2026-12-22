package dev.fiyya.stockengine.data.remote

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import dev.fiyya.stockengine.data.security.SecureConfigStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

interface StockEngineApi {
    @GET("api/v1/ping")
    suspend fun ping(): PingResponse

    @POST("api/v1/auth/login")
    suspend fun loginWithPassword(@Body body: PasswordLoginRequest): AuthTokenResponse

    @GET("api/v1/health")
    suspend fun getHealth(): HealthResponse

    @GET("api/v1/overview")
    suspend fun getOverview(): OverviewResponse

    @GET("api/v1/emitens")
    suspend fun listEmitens(@Query("q") q: String? = null): EmitenListResponse

    @GET("api/v1/emitens/{ticker}")
    suspend fun getEmitenDetail(@Path("ticker") ticker: String): EmitenDetailResponse

    @GET("api/v1/research/{ticker}/{lens}")
    suspend fun getResearchLens(
        @Path("ticker") ticker: String,
        @Path("lens") lens: String,
        @Query("refresh") refresh: Boolean? = null
    ): ResearchEnvelopeDto

    @POST("api/v1/verified")
    suspend fun postVerified(@Body body: VerifiedInputRequest): EmitenDetailResponse

    @GET("api/v1/screener")
    suspend fun getScreener(
        @Query("preset") preset: String? = null,
        @Query("min_div_yield") minDivYield: Double? = null,
        @Query("min_div_streak") minDivStreak: Int? = null,
        @Query("max_price") maxPrice: Double? = null,
        @Query("max_per") maxPer: Double? = null,
        @Query("max_pbv") maxPbv: Double? = null,
        @Query("min_roe") minRoe: Double? = null,
        @Query("max_der") maxDer: Double? = null,
        @Query("require_solid_cash") requireSolidCash: Boolean? = null,
        @Query("macro_cluster") macroCluster: String? = null,
        @Query("sector_gap_only") sectorGapOnly: Boolean? = null
    ): ScreenerResponse

    @POST("api/v1/watchlist")
    suspend fun addWatchlist(@Body body: WatchlistRequest): JsonElement

    @POST("api/v1/allocation/simulate")
    suspend fun simulateAllocation(@Body body: AllocationRequest): AllocationResponse

    @POST("api/v1/ledger/trades/evaluate")
    suspend fun evaluateTrade(@Body body: TradeRequest): TradeEvaluateResponse

    @POST("api/v1/ledger/trades")
    suspend fun createTrade(@Body body: TradeRequest): JsonElement

    @POST("api/v1/ledger/cash")
    suspend fun createCashEntry(@Body body: CashEntryRequest): JsonElement

    @POST("api/v1/ledger/reconcile")
    suspend fun reconcileRdn(@Body body: ReconcileRequest): JsonElement

    @POST("api/v1/portfolio/reset-initial")
    suspend fun resetInitialPortfolio(@Body body: ResetPortfolioRequest): JsonElement

    @POST("api/v1/macro/update")
    suspend fun updateMacro(@Body body: MacroUpdateRequest): JsonElement

    @GET("api/v1/calendar")
    suspend fun getCalendar(@Query("type") type: String? = null): CalendarResponse

    @PATCH("api/v1/events/{id}")
    suspend fun patchEvent(@Path("id") id: Long, @Body body: PatchEventRequest): JsonElement

    @GET("api/v1/audit/scores")
    suspend fun getAuditScores(): AuditScoresResponse

    @POST("api/v1/drawdown-tags")
    suspend fun createDrawdownTag(@Body body: DrawdownTagRequest): JsonElement

    @POST("api/v1/sync/run")
    suspend fun runSync(@Body body: SyncRunRequest): SyncJobDto

    @GET("api/v1/export")
    suspend fun exportBackup(): JsonElement
}

object ApiClientFactory {
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = true
        coerceInputValues = true
    }

    fun create(config: SecureConfigStore): StockEngineApi {
        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val token = config.bearerToken
                val req = chain.request().newBuilder()
                    .header("Authorization", "Bearer $token")
                    .build()
                chain.proceed(req)
            }
            .build()

        return Retrofit.Builder()
            .baseUrl(config.baseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(StockEngineApi::class.java)
    }
}
