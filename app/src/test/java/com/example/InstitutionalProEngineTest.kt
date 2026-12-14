package com.example

import com.example.data.local.PaperTradeEntity
import com.example.data.local.PaperTradeStatus
import com.example.data.remote.ExternalMarketIntelligenceClient
import com.example.data.remote.MarketRingBuffer
import com.example.domain.model.SignalSide
import com.example.engine.KlineCandle
import com.example.engine.LiquidationHeatmapEngine
import com.example.engine.OiHistoryBar
import com.example.engine.QuantileForecaster
import com.example.engine.SentinelMiniBrain
import com.example.engine.SignalVerifierEngine
import com.example.engine.SniperBacktestEngine
import com.example.engine.TechnicalIndicators
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class InstitutionalProEngineTest {

    @Test
    fun technicalIndicators_volumeProfileVwapBandsBetaCorrAndKillzones() {
        val t0 = 1_700_000_000_000L
        val candles = List(70) { i ->
            val ts = t0 + i * 300_000L
            // Concentrate heavy volume around 101.0 while drifting between 99 and 104
            val close = when {
                i in 20..45 -> 100.8 + (i % 3) * 0.2
                i < 20 -> 99.2 + i * 0.08
                else -> 101.5 + (i - 45) * 0.1
            }
            val vol = if (i in 20..45) 12_000.0 else 1_100.0
            KlineCandle(
                openTimeMs = ts,
                open = close - 0.15,
                high = close + 0.35,
                low = close - 0.35,
                close = close,
                closeTimeMs = ts + 299_999L,
                baseVolume = vol,
                quoteVolume = vol * close
            )
        }

        val vp = TechnicalIndicators.volumeProfile(candles, bins = 24)
        assertNotNull(vp)
        vp!!
        assertTrue(vp.poc in 99.8..102.5)
        assertTrue(vp.valLow <= vp.poc && vp.poc <= vp.vah)

        val bands = TechnicalIndicators.vwapBands(candles)
        assertNotNull(bands)
        bands!!
        assertTrue(bands.stdDev > 0.0)
        assertTrue(bands.lower2Sigma <= bands.lower15Sigma)
        assertTrue(bands.lower15Sigma <= bands.vwap)
        assertTrue(bands.vwap <= bands.upper15Sigma)
        assertTrue(bands.upper15Sigma <= bands.upper2Sigma)

        // Beta & correlation test: asset moves ~2x BTC returns each bar
        var btcPx = 50_000.0
        var altPx = 100.0
        val btcCandles = mutableListOf<KlineCandle>()
        val altCandles = mutableListOf<KlineCandle>()
        for (i in 0 until 65) {
            val ts = t0 + i * 900_000L
            val btcRet = if (i == 0) 0.0 else sin(i * 0.4) * 0.008 + 0.0005
            val altRet = btcRet * 2.0
            btcPx *= (1.0 + btcRet)
            altPx *= (1.0 + altRet)
            btcCandles.add(KlineCandle(ts, btcPx, btcPx * 1.002, btcPx * 0.998, btcPx, ts + 899_999L, 100.0))
            altCandles.add(KlineCandle(ts, altPx, altPx * 1.004, altPx * 0.996, altPx, ts + 899_999L, 500.0))
        }
        val betaCorr = TechnicalIndicators.computeBetaAndCorrelation(altCandles, btcCandles, lookback = 60)
        assertNotNull(betaCorr)
        betaCorr!!
        assertTrue("Expected beta > 1.7, got ${betaCorr.beta}", betaCorr.beta > 1.7)
        assertTrue("Expected correlation > 0.9, got ${betaCorr.correlation}", betaCorr.correlation > 0.9)

        // Institutional Killzones UTC check
        val dayMidnightUtc = 1_700_006_400_000L // exact UTC midnight (1_700_006_400 % 86400 == 0)
        assertEquals(TechnicalIndicators.KillzoneSession.ASIA_LOW_LIQ, TechnicalIndicators.activeKillzoneUtc(dayMidnightUtc + 3L * 3_600_000L))
        assertEquals(TechnicalIndicators.KillzoneSession.LONDON_KZ, TechnicalIndicators.activeKillzoneUtc(dayMidnightUtc + 8L * 3_600_000L))
        assertEquals(TechnicalIndicators.KillzoneSession.NY_KZ, TechnicalIndicators.activeKillzoneUtc(dayMidnightUtc + 14L * 3_600_000L))
        assertEquals(TechnicalIndicators.KillzoneSession.OFF_HOURS, TechnicalIndicators.activeKillzoneUtc(dayMidnightUtc + 20L * 3_600_000L))
    }

    @Test
    fun liquidationHeatmap_estimatesClustersAndExtinguishesSweptLevels() {
        val t0 = 1_700_000_000_000L
        val candles = List(18) { i ->
            val ts = t0 + i * 900_000L
            KlineCandle(
                openTimeMs = ts,
                open = 100.0,
                high = 100.4,
                low = 99.6,
                close = 100.1,
                closeTimeMs = ts + 899_999L,
                baseVolume = 20_000.0,
                quoteVolume = 2_000_000.0
            )
        }
        val oiBars = List(18) { i ->
            OiHistoryBar(timestampMs = t0 + i * 900_000L, openInterestUsdt = 50_000_000.0 + i * 4_000_000.0)
        }

        val heatmap = LiquidationHeatmapEngine.estimateHeatmap(
            currentPrice = 100.1,
            candles = candles,
            oiHistory = oiBars,
            basisPct = 0.20
        )
        assertNotNull(heatmap)
        heatmap!!
        assertNotNull(heatmap.nearestShortLiqAbove)
        assertNotNull(heatmap.nearestLongLiqBelow)
        assertTrue(heatmap.nearestShortLiqAbove!!.price > 100.1)
        assertTrue(heatmap.nearestLongLiqBelow!!.price < 100.1)

        // Add a wick down to 85.0 near the end -> extinguishes prior Long liquidation clusters above 85.0
        val sweptCandles = candles.toMutableList().apply {
            val ts = t0 + 18 * 900_000L
            add(KlineCandle(ts, 100.0, 100.2, 85.0, 100.1, ts + 899_999L, 30_000.0, 3_000_000.0))
        }
        val afterSweep = LiquidationHeatmapEngine.estimateHeatmap(
            currentPrice = 100.1,
            candles = sweptCandles,
            oiHistory = oiBars,
            basisPct = 0.20
        )!!
        assertTrue(afterSweep.totalActiveLongLiqUsdt < heatmap.totalActiveLongLiqUsdt)
    }

    @Test
    fun hyperliquidParsers_andFourExchangeConsensus() {
        val metaJson = """
            [
              {"universe": [{"name": "BTC"}, {"name": "SOL"}]},
              [
                {"markPx": "100000", "openInterest": "500", "funding": "0.0001"},
                {"markPx": "200", "openInterest": "10000", "funding": "-0.00005"}
              ]
            ]
        """.trimIndent()
        val ctxMap = ExternalMarketIntelligenceClient.parseHyperliquidMetaAndAssetCtxs(metaJson)
        assertEquals(2, ctxMap.size)
        assertEquals(50_000_000.0, ctxMap["BTC"]!!.first!!, 1.0)
        assertEquals(0.08, ctxMap["BTC"]!!.second!!, 1e-6) // 0.0001 * 8 * 100
        assertEquals(-0.04, ctxMap["SOL"]!!.second!!, 1e-6)

        val wallet1 = """
            {"assetPositions": [{"position": {"coin": "ETH", "szi": "100.0", "positionValue": "300000"}}]}
        """.trimIndent()
        val wallet2 = """
            {"assetPositions": [{"position": {"coin": "ETH", "szi": "-33.3", "positionValue": "100000"}}]}
        """.trimIndent()
        val whales = ExternalMarketIntelligenceClient.aggregateHyperliquidWhaleStates(2, listOf(wallet1, wallet2))
        assertNotNull(whales)
        whales!!
        assertEquals(2, whales.trackedWalletsCount)
        assertEquals(2, whales.activePositionsCount)
        assertEquals(50.0, whales.netWhaleBiasPct, 0.01)
        assertEquals(75.0, whales.perAssetLongSharePct["ETH"]!!, 0.01)

        val agreement = ExternalMarketIntelligenceClient.computeCrossExchangeAgreement(
            symbol = "ETHUSDT",
            binanceOiUsdt = 1_000_000_000.0,
            binanceFundingPct = 0.010,
            bybitOiUsdt = 800_000_000.0,
            bybitFundingPct = 0.012,
            okxOiUsdt = 600_000_000.0,
            okxFundingPct = 0.011,
            hyperliquidOiUsdt = 350_000_000.0,
            hyperliquidFundingPct = 0.014
        )
        assertTrue(agreement.agreementScore >= 70)
        assertEquals(350_000_000.0, agreement.hyperliquidOiUsdt!!, 1.0)
        assertTrue(agreement.summaryAr.contains("Hyperliquid"))
    }

    @Test
    fun marketRingBuffer_detectsSpoofingOnRapidWallPull_ignoresPriceSweep() {
        val ring = MarketRingBuffer()
        val t0 = 1_700_000_000_000L

        // Spoof case: 120k bid wall disappears to 20k within 4s while midPrice barely moves (100.0 -> 100.02)
        ring.recordOrderBookImbalance("SOLUSDT", bidDepthUsdt = 120_000.0, askDepthUsdt = 30_000.0, timestampMs = t0, midPrice = 100.0)
        ring.recordOrderBookImbalance("SOLUSDT", bidDepthUsdt = 20_000.0, askDepthUsdt = 30_000.0, timestampMs = t0 + 4_000L, midPrice = 100.02)
        val spoofedOb = ring.getOrderBookImbalance("SOLUSDT", nowMs = t0 + 4_000L)
        assertNotNull(spoofedOb)
        assertTrue(spoofedOb!!.spoofingDetected)
        assertNotNull(spoofedOb.spoofingNoteAr)

        // Genuine fill case: midPrice sweeps >= 0.25% down into the bid wall (100.0 -> 99.6)
        ring.recordOrderBookImbalance("ETHUSDT", bidDepthUsdt = 120_000.0, askDepthUsdt = 30_000.0, timestampMs = t0, midPrice = 100.0)
        ring.recordOrderBookImbalance("ETHUSDT", bidDepthUsdt = 20_000.0, askDepthUsdt = 30_000.0, timestampMs = t0 + 4_000L, midPrice = 99.6)
        val filledOb = ring.getOrderBookImbalance("ETHUSDT", nowMs = t0 + 4_000L)
        assertNotNull(filledOb)
        assertFalse(filledOb!!.spoofingDetected)
        assertNull(filledOb.spoofingNoteAr)
    }

    @Test
    fun miniBrain_onlineSgdShiftsWeightsAndRoundTripsJson() {
        val brain = SentinelMiniBrain()
        val vec = DoubleArray(SentinelMiniBrain.INPUT_DIM) { idx ->
            if (idx % 2 == 0) 0.7 else 0.4
        }
        val samples = listOf(
            SentinelMiniBrain.OnlineTrainingSample(vec, isWin = true, realizedRr = 2.2),
            SentinelMiniBrain.OnlineTrainingSample(vec, isWin = true, realizedRr = 1.8)
        )

        var profile = SentinelMiniBrain.OnlineWeightProfile()
        repeat(3) { step ->
            profile = brain.trainIncrementalBatch(profile, samples, nowMs = 1_700_000_000_000L + step * 1000L)
        }

        assertEquals(3, profile.epochUpdates)
        assertEquals(6, profile.trainingSamplesCount)
        assertTrue(profile.deltaW3[2].any { it != 0.0 })

        val json = brain.serializeProfile(profile)
        val restored = brain.deserializeProfile(json)
        assertEquals(profile.epochUpdates, restored.epochUpdates)
        assertEquals(profile.trainingSamplesCount, restored.trainingSamplesCount)
        assertEquals(profile.topLearnedFactorAr, restored.topLearnedFactorAr)
        assertEquals(profile.deltaB3[2], restored.deltaB3[2], 1e-6)
        assertEquals(profile.deltaW3[2][0], restored.deltaW3[2][0], 1e-6)
    }

    @Test
    fun quantileForecaster_ordersP10P50P90AndDetectsStopInsideNoise() {
        val t0 = 1_700_000_000_000L
        val candles = List(40) { i ->
            val ts = t0 + i * 300_000L
            val base = 100.0 + sin(i * 0.7) * 0.8
            KlineCandle(ts, base, base + 0.45, base - 0.45, base + 0.1, ts + 299_999L, 5_000.0, 500_000.0)
        }
        val curPx = candles.last().close

        val tightSlForecast = QuantileForecaster.forecast2h(
            candles = candles,
            currentPrice = curPx,
            side = SignalSide.LONG,
            proposedStopLoss = curPx * 0.999 // inside 2h noise cone
        )
        assertNotNull(tightSlForecast)
        tightSlForecast!!
        assertEquals(120, tightSlForecast.horizonMinutes)
        assertTrue(tightSlForecast.p10Price < tightSlForecast.p50Price)
        assertTrue(tightSlForecast.p50Price < tightSlForecast.p90Price)
        assertTrue(tightSlForecast.isStopInsideNoise)

        val safeSlForecast = QuantileForecaster.forecast2h(
            candles = candles,
            currentPrice = curPx,
            side = SignalSide.LONG,
            proposedStopLoss = tightSlForecast.p10Price * 0.94
        )!!
        assertFalse(safeSlForecast.isStopInsideNoise)
    }

    @Test
    fun sniperBacktestEngine_runsDeterministicWalkForwardOnSynthetic5mCandles() {
        val t0 = 1_700_000_000_000L
        val candles = List(130) { i ->
            val ts = t0 + i * 300_000L
            // Gentle uptrend with regular pullbacks to EMA20/VWAP and volume surges
            val wave = sin(i * 0.45) * 1.1
            val open = 100.0 + i * 0.12 + wave
            val close = open + (if (i % 4 == 0) 0.85 else -0.25)
            val high = maxOf(open, close) + 0.55
            val low = minOf(open, close) - 0.45
            val vol = if (i % 4 == 0) 8_000.0 else 2_000.0
            KlineCandle(ts, open, high, low, close, ts + 299_999L, vol, vol * close)
        }

        val summary = SniperBacktestEngine.runWalkForward5m(candles)
        assertEquals(130, summary.candlesAnalyzed)
        assertEquals(summary.winsCount + summary.lossesCount, summary.tradesCount)
        assertTrue(summary.summaryAr.isNotBlank())
    }

    @Test
    fun signalVerifier_partialTp1MovesSlToBreakeven_andLegacySingleTpPreservesFullRr() {
        val verifier = SignalVerifierEngine()
        val openedAt = 1_700_000_000_000L

        // Case A: Dual TP (tp = 106.0 -> +2R, tp2 = 112.0 -> +4R, sl = 97.0 -> -1R)
        val dualTrade = PaperTradeEntity(
            id = "pt_dual_1",
            signalId = "sig_dual",
            symbol = "SOLUSDT",
            displayPair = "SOL/USDT",
            side = "LONG",
            entryPrice = 100.0,
            tp = 106.0,
            sl = 97.0,
            tp2 = 112.0,
            leverage = 3,
            sizeUsdt = 300.0,
            riskAmountUsdt = 10.0,
            openedAtMs = openedAt,
            expiresAtMs = openedAt + 7_200_000L,
            orderType = "MARKET",
            isFilled = true
        )
        val partialThenBeCandles = listOf(
            // Hits TP1 (106.0) without hitting TP2 (112.0) -> 50% booked, SL moves to entry (100.0)
            KlineCandle(openedAt + 60_000L, 100.5, 106.8, 100.2, 105.5, openedAt + 119_999L),
            // Pulls back to 99.8 (hits BE SL 100.0, well above original SL 97.0)
            KlineCandle(openedAt + 120_000L, 105.5, 105.6, 99.8, 100.1, openedAt + 179_999L)
        )
        val dualRes = verifier.evaluatePaperTrade(dualTrade, partialThenBeCandles, openedAt + 240_000L)
        assertEquals(PaperTradeStatus.HIT_TP.name, dualRes.status)
        assertTrue(dualRes.partialTp1Hit)
        assertTrue(dualRes.breakevenReached)
        assertEquals(100.0, dualRes.effectiveSl!!, 1e-6)
        assertEquals(1.0, dualRes.realizedRr, 1e-4) // 50% of +2R = +1R, remaining 50% closed at 0R
        assertEquals(10.0, dualRes.realizedPnlUsdt, 1e-3)

        // Case B: Legacy single TP (tp2 == null) preserves 100% full +2R
        val legacyTrade = dualTrade.copy(id = "pt_legacy_1", tp2 = null)
        val legacyRes = verifier.evaluatePaperTrade(legacyTrade, listOf(partialThenBeCandles.first()), openedAt + 240_000L)
        assertEquals(PaperTradeStatus.HIT_TP.name, legacyRes.status)
        assertFalse(legacyRes.partialTp1Hit)
        assertEquals(2.0, legacyRes.realizedRr, 1e-4)
    }
}
