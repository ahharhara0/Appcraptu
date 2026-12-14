package com.example.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.os.PowerManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.alerts.SentinelNotificationManager
import com.example.alerts.SharedPrefsAlertHistoryStore
import com.example.alerts.SmartAlertCoordinator
import com.example.data.ai.GeminiAnalyst
import com.example.data.ai.GeminiQuotaGate
import com.example.data.ai.LocalAnalyst
import com.example.data.ai.PromptSanitizer
import com.example.data.ai.ResilientAiAnalystService
import com.example.data.local.CreatorEntity
import com.example.data.local.PaperTradeEntity
import com.example.data.local.PaperTradeStatus
import com.example.data.local.SecureSecretsStore
import com.example.data.local.SentinelDatabase
import com.example.data.local.SentinelPreferences
import com.example.data.local.SocialPostEntity
import com.example.data.local.SuspicionEvent
import com.example.data.local.TrackedCall
import com.example.data.local.TradeSignalEntity
import com.example.data.remote.WebSocketConnectionState
import com.example.data.repository.BinanceApiConnectionStatus
import com.example.data.repository.SentinelRepository
import com.example.domain.model.CalibrationProfileSummary
import com.example.domain.model.ChartAnalysisResult
import com.example.domain.model.ChatMessage
import com.example.domain.model.DeepAnalysisResult
import com.example.domain.model.FeedSourceMode
import com.example.domain.model.GeminiQuotaStatus
import com.example.domain.model.GlobalMacroSnapshot
import com.example.domain.model.HyperliquidWhaleSummary
import com.example.domain.model.MarketTick
import com.example.domain.model.MomentumCandidate
import com.example.domain.model.NeuralTrainingStatus
import com.example.domain.model.PaperTradeSummary
import com.example.domain.model.RiskSettings
import com.example.domain.model.SignalStatus
import com.example.domain.model.SniperOpportunity
import com.example.domain.model.SourceId
import com.example.domain.model.SourceRuntimeStatus
import com.example.domain.model.SourcesConfig
import com.example.domain.model.SystemHealthSnapshot
import com.example.engine.SentinelDatabaseSizeHelper
import com.example.security.SecretRedactor
import com.example.service.SentinelMonitorService
import com.example.worker.SignalVerifierWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

sealed interface AiPanelState<out T> {
    data object Idle : AiPanelState<Nothing>
    data object Loading : AiPanelState<Nothing>
    data class Success<T>(val data: T) : AiPanelState<T>
    data class Error(val message: String) : AiPanelState<Nothing>
}

class SentinelViewModel(application: Application) : AndroidViewModel(application) {

    private val db = SentinelDatabase.getInstance(application)
    private val prefs = SentinelPreferences(application)
    private val secretsStore = SecureSecretsStore(application)
    private val alertHistoryStore = SharedPrefsAlertHistoryStore(application)
    private val alertCoordinator = SmartAlertCoordinator(alertHistoryStore)

    private val aiAnalystService = ResilientAiAnalystService(
        geminiAnalyst = GeminiAnalyst(),
        localAnalyst = LocalAnalyst(),
        quotaGate = object : GeminiQuotaGate {
            override suspend fun tryConsumeQuota(nowMs: Long): Boolean =
                prefs.tryConsumeGeminiQuota(nowMs)
        }
    )

    private val repository = SentinelRepository(
        postDao = db.socialPostDao(),
        signalDao = db.tradeSignalDao(),
        trackedCallDao = db.trackedCallDao(),
        creatorDao = db.creatorDao(),
        suspicionEventDao = db.suspicionEventDao(),
        paperTradeDao = db.paperTradeDao(),
        scanRunDao = db.scanRunDao(),
        moverResultDao = db.moverResultDao(),
        dailyCandleCacheDao = db.dailyCandleCacheDao(),
        preferences = prefs,
        secretsStore = secretsStore,
        aiAnalyst = aiAnalystService,
        alertCoordinator = alertCoordinator
    )

