package com.example.engine

import com.example.domain.model.SignalSide
import com.example.domain.model.SniperBacktestSummary
import java.util.Locale
import kotlin.math.abs

/**
 * Pure Kotlin walk-forward short-term Sniper Backtest Engine.
 * Replays historical 5m candles locally (~400-500 bars ≈ 36-48h) to evaluate
 * VWAP/EMA20 pullback + momentum trigger outcomes using 50% Partial TP1 + Breakeven SL.
 */
object SniperBacktestEngine {

    fun runWalkForward5m(
        candles: List<KlineCandle>,
        sideFilter: SignalSide? = null
    ): SniperBacktestSummary {
        val sorted = candles.sortedBy { it.openTimeMs }
        if (sorted.size < 60) {
            return SniperBacktestSummary(
                candlesAnalyzed = sorted.size,
                summaryAr = "بيانات شمعات غير كافية للاختبار الخلفي"
            )
        }

        val closes = sorted.map { it.close }
        val ema20Series = TechnicalIndicators.ema(closes, 20)
        // Offset index: ema20Series[k] corresponds to sorted[k + 19]
        var wins = 0
        var losses = 0
        var netRr = 0.0
        var i = 30

        while (i < sorted.size - 16) {
            val windowStart = (i - 30).coerceAtLeast(0)
            val window = sorted.subList(windowStart, i + 1)
            val cur = sorted[i]
            val emaIdx = i - 19
            val ema20 = ema20Series.getOrNull(emaIdx)
            val vwap = TechnicalIndicators.vwap(window)
            val rsi = TechnicalIndicators.rsiWilder(window, 14)
            val atrPct = TechnicalIndicators.atrPercentWilder(window, 14)

            if (ema20 == null || vwap == null || rsi == null || atrPct == null || atrPct <= 0.05) {
                i++
                continue
            }

            val avgVol = window.dropLast(1).takeLast(16).map { it.quoteVolume }.average().coerceAtLeast(1.0)
            val volSpike = cur.quoteVolume >= avgVol * 1.15
            val distFromEmaPct = abs(cur.close - ema20) / ema20 * 100.0
            val distFromVwapPct = abs(cur.close - vwap) / vwap * 100.0

            val longTrigger = (sideFilter == null || sideFilter == SignalSide.LONG) &&
                cur.close > cur.open &&
                cur.close >= vwap * 0.996 &&
                (distFromEmaPct <= 0.9 || distFromVwapPct <= 0.9) &&
                rsi in 42.0..68.0 &&
                volSpike

            val shortTrigger = (sideFilter == null || sideFilter == SignalSide.SHORT) &&
                cur.close < cur.open &&
                cur.close <= vwap * 1.004 &&
                (distFromEmaPct <= 0.9 || distFromVwapPct <= 0.9) &&
                rsi in 32.0..58.0 &&
                volSpike

            val triggerSide = when {
                longTrigger && !shortTrigger -> SignalSide.LONG
                shortTrigger && !longTrigger -> SignalSide.SHORT
                else -> null
            }

            if (triggerSide == null) {
                i++
                continue
            }

            val entry = cur.close
            val stopDist = (entry * ((atrPct * 1.4).coerceIn(0.4, 3.5) / 100.0))
            val isLong = triggerSide == SignalSide.LONG
            val sl = if (isLong) entry - stopDist else entry + stopDist
            val tp1 = if (isLong) entry + stopDist * 1.8 else entry - stopDist * 1.8
            val tp2 = if (isLong) entry + stopDist * 3.0 else entry - stopDist * 3.0

            var partialHit = false
            var activeSl = sl
            var tradeRr = 0.0
            var exitBar = minOf(i + 24, sorted.size - 1)

            for (j in (i + 1)..exitBar) {
                val bar = sorted[j]
                val hitSl = if (isLong) bar.low <= activeSl else bar.high >= activeSl
                val hitTp1 = if (isLong) bar.high >= tp1 else bar.low <= tp1
                val hitTp2 = if (isLong) bar.high >= tp2 else bar.low <= tp2

                if (!partialHit) {
                    if (hitSl) {
                        tradeRr = -1.0
                        losses++
                        exitBar = j
                        break
                    }
                    if (hitTp1) {
                        partialHit = true
                        activeSl = entry // Move SL to breakeven
                        if (hitTp2) {
                            tradeRr = (0.5 * 1.8) + (0.5 * 3.0)
                            wins++
                            exitBar = j
                            break
                        }
                    }
                } else {
                    if (hitSl) {
                        tradeRr = 0.5 * 1.8 // 50% TP1 secured, rest closed at breakeven
                        wins++
                        exitBar = j
                        break
                    }
                    if (hitTp2) {
                        tradeRr = (0.5 * 1.8) + (0.5 * 3.0)
                        wins++
                        exitBar = j
                        break
                    }
                }
                if (j == exitBar) {
                    val sign = if (isLong) 1.0 else -1.0
                    val remRr = if (stopDist > 0.0) ((bar.close - entry) * sign) / stopDist else 0.0
                    tradeRr = if (partialHit) (0.5 * 1.8) + (0.5 * remRr) else remRr
                    if (tradeRr > 0.15) wins++ else if (tradeRr < -0.15) losses++
                }
            }

            netRr += tradeRr
            i = exitBar + 2 // Cooldown 2 bars before next setup
        }

        val total = wins + losses
        val winRate = if (total > 0) ((wins.toDouble() / total) * 100.0).toInt() else 0
        val summary = if (total == 0) {
            "لم تتشكل إشارات مطابقة في آخر ${sorted.size} شمعة"
        } else {
            "محاكاة ${sorted.size} شمعة: $wins فوز / $losses خسارة ($winRate%) • صافي ${String.format(Locale.US, "%+.1fR", netRr)}"
        }

        return SniperBacktestSummary(
            tradesCount = total,
            winsCount = wins,
            lossesCount = losses,
            winRatePct = winRate,
            netRr = netRr,
            candlesAnalyzed = sorted.size,
            summaryAr = summary
        )
    }
}
