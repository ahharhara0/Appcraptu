package com.example.engine

import kotlin.math.abs
import kotlin.math.max

/**
 * Pure Kotlin technical indicator computations (zero Android dependencies).
 * Implements Wilder smoothing for ATR(14), RSI(14), ADX(14), plus EMA and VWAP.
 */
object TechnicalIndicators {

    /**
     * True Range = max(H - L, |H - prevClose|, |L - prevClose|).
     * When prevClose is null (first bar), falls back to H - L.
     */
    fun trueRange(candle: KlineCandle, previousClose: Double?): Double {
        val hl = (candle.high - candle.low).coerceAtLeast(0.0)
        if (previousClose == null) return hl
        val hc = abs(candle.high - previousClose)
        val lc = abs(candle.low - previousClose)
        return max(hl, max(hc, lc))
    }

    fun trueRangeSeries(candles: List<KlineCandle>): List<Double> {
        if (candles.isEmpty()) return emptyList()
        val result = ArrayList<Double>(candles.size)
        for (i in candles.indices) {
            val prevClose = if (i == 0) null else candles[i - 1].close
            result.add(trueRange(candles[i], prevClose))
        }
        return result
    }

    /**
     * Wilder ATR(period):
     * - If candles.size >= period + 1: seeds with SMA of TR[1..period] (all having true prevClose),
     *   then applies Wilder smoothing ATR_t = (ATR_{t-1} * (period - 1) + TR_t) / period.
     * - If candles.size == period: seeds with SMA of TR[0..period-1].
     * - Returns null if fewer than period candles.
     */
    fun atrWilder(candles: List<KlineCandle>, period: Int = 14): Double? {
        if (period <= 0 || candles.size < period) return null
        val tr = trueRangeSeries(candles)

        var atr: Double
        val startSmoothIdx: Int
        if (candles.size >= period + 1) {
            var sum = 0.0
            for (i in 1..period) sum += tr[i]
            atr = sum / period.toDouble()
            startSmoothIdx = period + 1
        } else {
            var sum = 0.0
            for (i in 0 until period) sum += tr[i]
            atr = sum / period.toDouble()
            startSmoothIdx = period
        }

        for (i in startSmoothIdx until tr.size) {
            atr = ((atr * (period - 1)) + tr[i]) / period.toDouble()
        }
        return atr
    }

    /**
     * Wilder ATR% relative to the latest closing price.
     */
    fun atrPercentWilder(candles: List<KlineCandle>, period: Int = 14): Double? {
        val lastClose = candles.lastOrNull()?.close ?: return null
        if (lastClose <= 0.0) return null
        val atr = atrWilder(candles, period) ?: return null
        return (atr / lastClose) * 100.0
    }

    /**
     * Exponential Moving Average (EMA) series seeded with the SMA of the first [period] points.
     */
    fun ema(values: List<Double>, period: Int): List<Double> {
        if (period <= 0 || values.size < period) return emptyList()
        val k = 2.0 / (period + 1.0)
        val out = ArrayList<Double>(values.size - period + 1)
        var current = values.take(period).average()
        out.add(current)
        for (i in period until values.size) {
            current = (values[i] * k) + (current * (1.0 - k))
            out.add(current)
        }
        return out
    }

    fun latestEma(candles: List<KlineCandle>, period: Int): Double? =
        ema(candles.map { it.close }, period).lastOrNull()

    /**
     * Wilder RSI(period) in [0.0, 100.0].
     */
    fun rsiWilder(candles: List<KlineCandle>, period: Int = 14): Double? {
        if (period <= 0 || candles.size <= period) return null
        var gainSum = 0.0
        var lossSum = 0.0
        for (i in 1..period) {
            val delta = candles[i].close - candles[i - 1].close
            if (delta >= 0.0) gainSum += delta else lossSum += -delta
        }
        var avgGain = gainSum / period.toDouble()
        var avgLoss = lossSum / period.toDouble()

        for (i in (period + 1) until candles.size) {
            val delta = candles[i].close - candles[i - 1].close
            val gain = if (delta > 0.0) delta else 0.0
            val loss = if (delta < 0.0) -delta else 0.0
            avgGain = ((avgGain * (period - 1)) + gain) / period.toDouble()
            avgLoss = ((avgLoss * (period - 1)) + loss) / period.toDouble()
        }

        if (avgLoss == 0.0) return if (avgGain == 0.0) 50.0 else 100.0
        val rs = avgGain / avgLoss
        return (100.0 - (100.0 / (1.0 + rs))).coerceIn(0.0, 100.0)
    }

