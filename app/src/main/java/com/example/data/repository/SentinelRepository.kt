package com.example.data.repository

import com.example.alerts.SmartAlertCoordinator
import com.example.data.ai.ResilientAiAnalystService
import com.example.data.local.CreatorDao
import com.example.data.local.CreatorEntity
import com.example.data.local.DailyCandleCacheDao
import com.example.data.local.MoverResultDao
import com.example.data.local.MoverResultEntity
import com.example.data.local.PaperTradeDao
import com.example.data.local.PaperTradeEntity
import com.example.data.local.PaperTradeStatus
import com.example.data.local.ScanRunDao
import com.example.data.local.ScanRunEntity
import com.example.data.local.SecureSecretsStore
import com.example.data.local.SentinelPreferences
import com.example.data.local.SocialPostDao
import com.example.data.local.SocialPostEntity
import com.example.data.local.SuspicionEvent
import com.example.data.local.SuspicionEventDao
import com.example.data.local.TrackedCall
import com.example.data.local.TrackedCallDao
import com.example.data.local.TradeSignalDao
import com.example.data.local.TradeSignalEntity
import com.example.data.remote.BinanceFuturesApi
import com.example.data.remote.BinanceNetworkModule
import com.example.data.remote.BinancePublicMirrorApi
import com.example.data.remote.BinanceWebSocketClient
import com.example.data.remote.ExternalFeedClient
import com.example.data.remote.WebSocketConnectionState
import com.example.data.sources.CoinGeckoTrendingSource
import com.example.data.sources.CryptoPanicSource
import com.example.data.sources.DemoSource
import com.example.data.sources.ManualSource
import com.example.data.sources.RawPost
import com.example.data.sources.RedditSource
import com.example.data.sources.SocialSource
import com.example.data.sources.SourceCoordinator
import com.example.data.sources.TelegramSource
import com.example.domain.model.AlertDeliveryDecision
import com.example.domain.model.GeminiQuotaStatus
import com.example.domain.model.MarketDataSource
import com.example.domain.model.MarketTick
import com.example.domain.model.MomentumCandidate
import com.example.domain.model.PendingAlertEvent
import com.example.domain.model.RiskSettings
import com.example.domain.model.SignalStatus
import com.example.domain.model.SourceId
import com.example.domain.model.SourceRuntimeStatus
import com.example.domain.model.SourcesConfig
import com.example.data.remote.BinanceRateLimiter
import com.example.data.remote.ExternalMarketIntelligenceClient
import com.example.data.remote.LiquidationWindowStats
import com.example.data.remote.RingWindowChanges
import com.example.domain.model.CalibrationProfileSummary
import com.example.domain.model.GlobalMacroSnapshot
import com.example.domain.model.HyperliquidWhaleSummary
import com.example.domain.model.NeuralTrainingStatus
import com.example.domain.model.SignalSide
import com.example.domain.model.SniperOpportunity
import com.example.engine.CalibrationEngine
import com.example.engine.DemoSquareFeedGenerator
import com.example.engine.EntrySniperEngine
import com.example.engine.KlineCandle
import com.example.engine.LightweightAiEngine
import com.example.engine.LiquidationHeatmapEngine
import com.example.engine.MarketConfirmationEngine
import com.example.engine.MarketDiscoveryEngine
import com.example.engine.MomentumScannerEngine
import com.example.engine.OiHistoryBar
import com.example.engine.RetentionCleaner
import com.example.engine.RiskManagementEngine
import com.example.engine.RoomRetentionPostStore
import com.example.engine.SentinelMiniBrain
import com.example.engine.SignalVerifierEngine
import com.example.engine.TechnicalIndicators
import com.example.security.SecretRedactor
import com.example.worker.SignalVerifierWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

enum class BinanceApiConnectionStatus(val labelAr: String) {
    CONNECTING("جاري الاتصال بـ Binance..."),
    FUTURES_LIVE("Binance Futures API متصل"),
    MIRROR_LIVE("Binance Public Mirror متصل"),
    UNAVAILABLE("تعذر الوصول لـ Binance — تحقق من الشبكة")
}

data class VerificationRunResult(
    val resolvedCallsCount: Int,
    val resolvedPaperTradesCount: Int,
    val alertDecisions: List<AlertDeliveryDecision>
)

