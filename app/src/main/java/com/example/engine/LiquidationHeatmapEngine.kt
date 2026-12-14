package com.example.engine

import kotlin.math.abs

data class OiHistoryBar(
    val timestampMs: Long,
    val openInterestUsdt: Double
)

enum class LiquidationSide {
    LONG_LIQ,
    SHORT_LIQ
}

data class LiquidationCluster(
    val price: Double,
    val estimatedUsdt: Double,
    val dominantLeverage: Int,
    val side: LiquidationSide
)

data class LiquidationHeatmapResult(
    val currentPrice: Double,
    val nearestShortLiqAbove: LiquidationCluster?,
    val nearestLongLiqBelow: LiquidationCluster?,
    val topClustersAbove: List<LiquidationCluster>,
    val topClustersBelow: List<LiquidationCluster>,
    val totalActiveShortLiqUsdt: Double,
    val totalActiveLongLiqUsdt: Double,
    val summaryAr: String
)

/**
 * Pure Kotlin Local Liquidation Heatmap Engine.
 * Estimates upcoming 5x / 10x / 20x / 50x liquidation clusters above and below price
 * using Binance Futures Open Interest increments (15m bars), price pivots/candles,
 * and Futures/Spot basis skew — extinguishing levels already swept by later highs/lows.
 */
object LiquidationHeatmapEngine {

    private data class LeverageTier(
        val leverage: Int,
        val mmr: Double,
        val weight: Double
    )

    private val tiers = listOf(
        LeverageTier(leverage = 50, mmr = 0.005, weight = 0.20),
        LeverageTier(leverage = 20, mmr = 0.005, weight = 0.34),
        LeverageTier(leverage = 10, mmr = 0.004, weight = 0.30),
        LeverageTier(leverage = 5, mmr = 0.004, weight = 0.16)
    )