    /**
     * Volume Weighted Average Price (VWAP) over the supplied candle window.
     */
    fun vwap(candles: List<KlineCandle>): Double? {
        if (candles.isEmpty()) return null
        var pvSum = 0.0
        var volSum = 0.0
        for (c in candles) {
            val typical = (c.high + c.low + c.close) / 3.0
            val vol = when {
                c.baseVolume > 0.0 -> c.baseVolume
                c.quoteVolume > 0.0 && c.close > 0.0 -> c.quoteVolume / c.close
                else -> 0.0
            }
            if (vol > 0.0) {
                pvSum += typical * vol
                volSum += vol
            }
        }
        return if (volSum > 0.0) pvSum / volSum else null
    }

    /**
     * Wilder Average Directional Index ADX(period) measuring trend strength [0.0, 100.0].
     * Requires at least (2 * period + 1) candles.
     */
    fun adxWilder(candles: List<KlineCandle>, period: Int = 14): Double? {
        if (period <= 0 || candles.size < (period * 2 + 1)) return null
        val trs = ArrayList<Double>(candles.size)
        val plusDms = ArrayList<Double>(candles.size)
        val minusDms = ArrayList<Double>(candles.size)

        trs.add(0.0)
        plusDms.add(0.0)
        minusDms.add(0.0)

        for (i in 1 until candles.size) {
            val cur = candles[i]
            val prev = candles[i - 1]
            trs.add(trueRange(cur, prev.close))
            val upMove = cur.high - prev.high
            val downMove = prev.low - cur.low
            plusDms.add(if (upMove > downMove && upMove > 0.0) upMove else 0.0)
            minusDms.add(if (downMove > upMove && downMove > 0.0) downMove else 0.0)
        }

        var smoothTr = 0.0
        var smoothPlusDm = 0.0
        var smoothMinusDm = 0.0
        for (i in 1..period) {
            smoothTr += trs[i]
            smoothPlusDm += plusDms[i]
            smoothMinusDm += minusDms[i]
        }

        val dxValues = ArrayList<Double>()
        fun computeDx(tr: Double, pDm: Double, mDm: Double): Double {
            if (tr <= 0.0) return 0.0
            val plusDi = (pDm / tr) * 100.0
            val minusDi = (mDm / tr) * 100.0
            val sumDi = plusDi + minusDi
            return if (sumDi <= 0.0) 0.0 else (abs(plusDi - minusDi) / sumDi) * 100.0
        }

        dxValues.add(computeDx(smoothTr, smoothPlusDm, smoothMinusDm))

        for (i in (period + 1) until candles.size) {
            smoothTr = smoothTr - (smoothTr / period.toDouble()) + trs[i]
            smoothPlusDm = smoothPlusDm - (smoothPlusDm / period.toDouble()) + plusDms[i]
            smoothMinusDm = smoothMinusDm - (smoothMinusDm / period.toDouble()) + minusDms[i]
            dxValues.add(computeDx(smoothTr, smoothPlusDm, smoothMinusDm))
        }

        if (dxValues.size < period) return null
        var adx = dxValues.take(period).average()
        for (i in period until dxValues.size) {
            adx = ((adx * (period - 1)) + dxValues[i]) / period.toDouble()
        }
        return adx.coerceIn(0.0, 100.0)
    }

    /**
     * Extracts pivot swing lows (supports) below reference price and swing highs (resistances) above it.
     */
    fun extractPivotLevels(
        candles: List<KlineCandle>,
        referencePrice: Double,
        lookbackWing: Int = 2,
        maxLevels: Int = 3
    ): Pair<List<Double>, List<Double>> {
        if (candles.size < (lookbackWing * 2 + 1) || referencePrice <= 0.0) {
            return emptyList<Double>() to emptyList()
        }
        val supports = mutableListOf<Double>()
        val resistances = mutableListOf<Double>()

        for (i in lookbackWing until (candles.size - lookbackWing)) {
            val cur = candles[i]
            var isPivotHigh = true
            var isPivotLow = true
            for (offset in 1..lookbackWing) {
                if (candles[i - offset].high > cur.high || candles[i + offset].high > cur.high) {
                    isPivotHigh = false
                }
                if (candles[i - offset].low < cur.low || candles[i + offset].low < cur.low) {
                    isPivotLow = false
                }
            }
            if (isPivotLow && cur.low < referencePrice) {
                supports.add(cur.low)
            }
            if (isPivotHigh && cur.high > referencePrice) {
                resistances.add(cur.high)
            }
        }

        // Deduplicate close levels within 0.25%
        fun dedupDescending(vals: List<Double>): List<Double> {
            val out = mutableListOf<Double>()
            for (v in vals.sortedDescending()) {
                if (out.none { abs(it - v) / v < 0.0025 }) out.add(v)
                if (out.size >= maxLevels) break
            }
            return out
        }

        fun dedupAscending(vals: List<Double>): List<Double> {
            val out = mutableListOf<Double>()
            for (v in vals.sorted()) {
                if (out.none { abs(it - v) / v < 0.0025 }) out.add(v)
                if (out.size >= maxLevels) break
            }
            return out
        }

        return dedupDescending(supports) to dedupAscending(resistances)
    }

