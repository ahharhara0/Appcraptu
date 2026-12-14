package com.example

import com.example.data.remote.RawSquarePostInput
import com.example.domain.model.MarketTick
import com.example.domain.model.RiskSettings
import com.example.domain.model.SentimentDirection
import com.example.domain.model.SignalStatus
import com.example.engine.DemoSquareFeedGenerator
import com.example.engine.LightweightAiEngine
import com.example.engine.MomentumScannerEngine
import com.example.engine.RiskManagementEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SentinelEnginesTest {

    private val aiEngine = LightweightAiEngine()
    private val scanner = MomentumScannerEngine()
    private val riskEngine = RiskManagementEngine()

    @Test
    fun lightweightAi_extractsArabicAndEnglishSignalsAndDeduplicates() {
        val now = 1_700_000_000_000L
        val inputs = listOf(
            RawSquarePostInput(
                id = "1",
                authorHandle = "@a1",
                authorDisplayName = "A1",
                authorFollowers = 5000,
                isVerifiedCreator = true,
                text = "سولانا SOL اختراق صعودي قوي هدف 152 وقف 139 على فريم 15m",
                createdAtMs = now - 60_000L,
                sourceLabel = "Test"
            ),
            RawSquarePostInput(
                id = "2",
                authorHandle = "@bot1",
                authorDisplayName = "Bot1",
                authorFollowers = 100,
                isVerifiedCreator = false,
                text = "DOGEUSDT TO THE MOON 100X PUMP NOW BUY FAST",
                createdAtMs = now - 50_000L,
                sourceLabel = "Test"
            ),
            RawSquarePostInput(
                id = "3",
                authorHandle = "@bot2",
                authorDisplayName = "Bot2",
                authorFollowers = 100,
                isVerifiedCreator = false,
                text = "DOGEUSDT TO THE MOON 100X PUMP NOW BUY FAST!",
                createdAtMs = now - 40_000L,
                sourceLabel = "Test"
            )
        )

        val processed = aiEngine.processBatch(inputs)
        val solPost = processed.first { it.id == "1" }
        assertEquals("SOLUSDT", solPost.extractedSymbol)
        assertEquals("BULLISH", solPost.sentiment)
        assertEquals(152.0, solPost.extractedTargetPrice ?: 0.0, 0.01)
        assertEquals(139.0, solPost.extractedStopPrice ?: 0.0, 0.01)
        assertEquals("15m", solPost.extractedTimeframe)
        assertFalse(solPost.isDuplicateOrSpam)

        val dupBot = processed.first { it.id == "3" }
        assertTrue(dupBot.isDuplicateOrSpam)
    }

    @Test
    fun momentumScanner_ranksCandidatesAndDetects5mAcceleration() {
        val now = 1_700_000_000_000L
        val demoRaw = DemoSquareFeedGenerator.generateDemoPosts(now)
        val processed = aiEngine.processBatch(demoRaw)
        val creators = DemoSquareFeedGenerator.generateSeedCreators(now).associateBy { it.handle }
        val ticks = mapOf(
            "SOLUSDT" to MarketTick("SOLUSDT", "SOL/USDT", 142.5, 4.2, quoteVolume24hUsdt = 650_000_000.0, high24h = 145.0, low24h = 136.0, atrPercent = 2.1, spreadPercent = 0.02, priceChange15mPct = 1.4, oiChange15mPct = 2.5),
            "ETHUSDT" to MarketTick("ETHUSDT", "ETH/USDT", 3250.0, 2.8, quoteVolume24hUsdt = 1_200_000_000.0, high24h = 3300.0, low24h = 3150.0, atrPercent = 1.6, spreadPercent = 0.01),
            "XRPUSDT" to MarketTick("XRPUSDT", "XRP/USDT", 0.62, 0.4, quoteVolume24hUsdt = 300_000_000.0, high24h = 0.64, low24h = 0.60, atrPercent = 2.5, spreadPercent = 0.03),
            "DOGEUSDT" to MarketTick("DOGEUSDT", "DOGE/USDT", 0.16, -3.5, quoteVolume24hUsdt = 450_000_000.0, high24h = 0.17, low24h = 0.155, atrPercent = 3.1, spreadPercent = 0.04)
        )

        val candidates = scanner.scan15MinuteWindow(processed, ticks, creators, nowMs = now)
        assertTrue(candidates.isNotEmpty())
        val sol = candidates.first { it.symbol == "SOLUSDT" }
        assertEquals(SentimentDirection.BULLISH, sol.direction)
        assertTrue(sol.mentions5m >= 3)

        val xrp = candidates.first { it.symbol == "XRPUSDT" }
        assertEquals(SentimentDirection.CONFLICTED, xrp.direction)

        val doge = candidates.first { it.symbol == "DOGEUSDT" }
        assertEquals(SentimentDirection.BEARISH, doge.direction)
        assertTrue(doge.duplicatesRemoved >= 2)
    }

    @Test
    fun riskEngine_computesSafeLeverageAndRejectsConflicted() {
        val now = 1_700_000_000_000L
        val demoRaw = DemoSquareFeedGenerator.generateDemoPosts(now)
        val processed = aiEngine.processBatch(demoRaw)
        val creators = DemoSquareFeedGenerator.generateSeedCreators(now).associateBy { it.handle }
        val ticks = mapOf(
            "SOLUSDT" to MarketTick("SOLUSDT", "SOL/USDT", 142.5, 4.2, quoteVolume24hUsdt = 650_000_000.0, high24h = 145.0, low24h = 136.0, atrPercent = 2.1, spreadPercent = 0.02, priceChange15mPct = 1.4, oiChange15mPct = 2.5),
            "XRPUSDT" to MarketTick("XRPUSDT", "XRP/USDT", 0.62, 0.4, quoteVolume24hUsdt = 300_000_000.0, high24h = 0.64, low24h = 0.60, atrPercent = 2.5, spreadPercent = 0.03)
        )
        val candidates = scanner.scan15MinuteWindow(processed, ticks, creators, nowMs = now)
        val settings = RiskSettings(accountCapitalUsdt = 1000.0, riskPercentPerTrade = 1.0, maxLeverageCap = 5)

        val solSignal = riskEngine.buildSignal(candidates.first { it.symbol == "SOLUSDT" }, ticks["SOLUSDT"]!!, settings, now)
        assertEquals("LONG", solSignal.side)
        assertEquals(SignalStatus.PENDING.name, solSignal.status)
        assertTrue(solSignal.suggestedLeverage in 1..5)
        assertTrue(solSignal.stopLoss < solSignal.entryPrice)
        assertTrue(solSignal.tp1 > solSignal.entryPrice)

        val xrpSignal = riskEngine.buildSignal(candidates.first { it.symbol == "XRPUSDT" }, ticks["XRPUSDT"]!!, settings, now)
        assertEquals(SignalStatus.REJECTED_RISK.name, xrpSignal.status)
        assertNotNull(xrpSignal.rejectionReason)
    }
}