    fun estimateHeatmap(
        currentPrice: Double,
        candles: List<KlineCandle>,
        oiHistory: List<OiHistoryBar>,
        basisPct: Double? = null
    ): LiquidationHeatmapResult? {
        if (currentPrice <= 0.0 || candles.size < 10) return null

        val sortedCandles = candles.sortedBy { it.openTimeMs }
        val oiBars = oiHistory.sortedBy { it.timestampMs }

        // Map positive OI delta intervals or fallback to candle quote volume proxy if OI history sparse
        val oiDeltasByTime = HashMap<Long, Double>()
        for (i in 1 until oiBars.size) {
            val delta = oiBars[i].openInterestUsdt - oiBars[i - 1].openInterestUsdt
            if (delta > 0.0) {
                oiDeltasByTime[oiBars[i].timestampMs] = delta
            }
        }

        val useVolumeProxy = oiDeltasByTime.isEmpty()
        val basisSkew = ((basisPct ?: 0.0) * 0.4).coerceIn(-0.22, 0.22)

        val activeClusters = mutableListOf<LiquidationCluster>()

        for (i in sortedCandles.indices) {
            val c = sortedCandles[i]
            val entryPx = ((c.open + c.close + c.high + c.low) / 4.0).takeIf { it > 0.0 } ?: continue
            // Match nearest OI bar within 15m window, or fallback to 12% of bar quoteVolume
            val barOiDelta = if (!useVolumeProxy) {
                oiDeltasByTime.entries.firstOrNull { abs(it.key - c.openTimeMs) <= 10 * 60_000L }?.value
                    ?: (c.quoteVolume * 0.05)
            } else {
                c.quoteVolume * 0.08
            }
            if (barOiDelta <= 0.0) continue

            // Estimate Long vs Short allocation on this bar from candle close bias + futures basis
            val barDirBias = if (c.high > c.low) ((c.close - c.open) / (c.high - c.low)) * 0.18 else 0.0
            val longShare = (0.50 + barDirBias + basisSkew).coerceIn(0.25, 0.75)
            val shortShare = 1.0 - longShare

            val futureCandles = if (i + 1 < sortedCandles.size) sortedCandles.subList(i + 1, sortedCandles.size) else emptyList()
            val maxFutureHigh = futureCandles.maxOfOrNull { it.high } ?: currentPrice
            val minFutureLow = futureCandles.minOfOrNull { it.low } ?: currentPrice

            for (tier in tiers) {
                val distRatio = ((1.0 / tier.leverage.toDouble()) - tier.mmr).coerceAtLeast(0.008)
                val longLiqPx = entryPx * (1.0 - distRatio)
                val shortLiqPx = entryPx * (1.0 + distRatio)

                // Extinguish levels already swept by subsequent bars
                if (longLiqPx > 0.0 && longLiqPx < currentPrice && minFutureLow > longLiqPx) {
                    activeClusters.add(
                        LiquidationCluster(
                            price = longLiqPx,
                            estimatedUsdt = barOiDelta * longShare * tier.weight,
                            dominantLeverage = tier.leverage,
                            side = LiquidationSide.LONG_LIQ
                        )
                    )
                }
                if (shortLiqPx > currentPrice && maxFutureHigh < shortLiqPx) {
                    activeClusters.add(
                        LiquidationCluster(
                            price = shortLiqPx,
                            estimatedUsdt = barOiDelta * shortShare * tier.weight,
                            dominantLeverage = tier.leverage,
                            side = LiquidationSide.SHORT_LIQ
                        )
                    )
                }
            }
        }

        if (activeClusters.isEmpty()) {
            return LiquidationHeatmapResult(
                currentPrice = currentPrice,
                nearestShortLiqAbove = null,
                nearestLongLiqBelow = null,
                topClustersAbove = emptyList(),
                topClustersBelow = emptyList(),
                totalActiveShortLiqUsdt = 0.0,
                totalActiveLongLiqUsdt = 0.0,
                summaryAr = "لا توجد تجمّعات تصفية متبقية قريبة حالياً"
            )
        }

        // Bucket active clusters into 0.45% price bands so nearby liquidations aggregate cleanly
        fun aggregateSide(items: List<LiquidationCluster>, side: LiquidationSide): List<LiquidationCluster> {
            if (items.isEmpty()) return emptyList()
            val buckets = linkedMapOf<Long, MutableList<LiquidationCluster>>()
            val step = (currentPrice * 0.0045).coerceAtLeast(1e-8)
            for (item in items) {
                val key = (item.price / step).toLong()
                buckets.getOrPut(key) { mutableListOf() }.add(item)
            }
            return buckets.values.map { list ->
                val sumUsdt = list.sumOf { it.estimatedUsdt }
                val weightedPx = if (sumUsdt > 0.0) {
                    list.sumOf { it.price * it.estimatedUsdt } / sumUsdt
                } else list.first().price
                val topLev = list.groupBy { it.dominantLeverage }
                    .maxByOrNull { (_, g) -> g.sumOf { it.estimatedUsdt } }
                    ?.key ?: list.first().dominantLeverage
                LiquidationCluster(
                    price = weightedPx,
                    estimatedUsdt = sumUsdt,
                    dominantLeverage = topLev,
                    side = side
                )
            }
        }

        val aboveAll = aggregateSide(
            activeClusters.filter { it.side == LiquidationSide.SHORT_LIQ && it.price > currentPrice },
            LiquidationSide.SHORT_LIQ
        )
        val belowAll = aggregateSide(
            activeClusters.filter { it.side == LiquidationSide.LONG_LIQ && it.price < currentPrice },
            LiquidationSide.LONG_LIQ
        )

        val topAbove = aboveAll.sortedByDescending { it.estimatedUsdt }.take(3).sortedBy { it.price }
        val topBelow = belowAll.sortedByDescending { it.estimatedUsdt }.take(3).sortedByDescending { it.price }

        val nearestAbove = topAbove.firstOrNull()
        val nearestBelow = topBelow.firstOrNull()
        val sumAbove = aboveAll.sumOf { it.estimatedUsdt }
        val sumBelow = belowAll.sumOf { it.estimatedUsdt }

        val summary = buildString {
            nearestAbove?.let {
                append("مغناطيس تصفية Short (${it.dominantLeverage}x) أعلى عند ${fmtPrice(it.price)}")
            }
            if (nearestAbove != null && nearestBelow != null) append(" • ")
            nearestBelow?.let {
                append("تصفية Long (${it.dominantLeverage}x) أسفل عند ${fmtPrice(it.price)}")
            }
        }

        return LiquidationHeatmapResult(
            currentPrice = currentPrice,
            nearestShortLiqAbove = nearestAbove,
            nearestLongLiqBelow = nearestBelow,
            topClustersAbove = topAbove,
            topClustersBelow = topBelow,
            totalActiveShortLiqUsdt = sumAbove,
            totalActiveLongLiqUsdt = sumBelow,
            summaryAr = summary
        )
    }

    private fun fmtPrice(p: Double): String = when {
        p >= 1000.0 -> String.format(java.util.Locale.US, "%.1f", p)
        p >= 10.0 -> String.format(java.util.Locale.US, "%.2f", p)
        p >= 1.0 -> String.format(java.util.Locale.US, "%.4f", p)
        else -> String.format(java.util.Locale.US, "%.5f", p)
    }
}