    val settings: StateFlow<RiskSettings> = repository.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        RiskSettings()
    )

    val geminiQuota: StateFlow<GeminiQuotaStatus> = repository.geminiQuotaFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        GeminiQuotaStatus()
    )

    val posts: StateFlow<List<SocialPostEntity>> = repository.allPosts.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val signals: StateFlow<List<TradeSignalEntity>> = repository.allSignals.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val trackedCalls: StateFlow<List<TrackedCall>> = repository.allTrackedCalls.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val paperTrades: StateFlow<List<PaperTradeEntity>> = repository.allPaperTrades.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val paperSummary: StateFlow<PaperTradeSummary> = repository.allPaperTrades
        .map { trades -> computePaperSummary(trades) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PaperTradeSummary())

    val creators: StateFlow<List<CreatorEntity>> = repository.allCreators.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val suspicionEvents: StateFlow<List<SuspicionEvent>> = repository.allSuspicionEvents.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val latestMoversRun: StateFlow<com.example.data.local.ScanRunEntity?> =
        (repository.latestMoversRun ?: flowOf(null))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val moverResults: StateFlow<List<com.example.data.local.MoverResultEntity>> =
        latestMoversRun
            .flatMapLatest { run ->
                if (run == null) {
                    flowOf(emptyList())
                } else {
                    repository.observeMoverResults(run.id) ?: flowOf(emptyList())
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isMoversScanning = MutableStateFlow(false)
    val isMoversScanning: StateFlow<Boolean> = _isMoversScanning.asStateFlow()
    private var moversScanJob: kotlinx.coroutines.Job? = null

    // SQLite LIMIT / OFFSET Paging state for log tables
    private val _pagedCalls = MutableStateFlow<List<TrackedCall>>(emptyList())
    val pagedCalls: StateFlow<List<TrackedCall>> = _pagedCalls.asStateFlow()

    private val _callsTotalCount = MutableStateFlow(0)
    val callsTotalCount: StateFlow<Int> = _callsTotalCount.asStateFlow()

    private val _pagedPaperTrades = MutableStateFlow<List<PaperTradeEntity>>(emptyList())
    val pagedPaperTrades: StateFlow<List<PaperTradeEntity>> = _pagedPaperTrades.asStateFlow()

    private val _paperTradesTotalCount = MutableStateFlow(0)
    val paperTradesTotalCount: StateFlow<Int> = _paperTradesTotalCount.asStateFlow()

    private val _pagedEvents = MutableStateFlow<List<SuspicionEvent>>(emptyList())
    val pagedEvents: StateFlow<List<SuspicionEvent>> = _pagedEvents.asStateFlow()

    private val _eventsTotalCount = MutableStateFlow(0)
    val eventsTotalCount: StateFlow<Int> = _eventsTotalCount.asStateFlow()

    val binanceStatus: StateFlow<BinanceApiConnectionStatus> = repository.binanceStatus
    val binanceLatencyMs: StateFlow<Long> = repository.binanceLatencyMs
    val webSocketState: StateFlow<WebSocketConnectionState> = repository.webSocketState
    val lastScanMs: StateFlow<Long> = repository.lastScanTimestampMs
    val lastBackgroundScanMs: StateFlow<Long> = repository.lastBackgroundScanMsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        0L
    )
    val sourcesConfig: StateFlow<SourcesConfig> = repository.sourcesConfig
    val sourceStatuses: StateFlow<Map<SourceId, SourceRuntimeStatus>> = repository.sourceStatuses
    val isDemoMode: StateFlow<Boolean> = repository.isDemoMode
    val globalMacro: StateFlow<GlobalMacroSnapshot?> = repository.globalMacro
    val hyperliquidWhales: StateFlow<HyperliquidWhaleSummary?> = repository.hyperliquidWhales
    val sniperOpportunities: StateFlow<List<SniperOpportunity>> = repository.sniperOpportunities
    val calibrationProfile: StateFlow<CalibrationProfileSummary> = repository.calibrationProfile
    val neuralTrainingStatus: StateFlow<NeuralTrainingStatus> = repository.neuralTrainingStatus

    val liveMarketTicks: StateFlow<Map<String, MarketTick>> = combine(
        repository.marketTicks,
        repository.liveWsTickers,
        repository.liveWsMarkPrices
    ) { restMap, wsMap, markMap ->
        if (wsMap.isEmpty() && markMap.isEmpty()) restMap
        else {
            val now = System.currentTimeMillis()
            restMap.mapValues { (sym, tick) ->
                val ws = wsMap[sym]
                val mark = markMap[sym]
                val ring = repository.getRingWindowChanges(sym, now)
                val liq = if (tick.dataSource == com.example.domain.model.MarketDataSource.FUTURES_LIVE) {
                    repository.getLiquidations15m(sym, now)
                } else null
                val obImb = repository.getOrderBookImbalance(sym, now)
                val whaleFlow = repository.getWhaleFlowStats15m(sym, now)

                if ((ws != null && ws.timestampMs >= tick.updatedAtMs) || mark != null || obImb != null || whaleFlow != null) {
                    tick.copy(
                        lastPrice = ws?.lastPrice ?: tick.lastPrice,
                        priceChangePercent24h = ws?.changePercent24h ?: tick.priceChangePercent24h,
                        quoteVolume24hUsdt = maxOf(tick.quoteVolume24hUsdt, ws?.quoteVolume ?: 0.0),
                        markPrice = mark?.markPrice ?: tick.markPrice,
                        fundingRate = if (tick.dataSource == com.example.domain.model.MarketDataSource.FUTURES_LIVE) {
                            mark?.fundingRate ?: tick.fundingRate
                        } else 0.0,
                        priceChange1mPct = ring.change1mPct ?: tick.priceChange1mPct,
                        priceChange5mPct = ring.change5mPct ?: tick.priceChange5mPct,
                        priceChange15mPct = ring.change15mPct ?: tick.priceChange15mPct,
                        priceChange1hPct = ring.change1hPct ?: tick.priceChange1hPct,
                        recentLiquidationsUsdt = liq?.totalNotionalUsdt,
                        buyLiquidations15mUsdt = liq?.buyNotionalUsdt,
                        sellLiquidations15mUsdt = liq?.sellNotionalUsdt,
                        orderBookImbalancePct = obImb?.imbalancePct ?: tick.orderBookImbalancePct,
                        spoofingDetected = obImb?.spoofingDetected ?: tick.spoofingDetected,
                        spoofingWarningAr = obImb?.spoofingNoteAr ?: tick.spoofingWarningAr,
                        whalePrintCount15m = whaleFlow?.whalePrintCount15m ?: tick.whalePrintCount15m,
                        whaleNetBuyUsdt15m = whaleFlow?.whaleNetBuyUsdt15m ?: tick.whaleNetBuyUsdt15m,
                        updatedAtMs = maxOf(tick.updatedAtMs, ws?.timestampMs ?: 0L)
                    )
                } else tick
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _candidates = MutableStateFlow<List<MomentumCandidate>>(emptyList())
    val candidates: StateFlow<List<MomentumCandidate>> = _candidates.asStateFlow()

    private val _countdownSeconds = MutableStateFlow(60)
    val countdownSeconds: StateFlow<Int> = _countdownSeconds.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _isVerifyingCalls = MutableStateFlow(false)
    val isVerifyingCalls: StateFlow<Boolean> = _isVerifyingCalls.asStateFlow()

    private val _statusBannerMessage = MutableStateFlow<String?>(null)
    val statusBannerMessage: StateFlow<String?> = _statusBannerMessage.asStateFlow()

    private val _deepAnalysisState = MutableStateFlow<AiPanelState<DeepAnalysisResult>>(AiPanelState.Idle)
    val deepAnalysisState: StateFlow<AiPanelState<DeepAnalysisResult>> = _deepAnalysisState.asStateFlow()

    private val _chartAnalysisState = MutableStateFlow<AiPanelState<ChartAnalysisResult>>(AiPanelState.Idle)
    val chartAnalysisState: StateFlow<AiPanelState<ChartAnalysisResult>> = _chartAnalysisState.asStateFlow()

    private val _chatMessages = MutableStateFlow(
        listOf(
            ChatMessage(
                id = "welcome_1",
                isUser = false,
                text = "مرحباً! أنا محلل Sentinel AI المدعوم بـ Gemini عبر Firebase AI Logic.\nاسألني عن العملات الرائجة في الماسح، التوصيات الحالية، أو سجل دقة المؤلفين — وفي حال انقطاع الشبكة أتحول تلقائياً للتحليل المحلي.",
                isPlaceholderNotice = false
            )
        )
    )
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    private val _isChatLoading = MutableStateFlow(false)
    val isChatLoading: StateFlow<Boolean> = _isChatLoading.asStateFlow()

    private val _sourceTestMessages = MutableStateFlow<Map<SourceId, Pair<Boolean, String>>>(emptyMap())
    val sourceTestMessages: StateFlow<Map<SourceId, Pair<Boolean, String>>> = _sourceTestMessages.asStateFlow()

    private val _testingSourceId = MutableStateFlow<SourceId?>(null)
    val testingSourceId: StateFlow<SourceId?> = _testingSourceId.asStateFlow()

    private val _systemHealth = MutableStateFlow(SystemHealthSnapshot())
    val systemHealth: StateFlow<SystemHealthSnapshot> = _systemHealth.asStateFlow()

    init {
        SignalVerifierWorker.schedule(application)
        observePagedLogTables()
        viewModelScope.launch {
            val currentSettings = prefs.getSettingsSnapshot()
            if (currentSettings.backgroundServiceEnabled &&
                SentinelNotificationManager.hasPostNotificationPermission(application)
            ) {
                SentinelMonitorService.startOrStop(application, true)
            }
            repository.ensureInitialized()
            runFullCycle()
            refreshSystemHealth()
            // Resume incomplete Movers Scan if killed mid-run, or auto-start if configured
            val activeRun = repository.getActiveMoversRun()
            if (activeRun != null) {
                resumeMoversScan()
            } else if (currentSettings.moversAutoStartOnLaunch) {
                startMoversScan()
            }
        }
        startScannerLoop()
    }

    private fun observePagedLogTables() {
        viewModelScope.launch {
            repository.allTrackedCalls.collectLatest {
                refreshCallsPage()
            }
        }
        viewModelScope.launch {
            repository.allPaperTrades.collectLatest {
                refreshPaperTradesPage()
            }
        }
        viewModelScope.launch {
            repository.allSuspicionEvents.collectLatest {
                refreshEventsPage()
            }
        }
    }

    private suspend fun refreshCallsPage() {
        val currentLimit = maxOf(PAGE_SIZE, _pagedCalls.value.size)
        val page = repository.loadTrackedCallsPage(limit = currentLimit, offset = 0)
        val count = repository.getTrackedCallsCount()
        _pagedCalls.value = page
        _callsTotalCount.value = count
    }

    private suspend fun refreshPaperTradesPage() {
        val currentLimit = maxOf(PAGE_SIZE, _pagedPaperTrades.value.size)
        val page = repository.loadPaperTradesPage(limit = currentLimit, offset = 0)
        val count = repository.getPaperTradesCount()
        _pagedPaperTrades.value = page
        _paperTradesTotalCount.value = count
    }

    private suspend fun refreshEventsPage() {
        val currentLimit = maxOf(PAGE_SIZE, _pagedEvents.value.size)
        val page = repository.loadSuspicionEventsPage(limit = currentLimit, offset = 0)
        val count = repository.getSuspicionEventsCount()
        _pagedEvents.value = page
        _eventsTotalCount.value = count
    }

    fun loadMoreCalls() {
        viewModelScope.launch {
            val current = _pagedCalls.value
            val next = repository.loadTrackedCallsPage(limit = PAGE_SIZE, offset = current.size)
            val count = repository.getTrackedCallsCount()
            if (next.isNotEmpty()) {
                _pagedCalls.value = (current + next).distinctBy { it.id }
            }
            _callsTotalCount.value = count
        }
    }

    fun loadMorePaperTrades() {
        viewModelScope.launch {
            val current = _pagedPaperTrades.value
            val next = repository.loadPaperTradesPage(limit = PAGE_SIZE, offset = current.size)
            val count = repository.getPaperTradesCount()
            if (next.isNotEmpty()) {
                _pagedPaperTrades.value = (current + next).distinctBy { it.id }
            }
            _paperTradesTotalCount.value = count
        }
    }

    fun loadMoreEvents() {
        viewModelScope.launch {
            val current = _pagedEvents.value
            val next = repository.loadSuspicionEventsPage(limit = PAGE_SIZE, offset = current.size)
            val count = repository.getSuspicionEventsCount()
            if (next.isNotEmpty()) {
                _pagedEvents.value = (current + next).distinctBy { it.id }
            }
            _eventsTotalCount.value = count
        }
    }

    private fun isBatterySaverActive(current: RiskSettings = settings.value): Boolean {
        val pm = getApplication<Application>().getSystemService(Context.POWER_SERVICE) as? PowerManager
        return current.batterySaverMode || (pm?.isPowerSaveMode == true)
    }

    private fun startScannerLoop() {
        viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                val currentSettings = settings.value
                if (currentSettings.autoScanEnabled) {
                    val targetInterval = if (isBatterySaverActive(currentSettings)) 180 else 60
                    val next = _countdownSeconds.value - 1
                    if (next <= 0) {
                        _countdownSeconds.value = targetInterval
                        runFullCycle()
                    } else {
                        _countdownSeconds.value = next.coerceAtMost(targetInterval)
                    }
                }
            }
        }
    }

    fun runFullCycle() {
        if (_isScanning.value) return
        viewModelScope.launch {
            _isScanning.value = true
            try {
                val currentSettings = settings.value
                val batterySaverActive = isBatterySaverActive(currentSettings)
                repository.refreshBinanceMarketData(
                    useWebSocket = currentSettings.useWebSocketLive && !batterySaverActive
                )
                val scanned = repository.run15MinuteScanAndGenerateSignals(
                    batterySaverActive = batterySaverActive
                )
                _candidates.value = scanned
                _countdownSeconds.value = if (batterySaverActive) 180 else 60

                val latestSignals = signals.value
                val decisions = repository.evaluateAlertsForForegroundScan(scanned, latestSignals)
                SentinelNotificationManager.dispatchDecisions(getApplication(), decisions)
                refreshSystemHealth()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _statusBannerMessage.value = SecretRedactor.safeErrorMessage(
                    e,
                    "حدث خطأ أثناء الفحص.",
                    secretsStore.getAllNonBlankSecrets()
                )
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun reloadDemoStream() {
        viewModelScope.launch {
            _isScanning.value = true
            try {
                repository.loadDemoStream()
                repository.updateSettings { it.copy(feedSourceMode = FeedSourceMode.DEMO_STREAM) }
                val scanned = repository.run15MinuteScanAndGenerateSignals()
                _candidates.value = scanned
                _statusBannerMessage.value = "تم تحديث التدفق التجريبي بنوافذ 15 دقيقة و5 دقائق جديدة."
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun importRawPosts(rawText: String, sourceLabel: String = "ملف مستورد / لصق") {
        viewModelScope.launch {
            _isScanning.value = true
            val result = repository.ingestRawText(rawText, sourceLabel)
            result.onSuccess { count ->
                repository.updateSettings { it.copy(feedSourceMode = FeedSourceMode.IMPORTED_FILE) }
                val scanned = repository.run15MinuteScanAndGenerateSignals()
                _candidates.value = scanned
                _statusBannerMessage.value = "تم استيراد وتحليل $count منشور عبر المحرك المحلي."
            }.onFailure { err ->
                _statusBannerMessage.value = SecretRedactor.safeErrorMessage(
                    err,
                    "تعذر تحليل المنشورات المستوردة.",
                    secretsStore.getAllNonBlankSecrets()
                )
            }
            _isScanning.value = false
        }
    }

    fun fetchExternalJsonFeed(url: String) {
        viewModelScope.launch {
            _isScanning.value = true
            val result = repository.fetchAndIngestFromUrl(url)
            result.onSuccess { count ->
                repository.updateSettings {
                    it.copy(externalFeedUrl = url.trim(), feedSourceMode = FeedSourceMode.EXTERNAL_JSON)
                }
                val scanned = repository.run15MinuteScanAndGenerateSignals()
                _candidates.value = scanned
                _statusBannerMessage.value = "تم جلب وتحليل $count منشور من المصدر الخارجي."
            }.onFailure { err ->
                _statusBannerMessage.value = SecretRedactor.safeErrorMessage(
                    err,
                    "فشل الاتصال بمصدر JSON الخارجي.",
                    secretsStore.getAllNonBlankSecrets()
                )
            }
            _isScanning.value = false
        }
    }

    fun generateSignalNow(candidate: MomentumCandidate) {
        viewModelScope.launch {
            val result = repository.generateSignalForCandidate(candidate)
            result.onSuccess { sig ->
                _statusBannerMessage.value = if (sig.status == SignalStatus.REJECTED_RISK.name) {
                    "رفض محرك المخاطر توصية ${sig.displayPair}: ${sig.rejectionReason}"
                } else {
                    "تم إنشاء توصية ${sig.side} لزوج ${sig.displayPair} برافعة ${sig.suggestedLeverage}x"
                }
            }.onFailure { err ->
                _statusBannerMessage.value = SecretRedactor.safeErrorMessage(
                    err,
                    "تعذر إنشاء التوصية.",
                    secretsStore.getAllNonBlankSecrets()
                )
            }
        }
    }

    fun updateSignalStatus(signalId: String, status: SignalStatus) {
        viewModelScope.launch {
            repository.updateSignalStatus(signalId, status)
        }
    }

    fun startMoversScan() {
        if (_isMoversScanning.value || moversScanJob?.isActive == true) return
        moversScanJob = viewModelScope.launch {
            _isMoversScanning.value = true
            try {
                val res = repository.startMoversScan()
                res.onSuccess { (run, decisions) ->
                    SentinelNotificationManager.dispatchDecisions(getApplication(), decisions)
                    _statusBannerMessage.value =
                        "اكتمل مسح المتحركين: تحليل ${run.analyzedCount}/${run.totalCandidates} • قبول ${run.acceptedCount} صفقات."
                }.onFailure { err ->
                    _statusBannerMessage.value = SecretRedactor.safeErrorMessage(
                        err,
                        "تعذر إتمام مسح المتحركين.",
                        secretsStore.getAllNonBlankSecrets()
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                _isMoversScanning.value = false
            }
        }
    }

    fun resumeMoversScan() {
        if (_isMoversScanning.value || moversScanJob?.isActive == true) return
        moversScanJob = viewModelScope.launch {
            _isMoversScanning.value = true
            try {
                val res = repository.resumeMoversScanIfAny()
                res.onSuccess { pair ->
                    if (pair != null) {
                        val (run, decisions) = pair
                        SentinelNotificationManager.dispatchDecisions(getApplication(), decisions)
                        _statusBannerMessage.value =
                            "استؤنف واكتمل مسح المتحركين: قبول ${run.acceptedCount} من ${run.totalCandidates}."
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                _isMoversScanning.value = false
            }
        }
    }

    fun stopMoversScan() {
        val runId = latestMoversRun.value?.id
        moversScanJob?.cancel()
        moversScanJob = null
        _isMoversScanning.value = false
        if (runId != null) {
            viewModelScope.launch {
                repository.stopMoversScan(runId)
                _statusBannerMessage.value = "تم إيقاف مسح المتحركين (يمكنك استكماله أو بدء مسح جديد)."
            }
        }
    }

    fun openPaperTradeFromMoverDetail(detail: com.example.domain.model.MoverAnalysisDetail) {
        viewModelScope.launch {
            val res = repository.openPaperTradeFromMoverDetail(detail)
            res.onSuccess { (trade, decisions) ->
                SentinelNotificationManager.dispatchDecisions(getApplication(), decisions)
                _statusBannerMessage.value =
                    "تم فتح صفقة ورقية ${trade.side} على ${trade.displayPair} بحجم ${trade.sizeUsdt.toInt()} USDT."
            }.onFailure { err ->
                _statusBannerMessage.value = SecretRedactor.safeErrorMessage(
                    err,
                    "تعذر فتح الصفقة الورقية.",
                    secretsStore.getAllNonBlankSecrets()
                )
            }
        }
    }

    fun openPaperTradeFromSniper(opp: SniperOpportunity) {
        viewModelScope.launch {
            val res = repository.openPaperTradeFromSniper(opp)
            res.onSuccess { (trade, decisions) ->
                SentinelNotificationManager.dispatchDecisions(getApplication(), decisions)
                _statusBannerMessage.value =
                    "تم فتح أمر Limit ورقي (${trade.side}) على ${trade.displayPair} عند ${trade.entryPrice} بحجم ${trade.sizeUsdt.toInt()} USDT."
            }.onFailure { err ->
                _statusBannerMessage.value = SecretRedactor.safeErrorMessage(
                    err,
                    "تعذر فتح صفقة القناص الورقية.",
                    secretsStore.getAllNonBlankSecrets()
                )
            }
        }
    }

    fun refreshMacroAndSniperNow() {
        viewModelScope.launch {
            runCatching { repository.refreshMacroAndSniperNow() }
                .onSuccess {
                    _statusBannerMessage.value = "تم تحديث الماكرو (BTC.D)، حيتان Hyperliquid وقناص الدخول اللحظي."
                }
                .onFailure { err ->
                    _statusBannerMessage.value = SecretRedactor.safeErrorMessage(
                        err,
                        "تعذر تحديث بيانات الماكرو والقناص.",
                        secretsStore.getAllNonBlankSecrets()
                    )
                }
        }
    }

    fun resetNeuralWeights() {
        viewModelScope.launch {
            repository.resetNeuralWeights()
            _statusBannerMessage.value = "تمت إعادة ضبط أوزان التدريب الذاتي للشبكة العصبية إلى القيم الأساسية."
        }
    }

    fun openPaperTrade(signal: TradeSignalEntity) {
        viewModelScope.launch {
            val res = repository.openPaperTrade(signal)
            res.onSuccess { (trade, decisions) ->
                SentinelNotificationManager.dispatchDecisions(getApplication(), decisions)
                _statusBannerMessage.value =
                    "تم فتح صفقة ورقية ${trade.side} على ${trade.displayPair} بحجم ${trade.sizeUsdt.toInt()} USDT (مراقبة تلقائية)."
            }.onFailure { err ->
                _statusBannerMessage.value = SecretRedactor.safeErrorMessage(
                    err,
                    "تعذر فتح الصفقة الورقية.",
                    secretsStore.getAllNonBlankSecrets()
                )
            }
        }
    }

    fun closePaperTradeManually(tradeId: String) {
        viewModelScope.launch {
            val res = repository.closePaperTradeManually(tradeId)
            res.onSuccess { (closed, decisions) ->
                SentinelNotificationManager.dispatchDecisions(getApplication(), decisions)
                val pnlStr = String.format(Locale.US, "%+.2f USDT", closed.realizedPnlUsdt)
                _statusBannerMessage.value = "أُغلقت الصفقة الورقية ${closed.displayPair} يدوياً ($pnlStr)."
            }.onFailure { err ->
                _statusBannerMessage.value = SecretRedactor.safeErrorMessage(
                    err,
                    "تعذر إغلاق الصفقة الورقية.",
                    secretsStore.getAllNonBlankSecrets()
                )
            }
        }
    }

    fun verifyTrackedCallsNow() {
        if (_isVerifyingCalls.value) return
        viewModelScope.launch {
            _isVerifyingCalls.value = true
            val result = repository.verifyOpenCallsNow()
            result.onSuccess { runRes ->
                SentinelNotificationManager.dispatchDecisions(getApplication(), runRes.alertDecisions)
                val totalResolved = runRes.resolvedCallsCount + runRes.resolvedPaperTradesCount
                _statusBannerMessage.value = if (totalResolved > 0) {
                    "تم التحقق عبر شموع 1 دقيقة: حسم ${runRes.resolvedCallsCount} توصية و${runRes.resolvedPaperTradesCount} صفقة ورقية."
                } else {
                    "تم فحص شموع 1 دقيقة: لا توجد توصيات أو صفقات مفتوحة وصلت للهدف أو الوقف بعد."
                }
            }.onFailure { err ->
                _statusBannerMessage.value = SecretRedactor.safeErrorMessage(
                    err,
                    "تعذر التحقق من التوصيات عبر Binance.",
                    secretsStore.getAllNonBlankSecrets()
                )
            }
            _isVerifyingCalls.value = false
        }
    }

    fun toggleWatchlist(symbol: String) {
        viewModelScope.launch {
            val added = repository.toggleWatchlistSymbol(symbol)
            val pair = symbol.uppercase(Locale.US).replace("USDT", "/USDT")
            _statusBannerMessage.value = if (added) {
                "تمت إضافة $pair إلى قائمة المراقبة (عملاتي) بأولوية التنبيه."
            } else {
                "تمت إزالة $pair من قائمة المراقبة."
            }
        }
    }

    fun setBackgroundServiceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(backgroundServiceEnabled = enabled) }
            SentinelMonitorService.startOrStop(getApplication(), enabled)
            delay(250L)
            refreshSystemHealth()
            _statusBannerMessage.value = if (enabled) {
                "تم تفعيل خدمة المراقبة بالخلفية بنجاح."
            } else {
                "تم إيقاف خدمة المراقبة والعودة لـ WorkManager كل 15 دقيقة."
            }
        }
    }

    fun saveRiskAndAlertSettings(updated: RiskSettings) {
        viewModelScope.launch {
            val clamped = updated.copy(
                accountCapitalUsdt = updated.accountCapitalUsdt.coerceIn(50.0, 10_000_000.0),
                riskPercentPerTrade = updated.riskPercentPerTrade.coerceIn(0.25, 5.0),
                maxLeverageCap = updated.maxLeverageCap.coerceIn(1, 20),
                minRiskReward = updated.minRiskReward.coerceIn(1.0, 5.0),
                suspicionThreshold = updated.suspicionThreshold.coerceIn(20, 95),
                oiChangeThresholdPct = updated.oiChangeThresholdPct.coerceIn(0.2, 15.0),
                highFundingThresholdPct = updated.highFundingThresholdPct.coerceIn(0.01, 0.50),
                crowdedLongThresholdPct = updated.crowdedLongThresholdPct.coerceIn(52.0, 90.0),
                unusualVolumeRatioThreshold = updated.unusualVolumeRatioThreshold.coerceIn(1.2, 10.0),
                strongConfirmationOppositionThreshold = updated.strongConfirmationOppositionThreshold.coerceIn(10, 80),
                geminiDailyLimit = updated.geminiDailyLimit.coerceIn(0, 500),
                strongOpportunityMinConfidence = updated.strongOpportunityMinConfidence.coerceIn(30, 99),
                maxAlertsPerHour = updated.maxAlertsPerHour.coerceIn(1, 30),
                quietStartHour = updated.quietStartHour.coerceIn(0, 23),
                quietEndHour = updated.quietEndHour.coerceIn(0, 23),
                maxStopDistancePct = updated.maxStopDistancePct.coerceIn(1.5, 15.0),
                minDiscoveryVolume24hUsdt = updated.minDiscoveryVolume24hUsdt.coerceIn(1_000_000.0, 500_000_000.0),
                moversMinMovePct = updated.moversMinMovePct.coerceIn(3.0, 60.0),
                moversMinVolumeUsdt = updated.moversMinVolumeUsdt.coerceIn(1_000_000.0, 500_000_000.0),
                moversMaxCoins = updated.moversMaxCoins.coerceIn(5, 80),
                moversGeminiMaxPerScan = updated.moversGeminiMaxPerScan.coerceIn(0, 20),
                postRetentionDays = updated.postRetentionDays.coerceIn(1, 180)
            )
            repository.updateSettings { clamped }
            val scanned = repository.run15MinuteScanAndGenerateSignals(
                batterySaverActive = isBatterySaverActive(clamped)
            )
            _candidates.value = scanned
            refreshSystemHealth()
            _statusBannerMessage.value = "تم حفظ الإعدادات وتحديث الماسح والتنبيهات."
        }
    }

    fun acceptLegalDisclaimer() {
        viewModelScope.launch {
            repository.updateSettings { it.copy(legalAccepted = true) }
        }
    }

    fun runRetentionCleanupNow() {
        viewModelScope.launch {
            val deleted = repository.runRetentionCleanupNow(settings.value.postRetentionDays)
            refreshSystemHealth()
            _statusBannerMessage.value = if (deleted > 0) {
                "تم حذف $deleted منشور قديم، مع الحفاظ الكامل على TrackedCall والصفقات الورقية."
            } else {
                "لا توجد منشورات أقدم من ${settings.value.postRetentionDays} يوماً للحذف."
            }
        }
    }

    fun deleteAllUserData() {
        viewModelScope.launch {
            SentinelMonitorService.startOrStop(getApplication(), false)
            repository.deleteAllUserData()
            alertHistoryStore.clearAll()
            _candidates.value = emptyList()
            _pagedCalls.value = emptyList()
            _callsTotalCount.value = 0
            _pagedPaperTrades.value = emptyList()
            _paperTradesTotalCount.value = 0
            _pagedEvents.value = emptyList()
            _eventsTotalCount.value = 0
            refreshSystemHealth()
            _statusBannerMessage.value = "تم مسح جميع بياناتك ومفاتيحك وإعداداتك من الجهاز بالكامل."
        }
    }

    fun refreshSystemHealth() {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val currentSettings = settings.value
            val snapshot = withContext(Dispatchers.IO) {
                val dbBytes = SentinelDatabaseSizeHelper.computeDbSizeBytes(app)
                val pm = app.getSystemService(Context.POWER_SERVICE) as? PowerManager
                val ignoringBattery = pm?.isIgnoringBatteryOptimizations(app.packageName) ?: false
                val powerSave = currentSettings.batterySaverMode || (pm?.isPowerSaveMode == true)
                SystemHealthSnapshot(
                    sourceStatuses = sourceStatuses.value,
                    binanceLatencyMs = binanceLatencyMs.value,
                    binanceOnline = binanceStatus.value != BinanceApiConnectionStatus.UNAVAILABLE &&
                        binanceStatus.value != BinanceApiConnectionStatus.CONNECTING,
                    geminiQuota = geminiQuota.value,
                    dbSizeBytes = dbBytes,
                    appVersionName = BuildConfig.VERSION_NAME,
                    appVersionCode = BuildConfig.VERSION_CODE,
                    backgroundServiceRunning = SentinelMonitorService.isRunning.value ||
                        currentSettings.backgroundServiceEnabled,
                    batterySaverActive = powerSave,
                    batteryOptimizationIgnored = ignoringBattery,
                    postNotificationsGranted = SentinelNotificationManager.hasPostNotificationPermission(app),
                    lastBackgroundScanMs = lastBackgroundScanMs.value
                )
            }
            _systemHealth.value = snapshot
        }
    }

    fun requestDeepAnalysis(candidate: MomentumCandidate) {
        viewModelScope.launch {
            _deepAnalysisState.value = AiPanelState.Loading
            try {
                val creatorsMap = creators.value.associateBy { it.handle }
                val relatedPosts = PromptSanitizer.selectTopCleanPosts(
                    posts = posts.value.filter { it.extractedSymbol == candidate.symbol },
                    creators = creatorsMap,
                    limit = 30
                )
                val result = repository.aiAnalyst.analyzeCoinDeep(
                    candidate = candidate,
                    cleanPosts = relatedPosts,
                    creators = creatorsMap,
                    coinBrief = candidate.coinBrief
                )
                _deepAnalysisState.value = AiPanelState.Success(result)
                signals.value.firstOrNull { it.symbol == candidate.symbol }?.let { sig ->
                    repository.updateSignalDeepSummary(sig.id, result.summaryAr)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _deepAnalysisState.value = AiPanelState.Error(
                    SecretRedactor.safeErrorMessage(
                        e,
                        "تعذر التحليل العميق.",
                        secretsStore.getAllNonBlankSecrets()
                    )
                )
            }
        }
    }

    fun clearDeepAnalysis() {
        _deepAnalysisState.value = AiPanelState.Idle
    }

    fun analyzeChartBitmap(bitmap: Bitmap, symbolHint: String) {
        viewModelScope.launch {
            _chartAnalysisState.value = AiPanelState.Loading
            try {
                val result = repository.aiAnalyst.analyzeChartImage(bitmap, symbolHint)
                _chartAnalysisState.value = AiPanelState.Success(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _chartAnalysisState.value = AiPanelState.Error(
                    SecretRedactor.safeErrorMessage(
                        e,
                        "تعذر تحليل صورة الشارت.",
                        secretsStore.getAllNonBlankSecrets()
                    )
                )
            }
        }
    }

    fun clearChartAnalysis() {
        _chartAnalysisState.value = AiPanelState.Idle
    }

    fun sendChatMessage(question: String) {
        val trimmed = question.trim()
        if (trimmed.isEmpty() || _isChatLoading.value) return
        val userMsg = ChatMessage(id = "u_${System.currentTimeMillis()}", isUser = true, text = trimmed)
        val replyId = "m_${System.currentTimeMillis() + 1}"
        _chatMessages.value = _chatMessages.value + userMsg
        viewModelScope.launch {
            _isChatLoading.value = true
            try {
                val appContext = buildAnalystContextSnapshot()
                var addedReply = false
                repository.aiAnalyst.streamChatWithAnalyst(
                    history = _chatMessages.value,
                    userQuestion = trimmed,
                    appContextSnapshot = appContext
                ).collect { chunk ->
                    val modelMsg = ChatMessage(
                        id = replyId,
                        isUser = false,
                        text = chunk.partialText,
                        isLocalFallback = chunk.isLocalFallback,
                        isPlaceholderNotice = false
                    )
                    _chatMessages.value = if (!addedReply) {
                        addedReply = true
                        _chatMessages.value + modelMsg
                    } else {
                        _chatMessages.value.dropLast(1) + modelMsg
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _chatMessages.value = _chatMessages.value + ChatMessage(
                    id = replyId,
                    isUser = false,
                    text = "تعذر إتمام الرد: ${
                        SecretRedactor.safeErrorMessage(
                            e,
                            "خطأ غير متوقع",
                            secretsStore.getAllNonBlankSecrets()
                        )
                    }",
                    isLocalFallback = true
                )
            } finally {
                _isChatLoading.value = false
            }
        }
    }

    private fun buildAnalystContextSnapshot(): String {
        val macroSnap = globalMacro.value
        val macroSummary = if (macroSnap != null) {
            "هيمنة البيتكوين BTC.D=${macroSnap.btcDominancePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "N/A"} | الخوف والطمع=${macroSnap.fearGreedIndex ?: "N/A"} (${macroSnap.fearGreedLabel ?: "—"})"
        } else "غير متاح"

        val sniperSummary = sniperOpportunities.value.take(4).joinToString("\n") { s ->
            "- ${s.displayPair} ${s.side.label} (${s.patternType.labelAr}): Limit=${s.entryLimitPrice}, SL=${s.stopLoss}, TP1=${s.tp1}, ثقة=${s.confidenceScore}%, احتمال=${s.neuralWinProbPct}% (${s.calibrationBadgeAr})"
        }.ifBlank { "لا توجد فرص قنص لحظية مرصودة حالياً." }

        val cal = calibrationProfile.value
        val calSummary = if (cal.isCalibrated) {
            "معايرة نشطة: ${cal.resolvedTotal} صفقة محسومة، نسبة النجاح=${cal.empiricalWinRatePct}% (TierA=${cal.tierAWinRatePct ?: "—"}%, Sniper=${cal.sniperWinRatePct ?: "—"}%)"
        } else {
            "غير معايَر بعد (${cal.resolvedTotal}/15 عينة محسومة)"
        }

        val scannerSummary = _candidates.value.take(5).joinToString("\n") { c ->
            "- ${c.displayPair}: ${c.direction.labelAr} | زخم +${c.momentumChangePct}% | Futures=${c.futuresConfirmation?.score ?: "N/A"} | اشتباه=${c.coordinationReport?.suspicionScore ?: 0} | ملخص=${c.coinBrief?.summaryAr?.take(90) ?: "—"}"
        }.ifBlank { "لا توجد عملات مرشحة في الماسح حالياً." }

        val signalsSummary = signals.value.take(5).joinToString("\n") { s ->
            "- ${s.displayPair} ${s.side} (${s.status}): دخول=${s.entryPrice}، وقف=${s.stopLoss}، TP1=${s.tp1}، ثقة=${s.confidenceScore}%"
        }.ifBlank { "لا توجد توصيات مولدة حالياً." }

        val creatorsSummary = creators.value
            .filter { it.resolvedHitMissCount > 0 }
            .take(5)
            .joinToString("\n") { cr ->
                "- ${cr.handle}: دقة ${cr.accuracyPercent}% (${cr.correctCalls}/${cr.resolvedHitMissCount}) | وزن=${String.format(Locale.US, "%.2f", cr.bayesianWeight)} | R:R=${String.format(Locale.US, "%.2f", cr.avgRealizedRr)}"
            }.ifBlank { "لا يوجد سجل دقة متحقق كافٍ بعد." }

        val hlSnap = hyperliquidWhales.value
        val hlSummary = if (hlSnap != null && hlSnap.activePositionsCount > 0) {
            "حيتان Hyperliquid: ${hlSnap.dominantBiasLabelAr} (${hlSnap.activePositionsCount} مركز)"
        } else "حيتان Hyperliquid: غير متاح"

        val nn = neuralTrainingStatus.value
        val nnSummary = "تدريب ذكي محلي: ${nn.epochUpdates} دورة (${nn.trainingSamplesCount} عينة) | ${nn.topLearnedFactorAr}"

        return """
            [الماكرو ومعايرة النموذج المدمج]
            $macroSummary | $calSummary
            $hlSummary | $nnSummary

            [قناص الدخول اللحظي]
            $sniperSummary

            [الماسح 15د]
            $scannerSummary

            [أحدث التوصيات]
            $signalsSummary

            [سجل دقة المؤلفين]
            $creatorsSummary
        """.trimIndent()
    }

    fun getStoredApiKey(sourceId: SourceId): String = secretsStore.getApiKey(sourceId)

    fun getStoredRedditSecret(): String = secretsStore.getRedditClientSecret()

    fun getStoredCoinGlassKey(): String = secretsStore.getCoinGlassApiKey()

    fun saveCoinGlassKey(key: String) {
        secretsStore.saveCoinGlassApiKey(key)
    }

    fun saveSourcesAndCredentials(
        config: SourcesConfig,
        cryptoPanicKey: String,
        coinGeckoKey: String,
        redditClientId: String,
        redditClientSecret: String,
        telegramBotToken: String,
        coinGlassKey: String = secretsStore.getCoinGlassApiKey()
    ) {
        repository.saveSourceCredentials(
            cryptoPanicKey = cryptoPanicKey,
            coinGeckoKey = coinGeckoKey,
            redditClientId = redditClientId,
            redditClientSecret = redditClientSecret,
            telegramBotToken = telegramBotToken,
            coinGlassKey = coinGlassKey
        )
        repository.updateSourcesConfig(config)
        _statusBannerMessage.value = "تم حفظ إعدادات المصادر والمفاتيح بشكل مشفّر."
        runFullCycle()
    }

    fun testSourceConnection(
        sourceId: SourceId,
        draftConfig: SourcesConfig? = null,
        cryptoPanicKey: String? = null,
        coinGeckoKey: String? = null,
        redditClientId: String? = null,
        redditClientSecret: String? = null,
        telegramBotToken: String? = null
    ) {
        viewModelScope.launch {
            _testingSourceId.value = sourceId
            if (draftConfig != null &&
                cryptoPanicKey != null &&
                coinGeckoKey != null &&
                redditClientId != null &&
                redditClientSecret != null &&
                telegramBotToken != null
            ) {
                repository.saveSourceCredentials(
                    cryptoPanicKey = cryptoPanicKey,
                    coinGeckoKey = coinGeckoKey,
                    redditClientId = redditClientId,
                    redditClientSecret = redditClientSecret,
                    telegramBotToken = telegramBotToken
                )
                repository.updateSourcesConfig(draftConfig)
            }
            val res = repository.testSourceConnection(sourceId)
            val secrets = secretsStore.getAllNonBlankSecrets()
            val entry = res.fold(
                onSuccess = { msg -> true to SecretRedactor.redact(msg, secrets) },
                onFailure = { err ->
                    false to SecretRedactor.safeErrorMessage(err, "فشل اختبار الاتصال", secrets)
                }
            )
            _sourceTestMessages.value = _sourceTestMessages.value + (sourceId to entry)
            _testingSourceId.value = null
        }
    }

    fun clearBannerMessage() {
        _statusBannerMessage.value = null
    }

    override fun onCleared() {
        super.onCleared()
        repository.disconnectWebSocket()
    }

    companion object {
        private const val PAGE_SIZE = 30

        fun computePaperSummary(trades: List<PaperTradeEntity>): PaperTradeSummary {
            if (trades.isEmpty()) return PaperTradeSummary()
            val openCount = trades.count { it.status == PaperTradeStatus.OPEN.name }
            val closed = trades.filter {
                it.status != PaperTradeStatus.OPEN.name &&
                    it.status != PaperTradeStatus.INVALIDATED.name
            }
            val wins = closed.count {
                it.status == PaperTradeStatus.HIT_TP.name ||
                    (it.status != PaperTradeStatus.HIT_SL.name && it.realizedPnlUsdt > 0.0)
            }
            val losses = closed.count {
                it.status == PaperTradeStatus.HIT_SL.name ||
                    (it.status != PaperTradeStatus.HIT_TP.name && it.realizedPnlUsdt < 0.0)
            }
            val resolvedForRate = wins + losses
            val winRate = if (resolvedForRate == 0) 0 else ((wins.toDouble() / resolvedForRate) * 100.0).roundToInt()
            val totalPnl = closed.sumOf { it.realizedPnlUsdt }
            val avgRr = if (closed.isEmpty()) 0.0 else closed.map { it.realizedRr }.average()
            return PaperTradeSummary(
                totalTrades = trades.count { it.status != PaperTradeStatus.INVALIDATED.name },
                openCount = openCount,
                winsCount = wins,
                lossesCount = losses,
                winRatePercent = winRate,
                totalPnlUsdt = totalPnl,
                avgRr = avgRr
            )
        }
    }
}
