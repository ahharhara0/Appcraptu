package com.example.data.repository

import com.example.alerts.SmartAlertCoordinator
import com.example.data.ai.PromptSanitizer
import com.example.data.ai.ResilientAiAnalystService
import com.example.data.local.CreatorDao
import com.example.data.local.DailyCandleCacheDao
import com.example.data.local.DailyCandleCacheEntity
import com.example.data.local.MoverResultDao
import com.example.data.local.MoverResultEntity
import com.example.data.local.ScanRunDao
import com.example.data.local.ScanRunEntity
import com.example.data.local.SentinelPreferences
import com.example.data.local.SocialPostDao
import com.example.data.local.SocialPostEntity
import com.example.data.local.TrackedCall
import com.example.data.local.TrackedCallDao
import com.example.data.local.TrackedCallStatus
import com.example.data.local.TradeSignalDao
import com.example.data.local.TradeSignalEntity
import com.example.data.remote.BinanceFuturesApi
import com.example.data.remote.BinancePublicMirrorApi
import com.example.data.remote.BinanceRateLimiter
import com.example.data.remote.MarketRingBuffer
import com.example.data.sources.CryptoPanicSource
import com.example.data.sources.RedditSource
import com.example.domain.model.AlertCategory
import com.example.domain.model.AlertDeliveryDecision
import com.example.domain.model.BtcRegimeSnapshot
import com.example.domain.model.LiquidityOrderFlowSnapshot
import com.example.domain.model.MarketDataSource
import com.example.domain.model.MarketTick
import com.example.domain.model.MoverAnalysisDetail
import com.example.domain.model.MoverCandidateSeed
import com.example.domain.model.MoverStatus
import com.example.domain.model.PendingAlertEvent
import com.example.domain.model.RiskSettings
import com.example.domain.model.ScanRunStatus
import com.example.domain.model.SignalSide
import com.example.domain.model.SignalStatus
import com.example.domain.model.SourcesConfig
import com.example.domain.model.TimeframeTrend
import com.example.data.local.PaperTradeDao
import com.example.data.local.SecureSecretsStore
import com.example.data.remote.BinancePremiumIndexDto
import com.example.data.remote.ExternalMarketIntelligenceClient
import com.example.domain.model.CalibrationProfileSummary
import com.example.domain.model.GlobalMacroSnapshot
import com.example.engine.CalibrationEngine
import com.example.engine.KlineCandle
import com.example.engine.LightweightAiEngine
import com.example.engine.LiquidationHeatmapEngine
import com.example.engine.MoversAnalyzerEngine
import com.example.engine.MoversJsonCodec
import com.example.engine.MoversQueueCoordinator
import com.example.engine.MoversQueueStore
import com.example.engine.MoversSelectionEngine
import com.example.engine.OiHistoryBar
import com.example.engine.SentinelMiniBrain
import com.example.engine.SignalVerifierEngine
import com.example.engine.TechnicalIndicators
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