class SentinelRepository(
    private val postDao: SocialPostDao,
    private val signalDao: TradeSignalDao,
    private val trackedCallDao: TrackedCallDao,
    private val creatorDao: CreatorDao,
    private val suspicionEventDao: SuspicionEventDao,
    private val paperTradeDao: PaperTradeDao,
    private val scanRunDao: ScanRunDao? = null,
    private val moverResultDao: MoverResultDao? = null,
    private val dailyCandleCacheDao: DailyCandleCacheDao? = null,
    private val preferences: SentinelPreferences,
    val secretsStore: SecureSecretsStore,
    val aiAnalyst: ResilientAiAnalystService,
    private val alertCoordinator: SmartAlertCoordinator? = null,
    private val futuresApi: BinanceFuturesApi = BinanceNetworkModule.futuresApi,
    private val mirrorApi: BinancePublicMirrorApi = BinanceNetworkModule.mirrorApi,
    private val webSocketClient: BinanceWebSocketClient = BinanceWebSocketClient(),
    private val externalFeedClient: ExternalFeedClient = ExternalFeedClient(),
    private val externalIntelClient: ExternalMarketIntelligenceClient = ExternalMarketIntelligenceClient(),
    private val lightweightAi: LightweightAiEngine = LightweightAiEngine(),
    private val scannerEngine: MomentumScannerEngine = MomentumScannerEngine(),
    private val riskEngine: RiskManagementEngine = RiskManagementEngine(),
    private val marketConfirmationEngine: MarketConfirmationEngine = MarketConfirmationEngine(),
    private val verifierEngine: SignalVerifierEngine = SignalVerifierEngine(),
    private val marketDiscoveryEngine: MarketDiscoveryEngine = MarketDiscoveryEngine(),
    private val miniBrain: SentinelMiniBrain = SentinelMiniBrain(),
    private val calibrationEngine: CalibrationEngine = CalibrationEngine(),
    private val entrySniperEngine: EntrySniperEngine = EntrySniperEngine(miniBrain, calibrationEngine, riskEngine)
) {
    val allPosts: Flow<List<SocialPostEntity>> = postDao.observeAllPosts()
    val allSignals: Flow<List<TradeSignalEntity>> = signalDao.observeAllSignals()
    val allTrackedCalls: Flow<List<TrackedCall>> = trackedCallDao.observeAllCalls()
    val allCreators: Flow<List<CreatorEntity>> = creatorDao.observeCreators()
    val allSuspicionEvents: Flow<List<SuspicionEvent>> = suspicionEventDao.observeAllEvents()
    val allPaperTrades: Flow<List<PaperTradeEntity>> = paperTradeDao.observeAllTrades()
    val settingsFlow: Flow<RiskSettings> = preferences.settingsFlow
    val lastBackgroundScanMsFlow: Flow<Long> = preferences.lastBackgroundScanMsFlow
    val geminiQuotaFlow: Flow<GeminiQuotaStatus> = preferences.quotaFlow
    val webSocketState: StateFlow<WebSocketConnectionState> = webSocketClient.connectionState
    val liveWsTickers = webSocketClient.liveTickers
    val liveWsMarkPrices = webSocketClient.liveMarkPrices
    val hasLiveForceOrderStream: StateFlow<Boolean> = webSocketClient.hasLiveForceOrderStream

    private val _marketTicks = MutableStateFlow<Map<String, MarketTick>>(emptyMap())
    val marketTicks: StateFlow<Map<String, MarketTick>> = _marketTicks.asStateFlow()

    private val _globalMacro = MutableStateFlow<GlobalMacroSnapshot?>(null)
    val globalMacro: StateFlow<GlobalMacroSnapshot?> = _globalMacro.asStateFlow()

    private val _sniperOpportunities = MutableStateFlow<List<SniperOpportunity>>(emptyList())
    val sniperOpportunities: StateFlow<List<SniperOpportunity>> = _sniperOpportunities.asStateFlow()

    private val _calibrationProfile = MutableStateFlow(CalibrationProfileSummary())
    val calibrationProfile: StateFlow<CalibrationProfileSummary> = _calibrationProfile.asStateFlow()

    private val _onlineNeuralProfile = MutableStateFlow(SentinelMiniBrain.OnlineWeightProfile())
    private val _neuralTrainingStatus = MutableStateFlow(NeuralTrainingStatus())
    val neuralTrainingStatus: StateFlow<NeuralTrainingStatus> = _neuralTrainingStatus.asStateFlow()

    private val _hyperliquidWhales = MutableStateFlow<HyperliquidWhaleSummary?>(null)
    val hyperliquidWhales: StateFlow<HyperliquidWhaleSummary?> = _hyperliquidWhales.asStateFlow()

    @Volatile
    private var cachedBtc15m: Pair<Long, List<KlineCandle>>? = null
    private val cachedOiHistoryBySymbol = ConcurrentHashMap<String, List<OiHistoryBar>>()

    @Volatile
    private var latestTelegramWebFallbackEnabled: Boolean = true

    @Volatile
    private var onboardDatesBySymbol: Map<String, Long> = emptyMap()

    @Volatile
    private var activeFuturesPerpSymbols: Set<String> = emptySet()

    @Volatile
    private var lastExchangeInfoFetchMs: Long = 0L

    private val _binanceStatus = MutableStateFlow(BinanceApiConnectionStatus.CONNECTING)
    val binanceStatus: StateFlow<BinanceApiConnectionStatus> = _binanceStatus.asStateFlow()

    private val _binanceLatencyMs = MutableStateFlow(0L)
    val binanceLatencyMs: StateFlow<Long> = _binanceLatencyMs.asStateFlow()

    private val _lastScanTimestampMs = MutableStateFlow(0L)
    val lastScanTimestampMs: StateFlow<Long> = _lastScanTimestampMs.asStateFlow()

    private val _sourcesConfig = MutableStateFlow(secretsStore.loadSourcesConfig())
    val sourcesConfig: StateFlow<SourcesConfig> = _sourcesConfig.asStateFlow()

    private val _latestManualUrl = MutableStateFlow("")
    private val previousCandidateRanks = mutableMapOf<String, Int>()
    private var lastRetentionCleanupMs: Long = 0L

    private val cryptoPanicSource = CryptoPanicSource(secretsStore)
    private val coinGeckoSource = CoinGeckoTrendingSource(secretsStore)
    private val redditSource = RedditSource(secretsStore)
    private val telegramSource = TelegramSource(secretsStore) { latestTelegramWebFallbackEnabled }
    private val manualSource = ManualSource(externalFeedClient) { _latestManualUrl.value }
    private val demoSource = DemoSource { _marketTicks.value }

    private val allSources: List<SocialSource> = listOf(
        cryptoPanicSource,
        coinGeckoSource,
        redditSource,
        telegramSource,
        manualSource,
        demoSource
    )

    val sourceCoordinator = SourceCoordinator(allSources)
    val sourceStatuses: StateFlow<Map<SourceId, SourceRuntimeStatus>> = sourceCoordinator.sourceStatuses
    val isDemoMode: StateFlow<Boolean> = sourceCoordinator.isDemoMode

    private val moversCoordinator: MoversScanCoordinator? = if (
        scanRunDao != null && moverResultDao != null && dailyCandleCacheDao != null
    ) {
        MoversScanCoordinator(
            scanRunDao = scanRunDao,
            moverResultDao = moverResultDao,
            dailyCandleCacheDao = dailyCandleCacheDao,
            postDao = postDao,
            creatorDao = creatorDao,
            signalDao = signalDao,
            trackedCallDao = trackedCallDao,
            preferences = preferences,
            futuresApi = futuresApi,
            mirrorApi = mirrorApi,
            ringBuffer = webSocketClient.ringBuffer,
            cryptoPanicSource = cryptoPanicSource,
            redditSource = redditSource,
            lightweightAi = lightweightAi,
            aiAnalyst = aiAnalyst,
            verifierEngine = verifierEngine,
            alertCoordinator = alertCoordinator,
            paperTradeDao = paperTradeDao,
            secretsStore = secretsStore,
            externalIntelClient = externalIntelClient,
            calibrationEngine = calibrationEngine,
            getOnlineNeuralProfile = { _onlineNeuralProfile.value }
        )
    } else null

    val latestMoversRun: Flow<ScanRunEntity?>? = moversCoordinator?.latestScanRun

    fun observeMoverResults(runId: String): Flow<List<MoverResultEntity>>? =
        moversCoordinator?.observeResultsForRun(runId)

    suspend fun startMoversScan(): Result<Pair<ScanRunEntity, List<AlertDeliveryDecision>>> {
        val coord = moversCoordinator
            ?: return Result.failure(IllegalStateException("محرك مسح المتحركين غير مهيأ"))
        return coord.startNewMoversScan(_sourcesConfig.value)
    }

    suspend fun resumeMoversScanIfAny(): Result<Pair<ScanRunEntity, List<AlertDeliveryDecision>>?> {
        val coord = moversCoordinator ?: return Result.success(null)
        return coord.resumeActiveRunIfAny(_sourcesConfig.value)
    }

    suspend fun stopMoversScan(runId: String) {
        moversCoordinator?.markRunStopped(runId)
    }

    suspend fun getActiveMoversRun(): ScanRunEntity? = moversCoordinator?.getActiveRunningRun()

    suspend fun openPaperTradeFromMoverDetail(
        detail: com.example.domain.model.MoverAnalysisDetail
    ): Result<Pair<PaperTradeEntity, List<AlertDeliveryDecision>>> = withContext(Dispatchers.IO) {
        runCatching {
            val setup = detail.tradeSetup
                ?: throw IllegalStateException("لا توجد خطة تداول لهذه العملة")
            val nowMs = System.currentTimeMillis()
            val settings = preferences.getSettingsSnapshot()
            val riskAmount = settings.accountCapitalUsdt * (settings.riskPercentPerTrade / 100.0)
            val stopDistRatio = abs(setup.suggestedLimitPrice - setup.stopLoss) / setup.suggestedLimitPrice.coerceAtLeast(1e-8)
            val posSize = if (stopDistRatio > 0.0005) {
                minOf(riskAmount / stopDistRatio, settings.accountCapitalUsdt * setup.suggestedLeverage * 0.85)
            } else riskAmount

            val isLimit = setup.isLimitPullbackOnly
            val tier = if (detail.qualityScore >= 78 && setup.tp1RiskReward >= 1.8) "A" else "B"

            val trade = PaperTradeEntity(
                id = "pt_mv_${detail.symbol}_$nowMs",
                signalId = "mv_${detail.symbol}_${nowMs / 60_000L}",
                symbol = detail.symbol,
                displayPair = detail.displayPair,
                side = setup.side.label,
                entryPrice = setup.suggestedLimitPrice,
                tp = setup.tp1,
                sl = setup.stopLoss,
                leverage = setup.suggestedLeverage,
                sizeUsdt = posSize,
                riskAmountUsdt = riskAmount,
                status = PaperTradeStatus.OPEN.name,
                openedAtMs = nowMs,
                expiresAtMs = nowMs + settings.tradeHorizon.expiryMs,
                orderType = if (isLimit) "LIMIT" else "MARKET",
                isFilled = !isLimit,
                filledAtMs = if (!isLimit) nowMs else null,
                invalidationPrice = setup.invalidationPrice,
                tp2 = setup.tp2,
                setupType = detail.classification.name,
                signalTier = tier
            )
            paperTradeDao.insertTrade(trade)

            val decisions = alertCoordinator?.let { coord ->
                val evt = coord.buildPaperTradeEvent(trade, settings.watchlistSymbols, nowMs)
                coord.evaluateAndDispatch(listOf(evt), settings, nowMs)
            }.orEmpty()
            trade to decisions
        }
    }

    suspend fun openPaperTradeFromSniper(
        opp: SniperOpportunity
    ): Result<Pair<PaperTradeEntity, List<AlertDeliveryDecision>>> = withContext(Dispatchers.IO) {
        runCatching {
            val nowMs = System.currentTimeMillis()
            val settings = preferences.getSettingsSnapshot()
            val riskAmount = settings.accountCapitalUsdt * (settings.riskPercentPerTrade / 100.0)
            val stopDistRatio = abs(opp.entryLimitPrice - opp.stopLoss) / opp.entryLimitPrice.coerceAtLeast(1e-8)
            val posSize = if (stopDistRatio > 0.0005) {
                minOf(riskAmount / stopDistRatio, settings.accountCapitalUsdt * opp.suggestedLeverage * 0.85)
            } else riskAmount

            val trade = PaperTradeEntity(
                id = "pt_sn_${opp.symbol}_$nowMs",
                signalId = opp.id,
                symbol = opp.symbol,
                displayPair = opp.displayPair,
                side = opp.side.label,
                entryPrice = opp.entryLimitPrice,
                tp = opp.tp1,
                sl = opp.stopLoss,
                leverage = opp.suggestedLeverage,
                sizeUsdt = posSize,
                riskAmountUsdt = riskAmount,
                status = PaperTradeStatus.OPEN.name,
                openedAtMs = nowMs,
                expiresAtMs = nowMs + settings.tradeHorizon.expiryMs,
                orderType = "LIMIT",
                isFilled = false,
                filledAtMs = null,
                invalidationPrice = opp.invalidationPrice,
                tp2 = opp.tp2,
                setupType = "SNIPER_${opp.patternType.name}",
                signalTier = "A"
            )
            paperTradeDao.insertTrade(trade)

            val decisions = alertCoordinator?.let { coord ->
                val evt = coord.buildPaperTradeEvent(trade, settings.watchlistSymbols, nowMs)
                coord.evaluateAndDispatch(listOf(evt), settings, nowMs)
            }.orEmpty()
            trade to decisions
        }
    }

    suspend fun refreshCalibrationProfile() = withContext(Dispatchers.IO) {
        val calls = runCatching { trackedCallDao.getAllCallsSnapshot() }.getOrDefault(emptyList())
        val trades = runCatching { paperTradeDao.getTradesPage(500, 0) }.getOrDefault(emptyList())
        _calibrationProfile.value = calibrationEngine.buildSummary(calls, trades)
    }

    suspend fun resetNeuralWeights() = withContext(Dispatchers.IO) {
        val fresh = SentinelMiniBrain.OnlineWeightProfile()
        _onlineNeuralProfile.value = fresh
        _neuralTrainingStatus.value = fresh.toStatus()
        preferences.saveNeuralWeightsJson(null)
    }

    suspend fun ensureInitialized() = withContext(Dispatchers.IO) {
        val currentSettings = preferences.settingsFlow.first()
        latestTelegramWebFallbackEnabled = currentSettings.telegramPublicWebFallbackEnabled
        _latestManualUrl.value = currentSettings.externalFeedUrl
        runCatching {
            val weightsJson = preferences.getNeuralWeightsJson()
            val profile = miniBrain.deserializeProfile(weightsJson)
            _onlineNeuralProfile.value = profile
            _neuralTrainingStatus.value = profile.toStatus()
        }
        if (_marketTicks.value.isEmpty()) {
            refreshBinanceMarketData(
                useWebSocket = currentSettings.useWebSocketLive && !currentSettings.batterySaverMode
            )
        }
        val existingPosts = postDao.getPostsSince(0L)
        if (existingPosts.isEmpty()) {
            loadDemoStream()
        }
        refreshCalibrationProfile()
        if (currentSettings.crossExchangeApisEnabled) {
            runCatching { _globalMacro.value = externalIntelClient.fetchGlobalMacroSnapshot() }
        }
        if (currentSettings.hyperliquidEnabled && !currentSettings.batterySaverMode) {
            runCatching {
                _hyperliquidWhales.value = externalIntelClient.fetchHyperliquidWhaleSummary(
                    currentSettings.hyperliquidWhaleWallets
                )
            }
        }
        runPeriodicRetentionIfDue(currentSettings.postRetentionDays)
    }

    suspend fun loadDemoStream() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val settings = preferences.getSettingsSnapshot()
        if (_marketTicks.value.isEmpty()) {
            refreshBinanceMarketData(useWebSocket = false)
        }
        val ticks = _marketTicks.value
        val demoPosts = demoSource.fetchPosts(0L)
        val processed = lightweightAi.processRawPosts(demoPosts)
        postDao.clearAll()
        postDao.insertPosts(processed)

        trackedCallDao.clearAll()
        val seedHistoryCalls = DemoSquareFeedGenerator.generateSeedHistoricalCalls(now, ticks)
        val openFromPosts = processed.mapNotNull { post ->
            val priceAtPost = ticks[post.extractedSymbol]?.lastPrice
            lightweightAi.toTrackedCall(
                post = post,
                binancePriceAtPostTime = priceAtPost,
                expiryDurationMs = settings.tradeHorizon.expiryMs
            )
        }
        trackedCallDao.insertCallsIgnore(seedHistoryCalls + openFromPosts)

        val seedCreators = DemoSquareFeedGenerator.generateSeedCreators(now).associateBy { it.handle }
        val allCalls = trackedCallDao.getAllCallsSnapshot()
        val recomputed = verifierEngine.recomputeCreatorStats(seedCreators, allCalls)
        creatorDao.insertCreators(recomputed)
    }

    suspend fun ingestRawText(raw: String, sourceLabel: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val parsed = manualSource.enqueueRawContent(raw, sourceLabel)
            if (parsed.isEmpty()) {
                throw IllegalArgumentException("لم يتم العثور على منشورات صالحة في المحتوى.")
            }
            ingestRawPosts(parsed)
            parsed.size
        }
    }

    suspend fun fetchAndIngestFromUrl(url: String): Result<Int> = withContext(Dispatchers.IO) {
        _latestManualUrl.value = url.trim()
        runCatching {
            val posts = manualSource.fetchPosts(0L)
            if (posts.isEmpty()) {
                throw IllegalStateException("المصدر الخارجي لم يُرجع منشورات صالحة.")
            }
            ingestRawPosts(posts)
            posts.size
        }
    }

    private suspend fun ingestRawPosts(inputs: List<RawPost>) {
        if (inputs.isEmpty()) return
        if (_marketTicks.value.isEmpty()) {
            refreshBinanceMarketData(useWebSocket = false)
        }
        val settings = preferences.getSettingsSnapshot()
        val processed = lightweightAi.processRawPosts(inputs)
        postDao.insertPosts(processed)

        val newTrackedCalls = mutableListOf<TrackedCall>()
        for (post in processed) {
            if (!post.isDuplicateOrSpam && !post.isTrendingOnly &&
                post.extractedTargetPrice != null && post.extractedStopPrice != null
            ) {
                val entryFallback = post.extractedEntryPrice
                    ?: resolveBinancePriceAtPostTime(post.extractedSymbol, post.createdAtMs)
                lightweightAi.toTrackedCall(
                    post = post,
                    binancePriceAtPostTime = entryFallback,
                    expiryDurationMs = settings.tradeHorizon.expiryMs
                )?.let { call ->
                    newTrackedCalls.add(call)
                }
            }
        }
        if (newTrackedCalls.isNotEmpty()) {
            trackedCallDao.insertCallsIgnore(newTrackedCalls)
        }

        updateCreatorRecordsFromPosts(processed)
    }

    private suspend fun resolveBinancePriceAtPostTime(symbol: String, postedAtMs: Long): Double? {
        val now = System.currentTimeMillis()
        if (now - postedAtMs <= 3 * 60_000L) {
            val wsPrice = webSocketClient.liveTickers.value[symbol]?.lastPrice
            if (wsPrice != null && wsPrice > 0.0) return wsPrice
            val restPrice = _marketTicks.value[symbol]?.lastPrice
            if (restPrice != null && restPrice > 0.0) return restPrice
        }
        val candlePrice = runCatching {
            val rows = futuresApi.getKlines(
                symbol = symbol,
                interval = "1m",
                limit = 1,
                startTime = postedAtMs,
                endTime = postedAtMs + 120_000L
            )
            verifierEngine.parseBinanceKlines(rows).firstOrNull()?.open
        }.recoverCatching {
            val rows = mirrorApi.getSpotKlines(
                symbol = symbol,
                interval = "1m",
                limit = 1,
                startTime = postedAtMs,
                endTime = postedAtMs + 120_000L
            )
            verifierEngine.parseBinanceKlines(rows).firstOrNull()?.open
        }.getOrNull()

        return candlePrice ?: _marketTicks.value[symbol]?.lastPrice
    }

    private suspend fun updateCreatorRecordsFromPosts(posts: List<SocialPostEntity>) {
        val currentCreators = creatorDao.getAllCreatorsSnapshot().associateBy { it.handle }.toMutableMap()
        for (post in posts) {
            val existing = currentCreators[post.authorHandle]
            if (existing == null) {
                currentCreators[post.authorHandle] = CreatorEntity(
                    handle = post.authorHandle,
                    displayName = post.authorDisplayName,
                    followers = post.authorFollowers,
                    isVerified = post.isVerifiedCreator,
                    totalCalls = 0,
                    correctCalls = 0,
                    wrongCalls = 0,
                    pendingCalls = 0,
                    expiredCalls = 0,
                    avgRealizedRr = 0.0,
                    avgConfidence = post.sentimentConfidence,
                    primaryBias = post.sentiment,
                    spamFlags = if (post.isDuplicateOrSpam) 1 else 0,
                    lastActiveMs = post.createdAtMs
                )
            } else {
                currentCreators[post.authorHandle] = existing.copy(
                    spamFlags = existing.spamFlags + (if (post.isDuplicateOrSpam) 1 else 0),
                    lastActiveMs = maxOf(existing.lastActiveMs, post.createdAtMs)
                )
            }
        }
        val allCalls = trackedCallDao.getAllCallsSnapshot()
        val recomputed = verifierEngine.recomputeCreatorStats(currentCreators, allCalls)
        creatorDao.insertCreators(recomputed)
    }

    suspend fun verifyOpenCallsNow(): Result<VerificationRunResult> = withContext(Dispatchers.IO) {
        runCatching {
            val nowMs = System.currentTimeMillis()
            val settings = preferences.getSettingsSnapshot()

            val openCalls = trackedCallDao.getOpenCalls()
            var resolvedCalls = 0
            val trainingSamples = mutableListOf<SentinelMiniBrain.OnlineTrainingSample>()
            if (openCalls.isNotEmpty()) {
                val updated = SignalVerifierWorker.verifyCallsAgainstBinance(
                    openCalls = openCalls,
                    verifier = verifierEngine,
                    nowMs = nowMs
                )
                if (updated.isNotEmpty()) {
                    trackedCallDao.updateCalls(updated)
                    resolvedCalls = updated.size
                    for (call in updated) {
                        val isWin = call.status == com.example.data.local.TrackedCallStatus.HIT_TP.name
                        val isLoss = call.status == com.example.data.local.TrackedCallStatus.HIT_SL.name
                        if (!isWin && !isLoss) continue
                        val side = if (call.direction.equals("SHORT", ignoreCase = true)) SignalSide.SHORT else SignalSide.LONG
                        val tick = _marketTicks.value[call.symbol] ?: MarketTick(
                            symbol = call.symbol,
                            displayPair = call.symbol.removeSuffix("USDT") + "/USDT",
                            lastPrice = call.entryPrice,
                            priceChangePercent24h = 0.0,
                            quoteVolume24hUsdt = 50_000_000.0
                        )
                        val fv = miniBrain.buildFeaturesFromTick(tick, side, macro = _globalMacro.value)
                        trainingSamples += SentinelMiniBrain.OnlineTrainingSample(
                            features = fv.values,
                            isWin = isWin,
                            realizedRr = call.realizedRr() ?: if (isWin) 1.6 else -1.0
                        )
                    }
                }
                val allCalls = trackedCallDao.getAllCallsSnapshot()
                val existingCreators = creatorDao.getAllCreatorsSnapshot().associateBy { it.handle }
                val recomputed = verifierEngine.recomputeCreatorStats(existingCreators, allCalls)
                creatorDao.insertCreators(recomputed)
            }

            val openTrades = paperTradeDao.getOpenTrades()
            var resolvedTrades = 0
            val paperEvents = mutableListOf<PendingAlertEvent>()
            if (openTrades.isNotEmpty()) {
                val previousById = openTrades.associateBy { it.id }
                val updatedTrades = SignalVerifierWorker.verifyPaperTradesAgainstBinance(
                    openTrades = openTrades,
                    verifier = verifierEngine,
                    nowMs = nowMs
                )
                if (updatedTrades.isNotEmpty()) {
                    paperTradeDao.updateTrades(updatedTrades)
                    resolvedTrades = updatedTrades.size
                    for (t in updatedTrades) {
                        val isWin = t.status == PaperTradeStatus.HIT_TP.name
                        val isLoss = t.status == PaperTradeStatus.HIT_SL.name
                        if (isWin || isLoss) {
                            val side = if (t.side.equals("SHORT", ignoreCase = true)) SignalSide.SHORT else SignalSide.LONG
                            val tick = _marketTicks.value[t.symbol] ?: MarketTick(
                                symbol = t.symbol,
                                displayPair = t.displayPair,
                                lastPrice = t.entryPrice,
                                priceChangePercent24h = 0.0,
                                quoteVolume24hUsdt = 50_000_000.0
                            )
                            val fv = miniBrain.buildFeaturesFromTick(tick, side, macro = _globalMacro.value)
                            trainingSamples += SentinelMiniBrain.OnlineTrainingSample(
                                features = fv.values,
                                isWin = isWin,
                                realizedRr = t.realizedRr
                            )
                        }
                    }
                    alertCoordinator?.let { coord ->
                        updatedTrades.forEach { t ->
                            val prev = previousById[t.id]
                            if (prev != null && !prev.isFilled && t.isFilled && t.status == PaperTradeStatus.OPEN.name) {
                                paperEvents += coord.buildLimitFillEvent(t, settings.watchlistSymbols, nowMs)
                            } else {
                                paperEvents += coord.buildPaperTradeEvent(t, settings.watchlistSymbols, nowMs)
                            }
                        }
                    }
                }
            }

            if (trainingSamples.isNotEmpty() && settings.onDeviceNeuralAiEnabled) {
                val updatedProfile = miniBrain.trainIncrementalBatch(
                    currentProfile = _onlineNeuralProfile.value,
                    samples = trainingSamples,
                    nowMs = nowMs
                )
                _onlineNeuralProfile.value = updatedProfile
                _neuralTrainingStatus.value = updatedProfile.toStatus()
                runCatching { preferences.saveNeuralWeightsJson(miniBrain.serializeProfile(updatedProfile)) }
            }

            if (resolvedCalls > 0 || resolvedTrades > 0) {
                refreshCalibrationProfile()
            }

            val decisions = if (paperEvents.isNotEmpty() && alertCoordinator != null) {
                alertCoordinator.evaluateAndDispatch(paperEvents, settings, nowMs)
            } else {
                emptyList()
            }

            VerificationRunResult(resolvedCalls, resolvedTrades, decisions)
        }
    }

    suspend fun openPaperTrade(signal: TradeSignalEntity): Result<Pair<PaperTradeEntity, List<AlertDeliveryDecision>>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val nowMs = System.currentTimeMillis()
                val settings = preferences.getSettingsSnapshot()
                val livePrice = _marketTicks.value[signal.symbol]?.lastPrice
                    ?.takeIf { it > 0.0 } ?: signal.entryPrice

                val trade = PaperTradeEntity(
                    id = "pt_${signal.symbol}_$nowMs",
                    signalId = signal.id,
                    symbol = signal.symbol,
                    displayPair = signal.displayPair,
                    side = signal.side,
                    entryPrice = livePrice,
                    tp = signal.tp1,
                    sl = signal.stopLoss,
                    leverage = signal.suggestedLeverage,
                    sizeUsdt = signal.positionSizeUsdt,
                    riskAmountUsdt = signal.riskAmountUsdt,
                    status = PaperTradeStatus.OPEN.name,
                    openedAtMs = nowMs,
                    expiresAtMs = nowMs + settings.tradeHorizon.expiryMs,
                    orderType = "MARKET",
                    isFilled = true,
                    filledAtMs = nowMs,
                    tp2 = signal.tp2,
                    setupType = signal.source,
                    signalTier = signal.signalTier
                )
                paperTradeDao.insertTrade(trade)

                val decisions = alertCoordinator?.let { coord ->
                    val evt = coord.buildPaperTradeEvent(trade, settings.watchlistSymbols, nowMs)
                    coord.evaluateAndDispatch(listOf(evt), settings, nowMs)
                }.orEmpty()

                trade to decisions
            }
        }

    suspend fun closePaperTradeManually(tradeId: String): Result<Pair<PaperTradeEntity, List<AlertDeliveryDecision>>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val existing = paperTradeDao.getTradeById(tradeId)
                    ?: throw IllegalArgumentException("الصفقة الورقية غير موجودة")
                if (existing.status != PaperTradeStatus.OPEN.name) {
                    return@runCatching existing to emptyList()
                }
                val nowMs = System.currentTimeMillis()
                val settings = preferences.getSettingsSnapshot()
                val closePx = _marketTicks.value[existing.symbol]?.lastPrice
                    ?.takeIf { it > 0.0 } ?: existing.entryPrice
                val riskDist = abs(existing.entryPrice - existing.sl)
                val sign = if (existing.side.equals("LONG", ignoreCase = true)) 1.0 else -1.0
                val rr = if (riskDist > 0.0) ((closePx - existing.entryPrice) * sign) / riskDist else 0.0
                val pnl = existing.riskAmountUsdt * rr

                val closed = existing.copy(
                    status = PaperTradeStatus.CLOSED_MANUAL.name,
                    closedAtMs = nowMs,
                    closePrice = closePx,
                    realizedRr = rr,
                    realizedPnlUsdt = pnl
                )
                paperTradeDao.updateTrades(listOf(closed))

                val decisions = alertCoordinator?.let { coord ->
                    val evt = coord.buildPaperTradeEvent(closed, settings.watchlistSymbols, nowMs)
                    coord.evaluateAndDispatch(listOf(evt), settings, nowMs)
                }.orEmpty()

                closed to decisions
            }
        }

    private suspend fun ensureExchangeInfoLoaded(nowMs: Long = System.currentTimeMillis()) {
        if (onboardDatesBySymbol.isNotEmpty() && (nowMs - lastExchangeInfoFetchMs) < EXCHANGE_INFO_TTL_MS) {
            return
        }
        val info = runCatching {
            BinanceRateLimiter.shared.execute(estimatedWeight = 40) {
                futuresApi.getExchangeInfo()
            }
        }.getOrNull() ?: return

        val onboardMap = HashMap<String, Long>()
        val activePerps = HashSet<String>()
        for (sym in info.symbols) {
            val clean = sym.symbol.uppercase(Locale.US)
            val isUsdtPerp = sym.quoteAsset.equals("USDT", ignoreCase = true) &&
                sym.status.equals("TRADING", ignoreCase = true) &&
                sym.contractType.equals("PERPETUAL", ignoreCase = true) &&
                clean.endsWith("USDT") &&
                !clean.contains("_")
            if (isUsdtPerp) {
                activePerps.add(clean)
                onboardMap[clean] = sym.onboardDate
            }
        }
        if (activePerps.isNotEmpty()) {
            activeFuturesPerpSymbols = activePerps
            onboardDatesBySymbol = onboardMap
            lastExchangeInfoFetchMs = nowMs
            lightweightAi.updateKnownBinanceSymbols(activePerps)
        }
    }

    suspend fun refreshBinanceMarketData(useWebSocket: Boolean) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        ensureExchangeInfoLoaded(now)

        val startNs = System.nanoTime()
        try {
            val allTickers = BinanceRateLimiter.shared.execute(estimatedWeight = 40) {
                futuresApi.getAllTickers24h()
            }
            val tickers = allTickers.filter { dto ->
                val sym = dto.symbol.uppercase(Locale.US)
                sym.endsWith("USDT") &&
                    !sym.contains("_") &&
                    (activeFuturesPerpSymbols.isEmpty() || sym in activeFuturesPerpSymbols)
            }
            val premiums = runCatching {
                BinanceRateLimiter.shared.execute(estimatedWeight = 1) {
                    futuresApi.getAllPremiumIndex()
                }.associateBy { it.symbol.uppercase(Locale.US) }
            }.getOrDefault(emptyMap())

            val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val map = buildTickMap(tickers, premiums, MarketDataSource.FUTURES_LIVE, now)
            if (map.isNotEmpty()) {
                if (activeFuturesPerpSymbols.isEmpty()) {
                    lightweightAi.updateKnownBinanceSymbols(map.keys)
                }
                _binanceLatencyMs.value = latencyMs
                _marketTicks.value = map
                _binanceStatus.value = BinanceApiConnectionStatus.FUTURES_LIVE
                if (useWebSocket) {
                    webSocketClient.connect(emptySet())
                } else {
                    webSocketClient.disconnect()
                }
                return@withContext
            }
        } catch (e: Exception) {
            SecretRedactor.safeLogWarn(
                "SentinelRepo",
                "Futures REST unavailable, trying public mirror",
                secretsStore.getAllNonBlankSecrets(),
                e
            )
        }

        val mirrorStartNs = System.nanoTime()
        try {
            val spotTickers = mirrorApi.getAllSpotTickers24h().filter { dto ->
                val sym = dto.symbol.uppercase(Locale.US)
                sym.endsWith("USDT") &&
                    !sym.contains("_") &&
                    !sym.endsWith("UPUSDT") &&
                    !sym.endsWith("DOWNUSDT") &&
                    !sym.endsWith("BULLUSDT") &&
                    !sym.endsWith("BEARUSDT")
            }
            val mirrorLatencyMs = ((System.nanoTime() - mirrorStartNs) / 1_000_000L).coerceAtLeast(1L)
            val map = buildTickMap(spotTickers, emptyMap(), MarketDataSource.SPOT_MIRROR, now)
            if (map.isNotEmpty()) {
                if (activeFuturesPerpSymbols.isEmpty()) {
                    lightweightAi.updateKnownBinanceSymbols(map.keys)
                }
                webSocketClient.disconnect()
                _binanceLatencyMs.value = mirrorLatencyMs
                _marketTicks.value = map
                _binanceStatus.value = BinanceApiConnectionStatus.MIRROR_LIVE
                return@withContext
            }
        } catch (e: Exception) {
            SecretRedactor.safeLogWarn(
                "SentinelRepo",
                "Public Binance mirror failed",
                secretsStore.getAllNonBlankSecrets(),
                e
            )
        }

        _binanceStatus.value = BinanceApiConnectionStatus.UNAVAILABLE
    }

    private suspend fun fetchKlines100(
        symbol: String,
        interval: String,
        preferFutures: Boolean,
        limit: Int = 100
    ): Pair<List<KlineCandle>, Boolean> {
        if (preferFutures) {
            val futuresResult = runCatching {
                BinanceRateLimiter.shared.execute(estimatedWeight = 2) {
                    futuresApi.getKlines(symbol = symbol, interval = interval, limit = limit)
                }
            }.getOrNull()
            if (!futuresResult.isNullOrEmpty()) {
                val parsed = verifierEngine.parseBinanceKlines(futuresResult)
                if (parsed.isNotEmpty()) return parsed to false
            }
        }
        val spotResult = runCatching {
            mirrorApi.getSpotKlines(symbol = symbol, interval = interval, limit = limit)
        }.getOrNull()
        if (!spotResult.isNullOrEmpty()) {
            val parsed = verifierEngine.parseBinanceKlines(spotResult)
            if (parsed.isNotEmpty()) return parsed to true
        }
        return emptyList<KlineCandle>() to false
    }

    private suspend fun fetchBtc15mCandlesCached(
        preferFutures: Boolean,
        nowMs: Long
    ): List<KlineCandle> {
        val cached = cachedBtc15m
        if (cached != null && (nowMs - cached.first) < 3 * 60_000L && cached.second.isNotEmpty()) {
            return cached.second
        }
        val (candles, _) = fetchKlines100("BTCUSDT", "15m", preferFutures, limit = 100)
        if (candles.isNotEmpty()) {
            cachedBtc15m = nowMs to candles
        }
        return candles
    }

    suspend fun enrichCandidateMarketValidation(symbol: String): MarketTick? = withContext(Dispatchers.IO) {
        val cleanSymbol = symbol.uppercase(Locale.US)
        val baseTick = _marketTicks.value[cleanSymbol] ?: return@withContext null
        val nowMs = System.currentTimeMillis()
        var effectiveSource = if (
            baseTick.dataSource == MarketDataSource.SPOT_MIRROR ||
            _binanceStatus.value == BinanceApiConnectionStatus.MIRROR_LIVE
        ) {
            MarketDataSource.SPOT_MIRROR
        } else {
            MarketDataSource.FUTURES_LIVE
        }
        val preferFutures = effectiveSource == MarketDataSource.FUTURES_LIVE

        // Fetch 100 candles per timeframe concurrently with bounded rate limiter
        val (k5mRes, k15mRes, k1hRes, k4hRes) = coroutineScope {
            val d5m = async { fetchKlines100(cleanSymbol, "5m", preferFutures) }
            val d15m = async { fetchKlines100(cleanSymbol, "15m", preferFutures) }
            val d1h = async { fetchKlines100(cleanSymbol, "1h", preferFutures) }
            val d4h = async { fetchKlines100(cleanSymbol, "4h", preferFutures) }
            listOf(d5m.await(), d15m.await(), d1h.await(), d4h.await())
        }

        val candles5m = k5mRes.first
        val candles15m = k15mRes.first
        val candles1h = k1hRes.first
        val candles4h = k4hRes.first
        if (k5mRes.second || k15mRes.second || k1hRes.second || k4hRes.second) {
            effectiveSource = MarketDataSource.SPOT_MIRROR
        }

        // Single source of truth for ATR%: Wilder ATR(14) over 100 candles
        val atrPct5m = TechnicalIndicators.atrPercentWilder(candles5m, 14) ?: baseTick.atrPct5m
        val atrPct15m = TechnicalIndicators.atrPercentWilder(candles15m, 14) ?: baseTick.atrPct15m
        val atrPct1h = TechnicalIndicators.atrPercentWilder(candles1h, 14) ?: baseTick.atrPct1h
        val atrPct4h = TechnicalIndicators.atrPercentWilder(candles4h, 14) ?: baseTick.atrPct4h
        val primaryAtrPct = atrPct15m ?: atrPct1h ?: atrPct5m ?: atrPct4h ?: baseTick.atrPercent

        val rsi15m = TechnicalIndicators.rsiWilder(candles15m, 14) ?: baseTick.rsi15m
        val adx15m = TechnicalIndicators.adxWilder(candles15m, 14) ?: baseTick.adx15m
        val vwapVal = TechnicalIndicators.vwap(candles15m.takeLast(32))
        val vwapBands = TechnicalIndicators.vwapBands(candles15m.takeLast(32))
        val volProfile = TechnicalIndicators.volumeProfile(candles15m.takeLast(64))
        val lastCandleClose = candles15m.lastOrNull()?.close ?: baseTick.lastPrice
        val vwapDistPct = if (vwapVal != null && vwapVal > 0.0 && lastCandleClose > 0.0) {
            ((lastCandleClose - vwapVal) / vwapVal) * 100.0
        } else {
            baseTick.vwapDistancePct
        }

        val ringChanges = webSocketClient.ringBuffer.getWindowChanges(cleanSymbol, nowMs)
        var sparkline = baseTick.sparkline
        var priceChange15mPct = ringChanges.change15mPct ?: baseTick.priceChange15mPct
        var priceChange5mPct = ringChanges.change5mPct ?: baseTick.priceChange5mPct
        var priceChange1hPct = ringChanges.change1hPct ?: baseTick.priceChange1hPct
        val priceChange1mPct = ringChanges.change1mPct ?: baseTick.priceChange1mPct
        var volumeVsAvgRatio = baseTick.volumeVsAvgRatio

        if (candles15m.isNotEmpty()) {
            sparkline = candles15m.takeLast(24).map { it.close }
            if (ringChanges.change15mPct == null && candles15m.size >= 2) {
                val prev = candles15m[candles15m.lastIndex - 1].close
                val curr = candles15m.last().close
                if (prev > 0.0) priceChange15mPct = ((curr - prev) / prev) * 100.0
            }
            if (candles15m.size >= 5) {
                val quoteVols = candles15m.takeLast(24).map { c ->
                    if (c.quoteVolume > 0.0) c.quoteVolume else c.baseVolume * c.close
                }
                val avgPrev = quoteVols.dropLast(1).average().coerceAtLeast(1.0)
                volumeVsAvgRatio = (quoteVols.last() / avgPrev).coerceIn(0.1, 20.0)
            }
        }
        if (priceChange5mPct == null && candles5m.size >= 2) {
            val prev = candles5m[candles5m.lastIndex - 1].close
            val curr = candles5m.last().close
            if (prev > 0.0) priceChange5mPct = ((curr - prev) / prev) * 100.0
        }
        if (priceChange1hPct == null && candles1h.size >= 2) {
            val prev = candles1h[candles1h.lastIndex - 1].close
            val curr = candles1h.last().close
            if (prev > 0.0) priceChange1hPct = ((curr - prev) / prev) * 100.0
        }

        val settings = preferences.getSettingsSnapshot()
        var spreadPct = baseTick.spreadPercent
        var bidDepth05 = baseTick.bidDepth05PctUsdt
        var askDepth05 = baseTick.askDepth05PctUsdt
        val obImbSnap = webSocketClient.getOrderBookImbalance(cleanSymbol, nowMs)
        var orderBookImbalancePct = obImbSnap?.imbalancePct ?: baseTick.orderBookImbalancePct

        val depth = if (effectiveSource == MarketDataSource.FUTURES_LIVE) {
            runCatching {
                BinanceRateLimiter.shared.execute(estimatedWeight = 2) {
                    futuresApi.getOrderBookDepth(cleanSymbol, 20)
                }
            }.recoverCatching {
                mirrorApi.getSpotDepth(cleanSymbol, 20)
            }.getOrNull()
        } else {
            runCatching { mirrorApi.getSpotDepth(cleanSymbol, 20) }.getOrNull()
        }

        val refPx = if (lastCandleClose > 0.0) lastCandleClose else baseTick.lastPrice
        if (depth != null && depth.bids.isNotEmpty() && depth.asks.isNotEmpty()) {
            val bestBid = depth.bids.firstOrNull()?.firstOrNull()?.toDoubleOrNull() ?: 0.0
            val bestAsk = depth.asks.firstOrNull()?.firstOrNull()?.toDoubleOrNull() ?: 0.0
            if (bestBid > 0.0 && bestAsk >= bestBid) {
                spreadPct = ((bestAsk - bestBid) / bestAsk) * 100.0
            }
            if (refPx > 0.0) {
                val lowBound = refPx * 0.995
                val highBound = refPx * 1.005
                var bSum = 0.0
                for (lvl in depth.bids) {
                    val p = lvl.getOrNull(0)?.toDoubleOrNull() ?: continue
                    val q = lvl.getOrNull(1)?.toDoubleOrNull() ?: continue
                    if (p >= lowBound) bSum += p * q
                }
                var aSum = 0.0
                for (lvl in depth.asks) {
                    val p = lvl.getOrNull(0)?.toDoubleOrNull() ?: continue
                    val q = lvl.getOrNull(1)?.toDoubleOrNull() ?: continue
                    if (p <= highBound) aSum += p * q
                }
                bidDepth05 = bSum
                askDepth05 = aSum
                if (orderBookImbalancePct == null && (bSum + aSum) > 0.0) {
                    orderBookImbalancePct = ((bSum - aSum) / (bSum + aSum)) * 100.0
                }
            }
        }

        var oiChange15mPct: Double? = null
        var openInterestUsdt: Double? = null
        var longAccountRatioPct: Double? = null
        var longShortRatio: Double? = null
        var topTraderLongPct: Double? = baseTick.topTraderLongAccountRatioPct
        var takerBuySellRatio: Double? = baseTick.takerBuySellRatio
        var basisPercent: Double? = baseTick.basisPercent
        var crossExchangeScore: Int? = baseTick.crossExchangeAgreementScore
        var hlFundingPct: Double? = baseTick.hyperliquidFundingPct
        var hlOiUsdt: Double? = baseTick.hyperliquidOiUsdt
        var dexLiquidityUsdt: Double? = baseTick.dexLiquidityUsdt
        var spotCvdUsdt: Double? = baseTick.spotCvdUsdt
        var fundingRate = 0.0
        var markPrice = baseTick.markPrice
        var oiBars = emptyList<OiHistoryBar>()

        if (effectiveSource == MarketDataSource.FUTURES_LIVE) {
            oiChange15mPct = baseTick.oiChange15mPct
            openInterestUsdt = baseTick.openInterestUsdt
            longAccountRatioPct = baseTick.longAccountRatioPct
            longShortRatio = baseTick.longShortRatio
            val liveMark = webSocketClient.liveMarkPrices.value[cleanSymbol]
            fundingRate = liveMark?.fundingRate ?: baseTick.fundingRate
            markPrice = liveMark?.markPrice ?: baseTick.markPrice

            coroutineScope {
                val oiDef = async {
                    runCatching {
                        BinanceRateLimiter.shared.execute(estimatedWeight = 1) {
                            futuresApi.getOpenInterestHist(cleanSymbol, "15m", 60)
                        }
                    }.getOrNull()
                }
                val lsDef = async {
                    runCatching {
                        BinanceRateLimiter.shared.execute(estimatedWeight = 1) {
                            futuresApi.getGlobalLongShortAccountRatio(cleanSymbol, "15m", 2)
                        }
                    }.getOrNull()
                }
                val topDef = async {
                    runCatching {
                        BinanceRateLimiter.shared.execute(estimatedWeight = 1) {
                            futuresApi.getTopLongShortPositionRatio(cleanSymbol, "15m", 2)
                        }
                    }.getOrNull()
                }
                val takerDef = async {
                    runCatching {
                        BinanceRateLimiter.shared.execute(estimatedWeight = 1) {
                            futuresApi.getTakerLongShortRatio(cleanSymbol, "15m", 2)
                        }
                    }.getOrNull()
                }
                val spotDef = async {
                    runCatching { mirrorApi.getSpotPrice(cleanSymbol) }.getOrNull()
                }
                val spotKlinesDef = async {
                    runCatching { mirrorApi.getSpotKlines(cleanSymbol, "15m", 24) }
                        .getOrNull()
                        ?.let { verifierEngine.parseBinanceKlines(it) }
                        .orEmpty()
                }
                val crossDef = async {
                    if (settings.crossExchangeApisEnabled && !settings.batterySaverMode) {
                        runCatching {
                            externalIntelClient.fetchCrossExchangeSnapshot(
                                symbol = cleanSymbol,
                                binanceOiUsdt = openInterestUsdt,
                                binanceFundingPct = fundingRate * 100.0,
                                includeHyperliquid = settings.hyperliquidEnabled && !settings.batterySaverMode,
                                nowMs = nowMs
                            )
                        }.getOrNull()
                    } else null
                }
                val dexDef = async {
                    if (settings.dexScreenerEnabled && !settings.batterySaverMode) {
                        runCatching { externalIntelClient.fetchDexOnChainSnapshot(cleanSymbol) }.getOrNull()
                    } else null
                }

                val oiHist = oiDef.await()
                if (!oiHist.isNullOrEmpty()) {
                    val parsedBars = mutableListOf<OiHistoryBar>()
                    val vals = oiHist.mapNotNull { dto ->
                        val v = dto.sumOpenInterestValue?.toDoubleOrNull() ?: dto.sumOpenInterest?.toDoubleOrNull()
                        if (v != null && v > 0.0 && dto.timestamp > 0L) {
                            parsedBars.add(OiHistoryBar(dto.timestamp, v))
                        }
                        v
                    }
                    oiBars = parsedBars
                    if (parsedBars.isNotEmpty()) {
                        cachedOiHistoryBySymbol[cleanSymbol] = parsedBars
                    }
                    if (vals.size >= 2 && vals[vals.lastIndex - 1] > 0.0) {
                        val prevOi = vals[vals.lastIndex - 1]
                        val currOi = vals.last()
                        oiChange15mPct = ((currOi - prevOi) / prevOi) * 100.0
                        openInterestUsdt = oiHist.last().sumOpenInterestValue?.toDoubleOrNull()
                    }
                }

                val latestLs = lsDef.await()?.lastOrNull()
                if (latestLs != null) {
                    latestLs.longAccount?.toDoubleOrNull()?.let {
                        longAccountRatioPct = (it * 100.0).coerceIn(0.0, 100.0)
                    }
                    longShortRatio = latestLs.longShortRatio?.toDoubleOrNull()
                }

                topDef.await()?.lastOrNull()?.longAccount?.toDoubleOrNull()?.let {
                    topTraderLongPct = (it * 100.0).coerceIn(0.0, 100.0)
                }
                takerDef.await()?.lastOrNull()?.buySellRatio?.toDoubleOrNull()?.let {
                    takerBuySellRatio = it
                }
                spotDef.await()?.price?.toDoubleOrNull()?.let { spotPx ->
                    if (spotPx > 0.0 && refPx > 0.0) {
                        basisPercent = ((refPx - spotPx) / spotPx) * 100.0
                    }
                }
                spotCvdUsdt = TechnicalIndicators.computeOrderFlow(spotKlinesDef.await())?.cvdUsdt
                crossDef.await()?.let {
                    crossExchangeScore = it.agreementScore
                    hlFundingPct = it.hyperliquidFundingPct
                    hlOiUsdt = it.hyperliquidOiUsdt
                }
                dexDef.await()?.let { dexLiquidityUsdt = it.dexLiquidityUsdt }
            }
        }

        val perpCvdUsdt = TechnicalIndicators.computeOrderFlow(candles15m.takeLast(24))?.cvdUsdt
        val hasSpotPerpDiv = spotCvdUsdt != null && perpCvdUsdt != null &&
            ((spotCvdUsdt > 0.0 && perpCvdUsdt < 0.0) || (spotCvdUsdt < 0.0 && perpCvdUsdt > 0.0))

        val liqHeatmap = LiquidationHeatmapEngine.estimateHeatmap(
            currentPrice = refPx,
            candles = candles15m.takeLast(96),
            oiHistory = oiBars,
            basisPct = basisPercent
        )
        val btc15m = if (cleanSymbol != "BTCUSDT") fetchBtc15mCandlesCached(preferFutures, nowMs) else emptyList()
        val betaCorr = if (btc15m.size >= 12 && candles15m.size >= 12) {
            TechnicalIndicators.computeBetaAndCorrelation(candles15m, btc15m, lookback = 60)
        } else null
        val killzone = if (settings.killzoneFilterEnabled) TechnicalIndicators.activeKillzoneUtc(nowMs) else null
        val baseCoin = cleanSymbol.removeSuffix("USDT").uppercase(Locale.US)
        val hlWhaleBias = _hyperliquidWhales.value?.perAssetLongSharePct?.get(baseCoin)?.let { (it - 50.0) * 2.0 }
            ?: _hyperliquidWhales.value?.netWhaleBiasPct

        // Liquidations & Whale Prints strictly from WebSocket rolling 15m buffers (or null/0 when unavailable)
        val liqStats = if (effectiveSource == MarketDataSource.FUTURES_LIVE) {
            webSocketClient.getLiquidations15m(cleanSymbol, nowMs)
        } else null
        val whaleFlow = webSocketClient.getWhaleFlow15m(cleanSymbol, nowMs)

        val enriched = baseTick.copy(
            lastPrice = if (lastCandleClose > 0.0) lastCandleClose else baseTick.lastPrice,
            fundingRate = fundingRate,
            markPrice = markPrice,
            priceChange1mPct = priceChange1mPct,
            priceChange5mPct = priceChange5mPct,
            priceChange15mPct = priceChange15mPct,
            priceChange1hPct = priceChange1hPct,
            atrPercent = primaryAtrPct,
            atrPct5m = atrPct5m,
            atrPct15m = atrPct15m,
            atrPct1h = atrPct1h,
            atrPct4h = atrPct4h,
            rsi15m = rsi15m,
            adx15m = adx15m,
            vwapDistancePct = vwapDistPct,
            spreadPercent = spreadPct,
            orderBookImbalancePct = orderBookImbalancePct,
            bidDepth05PctUsdt = bidDepth05,
            askDepth05PctUsdt = askDepth05,
            oiChange15mPct = oiChange15mPct,
            openInterestUsdt = openInterestUsdt,
            longAccountRatioPct = longAccountRatioPct,
            longShortRatio = longShortRatio,
            topTraderLongAccountRatioPct = topTraderLongPct,
            takerBuySellRatio = takerBuySellRatio,
            basisPercent = basisPercent,
            whalePrintCount15m = whaleFlow?.whalePrintCount15m ?: baseTick.whalePrintCount15m,
            whaleNetBuyUsdt15m = whaleFlow?.whaleNetBuyUsdt15m ?: baseTick.whaleNetBuyUsdt15m,
            crossExchangeAgreementScore = crossExchangeScore,
            dexLiquidityUsdt = dexLiquidityUsdt,
            spotCvdUsdt = spotCvdUsdt,
            futuresCvdUsdt = perpCvdUsdt,
            hasSpotPerpCvdDivergence = hasSpotPerpDiv,
            spoofingDetected = obImbSnap?.spoofingDetected == true,
            spoofingWarningAr = obImbSnap?.spoofingNoteAr,
            hyperliquidFundingPct = hlFundingPct,
            hyperliquidOiUsdt = hlOiUsdt,
            hyperliquidWhaleBiasPct = hlWhaleBias,
            btcBeta60 = betaCorr?.beta,
            btcCorrelation60 = betaCorr?.correlation,
            killzoneLabelAr = killzone?.shortTag,
            volumeProfilePoc = volProfile?.poc,
            volumeProfileVah = volProfile?.vah,
            volumeProfileVal = volProfile?.valLow,
            vwapUpper15Sigma = vwapBands?.upper15Sigma,
            vwapLower15Sigma = vwapBands?.lower15Sigma,
            nearestShortLiqPrice = liqHeatmap?.nearestShortLiqAbove?.price,
            nearestLongLiqPrice = liqHeatmap?.nearestLongLiqBelow?.price,
            volumeVsAvgRatio = volumeVsAvgRatio,
            recentLiquidationsUsdt = liqStats?.totalNotionalUsdt,
            buyLiquidations15mUsdt = liqStats?.buyNotionalUsdt,
            sellLiquidations15mUsdt = liqStats?.sellNotionalUsdt,
            dataSource = effectiveSource,
            sparkline = sparkline,
            updatedAtMs = nowMs
        )
        _marketTicks.value = _marketTicks.value.toMutableMap().apply { put(cleanSymbol, enriched) }
        enriched
    }

    suspend fun run15MinuteScanAndGenerateSignals(
        bypassRateLimit: Boolean = false,
        batterySaverActive: Boolean = false
    ): List<MomentumCandidate> = withContext(Dispatchers.IO) {
        val (candidates, _) = runScanInternal(bypassRateLimit, batterySaverActive)
        candidates
    }

    suspend fun runBackgroundMonitorCycle(
        batterySaverActive: Boolean
    ): List<AlertDeliveryDecision> = withContext(Dispatchers.IO) {
        refreshBinanceMarketData(
            useWebSocket = !batterySaverActive && preferences.getSettingsSnapshot().useWebSocketLive
        )
        val (candidates, generatedSignals) = runScanInternal(
            bypassRateLimit = false,
            batterySaverActive = batterySaverActive
        )
        val verifyResult = verifyOpenCallsNow().getOrNull()

        val settings = preferences.getSettingsSnapshot()
        val now = System.currentTimeMillis()
        val coordinator = alertCoordinator ?: return@withContext emptyList()
        val candidateEvents = coordinator.buildCandidateEvents(
            signals = generatedSignals,
            candidates = candidates,
            previousRanks = previousCandidateRanks,
            settings = settings,
            nowMs = now
        )
        val decisions = coordinator.evaluateAndDispatch(candidateEvents, settings, now) +
            (verifyResult?.alertDecisions ?: emptyList())

        // Update previous ranks AFTER evaluating jumps
        previousCandidateRanks.clear()
        candidates.forEachIndexed { idx, c ->
            previousCandidateRanks[c.symbol.uppercase(Locale.US)] = idx + 1
        }
        decisions
    }

    private suspend fun runScanInternal(
        bypassRateLimit: Boolean,
        batterySaverActive: Boolean
    ): Pair<List<MomentumCandidate>, List<TradeSignalEntity>> {
        val now = System.currentTimeMillis()
        val settings = preferences.settingsFlow.first()
        latestTelegramWebFallbackEnabled = settings.telegramPublicWebFallbackEnabled
        _latestManualUrl.value = settings.externalFeedUrl
        if (settings.crossExchangeApisEnabled && !batterySaverActive) {
            runCatching { _globalMacro.value = externalIntelClient.fetchGlobalMacroSnapshot() }
        }
        if (settings.hyperliquidEnabled && !batterySaverActive) {
            runCatching {
                _hyperliquidWhales.value = externalIntelClient.fetchHyperliquidWhaleSummary(
                    settings.hyperliquidWhaleWallets,
                    now
                )
            }
        }
        val activeMacro = _globalMacro.value

        val effectiveSourcesConfig = if (batterySaverActive) {
            // Skip heavier polling sources in battery-saver mode
            _sourcesConfig.value.copy(
                redditEnabled = false,
                coinGeckoEnabled = false
            )
        } else {
            _sourcesConfig.value
        }

        val coordResult = sourceCoordinator.fetchAllEnabled(
            config = effectiveSourcesConfig,
            since = now - 35 * 60_000L,
            bypassRateLimit = bypassRateLimit
        )
        if (coordResult.deduplicatedPosts.isNotEmpty()) {
            ingestRawPosts(coordResult.deduplicatedPosts)
        }

        val posts = postDao.getPostsSince(now - 35 * 60_000L)
        val creators = creatorDao.getAllCreatorsSnapshot().associateBy { it.handle }

        val wsTicks = webSocketClient.liveTickers.value
        val wsMarkPrices = webSocketClient.liveMarkPrices.value
        val currentSource = if (_binanceStatus.value == BinanceApiConnectionStatus.MIRROR_LIVE) {
            MarketDataSource.SPOT_MIRROR
        } else {
            MarketDataSource.FUTURES_LIVE
        }
        val mergedTicks = _marketTicks.value.toMutableMap()
        for ((sym, ws) in wsTicks) {
            if (activeFuturesPerpSymbols.isNotEmpty() && sym !in activeFuturesPerpSymbols) continue
            val existing = mergedTicks[sym]
            val ringChanges = webSocketClient.ringBuffer.getWindowChanges(sym, now)
            val liqStats = if (currentSource == MarketDataSource.FUTURES_LIVE) {
                webSocketClient.getLiquidations15m(sym, now)
            } else {
                null
            }
            val whaleFlow = webSocketClient.getWhaleFlow15m(sym, now)
            val obImb = webSocketClient.getOrderBookImbalance(sym, now)
            val mark = wsMarkPrices[sym]
            if (existing != null) {
                mergedTicks[sym] = existing.copy(
                    lastPrice = ws.lastPrice,
                    priceChangePercent24h = ws.changePercent24h,
                    quoteVolume24hUsdt = maxOf(existing.quoteVolume24hUsdt, ws.quoteVolume),
                    fundingRate = if (currentSource == MarketDataSource.FUTURES_LIVE) {
                        mark?.fundingRate ?: existing.fundingRate
                    } else 0.0,
                    markPrice = mark?.markPrice ?: existing.markPrice,
                    priceChange1mPct = ringChanges.change1mPct ?: existing.priceChange1mPct,
                    priceChange5mPct = ringChanges.change5mPct ?: existing.priceChange5mPct,
                    priceChange15mPct = ringChanges.change15mPct ?: existing.priceChange15mPct,
                    priceChange1hPct = ringChanges.change1hPct ?: existing.priceChange1hPct,
                    orderBookImbalancePct = obImb?.imbalancePct ?: existing.orderBookImbalancePct,
                    spoofingDetected = obImb?.spoofingDetected ?: existing.spoofingDetected,
                    spoofingWarningAr = obImb?.spoofingNoteAr ?: existing.spoofingWarningAr,
                    whalePrintCount15m = whaleFlow?.whalePrintCount15m ?: existing.whalePrintCount15m,
                    whaleNetBuyUsdt15m = whaleFlow?.whaleNetBuyUsdt15m ?: existing.whaleNetBuyUsdt15m,
                    recentLiquidationsUsdt = liqStats?.totalNotionalUsdt,
                    buyLiquidations15mUsdt = liqStats?.buyNotionalUsdt,
                    sellLiquidations15mUsdt = liqStats?.sellNotionalUsdt,
                    updatedAtMs = ws.timestampMs
                )
            } else {
                mergedTicks[sym] = MarketTick(
                    symbol = sym,
                    displayPair = sym.removeSuffix("USDT") + "/USDT",
                    lastPrice = ws.lastPrice,
                    priceChangePercent24h = ws.changePercent24h,
                    quoteVolume24hUsdt = ws.quoteVolume,
                    fundingRate = if (currentSource == MarketDataSource.FUTURES_LIVE) mark?.fundingRate ?: 0.0 else 0.0,
                    markPrice = mark?.markPrice ?: ws.lastPrice,
                    high24h = ws.highPrice,
                    low24h = ws.lowPrice,
                    atrPercent = 0.0,
                    priceChange1mPct = ringChanges.change1mPct,
                    priceChange5mPct = ringChanges.change5mPct,
                    priceChange15mPct = ringChanges.change15mPct ?: 0.0,
                    priceChange1hPct = ringChanges.change1hPct,
                    orderBookImbalancePct = obImb?.imbalancePct,
                    whalePrintCount15m = whaleFlow?.whalePrintCount15m ?: 0,
                    whaleNetBuyUsdt15m = whaleFlow?.whaleNetBuyUsdt15m ?: 0.0,
                    recentLiquidationsUsdt = liqStats?.totalNotionalUsdt,
                    buyLiquidations15mUsdt = liqStats?.buyNotionalUsdt,
                    sellLiquidations15mUsdt = liqStats?.sellNotionalUsdt,
                    dataSource = currentSource,
                    updatedAtMs = ws.timestampMs
                )
            }
        }
        _marketTicks.value = mergedTicks

        // Phase 1 (Cheap): Market-First Discovery across all liquid USDT-M pairs (>= 14 days old)
        val discoveredMovers = if (settings.marketDiscoveryEnabled) {
            marketDiscoveryEngine.rankTopLiquidMovers(
                ticks = mergedTicks,
                onboardDatesMs = onboardDatesBySymbol,
                settings = settings,
                nowMs = now,
                maxCount = if (batterySaverActive) 8 else MarketDiscoveryEngine.PHASE2_TOP_LIMIT
            )
        } else {
            emptyList()
        }

        val initialCandidates = scannerEngine.scan15MinuteWindow(
            posts = posts,
            marketTicks = mergedTicks,
            creators = creators,
            nowMs = now,
            settings = settings,
            discoveredCandidates = discoveredMovers
        )

        // Keep WebSocket Sniper Streams (@aggTrade + @depth10) subscribed on top watchlist + movers
        if (settings.useWebSocketLive && !batterySaverActive && currentSource == MarketDataSource.FUTURES_LIVE) {
            val sniperSyms = (settings.watchlistSymbols + initialCandidates.take(5).map { it.symbol })
                .distinct()
                .take(8)
            webSocketClient.subscribeSniperSymbols(sniperSyms.toSet())
        }

        // Phase 2 (Rate-limited): Enrich Top 25 candidates with 100-candle Wilder ATR, Depth, OI, L/S, Cross-Exchange
        val enrichLimit = if (batterySaverActive) 5 else MarketDiscoveryEngine.PHASE2_TOP_LIMIT
        val semaphore = Semaphore(4)
        val enrichedCandidates = coroutineScope {
            initialCandidates.mapIndexed { idx, candidate ->
                if (idx < enrichLimit) {
                    async {
                        semaphore.withPermit {
                            val enrichedTick = enrichCandidateMarketValidation(candidate.symbol) ?: candidate.marketTick
                            if (enrichedTick != null) {
                                val hasNews = posts.any {
                                    it.extractedSymbol == candidate.symbol && !it.isDuplicateOrSpam &&
                                        (it.sourceId == "CRYPTOPANIC" || (it.isVerifiedCreator && it.engagementCount >= 50))
                                }
                                val conf = marketConfirmationEngine.evaluate(
                                    tick = enrichedTick,
                                    settings = settings,
                                    hasVerifiedNewsCatalyst = hasNews,
                                    macro = activeMacro
                                )
                                candidate.copy(marketTick = enrichedTick, futuresConfirmation = conf)
                            } else {
                                candidate
                            }
                        }
                    }
                } else {
                    async { candidate }
                }
            }.awaitAll()
        }

        // Refresh Sniper Radar over top enriched symbols
        updateSniperRadarFromCandidates(enrichedCandidates.take(8), settings, activeMacro, now)

        val postsBySymbol = posts.groupBy { it.extractedSymbol }
        val briefEnrichedCandidates = if (batterySaverActive) {
            enrichedCandidates
        } else {
            aiAnalyst.enrichTopCandidatesWithBriefs(
                candidates = enrichedCandidates,
                postsBySymbol = postsBySymbol,
                creators = creators
            )
        }

        val newSuspicionEvents = mutableListOf<SuspicionEvent>()
        for (cand in briefEnrichedCandidates) {
            val report = cand.coordinationReport ?: continue
            if (report.isSuspicious) {
                val latestEvent = suspicionEventDao.getLatestForSymbol(cand.symbol)
                if (latestEvent == null || (now - latestEvent.detectedAtMs) >= 10 * 60_000L) {
                    newSuspicionEvents.add(
                        SuspicionEvent(
                            id = "susp_${cand.symbol}_${now / 60_000L}",
                            symbol = cand.symbol,
                            displayPair = cand.displayPair,
                            suspicionScore = report.suspicionScore,
                            thresholdUsed = settings.suspicionThreshold,
                            reasonsJoined = report.reasons.joinToString("||"),
                            samplePostCount = report.analyzedPostsCount,
                            newAccountsPercent = (report.newAccountRatio * 100.0).roundToInt(),
                            detectedAtMs = now
                        )
                    )
                }
            }
        }
        if (newSuspicionEvents.isNotEmpty()) {
            suspicionEventDao.insertEvents(newSuspicionEvents)
        }

        val newSignals = mutableListOf<TradeSignalEntity>()
        for (candidate in briefEnrichedCandidates.take(4)) {
            val tick = candidate.marketTick ?: continue
            val existing = signalDao.getLatestSignalForSymbol(candidate.symbol)
            if (existing == null || existing.status == SignalStatus.PENDING.name || existing.status == SignalStatus.REJECTED_RISK.name) {
                val signal = riskEngine.buildSignal(
                    candidate = candidate,
                    tick = tick,
                    settings = settings,
                    nowMs = now
                )
                newSignals.add(signal)
            }
        }
        if (newSignals.isNotEmpty()) {
            signalDao.insertSignals(newSignals)
        }

        runPeriodicRetentionIfDue(settings.postRetentionDays, now)
        _lastScanTimestampMs.value = now
        return briefEnrichedCandidates to newSignals
    }

    private suspend fun updateSniperRadarFromCandidates(
        candidates: List<MomentumCandidate>,
        settings: RiskSettings,
        macro: GlobalMacroSnapshot?,
        nowMs: Long
    ) {
        val cal = _calibrationProfile.value
        val onlineProfile = _onlineNeuralProfile.value
        val preferFutures = _binanceStatus.value != BinanceApiConnectionStatus.MIRROR_LIVE
        val btc15m = fetchBtc15mCandlesCached(preferFutures, nowMs)
        val sem = Semaphore(3)
        val detected = coroutineScope {
            candidates.mapNotNull { it.marketTick }.map { tick ->
                async {
                    sem.withPermit {
                        val (k5, _) = fetchKlines100(tick.symbol, "5m", preferFutures, limit = 160)
                        val (k15, _) = fetchKlines100(tick.symbol, "15m", preferFutures, limit = 100)
                        val oiBars = cachedOiHistoryBySymbol[tick.symbol].orEmpty()
                        entrySniperEngine.scanSymbol(
                            tick = tick,
                            candles5m = k5,
                            candles15m = k15,
                            settings = settings,
                            btcRegime = null,
                            macro = macro,
                            calibrationProfile = cal,
                            onlineNeuralProfile = onlineProfile,
                            candles15mBtc = btc15m,
                            oiHistory = oiBars,
                            nowMs = nowMs
                        )
                    }
                }
            }.awaitAll().filterNotNull()
        }.sortedByDescending { it.confidenceScore }
        _sniperOpportunities.value = detected
    }

    suspend fun refreshMacroAndSniperNow() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val settings = preferences.getSettingsSnapshot()
        if (settings.crossExchangeApisEnabled) {
            runCatching { _globalMacro.value = externalIntelClient.fetchGlobalMacroSnapshot() }
        }
        if (settings.hyperliquidEnabled && !settings.batterySaverMode) {
            runCatching {
                _hyperliquidWhales.value = externalIntelClient.fetchHyperliquidWhaleSummary(
                    settings.hyperliquidWhaleWallets,
                    now
                )
            }
        }
        refreshCalibrationProfile()
        val topTicks = (settings.watchlistSymbols.mapNotNull { _marketTicks.value[it] } +
            _marketTicks.value.values.sortedByDescending { abs(it.priceChangePercent24h) }.take(6))
            .distinctBy { it.symbol }
            .take(6)
        val sem = Semaphore(3)
        val macro = _globalMacro.value
        val cal = _calibrationProfile.value
        val onlineProfile = _onlineNeuralProfile.value
        val preferFutures = _binanceStatus.value != BinanceApiConnectionStatus.MIRROR_LIVE
        val btc15m = fetchBtc15mCandlesCached(preferFutures, now)
        val found = coroutineScope {
            topTicks.map { baseTick ->
                async {
                    sem.withPermit {
                        val tick = enrichCandidateMarketValidation(baseTick.symbol) ?: baseTick
                        val (k5, _) = fetchKlines100(tick.symbol, "5m", preferFutures, limit = 160)
                        val (k15, _) = fetchKlines100(tick.symbol, "15m", preferFutures, limit = 100)
                        val oiBars = cachedOiHistoryBySymbol[tick.symbol].orEmpty()
                        entrySniperEngine.scanSymbol(
                            tick = tick,
                            candles5m = k5,
                            candles15m = k15,
                            settings = settings,
                            btcRegime = null,
                            macro = macro,
                            calibrationProfile = cal,
                            onlineNeuralProfile = onlineProfile,
                            candles15mBtc = btc15m,
                            oiHistory = oiBars,
                            nowMs = now
                        )
                    }
                }
            }.awaitAll().filterNotNull()
        }.sortedByDescending { it.confidenceScore }
        _sniperOpportunities.value = found
    }

    suspend fun evaluateAlertsForForegroundScan(
        candidates: List<MomentumCandidate>,
        signals: List<TradeSignalEntity>
    ): List<AlertDeliveryDecision> = withContext(Dispatchers.IO) {
        val coordinator = alertCoordinator ?: return@withContext emptyList()
        val settings = preferences.getSettingsSnapshot()
        val now = System.currentTimeMillis()
        val events = coordinator.buildCandidateEvents(
            signals = signals,
            candidates = candidates,
            previousRanks = previousCandidateRanks,
            settings = settings,
            nowMs = now
        ) + _sniperOpportunities.value
            .filter { it.confidenceScore >= 72 }
            .take(2)
            .map { coordinator.buildSniperEvent(it, settings.watchlistSymbols, now) }

        previousCandidateRanks.clear()
        candidates.forEachIndexed { idx, c ->
            previousCandidateRanks[c.symbol.uppercase(Locale.US)] = idx + 1
        }
        coordinator.evaluateAndDispatch(events, settings, now)
    }

    private suspend fun runPeriodicRetentionIfDue(retentionDays: Int, nowMs: Long = System.currentTimeMillis()) {
        if (nowMs - lastRetentionCleanupMs >= 6 * 60 * 60 * 1000L) {
            runRetentionCleanupNow(retentionDays, nowMs)
            lastRetentionCleanupMs = nowMs
        }
    }

    suspend fun runRetentionCleanupNow(
        retentionDays: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Int = withContext(Dispatchers.IO) {
        RetentionCleaner(RoomRetentionPostStore(postDao))
            .cleanupOldPosts(retentionDays = retentionDays, nowMs = nowMs)
    }

    // Native Room SQLite LIMIT/OFFSET Paging queries
    suspend fun loadTrackedCallsPage(limit: Int, offset: Int): List<TrackedCall> =
        withContext(Dispatchers.IO) { trackedCallDao.getCallsPage(limit, offset) }

    suspend fun getTrackedCallsCount(): Int =
        withContext(Dispatchers.IO) { trackedCallDao.getCallsCount() }

    suspend fun loadPaperTradesPage(limit: Int, offset: Int): List<PaperTradeEntity> =
        withContext(Dispatchers.IO) { paperTradeDao.getTradesPage(limit, offset) }

    suspend fun getPaperTradesCount(): Int =
        withContext(Dispatchers.IO) { paperTradeDao.getTradesCount() }

    suspend fun loadSuspicionEventsPage(limit: Int, offset: Int): List<SuspicionEvent> =
        withContext(Dispatchers.IO) { suspicionEventDao.getEventsPage(limit, offset) }

    suspend fun getSuspicionEventsCount(): Int =
        withContext(Dispatchers.IO) { suspicionEventDao.getEventsCount() }

    suspend fun toggleWatchlistSymbol(symbol: String): Boolean = withContext(Dispatchers.IO) {
        val clean = symbol.trim().uppercase(Locale.US)
        var nowWatched = false
        preferences.updateSettings { current ->
            val nextSet = current.watchlistSymbols.toMutableSet()
            if (clean in nextSet) {
                nextSet.remove(clean)
                nowWatched = false
            } else {
                nextSet.add(clean)
                nowWatched = true
            }
            current.copy(watchlistSymbols = nextSet)
        }
        nowWatched
    }

    suspend fun deleteAllUserData() = withContext(Dispatchers.IO) {
        webSocketClient.disconnect()
        postDao.clearAll()
        signalDao.clearAll()
        trackedCallDao.clearAll()
        creatorDao.clearAll()
        suspicionEventDao.clearAll()
        paperTradeDao.clearAll()
        scanRunDao?.clearAll()
        moverResultDao?.clearAll()
        dailyCandleCacheDao?.clearAll()
        secretsStore.clearAllSecrets()
        preferences.clearAllPreferences()
        alertCoordinator?.let { /* Alert history cleared by prefs if needed */ }
        previousCandidateRanks.clear()
        _sourcesConfig.value = SourcesConfig()
        _lastScanTimestampMs.value = 0L
    }

    fun updateSourcesConfig(config: SourcesConfig) {
        secretsStore.saveSourcesConfig(config)
        _sourcesConfig.value = config
    }

    fun saveSourceCredentials(
        cryptoPanicKey: String,
        coinGeckoKey: String,
        redditClientId: String,
        redditClientSecret: String,
        telegramBotToken: String,
        coinGlassKey: String = ""
    ) {
        secretsStore.saveCredentials(
            cryptoPanicKey = cryptoPanicKey,
            coinGeckoKey = coinGeckoKey,
            redditClientId = redditClientId,
            redditClientSecret = redditClientSecret,
            telegramBotToken = telegramBotToken
        )
        secretsStore.saveCoinGlassApiKey(coinGlassKey)
    }

    suspend fun testSourceConnection(sourceId: SourceId): Result<String> {
        val src = allSources.firstOrNull { it.sourceId == sourceId }
            ?: return Result.failure(IllegalArgumentException("مصدر غير معروف"))
        return src.testConnection()
    }

    suspend fun generateSignalForCandidate(candidate: MomentumCandidate): Result<TradeSignalEntity> =
        withContext(Dispatchers.IO) {
            runCatching {
                val settings = preferences.settingsFlow.first()
                val tick = enrichCandidateMarketValidation(candidate.symbol)
                    ?: throw IllegalStateException("بيانات السوق لـ ${candidate.displayPair} غير متوفرة حالياً من Binance.")
                val cachedBrief = candidate.coinBrief ?: aiAnalyst.getCachedBriefIfValid(candidate.symbol)
                val enrichedCandidate = candidate.copy(marketTick = tick, coinBrief = cachedBrief)
                val signal = riskEngine.buildSignal(enrichedCandidate, tick, settings)
                signalDao.insertSignal(signal)
                signal
            }
        }

    suspend fun updateSignalStatus(signalId: String, status: SignalStatus) {
        signalDao.updateStatus(signalId, status.name)
    }

    suspend fun updateSignalDeepSummary(signalId: String, summary: String) {
        signalDao.updateDeepSummary(signalId, summary)
    }

    suspend fun updateSettings(transform: (RiskSettings) -> RiskSettings) {
        preferences.updateSettings(transform)
    }

    fun disconnectWebSocket() {
        webSocketClient.disconnect()
    }

    fun getRingWindowChanges(symbol: String, nowMs: Long = System.currentTimeMillis()): RingWindowChanges =
        webSocketClient.ringBuffer.getWindowChanges(symbol, nowMs)

    fun getLiquidations15m(symbol: String, nowMs: Long = System.currentTimeMillis()): LiquidationWindowStats? =
        webSocketClient.getLiquidations15m(symbol, nowMs)

    fun getOrderBookImbalance(symbol: String, nowMs: Long = System.currentTimeMillis()) =
        webSocketClient.ringBuffer.getOrderBookImbalance(symbol, nowMs)

    fun getWhaleFlowStats15m(symbol: String, nowMs: Long = System.currentTimeMillis()) =
        webSocketClient.ringBuffer.getWhaleFlowStats15m(symbol, nowMs)

    private fun buildTickMap(
        tickers: List<com.example.data.remote.BinanceTicker24hDto>,
        premiums: Map<String, com.example.data.remote.BinancePremiumIndexDto>,
        dataSource: MarketDataSource,
        nowMs: Long
    ): Map<String, MarketTick> {
        val prevTicks = _marketTicks.value
        val wsMarkPrices = webSocketClient.liveMarkPrices.value
        val result = HashMap<String, MarketTick>(tickers.size)
        for (dto in tickers) {
            val sym = dto.symbol.uppercase(Locale.US)
            val last = dto.lastPrice?.toDoubleOrNull() ?: continue
            val change = dto.priceChangePercent?.toDoubleOrNull() ?: 0.0
            val high = dto.highPrice?.toDoubleOrNull() ?: last
            val low = dto.lowPrice?.toDoubleOrNull() ?: last
            val vol = dto.quoteVolume?.toDoubleOrNull() ?: 0.0
            val prem = premiums[sym]
            val wsMark = wsMarkPrices[sym]
            val funding = if (dataSource == MarketDataSource.FUTURES_LIVE) {
                wsMark?.fundingRate ?: prem?.lastFundingRate?.toDoubleOrNull() ?: 0.0
            } else 0.0
            val mark = wsMark?.markPrice ?: prem?.markPrice?.toDoubleOrNull() ?: last

            val ringChanges = webSocketClient.ringBuffer.getWindowChanges(sym, nowMs)
            val liqStats = if (dataSource == MarketDataSource.FUTURES_LIVE) {
                webSocketClient.getLiquidations15m(sym, nowMs)
            } else null

            val prev = prevTicks[sym]
            val keepCachedIndicators = prev != null && (nowMs - prev.updatedAtMs) < 10 * 60_000L

            result[sym] = MarketTick(
                symbol = sym,
                displayPair = sym.removeSuffix("USDT") + "/USDT",
                lastPrice = last,
                priceChangePercent24h = change,
                quoteVolume24hUsdt = vol,
                high24h = high,
                low24h = low,
                fundingRate = funding,
                markPrice = mark,
                spreadPercent = if (keepCachedIndicators) prev!!.spreadPercent else 0.04,
                atrPercent = if (keepCachedIndicators) prev!!.atrPercent else 0.0,
                atrPct5m = if (keepCachedIndicators) prev!!.atrPct5m else null,
                atrPct15m = if (keepCachedIndicators) prev!!.atrPct15m else null,
                atrPct1h = if (keepCachedIndicators) prev!!.atrPct1h else null,
                atrPct4h = if (keepCachedIndicators) prev!!.atrPct4h else null,
                priceChange1mPct = ringChanges.change1mPct ?: if (keepCachedIndicators) prev!!.priceChange1mPct else null,
                priceChange5mPct = ringChanges.change5mPct ?: if (keepCachedIndicators) prev!!.priceChange5mPct else null,
                priceChange15mPct = ringChanges.change15mPct ?: if (keepCachedIndicators) prev!!.priceChange15mPct else 0.0,
                priceChange1hPct = ringChanges.change1hPct ?: if (keepCachedIndicators) prev!!.priceChange1hPct else null,
                oiChange15mPct = if (dataSource == MarketDataSource.FUTURES_LIVE && keepCachedIndicators) prev!!.oiChange15mPct else null,
                openInterestUsdt = if (dataSource == MarketDataSource.FUTURES_LIVE && keepCachedIndicators) prev!!.openInterestUsdt else null,
                longAccountRatioPct = if (dataSource == MarketDataSource.FUTURES_LIVE && keepCachedIndicators) prev!!.longAccountRatioPct else null,
                longShortRatio = if (dataSource == MarketDataSource.FUTURES_LIVE && keepCachedIndicators) prev!!.longShortRatio else null,
                volumeVsAvgRatio = if (keepCachedIndicators) prev!!.volumeVsAvgRatio else null,
                recentLiquidationsUsdt = liqStats?.totalNotionalUsdt,
                buyLiquidations15mUsdt = liqStats?.buyNotionalUsdt,
                sellLiquidations15mUsdt = liqStats?.sellNotionalUsdt,
                rsi15m = if (keepCachedIndicators) prev!!.rsi15m else null,
                adx15m = if (keepCachedIndicators) prev!!.adx15m else null,
                vwapDistancePct = if (keepCachedIndicators) prev!!.vwapDistancePct else null,
                dataSource = dataSource,
                sparkline = if (keepCachedIndicators) prev!!.sparkline else emptyList(),
                isLiveFromBinance = true,
                updatedAtMs = nowMs
            )
        }
        return result
    }

    companion object {
        private const val EXCHANGE_INFO_TTL_MS = 6L * 60L * 60L * 1000L
    }
}
