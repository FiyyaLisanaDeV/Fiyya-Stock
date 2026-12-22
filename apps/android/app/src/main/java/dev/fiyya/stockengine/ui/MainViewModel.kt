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
import retrofit2.HttpException
import java.util.UUID

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val config = SecureConfigStore(app)
    private val cacheDb = ApiCacheDatabase.build(app)
    private val repo = StockRepository(cacheDb.apiCacheDao())
    private var api: StockEngineApi = ApiClientFactory.create(config)

    private val _darkTheme = MutableStateFlow(config.darkTheme)
    val darkTheme: StateFlow<Boolean> = _darkTheme.asStateFlow()

    private val _isLoggedIn = MutableStateFlow(config.isLoggedIn)
    val isLoggedIn: StateFlow<Boolean> = _isLoggedIn.asStateFlow()

    private val _signedInUsername = MutableStateFlow(config.signedInUsername)
    val signedInUsername: StateFlow<String?> = _signedInUsername.asStateFlow()

    private val _health = MutableStateFlow<UiDataState<HealthResponse>>(UiDataState.Loading)
    val health: StateFlow<UiDataState<HealthResponse>> = _health.asStateFlow()

    private val _overview = MutableStateFlow<UiDataState<OverviewResponse>>(UiDataState.Loading)
    val overview: StateFlow<UiDataState<OverviewResponse>> = _overview.asStateFlow()

    private val _emitens = MutableStateFlow<UiDataState<EmitenListResponse>>(UiDataState.Loading)
    val emitens: StateFlow<UiDataState<EmitenListResponse>> = _emitens.asStateFlow()

    private val _selectedDetail = MutableStateFlow<UiDataState<EmitenDetailResponse>>(UiDataState.Loading)
    val selectedDetail: StateFlow<UiDataState<EmitenDetailResponse>> = _selectedDetail.asStateFlow()

    // Keyed by "TICKER:lens" (e.g. "BMRI:brief")
    private val _researchLenses = MutableStateFlow<Map<String, UiDataState<ResearchEnvelopeDto>>>(emptyMap())
    val researchLenses: StateFlow<Map<String, UiDataState<ResearchEnvelopeDto>>> = _researchLenses.asStateFlow()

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

    var pendingTradeRequestId: String = UUID.randomUUID().toString()
        private set

    fun resetTradeRequestId() {
        pendingTradeRequestId = UUID.randomUUID().toString()
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun setDarkTheme(dark: Boolean) {
        config.darkTheme = dark
        _darkTheme.value = dark
    }

    fun updateServerUrl(url: String) {
        config.baseUrl = url
        api = ApiClientFactory.create(config)
        _toastMessage.value = "URL server diperbarui"
    }

    fun pingServer(url: String, onResult: (Boolean, String) -> Unit) = viewModelScope.launch {
        config.baseUrl = url
        api = ApiClientFactory.create(config)
        runCatching { api.ping() }
            .onSuccess { p -> onResult(true, "Server aktif (v${p.version})") }
            .onFailure { e -> onResult(false, "Tidak dapat menjangkau server: ${e.localizedMessage}") }
    }

    fun loginWithPassword(
        url: String,
        username: String,
        password: String,
        onError: (String) -> Unit
    ) = viewModelScope.launch {
        if (username.isBlank() || password.isBlank()) {
            onError("Username dan password wajib diisi.")
            return@launch
        }
        _isSubmitting.value = true
        config.baseUrl = url
        api = ApiClientFactory.create(config)
        runCatching { api.loginWithPassword(PasswordLoginRequest(username.trim(), password)) }
            .onSuccess { resp ->
                config.bearerToken = resp.accessToken
                config.signedInUsername = resp.username.ifBlank { username.trim() }
                api = ApiClientFactory.create(config)
                _signedInUsername.value = config.signedInUsername
                _isLoggedIn.value = true
                _toastMessage.value = "Selamat datang, ${config.signedInUsername}"
                refreshAll()
            }
            .onFailure { e ->
                val msg = if (e is HttpException && e.code() == 401) {
                    "Username atau password salah."
                } else {
                    "Gagal terhubung ke server: ${e.localizedMessage}"
                }
                onError(msg)
            }
        _isSubmitting.value = false
    }

    fun signOut(reason: String? = null) {
        config.clearSession()
        api = ApiClientFactory.create(config)
        _signedInUsername.value = null
        _isLoggedIn.value = false
        reason?.let { _toastMessage.value = it }
    }

    private fun <T> handleAuthGuard(state: UiDataState<T>): UiDataState<T> {
        if (state is UiDataState.Unauthorized) {
            signOut("Sesi berakhir. Silakan masuk kembali.")
        }
        return state
    }

    fun refreshAll() {
        if (!_isLoggedIn.value) return
        loadHealth()
        loadOverview()
        loadEmitens()
        loadScreener(preset = "BLUECHIP_FORTRESS")
        loadCalendar(type = "DIVIDEND")
        loadAudit()
    }

    fun loadHealth() = viewModelScope.launch {
        if (!_isLoggedIn.value) return@launch
        _health.value = handleAuthGuard(
            repo.fetchWithReadCache("health", HealthResponse.serializer()) { api.getHealth() }
        )
    }

    fun loadOverview() = viewModelScope.launch {
        if (!_isLoggedIn.value) return@launch
        _overview.value = handleAuthGuard(
            repo.fetchWithReadCache("overview", OverviewResponse.serializer()) { api.getOverview() }
        )
    }

    fun loadEmitens(query: String? = null) = viewModelScope.launch {
        if (!_isLoggedIn.value) return@launch
        val key = "emitens_${query.orEmpty()}"
        _emitens.value = handleAuthGuard(
            repo.fetchWithReadCache(key, EmitenListResponse.serializer()) { api.listEmitens(query) }
        )
    }

    fun loadEmitenDetail(ticker: String) = viewModelScope.launch {
        if (!_isLoggedIn.value) return@launch
        _selectedDetail.value = UiDataState.Loading
        _selectedDetail.value = handleAuthGuard(
            repo.fetchWithReadCache("detail_${ticker.uppercase()}", EmitenDetailResponse.serializer()) {
                api.getEmitenDetail(ticker.uppercase())
            }
        )
    }

    fun loadResearchLens(ticker: String, lens: String, forceRefresh: Boolean = false) = viewModelScope.launch {
        if (!_isLoggedIn.value) return@launch
        val t = ticker.trim().uppercase()
        val l = lens.trim().lowercase()
        val stateKey = "$t:$l"
        val current = _researchLenses.value[stateKey]
        if (!forceRefresh && current is UiDataState.Online) return@launch

        _researchLenses.value = _researchLenses.value + (stateKey to UiDataState.Loading)
        val result = handleAuthGuard(
            repo.fetchWithReadCache("research_${t}_${l}", ResearchEnvelopeDto.serializer()) {
                api.getResearchLens(t, l, if (forceRefresh) true else null)
            }
        )
        _researchLenses.value = _researchLenses.value + (stateKey to result)
    }

    fun loadScreener(
        preset: String? = null,
        sectorGapOnly: Boolean = false,
        macroCluster: String? = null
    ) = viewModelScope.launch {
        if (!_isLoggedIn.value) return@launch
        val key = "screener_${preset}_${sectorGapOnly}_${macroCluster}"
        _screener.value = handleAuthGuard(
            repo.fetchWithReadCache(key, ScreenerResponse.serializer()) {
                api.getScreener(preset = preset, sectorGapOnly = sectorGapOnly, macroCluster = macroCluster)
            }
        )
    }

    fun loadCalendar(type: String? = null) = viewModelScope.launch {
        if (!_isLoggedIn.value) return@launch
        val key = "calendar_${type ?: "ALL"}"
        _calendar.value = handleAuthGuard(
            repo.fetchWithReadCache(key, CalendarResponse.serializer()) { api.getCalendar(type) }
        )
    }

    fun loadAudit() = viewModelScope.launch {
        if (!_isLoggedIn.value) return@launch
        _audit.value = handleAuthGuard(
            repo.fetchWithReadCache("audit", AuditScoresResponse.serializer()) { api.getAuditScores() }
        )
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

    fun submitCashEntry(entryType: String, amountIdr: Double, ticker: String? = null, notes: String = "") =
        viewModelScope.launch {
            _isSubmitting.value = true
            runCatching { api.createCashEntry(CashEntryRequest(entryType, amountIdr, ticker, notes)) }
                .onSuccess {
                    _toastMessage.value = "Kas RDN diperbarui ($entryType)"
                    loadOverview()
                    loadCalendar("DIVIDEND")
                }
                .onFailure { _toastMessage.value = "Gagal simpan kas: ${it.localizedMessage}" }
            _isSubmitting.value = false
        }

    fun resetInitialPortfolio(cashBalanceIdr: Double, holdings: List<InitialHoldingInput>, onDone: () -> Unit) =
        viewModelScope.launch {
            _isSubmitting.value = true
            runCatching { api.resetInitialPortfolio(ResetPortfolioRequest(cashBalanceIdr, holdings)) }
                .onSuccess {
                    _toastMessage.value = "Portofolio awal Anda tersimpan!"
                    refreshAll()
                    onDone()
                }
                .onFailure { _toastMessage.value = "Gagal atur portofolio: ${it.localizedMessage}" }
            _isSubmitting.value = false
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
                _toastMessage.value = "Sync $scope dimulai (${job.jobId.take(10)}...)"
                loadHealth()
            }
            .onFailure { _toastMessage.value = "Gagal memulai sync: ${it.localizedMessage}" }
    }
}