class MoversScanCoordinator(
    private val scanRunDao: ScanRunDao,
    private val moverResultDao: MoverResultDao,
    private val dailyCandleCacheDao: DailyCandleCacheDao,
    private val postDao: SocialPostDao,
    private val creatorDao: CreatorDao,
    private val signalDao: TradeSignalDao,
    private val trackedCallDao: TrackedCallDao,
    private val preferences: SentinelPreferences,
    private val futuresApi: BinanceFuturesApi,
    private val mirrorApi: BinancePublicMirrorApi,
    private val ringBuffer: MarketRingBuffer,
    private val cryptoPanicSource: CryptoPanicSource,
    private val redditSource: RedditSource,
    private val lightweightAi: LightweightAiEngine,
    private val aiAnalyst: ResilientAiAnalystService,
    private val verifierEngine: SignalVerifierEngine,
    private val alertCoordinator: SmartAlertCoordinator?,
    private val paperTradeDao: PaperTradeDao? = null,
    private val secretsStore: SecureSecretsStore? = null,
    private val externalIntelClient: ExternalMarketIntelligenceClient = ExternalMarketIntelligenceClient(),
    private val calibrationEngine: CalibrationEngine = CalibrationEngine(),
    private val selectionEngine: MoversSelectionEngine = MoversSelectionEngine(),
    private val analyzerEngine: MoversAnalyzerEngine = MoversAnalyzerEngine(),
    private val getOnlineNeuralProfile: (() -> SentinelMiniBrain.OnlineWeightProfile)? = null
) {
    @Volatile
    private var cachedBtc15m: Pair<Long, List<KlineCandle>>? = null

    val latestScanRun: Flow<ScanRunEntity?> = scanRunDao.observeLatestRun()

    fun observeResultsForRun(runId: String): Flow<List<MoverResultEntity>> =
        moverResultDao.observeResultsForRun(runId)

    private val queueStore = object : MoversQueueStore {
        override suspend fun getActiveRunningRun(): ScanRunEntity? =
            scanRunDao.getActiveRunningRun()

        override suspend fun getResultsForRun(runId: String): List<MoverResultEntity> =
            moverResultDao.getResultsForRun(runId)

        override suspend fun resetAnalyzingToQueued(runId: String) =
            moverResultDao.resetAnalyzingToQueued(runId)

        override suspend fun getRecentFinishedForSymbol(symbol: String, cutoffMs: Long): MoverResultEntity? {
            val latest = moverResultDao.getLatestFinishedForSymbol(symbol) ?: return null
            return if (latest.updatedAtMs >= cutoffMs) latest else null
        }

        override suspend fun upsertResult(result: MoverResultEntity) =
            moverResultDao.upsertResult(result)

        override suspend fun updateRunProgress(
            runId: String,
            status: String,
            finishedAtMs: Long?,
            analyzedCount: Int,
            acceptedCount: Int
        ) {
            scanRunDao.updateProgress(runId, status, finishedAtMs, analyzedCount, acceptedCount)
        }
    }

    private val queueCoordinator = MoversQueueCoordinator(
        store = queueStore,
        maxConcurrency = 2,
        skipRecentWindowMs = MoversQueueCoordinator.TEN_MINUTES_MS
    )

    suspend fun getActiveRunningRun(): ScanRunEntity? = withContext(Dispatchers.IO) {
        scanRunDao.getActiveRunningRun()
    }

    suspend fun getLatestRunSnapshot(): ScanRunEntity? = withContext(Dispatchers.IO) {
        scanRunDao.getLatestRunSnapshot()
    }

    suspend fun startNewMoversScan(
        sourcesConfig: SourcesConfig
    ): Result<Pair<ScanRunEntity, List<AlertDeliveryDecision>>> = withContext(Dispatchers.IO) {
        runCatching {
            val nowMs = System.currentTimeMillis()
            val settings = preferences.getSettingsSnapshot()

            val (tickers, exchangeInfo) = coroutineScope {
                val tDef = async {
                    BinanceRateLimiter.shared.execute(estimatedWeight = 40) {
                        futuresApi.getAllTickers24h()
                    }
                }
                val eDef = async {
                    BinanceRateLimiter.shared.execute(estimatedWeight = 40) {
                        futuresApi.getExchangeInfo()
                    }
                }
                tDef.await() to eDef.await()
            }

            val seeds = selectionEngine.selectCandidates(
                tickers = tickers,
                exchangeSymbols = exchangeInfo.symbols,
                settings = settings,
                nowMs = nowMs
            )

            val runId = "movers_$nowMs"
            val initialRun = ScanRunEntity(
                id = runId,
                startedAtMs = nowMs,
                finishedAtMs = null,
                totalCandidates = seeds.size,
                analyzedCount = 0,
                acceptedCount = 0,
                status = if (seeds.isEmpty()) ScanRunStatus.COMPLETED.name else ScanRunStatus.RUNNING.name
            )
            scanRunDao.upsertRun(initialRun)

            if (seeds.isEmpty()) {
                scanRunDao.updateProgress(runId, ScanRunStatus.COMPLETED.name, nowMs, 0, 0)
                return@runCatching initialRun.copy(
                    status = ScanRunStatus.COMPLETED.name,
                    finishedAtMs = nowMs
                ) to emptyList()
            }

            val initialRows = seeds.map { seed ->
                MoverResultEntity(
                    id = "${runId}_${seed.symbol}",
                    runId = runId,
                    symbol = seed.symbol,
                    displayPair = seed.displayPair,
                    isGainer = seed.isGainer,
                    status = MoverStatus.QUEUED.name,
                    move24hPct = seed.priceChangePercent24h,
                    absMove24hPct = abs(seed.priceChangePercent24h),
                    quoteVolume24hUsdt = seed.quoteVolume24hUsdt,
                    lastPrice = seed.lastPrice,
                    updatedAtMs = nowMs
                )
            }
            moverResultDao.upsertResults(initialRows)
            moverResultDao.pruneOldRuns(runId, nowMs - 7L * 24L * 60L * 60L * 1000L)

            val (btcRegime, premiumsBySymbol, calibrationProfile, btc15mCandles, whaleSummary) = coroutineScope {
                val macroDef = async {
                    if (settings.crossExchangeApisEnabled) {
                        runCatching { externalIntelClient.fetchGlobalMacroSnapshot() }.getOrNull()
                    } else null
                }
                val btcDef = async { fetchBtcRegime() }
                val btc15Def = async { fetchBtc15mKlinesCached(nowMs) }
                val whaleDef = async {
                    if (settings.hyperliquidEnabled && !settings.batterySaverMode) {
                        runCatching {
                            externalIntelClient.fetchHyperliquidWhaleSummary(settings.hyperliquidWhaleWallets, nowMs)
                        }.getOrNull()
                    } else null
                }
                val premDef = async {
                    runCatching {
                        BinanceRateLimiter.shared.execute(estimatedWeight = 1) {
                            futuresApi.getAllPremiumIndex()
                        }.associateBy { it.symbol.uppercase(Locale.US) }
                    }.getOrDefault(emptyMap())
                }
                val calDef = async { loadCalibrationProfileSafe() }
                val macro = macroDef.await()
                val baseBtc = btcDef.await()
                val enrichedBtc = baseBtc.copy(
                    btcDominancePct = macro?.btcDominancePct,
                    fearGreedIndex = macro?.fearGreedIndex
                )
                Quintuple(
                    enrichedBtc,
                    premDef.await(),
                    calDef.await(),
                    btc15Def.await(),
                    whaleDef.await()
                )
            }
            val seedsMap = seeds.associateBy { it.symbol }
            val geminiCounter = AtomicInteger(0)

            val completed = queueCoordinator.processRunQueue(runId) { row ->
                val seed = seedsMap[row.symbol] ?: MoverCandidateSeed(
                    symbol = row.symbol,
                    displayPair = row.displayPair,
                    lastPrice = row.lastPrice,
                    priceChangePercent24h = row.move24hPct,
                    quoteVolume24hUsdt = row.quoteVolume24hUsdt,
                    high24h = row.lastPrice,
                    low24h = row.lastPrice,
                    onboardDateMs = 0L,
                    isGainer = row.isGainer
                )
                analyzeSingleMover(
                    row = row,
                    seed = seed,
                    btcRegime = btcRegime,
                    premiumsBySymbol = premiumsBySymbol,
                    calibrationProfile = calibrationProfile,
                    btc15mCandles = btc15mCandles,
                    whaleSummary = whaleSummary,
                    settings = settings,
                    sourcesConfig = sourcesConfig,
                    geminiCounter = geminiCounter
                )
            }

            val decisions = buildCompletionNotification(completed, settings)
            completed to decisions
        }
    }

    suspend fun resumeActiveRunIfAny(
        sourcesConfig: SourcesConfig
    ): Result<Pair<ScanRunEntity, List<AlertDeliveryDecision>>?> = withContext(Dispatchers.IO) {
        runCatching {
            val active = scanRunDao.getActiveRunningRun() ?: return@runCatching null
            val settings = preferences.getSettingsSnapshot()
            val nowMs = System.currentTimeMillis()
            val (btcRegime, premiumsBySymbol, calibrationProfile, btc15mCandles, whaleSummary) = coroutineScope {
                val macroDef = async {
                    if (settings.crossExchangeApisEnabled) {
                        runCatching { externalIntelClient.fetchGlobalMacroSnapshot() }.getOrNull()
                    } else null
                }
                val btcDef = async { fetchBtcRegime() }
                val btc15Def = async { fetchBtc15mKlinesCached(nowMs) }
                val whaleDef = async {
                    if (settings.hyperliquidEnabled && !settings.batterySaverMode) {
                        runCatching {
                            externalIntelClient.fetchHyperliquidWhaleSummary(settings.hyperliquidWhaleWallets, nowMs)
                        }.getOrNull()
                    } else null
                }
                val premDef = async {
                    runCatching {
                        BinanceRateLimiter.shared.execute(estimatedWeight = 1) {
                            futuresApi.getAllPremiumIndex()
                        }.associateBy { it.symbol.uppercase(Locale.US) }
                    }.getOrDefault(emptyMap())
                }
                val calDef = async { loadCalibrationProfileSafe() }
                val macro = macroDef.await()
                val enrichedBtc = btcDef.await().copy(
                    btcDominancePct = macro?.btcDominancePct,
                    fearGreedIndex = macro?.fearGreedIndex
                )
                Quintuple(
                    enrichedBtc,
                    premDef.await(),
                    calDef.await(),
                    btc15Def.await(),
                    whaleDef.await()
                )
            }
            val geminiCounter = AtomicInteger(0)

            val completed = queueCoordinator.processRunQueue(active.id) { row ->
                val seed = MoverCandidateSeed(
                    symbol = row.symbol,
                    displayPair = row.displayPair,
                    lastPrice = row.lastPrice,
                    priceChangePercent24h = row.move24hPct,
                    quoteVolume24hUsdt = row.quoteVolume24hUsdt,
                    high24h = row.lastPrice,
                    low24h = row.lastPrice,
                    onboardDateMs = 0L,
                    isGainer = row.isGainer
                )
                analyzeSingleMover(
                    row = row,
                    seed = seed,
                    btcRegime = btcRegime,
                    premiumsBySymbol = premiumsBySymbol,
                    calibrationProfile = calibrationProfile,
                    btc15mCandles = btc15mCandles,
                    whaleSummary = whaleSummary,
                    settings = settings,
                    sourcesConfig = sourcesConfig,
                    geminiCounter = geminiCounter
                )
            }
            val decisions = buildCompletionNotification(completed, settings)
            completed to decisions
        }
    }

    suspend fun markRunStopped(runId: String) = withContext(Dispatchers.IO) {
        val rows = moverResultDao.getResultsForRun(runId)
        val analyzed = rows.count {
            it.status == MoverStatus.DONE.name ||
                it.status == MoverStatus.REJECTED.name ||
                it.status == MoverStatus.ERROR.name
        }
        val accepted = rows.count { it.status == MoverStatus.DONE.name }
        moverResultDao.resetAnalyzingToQueued(runId)
        scanRunDao.updateProgress(
            runId = runId,
            status = ScanRunStatus.STOPPED.name,
            finishedAtMs = System.currentTimeMillis(),
            analyzedCount = analyzed,
            acceptedCount = accepted
        )
    }

    private suspend fun loadCalibrationProfileSafe(): CalibrationProfileSummary {
        val calls = runCatching { trackedCallDao.getAllCallsSnapshot() }.getOrDefault(emptyList())
        val trades = runCatching { paperTradeDao?.getTradesPage(500, 0).orEmpty() }.getOrDefault(emptyList())
        return calibrationEngine.buildSummary(calls, trades)
    }

    private suspend fun analyzeSingleMover(
        row: MoverResultEntity,
        seed: MoverCandidateSeed,
        btcRegime: BtcRegimeSnapshot,
        premiumsBySymbol: Map<String, BinancePremiumIndexDto>,
        calibrationProfile: CalibrationProfileSummary,
        btc15mCandles: List<KlineCandle>,
        whaleSummary: com.example.domain.model.HyperliquidWhaleSummary?,
        settings: RiskSettings,
        sourcesConfig: SourcesConfig,
        geminiCounter: AtomicInteger
    ): MoverResultEntity {
        val nowMs = System.currentTimeMillis()
        val symbol = seed.symbol

        // 1) Multi-timeframe klines (250x 5m for walk-forward backtest, 100x 15m/1h/4h) + 400d daily candles
        val (k5m, k15m, k1h, k4h, k1d) = coroutineScope {
            val d5 = async { fetchKlinesSafe(symbol, "5m", 250) }
            val d15 = async { fetchKlinesSafe(symbol, "15m", 100) }
            val d1h = async { fetchKlinesSafe(symbol, "1h", 100) }
            val d4h = async { fetchKlinesSafe(symbol, "4h", 100) }
            val d1d = async { getOrFetchDaily400(symbol, nowMs) }
            Quintuple(d5.await(), d15.await(), d1h.await(), d4h.await(), d1d.await())
        }

        val lastPrice = k15m.lastOrNull()?.close ?: k1h.lastOrNull()?.close ?: seed.lastPrice
        val updatedSeed = seed.copy(lastPrice = lastPrice)

        val ringChanges = ringBuffer.getWindowChanges(symbol, nowMs)
        val moveStructure = analyzerEngine.computeMoveStructure(
            seed = updatedSeed,
            candles1h = k1h,
            candles15m = k15m,
            ringChange1hPct = ringChanges.change1hPct
        )

        val timeframes = listOf(
            analyzerEngine.analyzeTimeframe("5m", k5m, lastPrice),
            analyzerEngine.analyzeTimeframe("15m", k15m, lastPrice),
            analyzerEngine.analyzeTimeframe("1h", k1h, lastPrice),
            analyzerEngine.analyzeTimeframe("4h", k4h, lastPrice)
        )

        val dailyHistory = analyzerEngine.computeHistoricalFollowThrough(
            dailyCandles = k1d,
            minMovePct = settings.moversMinMovePct,
            nowMs = nowMs
        )

        // 2) Order book ±0.5% depth & spread + Futures OI / Funding (cached!) / Top Trader / Basis / Cross-Exchange
        val depthDto = runCatching {
            BinanceRateLimiter.shared.execute(estimatedWeight = 5) {
                futuresApi.getOrderBookDepth(symbol, 100)
            }
        }.recoverCatching {
            mirrorApi.getSpotDepth(symbol, 100)
        }.getOrNull()
        val obMetrics = analyzerEngine.computeOrderBookMetrics(depthDto, lastPrice)

        val orderFlow = TechnicalIndicators.computeOrderFlow(k15m.takeLast(24))
            ?: TechnicalIndicators.computeOrderFlow(k1h.takeLast(24))

        val (oiHist, lsList, topWhalesList, takerList, spotPxDto, crossSnap, dexSnap, spotKlines15m) = coroutineScope {
            val oiDef = async {
                runCatching {
                    BinanceRateLimiter.shared.execute(estimatedWeight = 1) {
                        futuresApi.getOpenInterestHist(symbol, "15m", 60)
                    }
                }.getOrNull()
            }
            val lsDef = async {
                runCatching {
                    BinanceRateLimiter.shared.execute(estimatedWeight = 1) {
                        futuresApi.getGlobalLongShortAccountRatio(symbol, "15m", 2)
                    }
                }.getOrNull()
            }
            val topDef = async {
                runCatching {
                    BinanceRateLimiter.shared.execute(estimatedWeight = 1) {
                        futuresApi.getTopLongShortPositionRatio(symbol, "15m", 2)
                    }
                }.getOrNull()
            }
            val takerDef = async {
                runCatching {
                    BinanceRateLimiter.shared.execute(estimatedWeight = 1) {
                        futuresApi.getTakerLongShortRatio(symbol, "15m", 2)
                    }
                }.getOrNull()
            }
            val spotDef = async {
                runCatching { mirrorApi.getSpotPrice(symbol) }.getOrNull()
            }
            val premFundingPct = premiumsBySymbol[symbol.uppercase(Locale.US)]
                ?.lastFundingRate?.toDoubleOrNull()?.times(100.0)
            val crossDef = async {
                if (settings.crossExchangeApisEnabled && !settings.batterySaverMode) {
                    runCatching {
                        externalIntelClient.fetchCrossExchangeSnapshot(
                            symbol = symbol,
                            binanceOiUsdt = updatedSeed.quoteVolume24hUsdt.takeIf { it > 0.0 },
                            binanceFundingPct = premFundingPct,
                            includeHyperliquid = settings.hyperliquidEnabled && !settings.batterySaverMode,
                            nowMs = nowMs
                        )
                    }.getOrNull()
                } else null
            }
            val dexDef = async {
                if (settings.dexScreenerEnabled && !settings.batterySaverMode) {
                    runCatching { externalIntelClient.fetchDexOnChainSnapshot(symbol) }.getOrNull()
                } else null
            }
            val spotKlinesDef = async {
                runCatching { mirrorApi.getSpotKlines(symbol, "15m", 24) }
                    .getOrNull()
                    ?.let { verifierEngine.parseBinanceKlines(it) }
                    .orEmpty()
            }
            Octuple(
                oiDef.await(), lsDef.await(), topDef.await(), takerDef.await(),
                spotDef.await(), crossDef.await(), dexDef.await(), spotKlinesDef.await()
            )
        }

        var oiUsdt: Double? = null
        var oiChange15mPct: Double? = null
        val oiBars = mutableListOf<OiHistoryBar>()
        if (!oiHist.isNullOrEmpty()) {
            val vals = oiHist.mapNotNull { dto ->
                val v = dto.sumOpenInterestValue?.toDoubleOrNull() ?: dto.sumOpenInterest?.toDoubleOrNull()
                if (v != null && v > 0.0 && dto.timestamp > 0L) {
                    oiBars.add(OiHistoryBar(timestampMs = dto.timestamp, openInterestUsdt = v))
                }
                v
            }
            if (vals.size >= 2 && vals[vals.lastIndex - 1] > 0.0) {
                oiChange15mPct = ((vals.last() - vals[vals.lastIndex - 1]) / vals[vals.lastIndex - 1]) * 100.0
                oiUsdt = oiHist.last().sumOpenInterestValue?.toDoubleOrNull()
            }
        }

        val latestLs = lsList?.lastOrNull()
        val longAccPct = latestLs?.longAccount?.toDoubleOrNull()?.let { (it * 100.0).coerceIn(0.0, 100.0) }
        val lsRatio = latestLs?.longShortRatio?.toDoubleOrNull()

        val topLongPct = topWhalesList?.lastOrNull()?.longAccount?.toDoubleOrNull()?.let { (it * 100.0).coerceIn(0.0, 100.0) }
        val takerBuySell = takerList?.lastOrNull()?.buySellRatio?.toDoubleOrNull()

        val fundingPct = premiumsBySymbol[symbol.uppercase(Locale.US)]
            ?.lastFundingRate?.toDoubleOrNull()?.times(100.0)
        val spotPx = spotPxDto?.price?.toDoubleOrNull()
        val basisPct = if (spotPx != null && spotPx > 0.0) {
            ((lastPrice - spotPx) / spotPx) * 100.0
        } else null

        val liq15m = ringBuffer.getLiquidations15m(symbol, nowMs)?.totalNotionalUsdt
        val ringOb = ringBuffer.getOrderBookImbalance(symbol, nowMs)

        // Spot CVD vs Perp CVD divergence
        val spotFlow = TechnicalIndicators.computeOrderFlow(spotKlines15m)
        val spotCvd = spotFlow?.cvdUsdt
        val perpCvd = orderFlow?.cvdUsdt
        val spotPerpDivAr = if (spotCvd != null && perpCvd != null) {
            when {
                spotCvd > 0.0 && perpCvd < 0.0 -> "تراكم Spot CVD صاعد (+${compactUsdt(spotCvd)}) مقابل بيع Futures"
                spotCvd < 0.0 && perpCvd > 0.0 -> "تصريف Spot CVD هابط (${compactUsdt(spotCvd)}) مقابل ضخ Futures"
                else -> null
            }
        } else null

        // Institutional Volume Profile, VWAP Bands, Local Liquidation Heatmap, BTC Beta & Killzone
        val volProfile = TechnicalIndicators.volumeProfile(k15m.takeLast(64))
        val vwapBands = TechnicalIndicators.vwapBands(k15m.takeLast(32))
        val liqHeatmap = LiquidationHeatmapEngine.estimateHeatmap(
            currentPrice = lastPrice,
            candles = k15m.takeLast(96),
            oiHistory = oiBars,
            basisPct = basisPct
        )
        val betaCorr = if (btc15mCandles.size >= 12 && k15m.size >= 12) {
            TechnicalIndicators.computeBetaAndCorrelation(k15m, btc15mCandles, lookback = 60)
        } else null
        val killzone = if (settings.killzoneFilterEnabled) TechnicalIndicators.activeKillzoneUtc(nowMs) else null
        val baseCoin = symbol.removeSuffix("USDT").uppercase(Locale.US)
        val hlWhaleBias = whaleSummary?.perAssetLongSharePct?.get(baseCoin)?.let { (it - 50.0) * 2.0 }
            ?: whaleSummary?.netWhaleBiasPct

        val liquidityFlow = LiquidityOrderFlowSnapshot(
            quoteVolume24hUsdt = updatedSeed.quoteVolume24hUsdt,
            spreadPercent = obMetrics.spreadPercent,
            bidDepth05PctUsdt = obMetrics.bidDepth05PctUsdt,
            askDepth05PctUsdt = obMetrics.askDepth05PctUsdt,
            totalDepth05PctUsdt = obMetrics.totalDepth05PctUsdt,
            takerBuyRatioPct = orderFlow?.takerBuyRatioPct,
            cvdUsdt = perpCvd,
            openInterestUsdt = oiUsdt,
            oiChange15mPct = oiChange15mPct,
            fundingRatePct = fundingPct,
            longAccountRatioPct = longAccPct,
            longShortRatio = lsRatio,
            liquidations15mUsdt = liq15m,
            orderBookImbalancePct = ringOb?.imbalancePct ?: obMetrics.orderBookImbalancePct,
            topTraderLongPct = topLongPct,
            takerBuySellRatio = takerBuySell,
            basisPct = basisPct,
            crossExchangeScore = crossSnap?.agreementScore,
            dexLiquidityUsdt = dexSnap?.dexLiquidityUsdt,
            spotCvdUsdt = spotCvd,
            spotPerpDivergenceAr = spotPerpDivAr,
            spoofingDetected = ringOb?.spoofingDetected == true,
            spoofingWarningAr = ringOb?.spoofingNoteAr,
            hyperliquidOiUsdt = crossSnap?.hyperliquidOiUsdt,
            hyperliquidFundingPct = crossSnap?.hyperliquidFundingPct,
            hyperliquidWhaleBiasPct = hlWhaleBias,
            btcBeta60 = betaCorr?.beta,
            btcCorrelation60 = betaCorr?.correlation,
            killzoneLabelAr = killzone?.shortTag,
            volumeProfilePoc = volProfile?.poc,
            volumeProfileVal = volProfile?.valLow,
            volumeProfileVah = volProfile?.vah,
            vwapUpper15Sigma = vwapBands?.upper15Sigma,
            vwapLower15Sigma = vwapBands?.lower15Sigma,
            nearestShortLiqPrice = liqHeatmap?.nearestShortLiqAbove?.price,
            nearestLongLiqPrice = liqHeatmap?.nearestLongLiqBelow?.price,
            liquidationHeatmapSummaryAr = liqHeatmap?.summaryAr
        )

        // 3) Per-coin social collection (6h & 24h)
        val posts24h = collectCoinSocialPosts(symbol, sourcesConfig, nowMs)
        val creators = creatorDao.getAllCreatorsSnapshot().associateBy { it.handle }
        var socialSummary = analyzerEngine.summarizeSocialForCoin(
            symbol = symbol,
            posts24h = posts24h,
            creators = creators,
            suspicionThreshold = settings.suspicionThreshold,
            coinBrief = null,
            nowMs = nowMs
        )

        // 4) Technical classification & setup evaluation
        var detail = analyzerEngine.evaluateAndBuildDetail(
            seed = updatedSeed,
            moveStructure = moveStructure,
            timeframes = timeframes,
            dailyHistory = dailyHistory,
            liquidityFlow = liquidityFlow,
            btcRegime = btcRegime,
            socialSummary = socialSummary,
            settings = settings,
            allowPullbackLimit = true,
            nowMs = nowMs,
            calibrationProfile = calibrationProfile,
            onlineNeuralProfile = getOnlineNeuralProfile?.invoke(),
            candlesForQuantileAndBacktest = k5m
        )

        // 5) Gemini CoinBrief ONLY for coins passing technical filter & within per-scan cap
        if (detail.status == MoverStatus.DONE &&
            socialSummary.hasSufficientData &&
            settings.geminiEnabled &&
            !settings.batterySaverMode &&
            geminiCounter.incrementAndGet() <= settings.moversGeminiMaxPerScan
        ) {
            val cleanForBrief = PromptSanitizer.selectTopCleanPosts(posts24h, creators, limit = 30)
            if (cleanForBrief.isNotEmpty()) {
                val briefTick = MarketTick(
                    symbol = symbol,
                    displayPair = updatedSeed.displayPair,
                    lastPrice = lastPrice,
                    priceChangePercent24h = updatedSeed.priceChangePercent24h,
                    quoteVolume24hUsdt = updatedSeed.quoteVolume24hUsdt,
                    fundingRate = (fundingPct ?: 0.0) / 100.0,
                    spreadPercent = obMetrics.spreadPercent,
                    atrPercent = timeframes.firstOrNull { it.timeframe == "15m" }?.atrPct ?: 0.0,
                    atrPct5m = timeframes.firstOrNull { it.timeframe == "5m" }?.atrPct,
                    atrPct15m = timeframes.firstOrNull { it.timeframe == "15m" }?.atrPct,
                    atrPct1h = timeframes.firstOrNull { it.timeframe == "1h" }?.atrPct,
                    atrPct4h = timeframes.firstOrNull { it.timeframe == "4h" }?.atrPct,
                    oiChange15mPct = oiChange15mPct,
                    openInterestUsdt = oiUsdt,
                    longAccountRatioPct = longAccPct,
                    longShortRatio = lsRatio,
                    recentLiquidationsUsdt = liq15m,
                    orderBookImbalancePct = obMetrics.orderBookImbalancePct,
                    topTraderLongAccountRatioPct = topLongPct,
                    takerBuySellRatio = takerBuySell,
                    basisPercent = basisPct,
                    crossExchangeAgreementScore = crossSnap?.agreementScore,
                    dexLiquidityUsdt = dexSnap?.dexLiquidityUsdt,
                    dataSource = MarketDataSource.FUTURES_LIVE
                )
                val brief = runCatching {
                    aiAnalyst.summarizeCoinBrief(
                        symbol = symbol,
                        displayPair = updatedSeed.displayPair,
                        cleanPosts = cleanForBrief,
                        marketTick = briefTick
                    )
                }.getOrNull()
                if (brief != null) {
                    socialSummary = socialSummary.copy(coinBrief = brief)
                    detail = detail.copy(socialSummary = socialSummary)
                }
            }
        }

        // 6) Integration: auto-save accepted setup to TradeSignalEntity + TrackedCall
        if (detail.status == MoverStatus.DONE && detail.tradeSetup != null) {
            persistAcceptedMoverIntegration(detail, settings, nowMs)
        }

        return row.copy(
            status = detail.status.name,
            lastPrice = lastPrice,
            classification = detail.classification.name,
            setupSide = detail.tradeSetup?.side?.label,
            qualityScore = detail.qualityScore,
            rejectionReason = detail.rejectionReason,
            detailJson = MoversJsonCodec.encodeDetail(detail),
            updatedAtMs = nowMs
        )
    }

    private suspend fun persistAcceptedMoverIntegration(
        detail: MoverAnalysisDetail,
        settings: RiskSettings,
        nowMs: Long
    ) {
        val setup = detail.tradeSetup ?: return
        val horizon = settings.tradeHorizon
        val riskAmount = settings.accountCapitalUsdt * (settings.riskPercentPerTrade / 100.0)
        val stopDistRatio = abs(setup.suggestedLimitPrice - setup.stopLoss) / setup.suggestedLimitPrice.coerceAtLeast(1e-8)
        val posSize = if (stopDistRatio > 0.0005) {
            minOf(riskAmount / stopDistRatio, settings.accountCapitalUsdt * setup.suggestedLeverage * 0.85)
        } else {
            riskAmount
        }

        val signal = TradeSignalEntity(
            id = "mv_${detail.symbol}_${nowMs / 60_000L}",
            symbol = detail.symbol,
            displayPair = detail.displayPair,
            side = setup.side.label,
            status = SignalStatus.PENDING.name,
            entryPrice = setup.suggestedLimitPrice,
            stopLoss = setup.stopLoss,
            tp1 = setup.tp1,
            tp2 = setup.tp2 ?: setup.tp1,
            tp3 = setup.tp2 ?: setup.tp1,
            suggestedLeverage = setup.suggestedLeverage,
            maxBinanceLeverage = 20,
            positionSizeUsdt = posSize,
            riskAmountUsdt = riskAmount,
            riskRewardRatio = setup.tp1RiskReward,
            supportingCount = detail.socialSummary.posts24h,
            opposingCount = 0,
            socialMomentumPct = detail.socialSummary.accelerationPct,
            confidenceScore = detail.qualityScore,
            marketConfirmationScore = ((detail.liquidityFlow.takerBuyRatioPct ?: 50.0) - 50.0).toInt().coerceIn(-100, 100),
            confirmationReasonsJoined = detail.classificationReasons.joinToString("||"),
            suspicionScore = detail.socialSummary.suspicionScore,
            suspicionReasonsJoined = detail.socialSummary.suspicionReasons.joinToString("||"),
            coinBriefSummary = detail.socialSummary.coinBrief?.summaryAr,
            coinBriefSentiment = detail.socialSummary.coinBrief?.sentiment?.wire,
            coinBriefHypeRisk = detail.socialSummary.coinBrief?.hypeRisk,
            coinBriefIsLocal = detail.socialSummary.coinBrief?.isLocalFallback ?: false,
            reasonsJoined = (setup.strengths + listOf(setup.invalidationConditionAr)).joinToString("||"),
            rejectionReason = null,
            deepSummary = null,
            tradeHorizon = horizon.name,
            dataSource = MarketDataSource.FUTURES_LIVE.name,
            signalTier = if (detail.qualityScore >= 78 && setup.tp1RiskReward >= 1.8) "A" else "B",
            liquidationDistancePct = setup.liquidationDistancePct,
            source = SOURCE_MOVERS_SCAN,
            createdAtMs = nowMs
        )
        signalDao.insertSignal(signal)

        val tier = signal.signalTier
        val isLimit = setup.isLimitPullbackOnly
        val trackedCall = TrackedCall(
            id = "tc_mv_${detail.symbol}_${nowMs / 60_000L}",
            creatorId = "@MoversScan",
            symbol = detail.symbol,
            direction = setup.side.label,
            entryPrice = setup.suggestedLimitPrice,
            tp = setup.tp1,
            sl = setup.stopLoss,
            postedAt = nowMs,
            expiresAt = nowMs + horizon.expiryMs,
            status = TrackedCallStatus.OPEN.name,
            source = SOURCE_MOVERS_SCAN,
            orderType = if (isLimit) "LIMIT" else "MARKET",
            isFilled = !isLimit,
            filledAtMs = if (!isLimit) nowMs else null,
            invalidationPrice = setup.invalidationPrice,
            setupType = detail.classification.name,
            signalTier = tier
        )
        trackedCallDao.insertCallsIgnore(listOf(trackedCall))
    }

    private suspend fun collectCoinSocialPosts(
        symbol: String,
        sourcesConfig: SourcesConfig,
        nowMs: Long
    ): List<SocialPostEntity> {
        val base = symbol.removeSuffix("USDT").uppercase(Locale.US)
        val since24h = nowMs - 24L * 60L * 60L * 1000L

        val fetchedRaw = coroutineScope {
            val cpDef = async {
                if (sourcesConfig.cryptoPanicEnabled) {
                    cryptoPanicSource.fetchCoinNews(base, since24h)
                } else emptyList()
            }
            val rdDef = async {
                if (sourcesConfig.redditEnabled) {
                    redditSource.searchCoinPosts(base, since24h)
                } else emptyList()
            }
            cpDef.await() + rdDef.await()
        }

        if (fetchedRaw.isNotEmpty()) {
            val processed = lightweightAi.processRawPosts(fetchedRaw)
            if (processed.isNotEmpty()) {
                postDao.insertPosts(processed)
            }
        }

        return postDao.getPostsBySymbol(symbol).filter { it.createdAtMs >= since24h }
    }

    private suspend fun getOrFetchDaily400(symbol: String, nowMs: Long): List<KlineCandle> {
        val cached = dailyCandleCacheDao.getCache(symbol)
        if (cached != null && (nowMs - cached.fetchedAtMs) < SIX_HOURS_MS) {
            val decoded = MoversJsonCodec.decodeCandles(cached.candlesJson)
            if (decoded.isNotEmpty()) return decoded
        }

        val fresh = fetchKlinesSafe(symbol, "1d", 400)
        if (fresh.isNotEmpty()) {
            dailyCandleCacheDao.putCache(
                DailyCandleCacheEntity(
                    symbol = symbol,
                    fetchedAtMs = nowMs,
                    candlesJson = MoversJsonCodec.encodeCandles(fresh)
                )
            )
        }
        return fresh
    }

    private suspend fun fetchKlinesSafe(symbol: String, interval: String, limit: Int): List<KlineCandle> {
        val futuresRows = runCatching {
            BinanceRateLimiter.shared.execute(estimatedWeight = 2) {
                futuresApi.getKlines(symbol = symbol, interval = interval, limit = limit)
            }
        }.getOrNull()
        if (!futuresRows.isNullOrEmpty()) {
            return verifierEngine.parseBinanceKlines(futuresRows)
        }
        val spotRows = runCatching {
            mirrorApi.getSpotKlines(symbol = symbol, interval = interval, limit = limit)
        }.getOrNull()
        return if (!spotRows.isNullOrEmpty()) verifierEngine.parseBinanceKlines(spotRows) else emptyList()
    }

    private suspend fun fetchBtcRegime(): BtcRegimeSnapshot {
        return try {
            coroutineScope {
                val h1 = async { fetchKlinesSafe("BTCUSDT", "1h", 100) }
                val h4 = async { fetchKlinesSafe("BTCUSDT", "4h", 100) }
                analyzerEngine.buildBtcRegimeSnapshot(h1.await(), h4.await())
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            BtcRegimeSnapshot(
                trend1h = TimeframeTrend.SIDEWAYS,
                trend4h = TimeframeTrend.SIDEWAYS,
                atrPct1h = null,
                atrPct4h = null,
                adx1h = null,
                summaryAr = "تعذر جلب حالة BTC — افتراضي محايد"
            )
        }
    }

    private fun buildCompletionNotification(
        run: ScanRunEntity,
        settings: RiskSettings
    ): List<AlertDeliveryDecision> {
        val coordinator = alertCoordinator ?: return emptyList()
        val now = System.currentTimeMillis()
        val event = PendingAlertEvent(
            category = AlertCategory.MOVERS_SCAN_COMPLETE,
            symbol = "MOVERS_SCAN",
            displayPair = "ماسح المتحركين",
            titleAr = "اكتمل مسح المتحركين (${run.analyzedCount}/${run.totalCandidates})",
            bodyAr = if (run.acceptedCount > 0) {
                "تم قبول ${run.acceptedCount} صفقات صالحة وفق حدود المخاطر وأضيفت للسجل."
            } else {
                "اكتمل فحص ${run.totalCandidates} عملة متحركة — لم تستوفِ عملة شروط الأمان الحالية."
            },
            isWatchlist = false,
            priorityScore = 75,
            createdAtMs = now
        )
        return coordinator.evaluateAndDispatch(listOf(event), settings, now)
    }

    private suspend fun fetchBtc15mKlinesCached(nowMs: Long): List<KlineCandle> {
        val cached = cachedBtc15m
        if (cached != null && (nowMs - cached.first) < 3 * 60_000L && cached.second.isNotEmpty()) {
            return cached.second
        }
        val fetched = fetchKlinesSafe("BTCUSDT", "15m", 100)
        if (fetched.isNotEmpty()) {
            cachedBtc15m = nowMs to fetched
        }
        return fetched
    }

    private fun compactUsdt(v: Double): String {
        val a = abs(v)
        return when {
            a >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", v / 1_000_000.0)
            a >= 1_000.0 -> String.format(Locale.US, "%.0fK", v / 1_000.0)
            else -> String.format(Locale.US, "%.0f", v)
        }
    }

    private data class Quintuple<A, B, C, D, E>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
        val fifth: E
    )

    private data class Octuple<A, B, C, D, E, F, G, H>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
        val fifth: E,
        val sixth: F,
        val seventh: G,
        val eighth: H
    )

    companion object {
        const val SOURCE_MOVERS_SCAN = "MOVERS_SCAN"
        private const val SIX_HOURS_MS = 6L * 60L * 60L * 1000L
    }
}
