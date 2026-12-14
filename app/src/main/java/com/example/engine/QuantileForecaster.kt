package com.example.engine

import com.example.domain.model.QuantileForecastResult
import com.example.domain.model.SignalSide
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Pure Kotlin Probabilistic Quantile Forecaster (P10 / P50 / P90) for short-term 2-hour horizons.
 * Uses exponentially weighted drift + realized log-return volatility blended with Wilder ATR%
 * so Stop-Loss levels can be verified against probabilistic 2h price noise.
 */
object QuantileForecaster {

    private const val Z_90 = 1.28155

    fun forecast2h(
        candles: List<KlineCandle>,
        currentPrice: Double,
        side: SignalSide? = null,
        proposedStopLoss: Double? = null,
        barMinutes: Int = 5,
        horizonMinutes: Int = 120
    ): QuantileForecastResult? {
        if (currentPrice <= 0.0 || candles.size < 16) return null

        val sorted = candles.sortedBy { it.openTimeMs }
        val logReturns = ArrayList<Double>(sorted.size)
        for (i in 1 until sorted.size) {
            val p0 = sorted[i - 1].close
            val p1 = sorted[i].close
            if (p0 > 0.0 && p1 > 0.0) {
                logReturns.add(ln(p1 / p0))
            }
        }
        if (logReturns.size < 10) return null

        // Exponentially weighted mean drift (decay favors recent 12 bars)
        var weightedDrift = 0.0
        var weightSum = 0.0
        val decay = 0.90
        var w = 1.0
        for (i in logReturns.indices.reversed()) {
            weightedDrift += logReturns[i] * w
            weightSum += w
            w *= decay
        }
        val meanRet = (weightedDrift / weightSum.coerceAtLeast(1e-9)).coerceIn(-0.008, 0.008)

        // Realized volatility blended with Wilder ATR% proxy
        val avgRet = logReturns.average()
        val varRet = logReturns.sumOf { (it - avgRet) * (it - avgRet) } / (logReturns.size - 1).coerceAtLeast(1)
        val realizedSigma = sqrt(varRet.coerceAtLeast(0.0))
        val atrPct = TechnicalIndicators.atrPercentWilder(sorted, 14) ?: 0.5
        val atrSigma = (atrPct / 100.0) * 0.65
        val barSigma = maxOf(realizedSigma, atrSigma).coerceIn(0.0008, 0.05)

        val steps = (horizonMinutes.toDouble() / barMinutes.coerceAtLeast(1)).coerceIn(2.0, 48.0)
        // Dampen drift over multi-step horizon to prevent unrealistic extrapolation
        val expectedDrift = meanRet * steps * 0.45
        val horizonSigma = barSigma * sqrt(steps)

        val p50 = currentPrice * kotlin.math.exp(expectedDrift)
        val p10 = currentPrice * kotlin.math.exp(expectedDrift - Z_90 * horizonSigma)
        val p90 = currentPrice * kotlin.math.exp(expectedDrift + Z_90 * horizonSigma)

        val insideNoise = if (proposedStopLoss != null && side != null && proposedStopLoss > 0.0) {
            when (side) {
                SignalSide.LONG -> proposedStopLoss >= p10 * 1.001
                SignalSide.SHORT -> proposedStopLoss <= p90 * 0.999
            }
        } else {
            false
        }

        val note = if (insideNoise) {
            "تحذير تذبذب: الوقف المقترح داخل نطاق الضوضاء السعرية المتوقع (P10–P90)"
        } else {
            "نطاق 2س المتوقع (P10..P90): محمي خارج ضوضاء السعر"
        }

        return QuantileForecastResult(
            p10Price = p10,
            p50Price = p50,
            p90Price = p90,
            horizonMinutes = horizonMinutes,
            isStopInsideNoise = insideNoise,
            noteAr = note
        )
    }
}
