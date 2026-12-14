package com.example

import com.example.data.local.CreatorEntity
import com.example.data.remote.BinanceRateLimiter
import com.example.data.remote.MarketRingBuffer
import com.example.data.remote.RateLimitException
import com.example.data.remote.RawSquarePostInput
import com.example.domain.model.MarketDataSource
import com.example.domain.model.MarketTick
import com.example.domain.model.RiskSettings
import com.example.domain.model.SentimentDirection
import com.example.domain.model.SignalStatus
import com.example.domain.model.TradeHorizon
import com.example.engine.KlineCandle
import com.example.engine.LightweightAiEngine
import com.example.engine.MarketConfirmationEngine
import com.example.engine.MarketDiscoveryEngine
import com.example.engine.MomentumScannerEngine
import com.example.engine.RiskManagementEngine
import com.example.engine.TechnicalIndicators
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class DataFoundationTest {

    @Test
    fun technicalIndicators_trueRangeAndWilderAtr_matchKnownValues() {
        val gapUp = KlineCandle(0L, 108.0, 112.0, 106.0, 110.0, 60_000L)
        // max(112-106=6, |112-100|=12, |106-100|=6) = 12.0
        assertEquals(12.0, TechnicalIndicators.trueRange(gapUp, 100.0), 1e-6)

        val gapDown = KlineCandle(0L, 92.0, 95.0, 88.0, 90.0, 60_000L)
        // max(95-88=7, |95-105|=10, |88-105|=17) = 17.0
        assertEquals(17.0, TechnicalIndicators.trueRange(gapDown, 105.0), 1e-6)

        // 16 bars where bar[1..14] have TR = 2.0 and bar[15] has TR = 16.0:
        // Seed ATR(14) = 2.0 -> Smoothed ATR(14) at bar[15] = (2.0 * 13 + 16.0) / 14 = 42/14 = 3.0
        val candles = MutableList(15) { i ->
            KlineCandle(
                openTimeMs = i * 60_000L,
                open = 100.0,
                high = 101.0,
                low = 99.0,
                close = 100.0,
                closeTimeMs = (i + 1) * 60_000L - 1L,
                baseVolume = 10.0,
                quoteVolume = 1000.0
            )
        }
        candles.add(
            KlineCandle(
                openTimeMs = 15 * 60_000L,
                open = 100.0,
                high = 116.0,
                low = 100.0,
                close = 100.0,
                closeTimeMs = 16 * 60_000L - 1L,
                baseVolume = 20.0,
                quoteVolume = 2000.0
            )
        )

        val atr = TechnicalIndicators.atrWilder(candles, 14)
        assertNotNull(atr)
        assertEquals(3.0, atr!!, 1e-6)

        val atrPct = TechnicalIndicators.atrPercentWilder(candles, 14)
        assertNotNull(atrPct)
        assertEquals(3.0, atrPct!!, 1e-6)
    }

    @Test
    fun technicalIndicators_emaRsiVwapAdx_computeAccurateResults() {
        val emaSeries = TechnicalIndicators.ema(listOf(10.0, 12.0, 14.0, 16.0), 3)
        // Seed SMA(3) = 12.0; k = 2/(3+1) = 0.5 -> next = 16*0.5 + 12*0.5 = 14.0
        assertEquals(2, emaSeries.size)
        assertEquals(12.0, emaSeries[0], 1e-6)
        assertEquals(14.0, emaSeries[1], 1e-6)

        // Pure uptrend of 35 bars -> RSI close to 100, strong ADX > 50, VWAP below latest close
        val trend = List(35) { i ->
            val base = 100.0 + i * 2.0
            KlineCandle(
                openTimeMs = i * 60_000L,
                open = base,
                high = base + 1.5,
                low = base - 0.5,
                close = base + 1.0,
                closeTimeMs = (i + 1) * 60_000L - 1L,
                baseVolume = 100.0 + i * 5.0,
                quoteVolume = (100.0 + i * 5.0) * (base + 1.0)
            )
        }

        val rsi = TechnicalIndicators.rsiWilder(trend, 14)
        assertNotNull(rsi)
        assertEquals(100.0, rsi!!, 1e-4)

        val adx = TechnicalIndicators.adxWilder(trend, 14)
        assertNotNull(adx)
        assertTrue(adx!! > 70.0)

        val vwap = TechnicalIndicators.vwap(trend)
        assertNotNull(vwap)
        assertTrue(vwap!! < trend.last().close && vwap > trend.first().close)
    }

    @Test
    fun marketRingBuffer_tracksMultiWindowChangesAndForceOrders() {
        val buffer = MarketRingBuffer()
        val now = 1_700_000_000_000L

        // Initially forceOrder stream is inactive -> must return null (explicitly unavailable)
        assertNull(buffer.getLiquidations15m("SOLUSDT", now))

        // Record 65 minutes of price history (100.0 -> 104.0 at -15m -> 106.0 at -5m -> 108.0 at -1m -> 110.0 now)
        buffer.recordMiniTicker("SOLUSDT", 100.0, 50_000_000.0, now - 60 * 60_000L)
        buffer.recordMiniTicker("SOLUSDT", 104.0, 55_000_000.0, now - 15 * 60_000L)
        buffer.recordMiniTicker("SOLUSDT", 106.0, 58_000_000.0, now - 5 * 60_000L)
        buffer.recordMiniTicker("SOLUSDT", 108.0, 59_000_000.0, now - 60_000L)
        buffer.recordMiniTicker("SOLUSDT", 110.0, 60_000_000.0, now)

        val changes = buffer.getWindowChanges("SOLUSDT", now)
        assertEquals(10.0, changes.change1hPct!!, 0.05)
        assertEquals(((110.0 - 104.0) / 104.0) * 100.0, changes.change15mPct!!, 0.05)
        assertEquals(((110.0 - 106.0) / 106.0) * 100.0, changes.change5mPct!!, 0.05)
        assertEquals(((110.0 - 108.0) / 108.0) * 100.0, changes.change1mPct!!, 0.05)

        // Sparse coin with only 2 minutes history returns null for 15m and 1h
        buffer.recordMiniTicker("ETHUSDT", 3000.0, 100_000_000.0, now - 2 * 60_000L)
        buffer.recordMiniTicker("ETHUSDT", 3030.0, 102_000_000.0, now)
        assertNull(buffer.getPriceChangePct("ETHUSDT", 15 * 60_000L, now))
        assertNull(buffer.getPriceChangePct("ETHUSDT", 60 * 60_000L, now))

        // Record !forceOrder@arr liquidations: old (20m ago) ignored, 15m buy & sell summed
        buffer.recordForceOrder("SOLUSDT", "BUY", 500_000.0, now - 20 * 60_000L)
        buffer.recordForceOrder("SOLUSDT", "BUY", 120_000.0, now - 4 * 60_000L)
        buffer.recordForceOrder("SOLUSDT", "SELL", 80_000.0, now - 2 * 60_000L)

        val liq = buffer.getLiquidations15m("SOLUSDT", now)
        assertNotNull(liq)
        assertEquals(120_000.0, liq!!.buyNotionalUsdt, 1e-2)
        assertEquals(80_000.0, liq.sellNotionalUsdt, 1e-2)
        assertEquals(200_000.0, liq.totalNotionalUsdt, 1e-2)
        assertEquals(2, liq.eventCount)
    }

    @Test
    fun marketDiscoveryAndScanner_rankLiquidMoversWithoutSocialPosts() {
        val now = 1_700_000_000_000L
        val oldListing = now - 60L * 24 * 60 * 60_000L
        val brandNewListing = now - 5L * 24 * 60 * 60_000L // < 14 days

        val ticks = mapOf(
            "TAOUSDT" to MarketTick("TAOUSDT", "TAO/USDT", 450.0, 9.5, 180_000_000.0, high24h = 465.0, low24h = 410.0, priceChange15mPct = 3.2, atrPct1h = 1.6, volumeVsAvgRatio = 3.4),
            "NEWUSDT" to MarketTick("NEWUSDT", "NEW/USDT", 1.2, 22.0, 200_000_000.0, high24h = 1.4, low24h = 1.0, priceChange15mPct = 6.0, atrPct1h = 2.0),
            "ILLIQUSDT" to MarketTick("ILLIQUSDT", "ILLIQ/USDT", 0.5, 18.0, 4_000_000.0, high24h = 0.55, low24h = 0.45, priceChange15mPct = 5.0),
            "BTCUSDT" to MarketTick("BTCUSDT", "BTC/USDT", 65000.0, 0.4, 2_000_000_000.0, high24h = 65500.0, low24h = 64500.0, priceChange15mPct = 0.15, atrPct1h = 1.0, volumeVsAvgRatio = 0.9)
        )
        val onboardDates = mapOf(
            "TAOUSDT" to oldListing,
            "NEWUSDT" to brandNewListing,
            "ILLIQUSDT" to oldListing,
            "BTCUSDT" to oldListing
        )

        val discovery = MarketDiscoveryEngine()
        val settings = RiskSettings(marketDiscoveryEnabled = true, minDiscoveryVolume24hUsdt = 20_000_000.0)
        val ranked = discovery.rankTopLiquidMovers(ticks, onboardDates, settings, now)

        assertTrue(ranked.any { it.symbol == "TAOUSDT" })
        assertFalse(ranked.any { it.symbol == "NEWUSDT" })
        assertFalse(ranked.any { it.symbol == "ILLIQUSDT" })
        assertEquals("TAOUSDT", ranked.first().symbol)

        // Scanner emits TAOUSDT with 0 social posts when marketDiscoveryEnabled=true
        val scanner = MomentumScannerEngine()
        val candidates = scanner.scan15MinuteWindow(
            posts = emptyList(),
            marketTicks = ticks,
            creators = emptyMap<String, CreatorEntity>(),
            nowMs = now,
            settings = settings,
            discoveredCandidates = ranked
        )
        val taoCand = candidates.firstOrNull { it.symbol == "TAOUSDT" }
        assertNotNull(taoCand)
        assertTrue(taoCand!!.isMarketDiscoveryOnly)
        assertEquals(SentimentDirection.BULLISH, taoCand.direction)

        // Disabled setting omits discovery-only coins
        val disabledCandidates = scanner.scan15MinuteWindow(
            posts = emptyList(),
            marketTicks = ticks,
            creators = emptyMap(),
            nowMs = now,
            settings = settings.copy(marketDiscoveryEnabled = false),
            discoveredCandidates = ranked
        )
        assertTrue(disabledCandidates.isEmpty())
    }

    @Test
    fun riskEngine_enforcesHorizonTimeframesLiquidation3xSafetyAndSpotDowngrade() {
        val riskEngine = RiskManagementEngine()
        val now = 1_700_000_000_000L

        val baseTick = MarketTick(
            symbol = "SOLUSDT",
            displayPair = "SOL/USDT",
            lastPrice = 100.0,
            priceChangePercent24h = 4.0,
            quoteVolume24hUsdt = 600_000_000.0,
            spreadPercent = 0.04,
            atrPct5m = 0.50,  // SCALP stop = 1.2 * 0.50 = 0.60%
            atrPct15m = 1.10, // SCALP leverage ATR = 1.10 -> lev 5x
            atrPct1h = 1.80,  // INTRADAY stop = 1.5 * 1.80 = 2.70%, lev 3x
            atrPct4h = 3.20,  // SHORT_SWING stop = 1.5 * 3.20 = 4.80%, lev 2x
            priceChange15mPct = 1.2,
            oiChange15mPct = 2.4,
            dataSource = MarketDataSource.FUTURES_LIVE
        )
        val candidate = MomentumScannerEngine().scan15MinuteWindow(
            posts = LightweightAiEngine().processBatch(
                listOf(
                    RawSquarePostInput("1", "@c1", "C1", 15000, true, "SOL long breakout!", now - 10_000L, "Test"),
                    RawSquarePostInput("2", "@c2", "C2", 18000, true, "SOLUSDT buy bullish rally", now - 20_000L, "Test")
                )
            ),
            marketTicks = mapOf("SOLUSDT" to baseTick),
            creators = emptyMap(),
            nowMs = now
        ).first()

        // SCALP uses 5m ATR (1.2 * 0.5 = 0.6%) & 15m ATR leverage (5x -> liq ~19.6% >= 3 * 0.6%)
        val scalpSignal = riskEngine.buildSignal(candidate, baseTick, RiskSettings(tradeHorizon = TradeHorizon.SCALP), now)
        assertEquals(SignalStatus.PENDING.name, scalpSignal.status)
        assertEquals(TradeHorizon.SCALP.name, scalpSignal.tradeHorizon)
        assertEquals(99.40, scalpSignal.stopLoss, 0.02)

        // INTRADAY uses 1h ATR (1.5 * 1.8 = 2.7%)
        val intradaySignal = riskEngine.buildSignal(candidate, baseTick, RiskSettings(tradeHorizon = TradeHorizon.INTRADAY), now)
        assertEquals(SignalStatus.PENDING.name, intradaySignal.status)
        assertEquals(97.30, intradaySignal.stopLoss, 0.02)

        // Reject if liquidation distance < 3x stopDistancePct (20x lev -> ~4.6% liq < 3 * 2.7% = 8.1%)
        val unsafeEval = riskEngine.evaluateRisk(
            candidate = candidate,
            tick = baseTick,
            entry = 100.0,
            stopLoss = 97.30,
            tp1 = 105.0,
            settings = RiskSettings(tradeHorizon = TradeHorizon.INTRADAY, maxLeverageCap = 20),
            leverageOverride = 20
        )
        assertFalse(unsafeEval.isApproved)
        assertTrue(unsafeEval.rejectionReason!!.contains("مسافة التصفية"))

        // Reject if stop distance exceeds adjustable maxStopDistancePct
        val swingTooWide = riskEngine.evaluateRisk(
            candidate = candidate,
            tick = baseTick,
            entry = 100.0,
            stopLoss = 95.20, // 4.8% > 3.5% max
            tp1 = 110.0,
            settings = RiskSettings(tradeHorizon = TradeHorizon.SHORT_SWING, maxStopDistancePct = 3.5)
        )
        assertFalse(swingTooWide.isApproved)

        // SPOT_MIRROR downgrades confirmation score & forbids Tier A
        val spotTick = baseTick.copy(dataSource = MarketDataSource.SPOT_MIRROR, oiChange15mPct = null)
        val spotConf = MarketConfirmationEngine().evaluate(spotTick, RiskSettings())
        assertTrue(spotConf.score in -35..35)
        assertTrue(spotConf.reasons.any { it.contains("Spot") })
        assertEquals(
            "B",
            riskEngine.computeSignalTier(
                isApproved = true,
                confidenceScore = 92,
                riskReward = 3.0,
                dataSource = MarketDataSource.SPOT_MIRROR,
                isSuspicious = false
            )
        )
    }

    @Test
    fun binanceRateLimiter_handlesHeadersAnd429Backoff() = runBlocking {
        var fakeNow = 120_000L
        val sleeps = mutableListOf<Long>()
        val limiter = BinanceRateLimiter(
            softWeightLimit1m = 100,
            baseBackoffMs = 500L,
            maxBackoffMs = 4_000L,
            clock = { fakeNow },
            sleeper = { ms ->
                sleeps.add(ms)
                fakeNow += ms
            }
        )

        limiter.observeHeaders("99", null)
        var calls = 0
        val res = limiter.execute(estimatedWeight = 2) {
            calls++
            if (calls == 1) {
                val errBody = """{"code":-1003,"msg":"Too many requests"}"""
                    .toResponseBody("application/json".toMediaType())
                throw HttpException(Response.error<Any>(429, errBody))
            }
            if (calls == 2) {
                throw RateLimitException(429, retryAfterSeconds = 1L)
            }
            "OK"
        }

        assertEquals("OK", res)
        assertEquals(3, calls)
        assertTrue(limiter.weightThrottleCount >= 1)
        assertEquals(2, limiter.backoffCount)
        assertTrue(sleeps.isNotEmpty())
    }

    @Test
    fun lightweightAi_extractsDynamicSymbolsAndUsesHorizonExpiry() {
        val ai = LightweightAiEngine()
        ai.updateKnownBinanceSymbols(listOf("TAOUSDT", "WLDUSDT"))

        val now = 1_700_000_000_000L
        val posts = ai.processBatch(
            listOf(
                RawSquarePostInput(
                    id = "tao1",
                    authorHandle = "@tao_trader",
                    authorDisplayName = "TaoTrader",
                    authorFollowers = 5000,
                    isVerifiedCreator = true,
                    text = "\$TAO bullish breakout entry 400 tp 460 sl 380",
                    createdAtMs = now,
                    sourceLabel = "Test"
                )
            )
        )
        assertEquals("TAOUSDT", posts.first().extractedSymbol)

        val scalpCall = ai.toTrackedCall(
            post = posts.first(),
            binancePriceAtPostTime = 400.0,
            expiryDurationMs = TradeHorizon.SCALP.expiryMs
        )
        assertNotNull(scalpCall)
        assertEquals(now + 2L * 60L * 60L * 1000L, scalpCall!!.expiresAt)
    }
}