    data class OrderFlowStats(
        val takerBuyRatioPct: Double,
        val cvdUsdt: Double
    )

    /**
     * Computes Taker Buy Ratio (%) and Cumulative Volume Delta (USDT) directly from Binance kline
     * takerBuyBaseVolume (index 9) and baseVolume (index 5). Returns null if taker volume wasn't reported.
     */
    fun computeOrderFlow(candles: List<KlineCandle>): OrderFlowStats? {
        if (candles.isEmpty()) return null
        var sumBaseVol = 0.0
        var sumTakerBuyBase = 0.0
        var cvdUsdt = 0.0
        for (c in candles) {
            if (c.baseVolume <= 0.0) continue
            val buyBase = c.takerBuyBaseVolume.coerceIn(0.0, c.baseVolume)
            if (buyBase <= 0.0 && c.takerBuyBaseVolume <= 0.0) continue
            sumBaseVol += c.baseVolume
            sumTakerBuyBase += buyBase
            val deltaBase = (2.0 * buyBase) - c.baseVolume
            cvdUsdt += deltaBase * c.close
        }
        if (sumBaseVol <= 0.0 || sumTakerBuyBase <= 0.0) return null
        val ratioPct = ((sumTakerBuyBase / sumBaseVol) * 100.0).coerceIn(0.0, 100.0)
        return OrderFlowStats(takerBuyRatioPct = ratioPct, cvdUsdt = cvdUsdt)
    }

    /**
     * Detects RSI divergence or volume exhaustion between two consecutive swing segments of a candle list.
     */
    fun detectRsiVolumeDivergence(candles: List<KlineCandle>): com.example.domain.model.DivergenceType {
        if (candles.size < 36) return com.example.domain.model.DivergenceType.NONE
        val splitIdx = candles.size / 2
        val firstHalf = candles.subList(0, splitIdx)
        val secondHalf = candles.subList(splitIdx, candles.size)

        val prevHigh = firstHalf.maxOfOrNull { it.high } ?: return com.example.domain.model.DivergenceType.NONE
        val recentHigh = secondHalf.maxOfOrNull { it.high } ?: return com.example.domain.model.DivergenceType.NONE
        val prevLow = firstHalf.minOfOrNull { it.low } ?: return com.example.domain.model.DivergenceType.NONE
        val recentLow = secondHalf.minOfOrNull { it.low } ?: return com.example.domain.model.DivergenceType.NONE

        val rsiPrev = rsiWilder(firstHalf, 14)
        val rsiRecent = rsiWilder(candles, 14)
        val avgVolPrev = firstHalf.map { it.baseVolume }.average().coerceAtLeast(1e-9)
        val avgVolRecent = secondHalf.map { it.baseVolume }.average()

        if (rsiPrev != null && rsiRecent != null) {
            if (recentHigh > prevHigh * 1.005 && rsiRecent < rsiPrev - 4.0) {
                return com.example.domain.model.DivergenceType.BEARISH_DIVERGENCE
            }
            if (recentLow < prevLow * 0.995 && rsiRecent > rsiPrev + 4.0) {
                return com.example.domain.model.DivergenceType.BULLISH_DIVERGENCE
            }
        }
        if ((recentHigh > prevHigh * 1.01 || recentLow < prevLow * 0.99) && avgVolRecent < avgVolPrev * 0.65) {
            return com.example.domain.model.DivergenceType.LOW_VOLUME_EXHAUSTION
        }
        return com.example.domain.model.DivergenceType.NONE
    }

    data class VolumeProfileResult(
        val poc: Double,
        val vah: Double,
        val valLow: Double,
        val totalVolumeUsdt: Double
    )

