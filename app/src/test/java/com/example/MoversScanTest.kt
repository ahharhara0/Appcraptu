package com.example

import com.example.data.local.MoverResultEntity
import com.example.data.local.ScanRunEntity
import com.example.data.remote.BinanceDepthDto
import com.example.data.remote.BinanceSymbolInfoDto
import com.example.data.remote.BinanceTicker24hDto
import com.example.domain.model.BtcRegimeSnapshot
import com.example.domain.model.DivergenceType
import com.example.domain.model.HistoricalFollowThroughStats
import com.example.domain.model.LiquidityOrderFlowSnapshot
import com.example.domain.model.MoveShapeType
import com.example.domain.model.MoveStructureAnalysis
import com.example.domain.model.MoverCandidateSeed
import com.example.domain.model.MoverClassification
import com.example.domain.model.MoverDirectionFilter
import com.example.domain.model.MoverSocialSummary
import com.example.domain.model.MoverStatus
import com.example.domain.model.RiskSettings
import com.example.domain.model.ScanRunStatus
import com.example.domain.model.SentimentDirection
import com.example.domain.model.SignalSide
import com.example.domain.model.TimeframeAnalysis
import com.example.domain.model.TimeframeTrend
import com.example.domain.model.TradeHorizon
import com.example.engine.KlineCandle
import com.example.engine.MoversAnalyzerEngine
import com.example.engine.MoversJsonCodec
import com.example.engine.MoversQueueCoordinator
import com.example.engine.MoversQueueStore
import com.example.engine.MoversSelectionEngine
import com.example.engine.SignalVerifierEngine
import com.example.engine.TechnicalIndicators
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoversScanTest {

    private val selectionEngine = MoversSelectionEngine()
    private val analyzer = MoversAnalyzerEngine()

    @Test
    fun selectionEngine_filtersPerpetualTradingAgeMoveVolumeDirectionAndCap() {
        val now = 1_720_000_000_000L
        val oldDate = now - 30L * MoversSelectionEngine.DAY_MS
        val youngDate = now - 10L * MoversSelectionEngine.DAY_MS // < 14 days

        val symbols = listOf(
            BinanceSymbolInfoDto("SOLUSDT", "USDT", "PERPETUAL", "TRADING", oldDate),
            BinanceSymbolInfoDto("WIFUSDT", "USDT", "PERPETUAL", "TRADING", oldDate),
            BinanceSymbolInfoDto("DOGEUSDT", "USDT", "PERPETUAL", "TRADING", oldDate),
            BinanceSymbolInfoDto("NEWUSDT", "USDT", "PERPETUAL", "TRADING", youngDate),
            BinanceSymbolInfoDto("SETTLINGUSDT", "USDT", "PERPETUAL", "SETTLING", oldDate),
            BinanceSymbolInfoDto("DELIVERYUSDT", "USDT", "CURRENT_QUARTER", "TRADING", oldDate),
            BinanceSymbolInfoDto("SMALLMOVEUSDT", "USDT", "PERPETUAL", "TRADING", oldDate),
            BinanceSymbolInfoDto("LOWVOLUSDT", "USDT", "PERPETUAL", "TRADING", oldDate)
        )

        val tickers = listOf(
            BinanceTicker24hDto("SOLUSDT", "14.5", "180.0", "185.0", "155.0", "320000000"),
            BinanceTicker24hDto("WIFUSDT", "-16.2", "2.10", "2.60", "2.05", "180000000"),
            BinanceTicker24hDto("DOGEUSDT", "12.0", "0.20", "0.21", "0.17", "450000000"),
            BinanceTicker24hDto("NEWUSDT", "35.0", "1.50", "1.60", "1.10", "500000000"),
            BinanceTicker24hDto("SETTLINGUSDT", "25.0", "3.00", "3.20", "2.40", "90000000"),
            BinanceTicker24hDto("DELIVERYUSDT", "20.0", "10.0", "10.5", "8.30", "90000000"),
            BinanceTicker24hDto("SMALLMOVEUSDT", "8.9", "5.00", "5.10", "4.55", "200000000"),
            BinanceTicker24hDto("LOWVOLUSDT", "22.0", "0.50", "0.55", "0.40", "12000000")
        )

        val both = selectionEngine.selectCandidates(
            tickers = tickers,
            exchangeSymbols = symbols,
            settings = RiskSettings(
                moversMinMovePct = 10.0,
                moversMinVolumeUsdt = 15_000_000.0,
                moversDirectionFilter = MoverDirectionFilter.BOTH,
                moversMaxCoins = 2
            ),
            nowMs = now
        )
        // Sorted by volume desc & capped at 2 -> DOGEUSDT (450M), SOLUSDT (320M); WIFUSDT (180M) cut by cap
        assertEquals(listOf("DOGEUSDT", "SOLUSDT"), both.map { it.symbol })

        val losersOnly = selectionEngine.selectCandidates(
            tickers = tickers,
            exchangeSymbols = symbols,
            settings = RiskSettings(
                moversMinMovePct = 10.0,
                moversMinVolumeUsdt = 15_000_000.0,
                moversDirectionFilter = MoverDirectionFilter.LOSERS_ONLY,
                moversMaxCoins = 40
            ),
            nowMs = now
        )
        assertEquals(listOf("WIFUSDT"), losersOnly.map { it.symbol })
        assertFalse(losersOnly.first().isGainer)

        val gainersOnly = selectionEngine.selectCandidates(
            tickers = tickers,
            exchangeSymbols = symbols,
            settings = RiskSettings(
                moversMinMovePct = 10.0,
                moversMinVolumeUsdt = 15_000_000.0,
                moversDirectionFilter = MoverDirectionFilter.GAINERS_ONLY,
                moversMaxCoins = 40
            ),
            nowMs = now
        )
        assertEquals(listOf("DOGEUSDT", "SOLUSDT"), gainersOnly.map { it.symbol })
    }

    @Test
    fun moveStructure_computes1hShareSingleSpikeVsStepwiseAndVwapAtrDistance() {
        val seed = MoverCandidateSeed(
            symbol = "TAOUSDT",
            displayPair = "TAO/USDT",
            lastPrice = 120.0,
            priceChangePercent24h = 20.0,
            quoteVolume24hUsdt = 100_000_000.0,
            high24h = 122.0,
            low24h = 100.0,
            onboardDateMs = 1_600_000_000_000L,
            isGainer = true
        )

        // Single spike: last 1h gained +14% out of 20% 24h move (70% share -> SINGLE_SPIKE)
        val spikeCandles1h = List(23) { i ->
            KlineCandle(i * 3_600_000L, 100.0 + i * 0.2, 100.5 + i * 0.2, 99.8 + i * 0.2, 100.2 + i * 0.2, (i + 1) * 3_600_000L - 1L, 1000.0, 100_000.0, 550.0)
        } + KlineCandle(
            openTimeMs = 23 * 3_600_000L,
            open = 105.0,
            high = 122.0,
            low = 104.8,
            close = 120.0,
            closeTimeMs = 24 * 3_600_000L - 1L,
            baseVolume = 5000.0,
            quoteVolume = 580_000.0,
            takerBuyBaseVolume = 3500.0
        )

        val candles15m = List(30) { i ->
            val p = 102.0 + i * 0.6
            KlineCandle(i * 900_000L, p - 0.3, p + 0.5, p - 0.6, p, (i + 1) * 900_000L - 1L, 500.0, 500.0 * p, 300.0)
        }

        val spikeStructure = analyzer.computeMoveStructure(
            seed = seed,
            candles1h = spikeCandles1h,
            candles15m = candles15m,
            ringChange1hPct = 14.0
        )
        assertEquals(70.0, spikeStructure.last1hMoveSharePct, 0.1)
        assertEquals(MoveShapeType.SINGLE_SPIKE, spikeStructure.shapeType)
        assertNotNull(spikeStructure.vwapDistanceAtr)
        assertNotNull(spikeStructure.ema20DistanceAtr)
        assertTrue(spikeStructure.vwapDistanceAtr!! > 1.5)

        // Stepwise: 12 steady positive bars, last 1h gained only +2% out of 20% (10% share)
        val stepwise1h = List(12) { i ->
            val o = 100.0 + i * 1.5
            val c = o + 1.5
            KlineCandle(i * 3_600_000L, o, c + 0.2, o - 0.1, c, (i + 1) * 3_600_000L - 1L, 1000.0, 110_000.0, 600.0)
        }
        val stepwiseStructure = analyzer.computeMoveStructure(
            seed = seed,
            candles1h = stepwise1h,
            candles15m = candles15m,
            ringChange1hPct = 2.0
        )
        assertEquals(10.0, stepwiseStructure.last1hMoveSharePct, 0.1)
        assertEquals(MoveShapeType.STEPWISE, stepwiseStructure.shapeType)
    }

    @Test
    fun dailySelfHistory_excludesUnclosedCandleAndHasZeroLookAheadLeakage() {
        val dayMs = 24L * 60L * 60L * 1000L
        val baseTime = 1_700_000_000_000L

        // Build 12 closed days where Days 1, 3, 5, 7 jump +15% and ONLY Days 1, 3, 5 continue +6% on t+1,
        // while Day 7 reverses -4% on t+1 -> 4 samples, 75% continuation, 25% reversal, lowSampleWarning = true (< 8).
        // Plus Day 12 (unclosed: closeTimeMs > nowMs) that jumps +30% and MUST NOT be counted!
        val closes = listOf(
            100.0, // d0
            115.0, // d1: +15% vs d0 (eligible #1)
            121.9, // d2: +6% vs d1 -> CONT
            122.0, // d3: ~0%
            140.3, // d4: +15% vs d3 (eligible #2)
            148.7, // d5: +6% vs d4 -> CONT
            149.0, // d6: ~0%
            171.35, // d7: +15% vs d6 (eligible #3)
            181.6, // d8: +6% vs d7 -> CONT
            182.0, // d9: ~0%
            209.3, // d10: +15% vs d9 (eligible #4)
            200.9, // d11: -4% vs d10 -> REV
            260.0  // d12: UNCLOSED (future closeTimeMs)
        )

        val nowMs = baseTime + 12L * dayMs + 3_600_000L // d0..d11 closed, d12 still open
        val candles = closes.mapIndexed { idx, close ->
            val open = if (idx == 0) close else closes[idx - 1]
            KlineCandle(
                openTimeMs = baseTime + idx * dayMs,
                open = open,
                high = maxOf(open, close) * 1.01,
                low = minOf(open, close) * 0.99,
                close = close,
                closeTimeMs = baseTime + (idx + 1) * dayMs - 1L,
                baseVolume = 1000.0,
                quoteVolume = 100_000.0
            )
        }

        val stats = analyzer.computeHistoricalFollowThrough(candles, minMovePct = 10.0, nowMs = nowMs)
        assertEquals(12, stats.evaluatedDaysCount) // d12 excluded
        assertEquals(4, stats.sampleCount)
        assertEquals(3, stats.continuationCount)
        assertEquals(1, stats.reversalCount)
        assertEquals(75.0, stats.continuationPct, 0.1)
        assertEquals(25.0, stats.reversalPct, 0.1)
        assertTrue(stats.lowSampleWarning)

        // Verify adding 4 more eligible samples flips lowSampleWarning to false (>= 8)
        val manyDays = mutableListOf<KlineCandle>()
        var p = 100.0
        for (i in 0 until 20) {
            val open = p
            val nextClose = if (i % 2 == 0) open * 1.12 else open * 1.03
            manyDays.add(
                KlineCandle(
                    openTimeMs = baseTime + i * dayMs,
                    open = open,
                    high = nextClose * 1.01,
                    low = open * 0.99,
                    close = nextClose,
                    closeTimeMs = baseTime + (i + 1) * dayMs - 1L,
                    baseVolume = 1000.0,
                    quoteVolume = 100_000.0
                )
            )
            p = nextClose
        }
        val richStats = analyzer.computeHistoricalFollowThrough(
            dailyCandles = manyDays,
            minMovePct = 10.0,
            nowMs = baseTime + 21L * dayMs
        )
        assertTrue(richStats.sampleCount >= 8)
        assertFalse(richStats.lowSampleWarning)
    }

    @Test
    fun analyzer_enforcesAllRejectionRulesAndPullbackLimitInvalidation() {
        val now = 1_720_000_000_000L
        val seed = MoverCandidateSeed(
            symbol = "SOLUSDT",
            displayPair = "SOL/USDT",
            lastPrice = 100.0,
            priceChangePercent24h = 15.0,
            quoteVolume24hUsdt = 250_000_000.0,
            high24h = 101.0,
            low24h = 86.0,
            onboardDateMs = now - 60L * 86_400_000L,
            isGainer = true
        )

        val goodStructure = MoveStructureAnalysis(
            move24hPct = 15.0,
            last1hChangePct = 2.0,
            last1hMoveSharePct = 13.3,
            shapeType = MoveShapeType.STEPWISE,
            distanceFromHigh24hPct = 0.9,
            distanceFromLow24hPct = 16.2,
            vwapDistanceAtr = 0.8,
            ema20DistanceAtr = 0.7,
            vwapPrice = 98.8,
            ema20Price = 98.9
        )

        val goodTimeframes = listOf(
            TimeframeAnalysis("5m", TimeframeTrend.UP, 60.0, 28.0, 0.6, 99.3, DivergenceType.NONE, listOf(98.5), listOf(102.0, 105.0)),
            TimeframeAnalysis("15m", TimeframeTrend.UP, 62.0, 31.0, 1.0, 98.9, DivergenceType.NONE, listOf(98.2, 96.5), listOf(103.5, 107.0)),
            TimeframeAnalysis("1h", TimeframeTrend.UP, 64.0, 34.0, 1.6, 97.5, DivergenceType.NONE, listOf(96.0, 93.0), listOf(104.5, 109.0)),
            TimeframeAnalysis("4h", TimeframeTrend.UP, 61.0, 29.0, 2.5, 95.0, DivergenceType.NONE, listOf(92.0), listOf(110.0))
        )

        val goodHistory = HistoricalFollowThroughStats(10.0, 300, 12, 8, 4, 66.7, 33.3, 4.2, -3.0, 12.0, lowSampleWarning = false)
        val goodLiquidity = LiquidityOrderFlowSnapshot(
            quoteVolume24hUsdt = 250_000_000.0,
            spreadPercent = 0.03,
            bidDepth05PctUsdt = 450_000.0,
            askDepth05PctUsdt = 410_000.0,
            totalDepth05PctUsdt = 860_000.0,
            takerBuyRatioPct = 56.5,
            cvdUsdt = 12_000_000.0,
            openInterestUsdt = 180_000_000.0,
            oiChange15mPct = 3.2,
            fundingRatePct = 0.01,
            longAccountRatioPct = 55.0,
            longShortRatio = 1.22,
            liquidations15mUsdt = 140_000.0
        )
        val neutralBtc = BtcRegimeSnapshot(TimeframeTrend.SIDEWAYS, TimeframeTrend.UP, 1.0, 1.8, 22.0, "BTC إيجابي")
        val cleanSocial = MoverSocialSummary(
            posts6h = 5, posts24h = 10, uniqueAuthors = 6, accelerationPct = 60,
            weightedSentiment = SentimentDirection.BULLISH, suspicionScore = 15,
            suspicionReasons = emptyList(), hasSufficientData = true, statusLabelAr = "صاعد"
        )
        val settings = RiskSettings(tradeHorizon = TradeHorizon.INTRADAY, minRiskReward = 1.5, suspicionThreshold = 60)

        // 0) Valid approved setup (even when social opposes, technical keeps LONG)
        val opposingSocial = cleanSocial.copy(weightedSentiment = SentimentDirection.BEARISH)
        val approved = analyzer.evaluateAndBuildDetail(
            seed, goodStructure, goodTimeframes, goodHistory, goodLiquidity, neutralBtc, opposingSocial, settings, nowMs = now
        )
        assertEquals(MoverStatus.DONE, approved.status)
        assertEquals(MoverClassification.CONTINUATION, approved.classification)
        assertNotNull(approved.tradeSetup)
        val setup = approved.tradeSetup!!
        assertEquals(SignalSide.LONG, setup.side)
        assertEquals("غير معايَر", setup.probabilityBadgeAr)
        assertEquals(3, setup.strengths.size)
        assertEquals(3, setup.concerns.size)
        assertTrue(setup.liquidationDistancePct > 0.0)

        // 1) UNCLEAR classification rejected
        val unclearTfs = goodTimeframes.map {
            if (it.timeframe == "15m" || it.timeframe == "1h") it.copy(trend = TimeframeTrend.SIDEWAYS, rsi14 = 50.0) else it
        }
        val unclearRes = analyzer.evaluateAndBuildDetail(
            seed, goodStructure.copy(shapeType = MoveShapeType.SINGLE_SPIKE), unclearTfs,
            goodHistory, goodLiquidity.copy(takerBuyRatioPct = 49.0, oiChange15mPct = 0.0), neutralBtc, cleanSocial, settings
        )
        assertEquals(MoverStatus.REJECTED, unclearRes.status)
        assertEquals(MoverClassification.UNCLEAR, unclearRes.classification)
        assertTrue(unclearRes.rejectionReason!!.contains("UNCLEAR"))

        // 2) High suspicion rejected
        val suspiciousRes = analyzer.evaluateAndBuildDetail(
            seed, goodStructure, goodTimeframes, goodHistory, goodLiquidity, neutralBtc,
            cleanSocial.copy(suspicionScore = 75), settings
        )
        assertEquals(MoverStatus.REJECTED, suspiciousRes.status)
        assertTrue(suspiciousRes.rejectionReason!!.contains("منسقة"))

        // 3) Poor liquidity / high spread rejected
        val poorLiqRes = analyzer.evaluateAndBuildDetail(
            seed, goodStructure, goodTimeframes, goodHistory,
            goodLiquidity.copy(spreadPercent = 0.35), neutralBtc, cleanSocial, settings
        )
        assertEquals(MoverStatus.REJECTED, poorLiqRes.status)
        assertTrue(poorLiqRes.rejectionReason!!.contains("Spread"))

        // 4) BTC strong opposition rejected
        val bearBtc = BtcRegimeSnapshot(TimeframeTrend.DOWN, TimeframeTrend.DOWN, 1.2, 2.0, 30.0, "BTC هابط")
        val btcOppRes = analyzer.evaluateAndBuildDetail(
            seed, goodStructure, goodTimeframes, goodHistory, goodLiquidity, bearBtc, cleanSocial, settings
        )
        assertEquals(MoverStatus.REJECTED, btcOppRes.status)
        assertTrue(btcOppRes.rejectionReason!!.contains("BTC"))

        // 5) |price - VWAP| > 1.5 * ATR: rejected if no safe pullback Limit allowed
        val stretchedStructure = goodStructure.copy(vwapDistanceAtr = 2.2, vwapPrice = 96.5, ema20Price = 98.5)
        val stretchedNoPullback = analyzer.evaluateAndBuildDetail(
            seed, stretchedStructure, goodTimeframes, goodHistory, goodLiquidity, neutralBtc, cleanSocial,
            settings, allowPullbackLimit = false
        )
        assertEquals(MoverStatus.REJECTED, stretchedNoPullback.status)
        assertTrue(stretchedNoPullback.rejectionReason!!.contains("VWAP"))

        // 5b) When pullback Limit IS allowed & structural level exists within 2.5*ATR, builds Limit Pullback setup with invalidation condition
        val stretchedPullback = analyzer.evaluateAndBuildDetail(
            seed, stretchedStructure, goodTimeframes, goodHistory, goodLiquidity, neutralBtc, cleanSocial,
            settings, allowPullbackLimit = true
        )
        assertEquals(MoverStatus.DONE, stretchedPullback.status)
        val pullbackSetup = stretchedPullback.tradeSetup!!
        assertTrue(pullbackSetup.isLimitPullbackOnly)
        assertTrue(pullbackSetup.suggestedLimitPrice < seed.lastPrice)
        assertTrue(pullbackSetup.invalidationConditionAr.contains("لا تُفعَّل"))

        // 6) TP1 R:R < minRiskReward rejected (very strict minRiskReward=4.0 with 1h ATR=1.6% cannot reach 4x inside 24h cap)
        val rrFail = analyzer.evaluateAndBuildDetail(
            seed, goodStructure, goodTimeframes, goodHistory, goodLiquidity, neutralBtc, cleanSocial,
            settings.copy(minRiskReward = 4.5)
        )
        assertEquals(MoverStatus.REJECTED, rrFail.status)
        assertTrue(rrFail.rejectionReason!!.contains("TP1"))
    }

    @Test
    fun queueCoordinator_resumesAnalyzingItemsAndSkipsRecentCoinsUnder10Minutes() = runBlocking {
        var fakeNow = 1_720_000_000_000L
        val runId = "run_2"
        val prevRunId = "run_1"

        val recentCachedSol = MoverResultEntity(
            id = "${prevRunId}_SOLUSDT",
            runId = prevRunId,
            symbol = "SOLUSDT",
            displayPair = "SOL/USDT",
            isGainer = true,
            status = MoverStatus.DONE.name,
            move24hPct = 12.0,
            absMove24hPct = 12.0,
            quoteVolume24hUsdt = 300_000_000.0,
            lastPrice = 180.0,
            classification = MoverClassification.CONTINUATION.name,
            setupSide = SignalSide.LONG.name,
            qualityScore = 84,
            rejectionReason = null,
            detailJson = "{\"cached\":true}",
            updatedAtMs = fakeNow - 4 * 60_000L // 4 minutes ago (< 10m)
        )

        val rows = linkedMapOf(
            // Interrupted mid-flight while ANALYZING -> must be reset to QUEUED and analyzed
            "ETHUSDT" to MoverResultEntity(
                id = "${runId}_ETHUSDT",
                runId = runId,
                symbol = "ETHUSDT",
                displayPair = "ETH/USDT",
                isGainer = true,
                status = MoverStatus.ANALYZING.name,
                move24hPct = 11.0,
                absMove24hPct = 11.0,
                quoteVolume24hUsdt = 500_000_000.0,
                lastPrice = 3200.0,
                classification = "",
                setupSide = null,
                qualityScore = 0,
                rejectionReason = null,
                detailJson = null,
                updatedAtMs = fakeNow - 60_000L
            ),
            // Already DONE in current run -> must NOT be re-analyzed
            "BTCUSDT" to MoverResultEntity(
                id = "${runId}_BTCUSDT",
                runId = runId,
                symbol = "BTCUSDT",
                displayPair = "BTC/USDT",
                isGainer = true,
                status = MoverStatus.DONE.name,
                move24hPct = 10.5,
                absMove24hPct = 10.5,
                quoteVolume24hUsdt = 900_000_000.0,
                lastPrice = 65000.0,
                classification = MoverClassification.CONTINUATION.name,
                setupSide = SignalSide.LONG.name,
                qualityScore = 90,
                rejectionReason = null,
                detailJson = "{}",
                updatedAtMs = fakeNow - 30_000L
            ),
            // QUEUED, but finished < 10 minutes ago in previous run -> must be skipped & copied
            "SOLUSDT" to MoverResultEntity(
                id = "${runId}_SOLUSDT",
                runId = runId,
                symbol = "SOLUSDT",
                displayPair = "SOL/USDT",
                isGainer = true,
                status = MoverStatus.QUEUED.name,
                move24hPct = 12.0,
                absMove24hPct = 12.0,
                quoteVolume24hUsdt = 300_000_000.0,
                lastPrice = 180.0,
                classification = "",
                setupSide = null,
                qualityScore = 0,
                rejectionReason = null,
                detailJson = null,
                updatedAtMs = fakeNow - 10_000L
            )
        )
        var latestRunState = ScanRunEntity(runId, fakeNow - 60_000L, null, 3, 1, 1, ScanRunStatus.RUNNING.name)

        val store = object : MoversQueueStore {
            override suspend fun getActiveRunningRun(): ScanRunEntity? = latestRunState
            override suspend fun getResultsForRun(runId: String): List<MoverResultEntity> = rows.values.toList()
            override suspend fun resetAnalyzingToQueued(runId: String) {
                rows.replaceAll { _, v ->
                    if (v.status == MoverStatus.ANALYZING.name) v.copy(status = MoverStatus.QUEUED.name) else v
                }
            }
            override suspend fun getRecentFinishedForSymbol(symbol: String, cutoffMs: Long): MoverResultEntity? {
                return if (symbol == "SOLUSDT" && recentCachedSol.updatedAtMs >= cutoffMs) recentCachedSol else null
            }
            override suspend fun upsertResult(result: MoverResultEntity) {
                rows[result.symbol] = result
            }
            override suspend fun updateRunProgress(runId: String, status: String, finishedAtMs: Long?, analyzedCount: Int, acceptedCount: Int) {
                latestRunState = latestRunState.copy(status = status, finishedAtMs = finishedAtMs, analyzedCount = analyzedCount, acceptedCount = acceptedCount)
            }
        }

        val analyzedSymbols = mutableListOf<String>()
        val coordinator = MoversQueueCoordinator(store = store, maxConcurrency = 2, clock = { fakeNow })
        val completedRun = coordinator.processRunQueue(runId) { item ->
            analyzedSymbols.add(item.symbol)
            item.copy(status = MoverStatus.DONE.name, classification = MoverClassification.CONTINUATION.name, setupSide = SignalSide.LONG.name, qualityScore = 78, detailJson = "{}", updatedAtMs = fakeNow)
        }

        assertEquals(listOf("ETHUSDT"), analyzedSymbols)
        assertEquals(MoverStatus.DONE.name, rows["ETHUSDT"]!!.status)
        assertEquals("{\"cached\":true}", rows["SOLUSDT"]!!.detailJson)
        assertEquals(3, completedRun.analyzedCount)
        assertEquals(3, completedRun.acceptedCount)
        assertEquals(ScanRunStatus.COMPLETED.name, completedRun.status)
    }

    @Test
    fun klineParserAndOrderFlow_extractTakerBuyVolumeAndPivotLevels() {
        val rawKlines: List<List<Any>> = listOf(
            listOf("0", "100.0", "103.0", "98.0", "102.0", "1000.0", "59999", "101000.0", "120", "650.0", "66000.0", "0"),
            listOf("60000", "102.0", "104.0", "99.0", "103.0", "1000.0", "119999", "102500.0", "140", "700.0", "71750.0", "0"),
            listOf("120000", "103.0", "105.0", "101.0", "104.0", "1000.0", "179999", "103500.0", "150", "400.0", "41400.0", "0"),
            listOf("180000", "104.0", "104.5", "100.0", "101.0", "1000.0", "239999", "102000.0", "130", "300.0", "30600.0", "0"),
            listOf("240000", "101.0", "102.0", "97.0", "99.0", "1000.0", "299999", "99500.0", "110", "450.0", "44775.0", "0")
        )
        val parsed = SignalVerifierEngine().parseBinanceKlines(rawKlines)
        assertEquals(5, parsed.size)
        assertEquals(650.0, parsed[0].takerBuyBaseVolume, 1e-6)

        val flowStats = TechnicalIndicators.computeOrderFlow(parsed)
        assertNotNull(flowStats)
        // Total base vol = 5000, taker buy = 2500 -> 50%, CVD = +700.0
        assertEquals(50.0, flowStats!!.takerBuyRatioPct, 0.01)
        assertEquals(700.0, flowStats.cvdUsdt, 1.0)

        val depth = BinanceDepthDto(
            bids = listOf(listOf("99.9", "100"), listOf("99.6", "200"), listOf("98.0", "500")),
            asks = listOf(listOf("100.1", "150"), listOf("100.4", "100"), listOf("102.0", "500"))
        )
        val obMetrics = analyzer.computeOrderBookMetrics(depth, referencePrice = 100.0)
        assertEquals(0.1998, obMetrics.spreadPercent, 0.01)
        // Inside ±0.5% [99.5 .. 100.5]: bids = 9990 + 19920 = 29910; asks = 15015 + 10040 = 25055
        assertEquals(29_910.0, obMetrics.bidDepth05PctUsdt, 1.0)
        assertEquals(25_055.0, obMetrics.askDepth05PctUsdt, 1.0)

        val detail = analyzer.evaluateAndBuildDetail(
            seed = MoverCandidateSeed("SOLUSDT", "SOL/USDT", 100.0, 14.0, 120_000_000.0, 102.0, 88.0, 1_600_000_000_000L, true),
            moveStructure = MoveStructureAnalysis(14.0, 2.0, 14.0, MoveShapeType.STEPWISE, 1.9, 13.6, 0.4, 0.5, 99.0, 99.0),
            timeframes = listOf(
                TimeframeAnalysis("15m", TimeframeTrend.UP, 60.0, 28.0, 1.2, 99.0, DivergenceType.NONE, listOf(97.0), listOf(104.0)),
                TimeframeAnalysis("1h", TimeframeTrend.UP, 61.0, 30.0, 1.6, 97.5, DivergenceType.NONE, listOf(95.0), listOf(106.0))
            ),
            dailyHistory = HistoricalFollowThroughStats(10.0, 100, 3, 2, 1, 66.7, 33.3, 2.0, -1.0, 5.0, true),
            liquidityFlow = LiquidityOrderFlowSnapshot(120_000_000.0, 0.04, 150_000.0, 140_000.0, 290_000.0, 56.0, 5_000_000.0, 60_000_000.0, 2.5, 0.01, 52.0, 1.08, null),
            btcRegime = BtcRegimeSnapshot(TimeframeTrend.UP, TimeframeTrend.SIDEWAYS, 1.1, 1.7, 25.0, "BTC"),
            socialSummary = MoverSocialSummary(0, 0, 0, 0, SentimentDirection.NEUTRAL, 0, emptyList(), false, "لا بيانات اجتماعية كافية"),
            settings = RiskSettings()
        )
        val encoded = MoversJsonCodec.encodeDetail(detail)
        val decoded = MoversJsonCodec.decodeDetail(encoded)
        assertNotNull(decoded)
        assertEquals(detail.symbol, decoded!!.symbol)
        assertEquals(detail.tradeSetup?.tp1, decoded.tradeSetup?.tp1)

        val encodedKlines = MoversJsonCodec.encodeCandles(parsed)
        val decodedKlines = MoversJsonCodec.decodeCandles(encodedKlines)
        assertEquals(5, decodedKlines.size)
        assertEquals(650.0, decodedKlines[0].takerBuyBaseVolume, 1e-6)
    }
}
