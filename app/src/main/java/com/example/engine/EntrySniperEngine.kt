package com.example.engine

import com.example.domain.model.BtcRegimeSnapshot
import com.example.domain.model.CalibrationProfileSummary
import com.example.domain.model.GlobalMacroSnapshot
import com.example.domain.model.MarketTick
import com.example.domain.model.RiskSettings
import com.example.domain.model.SignalSide
import com.example.domain.model.SniperOpportunity
import com.example.domain.model.SniperPatternType
import com.example.domain.model.TimeframeTrend
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * Short-term institutional Entry Sniper Engine (minutes to hours, max 1 day).
 * Scans 5m/15m price action + OrderBook Imbalance + Whale CVD + Liquidations + ATR compression
 * to find precision Limit-pullback / Stop-Hunt / VWAP-retest entries with strict 3x liquidation safety.
 */
class EntrySniperEngine(
    private val miniBrain: SentinelMiniBrain = SentinelMiniBrain(),
    private val calibrationEngine: CalibrationEngine = CalibrationEngine(),
    private val riskEngine: RiskManagementEngine = RiskManagementEngine()
) {

    fun scanSymbol(
        tick: MarketTick,
        candles5m: List<KlineCandle>,
        candles15m: List<KlineCandle>,
        settings: RiskSettings,
        btcRegime: BtcRegimeSnapshot? = null,
        macro: GlobalMacroSnapshot? = null,
        calibrationProfile: CalibrationProfileSummary = CalibrationProfileSummary(),
        onlineNeuralProfile: SentinelMiniBrain.OnlineWeightProfile? = null,
        candles15mBtc: List<KlineCandle> = emptyList(),
        oiHistory: List<OiHistoryBar> = emptyList(),
        nowMs: Long = System.currentTimeMillis()
    ): SniperOpportunity? {
        if (tick.lastPrice <= 0.0 || tick.spreadPercent > 0.25) return null
        if (tick.quoteVolume24hUsdt in 1.0..10_000_000.0) return null

        val sorted5m = candles5m.sortedBy { it.openTimeMs }
        val sorted15m = candles15m.sortedBy { it.openTimeMs }
        if (sorted5m.size < 22 && sorted15m.size < 22) return null

        val primary = if (sorted5m.size >= 25) sorted5m else sorted15m
        val atr5 = TechnicalIndicators.atrWilder(primary, 14) ?: return null
        if (atr5 <= 0.0) return null

        val vwap = TechnicalIndicators.vwap(primary.takeLast(36))
        val vwapBands = TechnicalIndicators.vwapBands(primary.takeLast(36))
        val volProfile = TechnicalIndicators.volumeProfile(primary.takeLast(64))
        val killzone = TechnicalIndicators.activeKillzoneUtc(nowMs)
        val betaCorr = if (candles15mBtc.size >= 12 && sorted15m.size >= 12) {
            TechnicalIndicators.computeBetaAndCorrelation(sorted15m, candles15mBtc, lookback = 60)
        } else null
        val liqHeatmap = LiquidationHeatmapEngine.estimateHeatmap(
            currentPrice = tick.lastPrice,
            candles = if (sorted15m.size >= 12) sorted15m.takeLast(96) else primary.takeLast(64),
            oiHistory = oiHistory,
            basisPct = tick.basisPercent
        )
        val ema20 = TechnicalIndicators.latestEma(primary, 20)
        val rsi = TechnicalIndicators.rsiWilder(primary, 14)
        val currentClose = primary.last().close

        // Detect candidates for each pattern
        val candidates = mutableListOf<Triple<SniperPatternType, SignalSide, List<String>>>()

        // 1) LIQUIDITY_SWEEP (Stop Hunt + Quick Reclaim)
        if (primary.size >= 16) {
            val recentWindow = primary.subList(primary.size - 15, primary.size - 2)
            val prevLow = recentWindow.minOf { it.low }
            val prevHigh = recentWindow.maxOf { it.high }
            val lastTwo = primary.takeLast(2)
            val sweptLow = lastTwo.any { it.low < prevLow * 0.9985 } && currentClose > prevLow
            val sweptHigh = lastTwo.any { it.high > prevHigh * 1.0015 } && currentClose < prevHigh
            val highVol = lastTwo.last().baseVolume >= recentWindow.map { it.baseVolume }.average() * 1.25

            if (sweptLow && (highVol || (tick.sellLiquidations15mUsdt ?: 0.0) >= 25_000.0 || (tick.orderBookImbalancePct ?: 0.0) > 8.0)) {
                candidates.add(
                    Triple(
                        SniperPatternType.LIQUIDITY_SWEEP,
                        SignalSide.LONG,
                        listOf(
                            "كسر كاذب للقاع (${fmtPx(prevLow)}) مع استرداد السعر فوقه فوراً",
                            "تصفيات أو امتصاص شرائي لحيتان الطلبات يدعم ارتداد السكالبينج"
                        )
                    )
                )
            } else if (sweptHigh && (highVol || (tick.buyLiquidations15mUsdt ?: 0.0) >= 25_000.0 || (tick.orderBookImbalancePct ?: 0.0) < -8.0)) {
                candidates.add(
                    Triple(
                        SniperPatternType.LIQUIDITY_SWEEP,
                        SignalSide.SHORT,
                        listOf(
                            "سحب سيولة فوق القمة (${fmtPx(prevHigh)}) وعودة سريعة أسفلها",
                            "فشل الاختراق يفتح فرصة قناصة سريعة نحو VWAP"
                        )
                    )
                )
            }
        }

        // 2) VWAP_PULLBACK (Trend pullback onto VWAP / EMA20 / Volume Profile Value Area / ±1.5σ)
        if (vwap != null && ema20 != null) {
            val distVwapPct = ((currentClose - vwap) / vwap) * 100.0
            val distEmaPct = ((currentClose - ema20) / ema20) * 100.0
            val nearLowerBand = vwapBands != null && currentClose <= vwapBands.lower15Sigma * 1.003 && currentClose >= vwapBands.lower2Sigma * 0.996
            val nearUpperBand = vwapBands != null && currentClose >= vwapBands.upper15Sigma * 0.997 && currentClose <= vwapBands.upper2Sigma * 1.004
            val nearVal = volProfile != null && abs(currentClose - volProfile.valLow) / volProfile.valLow * 100.0 <= 0.65
            val nearVah = volProfile != null && abs(currentClose - volProfile.vah) / volProfile.vah * 100.0 <= 0.65

            val nearValueLong = abs(distVwapPct) <= 0.75 || abs(distEmaPct) <= 0.65 || nearLowerBand || nearVal
            val nearValueShort = abs(distVwapPct) <= 0.75 || abs(distEmaPct) <= 0.65 || nearUpperBand || nearVah
            val upTrend = ema20 >= vwap * 0.998 && (rsi == null || rsi in 38.0..66.0) && tick.priceChangePercent24h >= -2.0
            val downTrend = ema20 <= vwap * 1.002 && (rsi == null || rsi in 34.0..62.0) && tick.priceChangePercent24h <= 4.0

            if (nearValueLong && upTrend && (tick.orderBookImbalancePct ?: 0.0) >= -5.0) {
                candidates.add(
                    Triple(
                        SniperPatternType.VWAP_PULLBACK,
                        SignalSide.LONG,
                        buildList {
                            add("السعر يرتكز قرب منطقة القيمة VWAP (${fmtPx(vwap)}) و EMA20 (${fmtPx(ema20)})")
                            if (nearVal && volProfile != null) add("تطابق مع قاع منطقة القيمة VAL (${fmtPx(volProfile.valLow)})")
                            else if (nearLowerBand) add("ارتداد من نطاق الانحراف السعري VWAP -1.5σ")
                            else add("زخم متوازن (RSI ${rsi?.roundToInt() ?: 50}) مثالي لدخول Limit قصير")
                        }
                    )
                )
            } else if (nearValueShort && downTrend && (tick.orderBookImbalancePct ?: 0.0) <= 5.0) {
                candidates.add(
                    Triple(
                        SniperPatternType.VWAP_PULLBACK,
                        SignalSide.SHORT,
                        buildList {
                            add("إعادة اختبار VWAP (${fmtPx(vwap)}) و EMA20 كمقاومة متحركة")
                            if (nearVah && volProfile != null) add("رفض عند قمة منطقة القيمة VAH (${fmtPx(volProfile.vah)})")
                            else if (nearUpperBand) add("اختبار نطاق التشبّع VWAP +1.5σ")
                            else add("انحياز هبوطي قصير المدى مع رفض سعري قرب المتوسط")
                        }
                    )
                )
            }
        }

        // 3) SQUEEZE_BREAKOUT (Low volatility compression + OI expansion + strong Taker flow; stricter in Asia Killzone)
        if (primary.size >= 24) {
            val prevRange = primary.subList(primary.size - 14, primary.size - 2)
            val prevHigh = prevRange.maxOf { it.high }
            val prevLow = prevRange.minOf { it.low }
            val rangeWidthPct = if (prevLow > 0.0) ((prevHigh - prevLow) / prevLow) * 100.0 else 99.0
            val oiExpanding = (tick.oiChange15mPct ?: 0.0) >= settings.oiChangeThresholdPct
            val takerRatio = tick.takerBuySellRatio ?: 1.0
            val asiaBreakoutStrict = settings.killzoneFilterEnabled && killzone.isLowLiquidityAsia
            val minLongTaker = if (asiaBreakoutStrict) 1.24 else 1.12
            val maxShortTaker = if (asiaBreakoutStrict) 0.78 else 0.88

            if (rangeWidthPct <= 2.2 && oiExpanding) {
                if (currentClose >= prevHigh * 0.997 && takerRatio >= minLongTaker) {
                    candidates.add(
                        Triple(
                            SniperPatternType.SQUEEZE_BREAKOUT,
                            SignalSide.LONG,
                            listOf(
                                "انضغاط سعري ضيق (${fmt2(rangeWidthPct)}%) يتزامن مع صعود OI (+${fmt2(tick.oiChange15mPct ?: 0.0)}%)",
                                "اندفاع Taker Buy بنسبة ${fmt2(takerRatio)}x يؤكد بداية الاختراق"
                            )
                        )
                    )
                } else if (currentClose <= prevLow * 1.003 && takerRatio <= maxShortTaker) {
                    candidates.add(
                        Triple(
                            SniperPatternType.SQUEEZE_BREAKOUT,
                            SignalSide.SHORT,
                            listOf(
                                "كسر نطاق انضغاط ضيق (${fmt2(rangeWidthPct)}%) مع توسع OI",
                                "ضغط بيع عنيف (Taker ${fmt2(takerRatio)}x)"
                            )
                        )
                    )
                }
            }
        }

        // 4) WHALE_CVD_DIVERGENCE (Live WebSocket whale accumulation/distribution or Spot/Perp divergence)
        if ((tick.whalePrintCount15m >= 2 && abs(tick.whaleNetBuyUsdt15m) >= 60_000.0) || tick.hasSpotPerpCvdDivergence) {
            val spotNet = (tick.spotCvdUsdt ?: 0.0) > 0.0 && (tick.futuresCvdUsdt ?: 0.0) < 0.0
            if ((tick.whaleNetBuyUsdt15m > 0 || spotNet) && tick.priceChange15mPct <= 0.8) {
                candidates.add(
                    Triple(
                        SniperPatternType.WHALE_CVD_DIVERGENCE,
                        SignalSide.LONG,
                        listOf(
                            if (spotNet) "تراكم Spot CVD صاعد مقابل تصريف فيوترز (مؤشر تجميع ذكي)"
                            else "تراكم صفقات حيتان (${tick.whalePrintCount15m} صفقات ≥ $25K) بصافي شراء $${compactUsdt(tick.whaleNetBuyUsdt15m)}",
                            "تباعد تدفق شرائي ذكي قبل توسع السعر"
                        )
                    )
                )
            } else if (tick.whaleNetBuyUsdt15m < 0 && tick.priceChange15mPct >= -0.8) {
                candidates.add(
                    Triple(
                        SniperPatternType.WHALE_CVD_DIVERGENCE,
                        SignalSide.SHORT,
                        listOf(
                            "تصريف حيتان (${tick.whalePrintCount15m} صفقات) بصافي بيع $${compactUsdt(abs(tick.whaleNetBuyUsdt15m))}",
                            "ضغط بيع مؤسسي رغم ثبات السعر الظاهري"
                        )
                    )
                )
            }
        }

        val bestMatch = candidates.firstOrNull { (_, side, _) ->
            val btcOppose = when {
                btcRegime == null -> false
                side == SignalSide.LONG && btcRegime.trend1h == TimeframeTrend.DOWN && btcRegime.trend4h == TimeframeTrend.DOWN -> true
                side == SignalSide.SHORT && btcRegime.trend1h == TimeframeTrend.UP && btcRegime.trend4h == TimeframeTrend.UP -> true
                else -> false
            }
            !btcOppose
        } ?: return null

        val (patternType, side, baseReasons) = bestMatch

        // Build precision entry anchored on VWAP / Value Area (VAL/VAH) / Liquidity sweep
        val entryPriceRaw = when (patternType) {
            SniperPatternType.VWAP_PULLBACK -> {
                if (side == SignalSide.LONG && volProfile != null && volProfile.valLow < currentClose && currentClose - volProfile.valLow <= atr5 * 1.5) {
                    maxOf(vwap ?: volProfile.valLow, volProfile.valLow)
                } else if (side == SignalSide.SHORT && volProfile != null && volProfile.vah > currentClose && volProfile.vah - currentClose <= atr5 * 1.5) {
                    minOf(vwap ?: volProfile.vah, volProfile.vah)
                } else {
                    vwap ?: currentClose
                }
            }
            SniperPatternType.LIQUIDITY_SWEEP -> if (side == SignalSide.LONG) currentClose - atr5 * 0.2 else currentClose + atr5 * 0.2
            else -> currentClose
        }
        val entryLimit = roundPrice(entryPriceRaw, currentClose)

        val minStop = max(atr5 * settings.tradeHorizon.atrMultiplier.coerceAtMost(1.35), entryLimit * max(tick.spreadPercent * 3.0, 0.22) / 100.0)
        val maxStop = entryLimit * (settings.maxStopDistancePct.coerceAtMost(4.5) / 100.0)
        val stopDist = minStop.coerceAtMost(maxStop)
        val stopDistPct = (stopDist / entryLimit) * 100.0

        val stopLoss = roundPrice(if (side == SignalSide.LONG) entryLimit - stopDist else entryLimit + stopDist, currentClose)
        val defaultTp1 = if (side == SignalSide.LONG) entryLimit + stopDist * max(settings.minRiskReward, 1.8) else entryLimit - stopDist * max(settings.minRiskReward, 1.8)

        // Snap TP1 toward nearby Liquidation Cluster magnet or Volume Profile POC/VAH/VAL when within valid R:R
        val magnetCandidate = when (side) {
            SignalSide.LONG -> listOfNotNull(
                liqHeatmap?.nearestShortLiqAbove?.price,
                volProfile?.vah?.takeIf { it > entryLimit + stopDist * settings.minRiskReward },
                volProfile?.poc?.takeIf { it > entryLimit + stopDist * settings.minRiskReward }
            ).firstOrNull { it >= entryLimit + stopDist * settings.minRiskReward && it <= entryLimit + stopDist * 3.2 }
            SignalSide.SHORT -> listOfNotNull(
                liqHeatmap?.nearestLongLiqBelow?.price,
                volProfile?.valLow?.takeIf { it < entryLimit - stopDist * settings.minRiskReward },
                volProfile?.poc?.takeIf { it < entryLimit - stopDist * settings.minRiskReward }
            ).firstOrNull { it <= entryLimit - stopDist * settings.minRiskReward && it >= entryLimit - stopDist * 3.2 }
        }
        val tp1 = roundPrice(magnetCandidate ?: defaultTp1, currentClose)
        val tp2 = roundPrice(if (side == SignalSide.LONG) entryLimit + stopDist * 2.9 else entryLimit - stopDist * 2.9, currentClose)
        val invalidationPrice = tp1 // If TP1 hits before fill, invalidate Limit entry

        val atrPct = (atr5 / currentClose) * 100.0
        val volLev = when {
            atrPct <= 1.2 -> 5
            atrPct <= 2.2 -> 3
            atrPct <= 3.5 -> 2
            else -> 1
        }
        var lev = min(volLev, settings.maxLeverageCap).coerceAtLeast(1)
        // High BTC Beta (> 1.8) under bearish BTC lowers leverage by 1 step automatically
        val btcBeta = betaCorr?.beta ?: tick.btcBeta60
        if (btcBeta != null && btcBeta > 1.8 && btcRegime?.trend1h == TimeframeTrend.DOWN && lev > 1) {
            lev -= 1
        }
        var liqDistPct = riskEngine.estimateLiquidationDistancePct(lev)
        while (lev > 1 && liqDistPct < stopDistPct * 3.0) {
            lev--
            liqDistPct = riskEngine.estimateLiquidationDistancePct(lev)
        }
        if (liqDistPct < stopDistPct * 3.0) return null

        val rr = abs(tp1 - entryLimit) / stopDist
        if (rr < settings.minRiskReward) return null

        val neuralPred = miniBrain.predict(
            features = miniBrain.buildFeaturesFromTick(tick, side, btcRegime, macro),
            side = side,
            tier = "A",
            setupType = "SNIPER_${patternType.name}",
            calibrationProfile = calibrationProfile,
            calibrationEngine = calibrationEngine,
            onlineProfile = onlineNeuralProfile,
            nowMs = nowMs
        )

        val quantileForecast = QuantileForecaster.forecast2h(
            candles = primary,
            currentPrice = currentClose,
            side = side,
            proposedStopLoss = stopLoss,
            barMinutes = if (sorted5m.size >= 25) 5 else 15
        )

        val backtest = if (sorted5m.size >= 60) {
            SniperBacktestEngine.runWalkForward5m(sorted5m, sideFilter = side)
        } else null

        val extraReasons = buildList {
            addAll(baseReasons)
            if (liqHeatmap?.nearestShortLiqAbove != null && side == SignalSide.LONG) {
                add("مغناطيس تصفية Short (${liqHeatmap.nearestShortLiqAbove.dominantLeverage}x) أعلى عند ${fmtPx(liqHeatmap.nearestShortLiqAbove.price)}")
            } else if (liqHeatmap?.nearestLongLiqBelow != null && side == SignalSide.SHORT) {
                add("مغناطيس تصفية Long (${liqHeatmap.nearestLongLiqBelow.dominantLeverage}x) أسفل عند ${fmtPx(liqHeatmap.nearestLongLiqBelow.price)}")
            }
            if (tick.spoofingDetected) {
                add(tick.spoofingWarningAr ?: "⚠ رصد احتمال Spoofing في دفتر الأوامر — توخّ الحذر")
            }
            if (settings.killzoneFilterEnabled) {
                add("الجلسة: ${killzone.labelAr}")
            }
            if (btcBeta != null) {
                add("معامل BTC Beta(60): ${fmt2(btcBeta)}x")
            }
            tick.orderBookImbalancePct?.let {
                if ((side == SignalSide.LONG && it > 10.0) || (side == SignalSide.SHORT && it < -10.0)) {
                    add("عدم توازن دفتر الأوامر (${fmtSigned(it)}%) يؤكد ${side.label}")
                }
            }
            tick.topTraderLongAccountRatioPct?.let {
                add("حسابات كبار المتداولين Top 20%: ${fmt2(it)}% Long")
            }
            tick.crossExchangeAgreementScore?.let {
                if (abs(it) >= 25) add("إجماع 4 منصات (Binance/Bybit/OKX/HL): ${if (it >= 0) "+" else ""}$it/100")
            }
        }

        val kzBonus = if (settings.killzoneFilterEnabled && killzone.isHighLiquidityKillzone) 4 else if (settings.killzoneFilterEnabled && killzone.isLowLiquidityAsia) -4 else 0
        val spoofPenalty = if (tick.spoofingDetected) -8 else 0
        val noisePenalty = if (quantileForecast?.isStopInsideNoise == true) -5 else 0

        val confidenceScore = (66 + (neuralPred.pContinuation * 22.0).roundToInt() +
            (if ((tick.crossExchangeAgreementScore ?: 0) >= 25 && side == SignalSide.LONG) 5 else 0) +
            kzBonus + spoofPenalty + noisePenalty
            ).coerceIn(50, 95)

        return SniperOpportunity(
            id = "sniper_${tick.symbol}_${patternType.name}_${nowMs / 300_000L}",
            symbol = tick.symbol,
            displayPair = tick.displayPair,
            side = side,
            patternType = patternType,
            horizonLabelAr = settings.tradeHorizon.shortLabelAr,
            currentPrice = currentClose,
            entryLimitPrice = entryLimit,
            stopLoss = stopLoss,
            tp1 = tp1,
            tp2 = tp2,
            invalidationPrice = invalidationPrice,
            riskRewardRatio = rr,
            suggestedLeverage = lev,
            confidenceScore = confidenceScore,
            neuralWinProbPct = neuralPred.calibratedWinProbPct,
            calibrationBadgeAr = neuralPred.calibrationLabelAr,
            orderBookImbalancePct = tick.orderBookImbalancePct,
            topTraderLongPct = tick.topTraderLongAccountRatioPct,
            crossExchangeScore = tick.crossExchangeAgreementScore,
            reasons = extraReasons.distinct().take(5),
            detectedAtMs = nowMs,
            nearestShortLiqPrice = liqHeatmap?.nearestShortLiqAbove?.price ?: tick.nearestShortLiqPrice,
            nearestLongLiqPrice = liqHeatmap?.nearestLongLiqBelow?.price ?: tick.nearestLongLiqPrice,
            volumeProfilePoc = volProfile?.poc ?: tick.volumeProfilePoc,
            volumeProfileVal = volProfile?.valLow ?: tick.volumeProfileVal,
            volumeProfileVah = volProfile?.vah ?: tick.volumeProfileVah,
            killzoneLabelAr = if (settings.killzoneFilterEnabled) killzone.shortTag else null,
            btcBeta60 = btcBeta,
            spoofingDetected = tick.spoofingDetected,
            quantileForecast = quantileForecast,
            backtestSummary = backtest
        )
    }

    private fun roundPrice(price: Double, reference: Double): Double {
        val decimals = when {
            reference >= 1000.0 -> 2
            reference >= 10.0 -> 2
            reference >= 1.0 -> 4
            reference >= 0.01 -> 5
            else -> 7
        }
        val factor = Math.pow(10.0, decimals.toDouble())
        return round(price * factor) / factor
    }

    private fun fmtPx(v: Double): String = when {
        v >= 100.0 -> String.format(Locale.US, "%.2f", v)
        v >= 1.0 -> String.format(Locale.US, "%.4f", v)
        else -> String.format(Locale.US, "%.6f", v)
    }

    private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
    private fun fmtSigned(v: Double): String = String.format(Locale.US, "%+.1f", v)
    private fun compactUsdt(v: Double): String = when {
        v >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", v / 1_000_000.0)
        v >= 1_000.0 -> String.format(Locale.US, "%.0fK", v / 1_000.0)
        else -> String.format(Locale.US, "%.0f", v)
    }
}