    /**
     * Computes institutional Volume Profile (POC, VAH, VAL covering ~70% Value Area)
     * across the supplied candles bucketed into [bins] price bins.
     */
    fun volumeProfile(
        candles: List<KlineCandle>,
        bins: Int = 24,
        valueAreaFraction: Double = 0.70
    ): VolumeProfileResult? {
        if (candles.isEmpty() || bins < 4) return null
        val minLow = candles.minOf { it.low }
        val maxHigh = candles.maxOf { it.high }
        if (minLow <= 0.0 || maxHigh <= minLow) {
            val px = candles.last().close
            return if (px > 0.0) VolumeProfileResult(poc = px, vah = px, valLow = px, totalVolumeUsdt = 0.0) else null
        }

        val step = (maxHigh - minLow) / bins.toDouble()
        val binVolumes = DoubleArray(bins)
        var totalVol = 0.0

        for (c in candles) {
            val vol = when {
                c.quoteVolume > 0.0 -> c.quoteVolume
                c.baseVolume > 0.0 && c.close > 0.0 -> c.baseVolume * c.close
                else -> 0.0
            }
            if (vol <= 0.0) continue
            val lowIdx = (((c.low - minLow) / step).toInt()).coerceIn(0, bins - 1)
            val highIdx = (((c.high - minLow) / step).toInt()).coerceIn(0, bins - 1)
            val typicalIdx = ((((c.high + c.low + c.close) / 3.0) - minLow) / step).toInt().coerceIn(0, bins - 1)
            val span = (highIdx - lowIdx + 1).coerceAtLeast(1)
            // 50% weighted at typical price bin, 50% spread across bar range
            binVolumes[typicalIdx] += vol * 0.50
            val spreadShare = (vol * 0.50) / span.toDouble()
            for (b in lowIdx..highIdx) {
                binVolumes[b] += spreadShare
            }
            totalVol += vol
        }

        if (totalVol <= 0.0) return null

        var pocIdx = 0
        var maxBinVol = -1.0
        for (i in 0 until bins) {
            if (binVolumes[i] > maxBinVol) {
                maxBinVol = binVolumes[i]
                pocIdx = i
            }
        }

        val targetVol = totalVol * valueAreaFraction.coerceIn(0.50, 0.90)
        var accVol = binVolumes[pocIdx]
        var left = pocIdx
        var right = pocIdx
        while (accVol < targetVol && (left > 0 || right < bins - 1)) {
            val leftVol = if (left > 0) binVolumes[left - 1] else -1.0
            val rightVol = if (right < bins - 1) binVolumes[right + 1] else -1.0
            if (rightVol >= leftVol && right < bins - 1) {
                right++
                accVol += binVolumes[right]
            } else if (left > 0) {
                left--
                accVol += binVolumes[left]
            } else {
                break
            }
        }

        val pocPrice = minLow + (pocIdx + 0.5) * step
        val valPrice = minLow + left * step
        val vahPrice = minLow + (right + 1) * step
        return VolumeProfileResult(
            poc = pocPrice,
            vah = vahPrice,
            valLow = valPrice,
            totalVolumeUsdt = totalVol
        )
    }

    data class VwapBandsResult(
        val vwap: Double,
        val stdDev: Double,
        val upper15Sigma: Double,
        val lower15Sigma: Double,
        val upper2Sigma: Double,
        val lower2Sigma: Double
    )

    /**
     * Computes volume-weighted VWAP alongside ±1.5σ and ±2.0σ standard deviation bands.
     */
    fun vwapBands(candles: List<KlineCandle>): VwapBandsResult? {
        val vwapVal = vwap(candles) ?: return null
        var weightedSqSum = 0.0
        var volSum = 0.0
        for (c in candles) {
            val typical = (c.high + c.low + c.close) / 3.0
            val vol = when {
                c.baseVolume > 0.0 -> c.baseVolume
                c.quoteVolume > 0.0 && c.close > 0.0 -> c.quoteVolume / c.close
                else -> 0.0
            }
            if (vol > 0.0) {
                val diff = typical - vwapVal
                weightedSqSum += diff * diff * vol
                volSum += vol
            }
        }
        if (volSum <= 0.0) return null
        val variance = (weightedSqSum / volSum).coerceAtLeast(0.0)
        val sigma = kotlin.math.sqrt(variance)
        return VwapBandsResult(
            vwap = vwapVal,
            stdDev = sigma,
            upper15Sigma = vwapVal + 1.5 * sigma,
            lower15Sigma = (vwapVal - 1.5 * sigma).coerceAtLeast(0.0),
            upper2Sigma = vwapVal + 2.0 * sigma,
            lower2Sigma = (vwapVal - 2.0 * sigma).coerceAtLeast(0.0)
        )
    }

