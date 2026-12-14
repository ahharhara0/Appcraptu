package com.example

import com.example.data.local.CreatorEntity
import com.example.data.local.PaperTradeEntity
import com.example.data.local.PaperTradeStatus
import com.example.data.local.TrackedCall
import com.example.data.local.TrackedCallStatus
import com.example.data.remote.ExternalMarketIntelligenceClient
import com.example.data.remote.MarketRingBuffer
import com.example.data.sources.TelegramSource
import com.example.domain.model.BtcRegimeSnapshot
import com.example.domain.model.GlobalMacroSnapshot
import com.example.domain.model.MarketTick
import com.example.domain.model.RiskSettings
import com.example.domain.model.SignalSide
import com.example.domain.model.SniperPatternType
import com.example.domain.model.TimeframeTrend
import com.example.engine.CalibrationEngine
import com.example.engine.EntrySniperEngine
import com.example.engine.KlineCandle
import com.example.engine.RiskManagementEngine
import com.example.engine.SentinelMiniBrain
import com.example.engine.SignalVerifierEngine
import com.example.ui.SentinelViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ProSniperAndNeuralAiTest {

    @Test
    fun limitOrderLifecycle_invalidatesBeforeFill_andTracksFillPlusOneR() {
        val verifier = SignalVerifierEngine()
        val postedAt = 1_700_000_000_000L

        // 1) Unfilled LIMIT call runs away to invalidationPrice before pullback fill -> INVALIDATED
        val unfilledRunaway = TrackedCall(
            id = "lim_inv_1",
            creatorId = "@sniper",
            symbol = "SOLUSDT",
            direction = "LONG",
            entryPrice = 100.0,
            tp = 106.0,
            sl = 97.0,
            postedAt = postedAt,
            expiresAt = postedAt + 3_600_000L,
            orderType = "LIMIT",
            isFilled = false,
            invalidationPrice = 104.5
        )
        val runawayCandles = listOf(
            KlineCandle(postedAt + 60_000L, 102.0, 105.0, 101.5, 104.8, postedAt + 119_999L)
        )
        val resInv = verifier.evaluate(unfilledRunaway, runawayCandles, postedAt + 120_000L)
        assertEquals(TrackedCallStatus.INVALIDATED.name, resInv.status)
        assertEquals(null, resInv.realizedRr())

        // 2) Unfilled LIMIT call expires without touching entry -> INVALIDATED (not EXPIRED loss)
        val expiredUnfilled = unfilledRunaway.copy(id = "lim_inv_2")
        val flatCandles = listOf(
            KlineCandle(postedAt + 60_000L, 102.0, 103.0, 101.0, 102.5, postedAt + 119_999L)
        )
        val resExpired = verifier.evaluate(expiredUnfilled, flatCandles, postedAt + 4_000_000L)
        assertEquals(TrackedCallStatus.INVALIDATED.name, resExpired.status)

        // 3) LIMIT call fills on pullback, then PaperTrade reaches +1R breakeven and hits TP
        val trade = PaperTradeEntity(
            id = "pt_lim_1",
            signalId = "sig_1",
            symbol = "SOLUSDT",
            displayPair = "SOL/USDT",
            side = "LONG",
            entryPrice = 100.0,
            tp = 106.0,
            sl = 97.0,
            leverage = 3,
            sizeUsdt = 300.0,
            riskAmountUsdt = 10.0,
            openedAtMs = postedAt,
            expiresAtMs = postedAt + 7_200_000L,
            orderType = "LIMIT",
            isFilled = false,
            invalidationPrice = 106.0
        )
        val fillThenWinCandles = listOf(
            // Pulls back to 99.5 -> fills LIMIT at 100.0
            KlineCandle(postedAt + 60_000L, 101.0, 101.5, 99.5, 100.8, postedAt + 119_999L),
            // Moves past +1R (103.0) -> breakevenReached becomes true
            KlineCandle(postedAt + 120_000L, 100.8, 103.8, 100.5, 103.5, postedAt + 179_999L),
            // Hits TP (106.0)
            KlineCandle(postedAt + 180_000L, 103.5, 106.4, 103.2, 106.1, postedAt + 239_999L)
        )
        val evaluatedTrade = verifier.evaluatePaperTrade(trade, fillThenWinCandles, postedAt + 300_000L)
        assertTrue(evaluatedTrade.isFilled)
        assertEquals(postedAt + 119_999L, evaluatedTrade.filledAtMs)
        assertTrue(evaluatedTrade.breakevenReached)
        assertEquals(PaperTradeStatus.HIT_TP.name, evaluatedTrade.status)
        assertEquals(2.0, evaluatedTrade.realizedRr, 0.01)

        // 4) computePaperSummary ignores INVALIDATED trades
        val invalidatedTrade = trade.copy(id = "pt_inv", status = PaperTradeStatus.INVALIDATED.name)
        val summary = SentinelViewModel.computePaperSummary(listOf(evaluatedTrade, invalidatedTrade))
        assertEquals(1, summary.totalTrades)
        assertEquals(1, summary.winsCount)
        assertEquals(100, summary.winRatePercent)

        // 5) recomputeCreatorStats ignores INVALIDATED calls in totalCalls
        val creatorStats = verifier.recomputeCreatorStats(
            existingCreators = emptyMap(),
            allCalls = listOf(
                resInv,
                unfilledRunaway.copy(id = "hit_1", status = TrackedCallStatus.HIT_TP.name, isFilled = true)
            )
        ).first()
        assertEquals(1, creatorStats.totalCalls)
        assertEquals(1, creatorStats.correctCalls)
    }

    @Test
    fun miniBrain_predictsHigherContinuationForHealthyTrendThanExhaustion() {
        val brain = SentinelMiniBrain()
        val btcBull = BtcRegimeSnapshot(
            trend1h = TimeframeTrend.UP,
            trend4h = TimeframeTrend.UP,
            atrPct1h = 0.85,
            atrPct4h = 1.6,
            adx1h = 28.0,
            summaryAr = "BTC صعودي"
        )
        val macroHealthy = GlobalMacroSnapshot(btcDominancePct = 52.0, fearGreedIndex = 58)

        val healthyTick = MarketTick(
            symbol = "ETHUSDT",
            displayPair = "ETH/USDT",
            lastPrice = 3200.0,
            priceChangePercent24h = 6.5,
            quoteVolume24hUsdt = 900_000_000.0,
            fundingRate = 0.0001,
            priceChange15mPct = 0.9,
            priceChange1hPct = 1.8,
            oiChange15mPct = 3.2,
            rsi15m = 56.0,
            adx15m = 31.0,
            vwapDistancePct = 0.35,
            orderBookImbalancePct = 28.0,
            topTraderLongAccountRatioPct = 64.0,
            takerBuySellRatio = 1.38,
            basisPercent = 0.15,
            crossExchangeAgreementScore = 70
        )

        val exhaustedTick = MarketTick(
            symbol = "MEMEUSDT",
            displayPair = "MEME/USDT",
            lastPrice = 0.05,
            priceChangePercent24h = 42.0,
            quoteVolume24hUsdt = 60_000_000.0,
            fundingRate = 0.0014,
            priceChange15mPct = 5.5,
            priceChange1hPct = 15.0,
            oiChange15mPct = -2.5,
            rsi15m = 87.0,
            adx15m = 16.0,
            vwapDistancePct = 4.2,
            orderBookImbalancePct = -30.0,
            topTraderLongAccountRatioPct = 38.0,
            takerBuySellRatio = 0.70,
            basisPercent = -0.30,
            crossExchangeAgreementScore = -35
        )

        val predHealthy = brain.predict(
            features = brain.buildFeaturesFromTick(healthyTick, SignalSide.LONG, btcBull, macroHealthy, socialMomentumPct = 80, suspicionScore = 10),
            side = SignalSide.LONG
        )
        val predExhausted = brain.predict(
            features = brain.buildFeaturesFromTick(exhaustedTick, SignalSide.LONG, btcBull, macroHealthy, socialMomentumPct = 40, suspicionScore = 75),
            side = SignalSide.LONG
        )

        assertEquals(1.0, predHealthy.pContinuation + predHealthy.pReversal, 1e-5)
        assertTrue(predHealthy.rawWinProbPct in 24..82)
        assertTrue(predHealthy.pContinuation > predExhausted.pContinuation)
        assertTrue(predHealthy.rawWinProbPct > predExhausted.rawWinProbPct)
        assertTrue(predHealthy.topDriversAr.isNotEmpty())
    }

    @Test
    fun calibrationEngine_enforcesSampleThresholdAndBlendsEmpiricalWinRate() {
        val cal = CalibrationEngine()
        val baseTime = 1_700_000_000_000L // UTC check

        // Below 15 samples -> under calibration
        val fewCalls = (1..5).map { idx ->
            TrackedCall(
                id = "c_$idx",
                creatorId = "@a",
                symbol = "BTCUSDT",
                direction = "LONG",
                entryPrice = 100.0,
                tp = 104.0,
                sl = 98.0,
                postedAt = baseTime,
                status = TrackedCallStatus.HIT_TP.name,
                isFilled = true,
                signalTier = "A"
            )
        }
        val smallSummary = cal.buildSummary(fewCalls, emptyList())
        assertFalse(smallSummary.isCalibrated)
        val (smallProb, smallLabel) = cal.calibrateProbability(72, "A", "SCANNER", smallSummary, baseTime)
        assertTrue(smallLabel.contains("تحت المعايرة"))
        assertTrue(smallProb in 30..74)

        // 16 filled resolved outcomes (12 wins, 4 losses = 75%) + 3 INVALIDATED (ignored)
        val manyCalls = (1..16).map { idx ->
            val win = idx <= 12
            TrackedCall(
                id = "full_$idx",
                creatorId = "@a",
                symbol = "ETHUSDT",
                direction = "LONG",
                entryPrice = 100.0,
                tp = 104.0,
                sl = 98.0,
                postedAt = baseTime + idx * 3600_000L,
                status = if (win) TrackedCallStatus.HIT_TP.name else TrackedCallStatus.HIT_SL.name,
                isFilled = true,
                setupType = "CONTINUATION",
                signalTier = "A"
            )
        } + (1..3).map { idx ->
            TrackedCall(
                id = "inv_$idx",
                creatorId = "@a",
                symbol = "ETHUSDT",
                direction = "LONG",
                entryPrice = 100.0,
                tp = 104.0,
                sl = 98.0,
                postedAt = baseTime,
                status = TrackedCallStatus.INVALIDATED.name,
                isFilled = false
            )
        }

        val fullSummary = cal.buildSummary(manyCalls, emptyList())
        assertTrue(fullSummary.isCalibrated)
        assertEquals(16, fullSummary.resolvedTotal)
        assertEquals(75, fullSummary.empiricalWinRatePct)
        assertNotNull(fullSummary.tierAWinRatePct)
        assertNotNull(fullSummary.continuationWinRatePct)

        val (calProb, calLabel) = cal.calibrateProbability(68, "A", "CONTINUATION", fullSummary, baseTime)
        assertTrue(calLabel.contains("معايَر"))
        assertTrue(calProb >= 68)
    }

    @Test
    fun entrySniperEngine_detectsLiquiditySweepWithSafeLeverage() {
        val sniper = EntrySniperEngine()
        val riskEngine = RiskManagementEngine()
        val t0 = 1_700_000_000_000L

        // Build 26 5m candles ranging around 100.5..101.2, then sweeping below prevLow (100.0 -> 99.6) and reclaiming 100.4
        val candles5m = MutableList(26) { i ->
            val openMs = t0 + i * 300_000L
            when (i) {
                24 -> KlineCandle(openMs, 100.4, 100.6, 99.65, 100.2, openMs + 299_999L, baseVolume = 2500.0)
                25 -> KlineCandle(openMs, 100.2, 100.7, 99.9, 100.55, openMs + 299_999L, baseVolume = 3800.0)
                else -> {
                    val base = 100.5 + (i % 3) * 0.15
                    KlineCandle(openMs, base, base + 0.35, 100.05, base + 0.1, openMs + 299_999L, baseVolume = 1200.0)
                }
            }
        }

        val tick = MarketTick(
            symbol = "SOLUSDT",
            displayPair = "SOL/USDT",
            lastPrice = 100.55,
            priceChangePercent24h = 4.2,
            quoteVolume24hUsdt = 250_000_000.0,
            spreadPercent = 0.03,
            orderBookImbalancePct = 24.0,
            topTraderLongAccountRatioPct = 61.0,
            crossExchangeAgreementScore = 40
        )

        val opp = sniper.scanSymbol(
            tick = tick,
            candles5m = candles5m,
            candles15m = candles5m,
            settings = RiskSettings(maxLeverageCap = 5, minRiskReward = 1.5),
            btcRegime = BtcRegimeSnapshot(
                trend1h = TimeframeTrend.UP,
                trend4h = TimeframeTrend.UP,
                atrPct1h = 0.85,
                atrPct4h = 1.6,
                adx1h = 28.0,
                summaryAr = "BTC صعودي"
            ),
            nowMs = t0 + 26 * 300_000L
        )

        assertNotNull(opp)
        opp!!
        assertEquals(SniperPatternType.LIQUIDITY_SWEEP, opp.patternType)
        assertEquals(SignalSide.LONG, opp.side)
        assertTrue(opp.suggestedLeverage in 1..5)
        assertTrue(opp.riskRewardRatio >= 1.5)
        assertTrue(opp.invalidationPrice > opp.entryLimitPrice)

        val stopPct = abs(opp.entryLimitPrice - opp.stopLoss) / opp.entryLimitPrice * 100.0
        assertTrue(riskEngine.estimateLiquidationDistancePct(opp.suggestedLeverage) >= stopPct * 3.0)
    }

    @Test
    fun marketRingBuffer_tracksWhaleAggTradesAndOrderBookImbalance() {
        val ring = MarketRingBuffer()
        val now = 1_700_000_000_000L

        // Small retail trades + 2 whale buy prints (>= 25K) + 1 expired whale trade
        ring.recordAggTrade("BTCUSDT", isTakerBuy = true, notionalUsdt = 120_000.0, timestampMs = now - 20 * 60_000L) // expired
        ring.recordAggTrade("BTCUSDT", isTakerBuy = true, notionalUsdt = 5_000.0, timestampMs = now - 60_000L)
        ring.recordAggTrade("BTCUSDT", isTakerBuy = true, notionalUsdt = 45_000.0, timestampMs = now - 40_000L)
        ring.recordAggTrade("BTCUSDT", isTakerBuy = true, notionalUsdt = 35_000.0, timestampMs = now - 20_000L)
        ring.recordAggTrade("BTCUSDT", isTakerBuy = false, notionalUsdt = 10_000.0, timestampMs = now - 10_000L)

        val whaleStats = ring.getWhaleFlowStats15m("BTCUSDT", nowMs = now)
        assertNotNull(whaleStats)
        assertEquals(2, whaleStats!!.whalePrintCount15m)
        assertEquals(80_000.0, whaleStats.whaleNetBuyUsdt15m, 0.1)
        assertEquals(75_000.0, whaleStats.netCvdUsdt15m, 0.1)

        ring.recordOrderBookImbalance("BTCUSDT", bidDepthUsdt = 300_000.0, askDepthUsdt = 100_000.0, timestampMs = now - 5_000L)
        val ob = ring.getOrderBookImbalance("BTCUSDT", nowMs = now)
        assertNotNull(ob)
        assertEquals(50.0, ob!!.imbalancePct, 0.1)
    }

    @Test
    fun externalCrossExchangeConsensus_andTelegramPublicHtmlBridge() {
        val aligned = ExternalMarketIntelligenceClient.computeCrossExchangeAgreement(
            symbol = "ETHUSDT",
            binanceOiUsdt = 1_200_000_000.0,
            binanceFundingPct = 0.012,
            bybitOiUsdt = 850_000_000.0,
            bybitFundingPct = 0.015,
            okxOiUsdt = 620_000_000.0,
            okxFundingPct = 0.011
        )
        assertTrue(aligned.agreementScore >= 60)

        val crowded = ExternalMarketIntelligenceClient.computeCrossExchangeAgreement(
            symbol = "DOGEUSDT",
            binanceOiUsdt = 300_000_000.0,
            binanceFundingPct = 0.08,
            bybitOiUsdt = 200_000_000.0,
            bybitFundingPct = 0.09,
            okxOiUsdt = 150_000_000.0,
            okxFundingPct = 0.085
        )
        assertTrue(crowded.agreementScore < aligned.agreementScore)

        val sampleHtml = """
            <div class="tgme_widget_message_wrap js-widget_message_wrap">
              <div class="tgme_widget_message" data-post="crypto_alpha/412">
                <div class="tgme_widget_message_text js-message_text" dir="auto">SOL/USDT breakout setup above 145 looks strong</div>
                <div class="tgme_widget_message_footer">
                  <span class="tgme_widget_message_views">12.5K</span>
                  <time datetime="2026-12-10T10:15:00+00:00"></time>
                </div>
              </div>
            </div>
        """.trimIndent()
        val parsed = TelegramSource.parsePublicTelegramChannelHtml("crypto_alpha", sampleHtml, sinceMs = 0L)
        assertEquals(1, parsed.size)
        assertEquals("tgweb_crypto_alpha_412", parsed.first().id)
        assertEquals(12_500, parsed.first().engagementCount)
        assertTrue(parsed.first().text.contains("SOL/USDT"))
    }
}
