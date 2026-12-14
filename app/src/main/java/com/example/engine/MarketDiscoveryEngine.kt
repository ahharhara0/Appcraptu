package com.example.engine

import com.example.domain.model.MarketTick
import com.example.domain.model.RiskSettings
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

data class MarketDiscoveryCandidate(
    val symbol: String,
    val tick: MarketTick,
    val zScore: Double,
    val relativeVolumeScore: Double,
    val discoveryScore: Double,
    val shortHorizonMovePct: Double
)

/**
 * Market-First 2-Phase Discovery Engine:
 * Phase 1 (Cheap): Filters all USDT-M perpetual contracts by 24h liquidity and minimum listing age (>= 14 days),
 * then ranks by volatility-adjusted return Z-score + relative volume.
 * Top 25 candidates proceed to Phase 2 deep REST/indicator enrichment in SentinelRepository.
 */
class MarketDiscoveryEngine {

    fun filterEligibleSymbols(
        ticks: Map<String, MarketTick>,
        onboardDatesMs: Map<String, Long>,
        settings: RiskSettings,
        nowMs: Long = System.currentTimeMillis()
    ): List<MarketTick> {
        val minVol = settings.minDiscoveryVolume24hUsdt.coerceAtLeast(1_000_000.0)
        return ticks.values.filter { tick ->
            if (!tick.symbol.endsWith("USDT", ignoreCase = true)) return@filter false
            if (tick.lastPrice <= 0.0) return@filter false
            if (tick.quoteVolume24hUsdt < minVol) return@filter false

            val onboard = onboardDatesMs[tick.symbol.uppercase(Locale.US)] ?: 0L
            if (onboard > 0L && (nowMs - onboard) < MIN_LISTING_AGE_MS) {
                return@filter false
            }
            true
        }
    }

    fun rankTopLiquidMovers(
        ticks: Map<String, MarketTick>,
        onboardDatesMs: Map<String, Long>,
        settings: RiskSettings,
        nowMs: Long = System.currentTimeMillis(),
        maxCount: Int = PHASE2_TOP_LIMIT
    ): List<MarketDiscoveryCandidate> {
        val eligible = filterEligibleSymbols(ticks, onboardDatesMs, settings, nowMs)
        if (eligible.isEmpty()) return emptyList()

        // Volatility-adjusted short-term movement ratio per symbol
        val rawMoves = eligible.map { tick ->
            val shortMove = selectHorizonMovePct(tick)
            val estVol = (tick.atrForLeverage(settings.tradeHorizon)
                ?: estimate24hHourlyVolPct(tick)).coerceAtLeast(0.5)
            val volAdjusted = abs(shortMove) / estVol
            Triple(tick, shortMove, volAdjusted)
        }

        val meanAdj = rawMoves.map { it.third }.average()
        val variance = rawMoves.map { (it.third - meanAdj) * (it.third - meanAdj) }.average()
        val stdDev = sqrt(variance).coerceAtLeast(0.35)

        val sortedVolumes = eligible.map { it.quoteVolume24hUsdt }.sorted()
        val medianVol = sortedVolumes[sortedVolumes.size / 2].coerceAtLeast(1.0)

        return rawMoves.map { (tick, shortMove, volAdjusted) ->
            val zScore = ((volAdjusted - meanAdj) / stdDev).coerceIn(-1.0, 5.0)
            val zNorm = ((zScore + 0.5) / 4.0).coerceIn(0.0, 1.0)

            val relVolRatio = tick.volumeVsAvgRatio
                ?: (tick.quoteVolume24hUsdt / medianVol).coerceIn(0.2, 8.0)
            val relVolNorm = (ln(1.0 + relVolRatio) / ln(1.0 + 8.0)).coerceIn(0.0, 1.0)

            val score = ((zNorm * 65.0) + (relVolNorm * 35.0)).coerceIn(0.0, 100.0)
            MarketDiscoveryCandidate(
                symbol = tick.symbol.uppercase(Locale.US),
                tick = tick,
                zScore = zScore,
                relativeVolumeScore = relVolNorm,
                discoveryScore = score,
                shortHorizonMovePct = shortMove
            )
        }
            .sortedByDescending { it.discoveryScore }
            .take(maxCount.coerceAtLeast(1))
    }

    private fun selectHorizonMovePct(tick: MarketTick): Double {
        return when {
            tick.priceChange15mPct != 0.0 -> tick.priceChange15mPct
            tick.priceChange5mPct != null && tick.priceChange5mPct != 0.0 -> tick.priceChange5mPct
            tick.priceChange1hPct != null && tick.priceChange1hPct != 0.0 -> tick.priceChange1hPct
            tick.priceChange1mPct != null && tick.priceChange1mPct != 0.0 -> tick.priceChange1mPct * 3.0
            else -> tick.priceChangePercent24h / 4.0
        }
    }

    private fun estimate24hHourlyVolPct(tick: MarketTick): Double {
        if (tick.lastPrice <= 0.0) return 1.0
        val rangePct = ((tick.high24h - tick.low24h) / tick.lastPrice) * 100.0
        return (rangePct / 4.0).coerceIn(0.5, 8.0)
    }

    companion object {
        const val MIN_LISTING_AGE_DAYS = 14L
        const val MIN_LISTING_AGE_MS = MIN_LISTING_AGE_DAYS * 24L * 60L * 60L * 1000L
        const val PHASE2_TOP_LIMIT = 25
    }
}
