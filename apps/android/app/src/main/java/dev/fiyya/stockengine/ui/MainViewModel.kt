package dev.fiyya.stockengine.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.fiyya.stockengine.data.local.ApiCacheDatabase
import dev.fiyya.stockengine.data.remote.*
import dev.fiyya.stockengine.data.repository.StockRepository
import dev.fiyya.stockengine.data.repository.UiDataState
import dev.fiyya.stockengine.data.security.SecureConfigStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val config = SecureConfigStore(app)
    private val cacheDb = ApiCacheDatabase.build(app)
    private val repo = StockRepository(cacheDb.apiCacheDao())
    private var api: StockEngineApi = ApiClientFactory.create(config)

    private val _darkTheme = MutableStateFlow(config.darkTheme)
    val darkTheme: StateFlow<Boolean> = _darkTheme.asStateFlow()

    private val _signedInEmail = MutableStateFlow(config.signedInEmail)
    val signedInEmail: StateFlow<String?> = _signedInEmail.asStateFlow()

    private val _health = MutableStateFlow<UiDataState<HealthResponse>>(UiDataState.Loading)
    val health: StateFlow<UiDataState<HealthResponse>> = _health.asStateFlow()

    private val _overview = MutableStateFlow<UiDataState<OverviewResponse>>(UiDataState.Loading)
    val overview: StateFlow<UiDataState<OverviewResponse>> = _overview.asStateFlow()

    private val _emitens = MutableStateFlow<UiDataState<EmitenListResponse>>(UiDataState.Loading)
    val emitens: StateFlow<UiDataState<EmitenListResponse>> = _emitens.asStateFlow()

    private val _selectedDetail = MutableStateFlow<UiDataState<EmitenDetailResponse>>(UiDataState.Loading)
    val selectedDetail: StateFlow<UiDataState<EmitenDetailResponse>> = _selectedDetail.asStateFlow()

    private val _screener = MutableStateFlow<UiDataState<ScreenerResponse>>(UiDataState.Loading)
    val screener: StateFlow<UiDataState<ScreenerResponse>> = _screener.asStateFlow()

    private val _calendar = MutableStateFlow<UiDataState<CalendarResponse>>(UiDataState.Loading)
    val calendar: StateFlow<UiDataState<CalendarResponse>> = _calendar.asStateFlow()

    private val _audit = MutableStateFlow<UiDataState<AuditScoresResponse>>(UiDataState.Loading)
    val audit: StateFlow<UiDataState<AuditScoresResponse>> = _audit.asStateFlow()

    private val _allocation = MutableStateFlow<AllocationResponse?>(null)
    val allocation: StateFlow<AllocationResponse?> = _allocation.asStateFlow()

    private val _tradeEval = MutableStateFlow<TradeEvaluateResponse?>(null)
    val tradeEval: StateFlow<TradeEvaluateResponse?> = _tradeEval.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _isSubmitting = MutableStateFlow(false)
    val isSubmitting: StateFlow<Boolean> = _isSubmitting.asStateFlow()

    // Persistent client_request_id per Trade Gate session (prevents double-submit on retry — UAT-H3)
    var pendingTradeRequestId: String = UUID.randomUUID().toString()
        private set

    fun resetTradeRequestId() {
        pendingTradeRequestId = UUID.randomUUID().toString()
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun saveSettings(url: String, token: String, dark: Boolean, googleWebClientId: String = config.googleWebClientId) {
        config.baseUrl = url
        config.bearerToken = token
        config.darkTheme = dark
        config.googleWebClientId = googleWebClientId
        _darkTheme.value = dark
        api = ApiClientFactory.create(config)
        refreshAll()
    }

    fun loginWithGoogleIdToken(url: String, googleWebClientId: String, idToken: String, onResult: (String) -> Unit) =
        viewModelScope.launch {
            config.baseUrl = url
            config.googleWebClientId = googleWebClientId
            api = ApiClientFactory.create(config)
            runCatching { api.loginWithGoogle(GoogleLoginRequest(idToken)) }
                .onSuccess { resp ->
                    config.bearerToken = resp.accessToken
                    config.signedInEmail = resp.email
                    _signedInEmail.value = resp.email
                    api = ApiClientFactory.create(config)
                    val msg = "Login Google SSO berhasil: ${resp.email}"
                    _toastMessage.value = msg
                    onResult(msg)
                    refreshAll()
                }
                .onFailure { e ->
                    val msg = "Login Google gagal: ${e.localizedMessage}"
                    _toastMessage.value = msg
                    onResult(msg)
                }
        }

    fun signOut() {
        config.clearSession()
        _signedInEmail.value = null
        api = ApiClientFactory.create(config)
        _toastMessage.value = "Berhasil keluar dari sesi."
    }

    fun refreshAll() {
        loadHealth()
        loadOverview()
        loadEmitens()
        loadScreener(preset = "BLUECHIP_FORTRESS")
        loadCalendar(type = "DIVIDEND")
        loadAudit()
    }

    fun loadHealth() = viewModelScope.launch {
        _health.value = repo.fetchWithReadCache("health", HealthResponse.serializer()) {
            api.getHealth()
        }
    }

    fun loadOverview() = viewModelScope.launch {
        _overview.value = repo.fetchWithReadCache("overview", OverviewResponse.serializer()) {
            api.getOverview()
        }
    }

    fun loadEmitens(query: String? = null) = viewModelScope.launch {
        val key = "emitens_${query.orEmpty()}"
        _emitens.value = repo.fetchWithReadCache(key, EmitenListResponse.serializer()) {
            api.listEmitens(query)
        }
    }

    fun loadEmitenDetail(ticker: String) = viewModelScope.launch {
        _selectedDetail.value = UiDataState.Loading
        _selectedDetail.value = repo.fetchWithReadCache(
            "detail_${ticker.uppercase()}",
            EmitenDetailResponse.serializer()
        ) {
            api.getEmitenDetail(ticker.uppercase())
        }
    }

    fun loadScreener(
        preset: String? = null,
        sectorGapOnly: Boolean = false,
        macroCluster: String? = null
    ) = viewModelScope.launch {
        val key = "screener_${preset}_${sectorGapOnly}_${macroCluster}"
        _screener.value = repo.fetchWithReadCache(key, ScreenerResponse.serializer()) {
            api.getScreener(
                preset = preset,
                sectorGapOnly = sectorGapOnly,
                macroCluster = macroCluster
            )
        }
    }

    fun loadCalendar(type: String? = null) = viewModelScope.launch {
        val key = "calendar_${type ?: "ALL"}"
        _calendar.value = repo.fetchWithReadCache(key, CalendarResponse.serializer()) {
            api.getCalendar(type)
        }
    }

    fun loadAudit() = viewModelScope.launch {
        _audit.value = repo.fetchWithReadCache("audit", AuditScoresResponse.serializer()) {
            api.getAuditScores()
        }
    }

    fun submitVerified(req: VerifiedInputRequest) = viewModelScope.launch {
        _isSubmitting.value = true
        runCatching { api.postVerified(req) }
            .onSuccess { updated ->
                _selectedDetail.value = UiDataState.Online(updated)
                _toastMessage.value = "Data terverifikasi IDX tersimpan (${req.ticker})"
                loadOverview()
            }
            .onFailure { _toastMessage.value = "Gagal simpan: ${it.localizedMessage}" }
        _isSubmitting.value = false
    }

    fun submitMacroUpdate(req: MacroUpdateRequest) = viewModelScope.launch {
        _isSubmitting.value = true
        runCatching { api.updateMacro(req) }
            .onSuccess {
                _toastMessage.value = "Makro 10Y diperbarui & rezim dihitung ulang"
                loadOverview()
            }
            .onFailure { _toastMessage.value = "Gagal update makro: ${it.localizedMessage}" }
        _isSubmitting.value = false
    }

    fun simulateDeposit(depositIdr: Double, bufferPct: Double) = viewModelScope.launch {
        runCatching { api.simulateAllocation(AllocationRequest(depositIdr, bufferPct)) }
            .onSuccess { _allocation.value = it }
            .onFailure { _toastMessage.value = "Gagal simulasi: ${it.localizedMessage}" }
    }

    fun evaluateTrade(req: TradeRequest) = viewModelScope.launch {
        runCatching { api.evaluateTrade(req) }
            .onSuccess { _tradeEval.value = it }
            .onFailure { _toastMessage.value = "Gagal evaluasi trade: ${it.localizedMessage}" }
    }

    fun submitTrade(req: TradeRequest, onSuccess: () -> Unit) = viewModelScope.launch {
        if (_isSubmitting.value) return@launch
        _isSubmitting.value = true
        val idempotentReq = req.copy(clientRequestId = pendingTradeRequestId)
        runCatching { api.createTrade(idempotentReq) }
            .onSuccess {
                resetTradeRequestId()
                _tradeEval.value = null
                _toastMessage.value = "Transaksi tersimpan ke Event-Sourced Ledger"
                loadOverview()
                loadAudit()
                onSuccess()
            }
            .onFailure { _toastMessage.value = "Transaksi ditolak/gagal: ${it.localizedMessage}" }
        _isSubmitting.value = false
    }

    fun reconcileRdn(actualBalance: Double, notes: String) = viewModelScope.launch {
        runCatching { api.reconcileRdn(ReconcileRequest(actualBalance, notes)) }
            .onSuccess {
                _toastMessage.value = "Rekonsiliasi RDN tercatat (ADJUSTMENT)"
                loadOverview()
            }
            .onFailure { _toastMessage.value = "Gagal rekonsiliasi: ${it.localizedMessage}" }
    }

    fun addWatchlist(ticker: String) = viewModelScope.launch {
        runCatching { api.addWatchlist(WatchlistRequest(ticker)) }
            .onSuccess {
                _toastMessage.value = "$ticker ditambahkan ke Watchlist"
                loadEmitens()
            }
            .onFailure { _toastMessage.value = "Gagal tambah watchlist: ${it.localizedMessage}" }
    }

    fun toggleEventCompleted(id: Long, completed: Boolean, currentFilter: String?) = viewModelScope.launch {
        runCatching { api.patchEvent(id, PatchEventRequest(completed)) }
            .onSuccess { loadCalendar(currentFilter) }
            .onFailure { _toastMessage.value = "Gagal update event: ${it.localizedMessage}" }
    }

    fun tagNonFundamentalDrawdown(ticker: String, dropPct: Double, note: String) = viewModelScope.launch {
        runCatching { api.createDrawdownTag(DrawdownTagRequest(ticker, dropPct, note)) }
            .onSuccess {
                _toastMessage.value = "Label Non-Fundamental Drawdown (Indigo) tersimpan"
                loadOverview()
            }
            .onFailure { _toastMessage.value = "Gagal simpan tag: ${it.localizedMessage}" }
    }

    fun triggerManualSync(scope: String) = viewModelScope.launch {
        runCatching { api.runSync(SyncRunRequest(scope)) }
            .onSuccess { job ->
                _toastMessage.value = "Sync $scope dimulai (job: ${job.jobId.take(10)}...)"
                loadHealth()
            }
            .onFailure { _toastMessage.value = "Gagal memulai sync: ${it.localizedMessage}" }
    }

    fun testConnection(url: String, token: String, onResult: (String) -> Unit) = viewModelScope.launch {
        config.baseUrl = url
        config.bearerToken = token
        api = ApiClientFactory.create(config)
        runCatching { api.getHealth() }
            .onSuccess { h ->
                onResult("Terhubung! Server v${h.version} • SQLite ${h.sqlite.journalMode.uppercase()} (${h.sqlite.tableCount} tabel) • Mode ${h.syncMode}")
                refreshAll()
            }
            .onFailure { e -> onResult("Gagal terhubung: ${e.localizedMessage}") }
    }
}