    data class BetaCorrelationResult(
        val beta: Double,
        val correlation: Double,
        val sampleCount: Int
    )

    /**
     * Computes Rolling Beta and Pearson Correlation of log/pct returns against BTC over [lookback] bars.
     */
    fun computeBetaAndCorrelation(
        assetCandles: List<KlineCandle>,
        btcCandles: List<KlineCandle>,
        lookback: Int = 60
    ): BetaCorrelationResult? {
        if (assetCandles.size < 12 || btcCandles.size < 12) return null
        val btcByTime = btcCandles.associateBy { it.openTimeMs }
        val alignedAsset = ArrayList<Double>()
        val alignedBtc = ArrayList<Double>()

        val slicedAsset = assetCandles.takeLast(lookback + 1)
        for (i in 1 until slicedAsset.size) {
            val prevA = slicedAsset[i - 1]
            val curA = slicedAsset[i]
            val curB = btcByTime[curA.openTimeMs]
            val prevB = btcByTime[prevA.openTimeMs]
            if (curB != null && prevB != null && prevA.close > 0.0 && prevB.close > 0.0) {
                alignedAsset.add((curA.close - prevA.close) / prevA.close)
                alignedBtc.add((curB.close - prevB.close) / prevB.close)
            }
        }

        // Fallback to index-aligned tails when timestamps differ slightly
        if (alignedAsset.size < 10) {
            alignedAsset.clear()
            alignedBtc.clear()
            val n = minOf(assetCandles.size, btcCandles.size, lookback + 1)
            val aTail = assetCandles.takeLast(n)
            val bTail = btcCandles.takeLast(n)
            for (i in 1 until n) {
                if (aTail[i - 1].close > 0.0 && bTail[i - 1].close > 0.0) {
                    alignedAsset.add((aTail[i].close - aTail[i - 1].close) / aTail[i - 1].close)
                    alignedBtc.add((bTail[i].close - bTail[i - 1].close) / bTail[i - 1].close)
                }
            }
        }

        val count = alignedAsset.size
        if (count < 10) return null
        val meanA = alignedAsset.average()
        val meanB = alignedBtc.average()
        var cov = 0.0
        var varA = 0.0
        var varB = 0.0
        for (i in 0 until count) {
            val da = alignedAsset[i] - meanA
            val db = alignedBtc[i] - meanB
            cov += da * db
            varA += da * da
            varB += db * db
        }
        if (varB <= 1e-12) return BetaCorrelationResult(beta = 1.0, correlation = 0.0, sampleCount = count)
        val beta = (cov / varB).coerceIn(-4.0, 6.0)
        val denom = kotlin.math.sqrt(varA * varB)
        val corr = if (denom > 1e-12) (cov / denom).coerceIn(-1.0, 1.0) else 0.0
        return BetaCorrelationResult(beta = beta, correlation = corr, sampleCount = count)
    }

    enum class KillzoneSession(
        val labelAr: String,
        val shortTag: String,
        val isHighLiquidityKillzone: Boolean,
        val isLowLiquidityAsia: Boolean
    ) {
        LONDON_KZ("نافذة لندن عالية السيولة (London KZ)", "LONDON KZ", true, false),
        NY_KZ("نافذة نيويورك عالية السيولة (NY KZ)", "NY KZ", true, false),
        ASIA_LOW_LIQ("جلسة آسيا منخفضة السيولة (Asia)", "ASIA", false, true),
        OFF_HOURS("فترة سيولة متوسطة (UTC)", "REGULAR", false, false)
    }

    /**
     * Classifies institutional UTC liquidity killzones:
     * - 07:00..10:00 UTC -> LONDON_KZ
     * - 12:30..15:30 UTC -> NY_KZ
     * - 00:00..06:59 UTC -> ASIA_LOW_LIQ
     * - Otherwise -> OFF_HOURS
     */
    fun activeKillzoneUtc(nowMs: Long = System.currentTimeMillis()): KillzoneSession {
        val secInDay = ((nowMs / 1000L) % 86_400L).let { if (it < 0) it + 86_400L else it }
        val minutesUtc = (secInDay / 60L).toInt()
        return when {
            minutesUtc in (7 * 60)..(10 * 60) -> KillzoneSession.LONDON_KZ
            minutesUtc in (12 * 60 + 30)..(15 * 60 + 30) -> KillzoneSession.NY_KZ
            minutesUtc in 0 until (7 * 60) -> KillzoneSession.ASIA_LOW_LIQ
            else -> KillzoneSession.OFF_HOURS
        }
    }
}


