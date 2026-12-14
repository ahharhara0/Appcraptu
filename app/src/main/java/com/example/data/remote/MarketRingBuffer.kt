package com.example.data.remote

import java.util.Locale
import kotlin.math.abs

data class PriceSnapshot(
    val price: Double,
    val quoteVolume24h: Double,
    val timestampMs: Long
)

data class LiquidationSample(
    val isBuyOrder: Boolean,
    val notionalUsdt: Double,
    val timestampMs: Long
)

data class LiquidationWindowStats(
    val buyNotionalUsdt: Double,
    val sellNotionalUsdt: Double,
    val totalNotionalUsdt: Double,
    val eventCount: Int
)

data class RingWindowChanges(
    val change1mPct: Double?,
    val change5mPct: Double?,
    val change15mPct: Double?,
    val change1hPct: Double?
)

data class AggTradeSample(
    val isTakerBuy: Boolean,
    val notionalUsdt: Double,
    val timestampMs: Long
)

data class WhaleFlowStats(
    val takerBuyUsdt15m: Double,
    val takerSellUsdt15m: Double,
    val netCvdUsdt15m: Double,
    val whalePrintCount15m: Int,
    val whaleNetBuyUsdt15m: Double
)

data class OrderBookImbalanceSnapshot(
    val bidDepthUsdt: Double,
    val askDepthUsdt: Double,
    val imbalancePct: Double, // -100..+100
    val updatedAtMs: Long,
    val spoofingDetected: Boolean = false,
    val spoofingNoteAr: String? = null
)

/**
 * Pure Kotlin thread-safe rolling buffer for WebSocket miniTicker price/volume snapshots
 * (retains 65 minutes for local 1m/5m/15m/1h change calculations without REST calls)
 * and 15-minute !forceOrder@arr liquidation aggregation per symbol.
 */
class MarketRingBuffer(
    private val maxRetentionMs: Long = 65L * 60_000L,
    private val minSampleGapMs: Long = 5_000L,
    private val maxSnapshotsPerSymbol: Int = 900
) {
    private val snapshotsBySymbol = HashMap<String, ArrayDeque<PriceSnapshot>>()
    private val liquidationsBySymbol = HashMap<String, ArrayDeque<LiquidationSample>>()
    private val aggTradesBySymbol = HashMap<String, ArrayDeque<AggTradeSample>>()
    private val depthImbalanceBySymbol = HashMap<String, OrderBookImbalanceSnapshot>()
    private val depthHistoryBySymbol = HashMap<String, ArrayDeque<DepthWallSample>>()
    private val spoofingActiveUntilBySymbol = HashMap<String, Pair<Long, String>>()

    private data class DepthWallSample(
        val bidDepthUsdt: Double,
        val askDepthUsdt: Double,
        val midPrice: Double?,
        val timestampMs: Long
    )

    @Volatile
    var isForceOrderStreamActive: Boolean = false
        private set

    @Synchronized
    fun markForceOrderStreamConnected(active: Boolean) {
        isForceOrderStreamActive = active
        if (!active) {
            liquidationsBySymbol.clear()
        }
    }

    @Synchronized
    fun recordMiniTicker(
        symbol: String,
        price: Double,
        quoteVolume24h: Double,
        timestampMs: Long
    ) {
        if (symbol.isBlank() || price <= 0.0) return
        val key = symbol.uppercase(Locale.US)
        val deque = snapshotsBySymbol.getOrPut(key) { ArrayDeque() }

        val last = deque.lastOrNull()
        if (last != null && (timestampMs - last.timestampMs) < minSampleGapMs) {
            // Update tail in-place if within minSampleGapMs unless timestamps went backwards
            if (timestampMs >= last.timestampMs) {
                deque.removeLast()
                deque.addLast(PriceSnapshot(price, quoteVolume24h, timestampMs))
            }
        } else {
            deque.addLast(PriceSnapshot(price, quoteVolume24h, timestampMs))
        }

        val cutoff = timestampMs - maxRetentionMs
        while (deque.isNotEmpty() && deque.first().timestampMs < cutoff) {
            deque.removeFirst()
        }
        while (deque.size > maxSnapshotsPerSymbol) {
            deque.removeFirst()
        }
    }

    @Synchronized
    fun getPriceChangePct(
        symbol: String,
        windowMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Double? {
        if (windowMs <= 0L) return null
        val key = symbol.uppercase(Locale.US)
        val deque = snapshotsBySymbol[key] ?: return null
        if (deque.size < 2) return null

        val latest = deque.last()
        if (nowMs - latest.timestampMs > maxOf(windowMs, 10L * 60_000L)) return null

        val minRequiredHistorySpan = (windowMs * 0.70).toLong()
        val earliest = deque.first()
        if ((latest.timestampMs - earliest.timestampMs) < minRequiredHistorySpan) {
            return null
        }

        val targetTs = latest.timestampMs - windowMs
        var bestSnapshot: PriceSnapshot? = null
        var bestDistance = Long.MAX_VALUE
        for (snap in deque) {
            if (snap.timestampMs >= latest.timestampMs) continue
            val dist = abs(snap.timestampMs - targetTs)
            if (dist < bestDistance) {
                bestDistance = dist
                bestSnapshot = snap
            }
        }
        val base = bestSnapshot ?: return null
        if (base.price <= 0.0) return null
        return ((latest.price - base.price) / base.price) * 100.0
    }

    @Synchronized
    fun getWindowChanges(
        symbol: String,
        nowMs: Long = System.currentTimeMillis()
    ): RingWindowChanges {
        return RingWindowChanges(
            change1mPct = getPriceChangePct(symbol, 60_000L, nowMs),
            change5mPct = getPriceChangePct(symbol, 5L * 60_000L, nowMs),
            change15mPct = getPriceChangePct(symbol, 15L * 60_000L, nowMs),
            change1hPct = getPriceChangePct(symbol, 60L * 60_000L, nowMs)
        )
    }

    @Synchronized
    fun recordForceOrder(
        symbol: String,
        side: String,
        notionalUsdt: Double,
        timestampMs: Long
    ) {
        isForceOrderStreamActive = true
        if (symbol.isBlank() || notionalUsdt <= 0.0) return
        val key = symbol.uppercase(Locale.US)
        val deque = liquidationsBySymbol.getOrPut(key) { ArrayDeque() }
        val isBuy = side.equals("BUY", ignoreCase = true)
        deque.addLast(LiquidationSample(isBuy, notionalUsdt, timestampMs))
        val cutoff = timestampMs - LIQUIDATION_WINDOW_MS
        while (deque.isNotEmpty() && deque.first().timestampMs < cutoff) {
            deque.removeFirst()
        }
    }

    @Synchronized
    fun getLiquidations15m(
        symbol: String,
        nowMs: Long = System.currentTimeMillis()
    ): LiquidationWindowStats? {
        if (!isForceOrderStreamActive) return null
        val key = symbol.uppercase(Locale.US)
        val deque = liquidationsBySymbol[key]
            ?: return LiquidationWindowStats(0.0, 0.0, 0.0, 0)

        val cutoff = nowMs - LIQUIDATION_WINDOW_MS
        while (deque.isNotEmpty() && deque.first().timestampMs < cutoff) {
            deque.removeFirst()
        }
        var buySum = 0.0
        var sellSum = 0.0
        for (sample in deque) {
            if (sample.isBuyOrder) buySum += sample.notionalUsdt else sellSum += sample.notionalUsdt
        }
        return LiquidationWindowStats(
            buyNotionalUsdt = buySum,
            sellNotionalUsdt = sellSum,
            totalNotionalUsdt = buySum + sellSum,
            eventCount = deque.size
        )
    }

    @Synchronized
    fun recordAggTrade(
        symbol: String,
        isTakerBuy: Boolean,
        notionalUsdt: Double,
        timestampMs: Long
    ) {
        if (symbol.isBlank() || notionalUsdt <= 0.0) return
        val key = symbol.uppercase(Locale.US)
        val deque = aggTradesBySymbol.getOrPut(key) { ArrayDeque() }
        deque.addLast(AggTradeSample(isTakerBuy, notionalUsdt, timestampMs))
        val cutoff = timestampMs - LIQUIDATION_WINDOW_MS
        while (deque.isNotEmpty() && deque.first().timestampMs < cutoff) {
            deque.removeFirst()
        }
        while (deque.size > MAX_AGG_TRADES_PER_SYMBOL) {
            deque.removeFirst()
        }
    }

    @Synchronized
    fun getWhaleFlowStats15m(
        symbol: String,
        nowMs: Long = System.currentTimeMillis(),
        whaleThresholdUsdt: Double = WHALE_PRINT_THRESHOLD_USDT
    ): WhaleFlowStats? {
        val key = symbol.uppercase(Locale.US)
        val deque = aggTradesBySymbol[key] ?: return null
        val cutoff = nowMs - LIQUIDATION_WINDOW_MS
        while (deque.isNotEmpty() && deque.first().timestampMs < cutoff) {
            deque.removeFirst()
        }
        if (deque.isEmpty()) return null
        var buySum = 0.0
        var sellSum = 0.0
        var whaleCount = 0
        var whaleNet = 0.0
        for (sample in deque) {
            if (sample.isTakerBuy) buySum += sample.notionalUsdt else sellSum += sample.notionalUsdt
            if (sample.notionalUsdt >= whaleThresholdUsdt) {
                whaleCount++
                whaleNet += if (sample.isTakerBuy) sample.notionalUsdt else -sample.notionalUsdt
            }
        }
        return WhaleFlowStats(
            takerBuyUsdt15m = buySum,
            takerSellUsdt15m = sellSum,
            netCvdUsdt15m = buySum - sellSum,
            whalePrintCount15m = whaleCount,
            whaleNetBuyUsdt15m = whaleNet
        )
    }

    @Synchronized
    fun recordOrderBookImbalance(
        symbol: String,
        bidDepthUsdt: Double,
        askDepthUsdt: Double,
        timestampMs: Long,
        midPrice: Double? = null
    ) {
        if (symbol.isBlank()) return
        val total = bidDepthUsdt + askDepthUsdt
        if (total <= 0.0) return
        val key = symbol.uppercase(Locale.US)
        val imbalance = ((bidDepthUsdt - askDepthUsdt) / total) * 100.0

        val history = depthHistoryBySymbol.getOrPut(key) { ArrayDeque() }
        history.addLast(DepthWallSample(bidDepthUsdt, askDepthUsdt, midPrice, timestampMs))
        val spoofCutoff = timestampMs - SPOOF_WINDOW_MS
        while (history.isNotEmpty() && history.first().timestampMs < spoofCutoff) {
            history.removeFirst()
        }

        // Detect rapid wall withdrawal (>65% drop within 10s without large price sweep)
        val peakBid = history.maxOfOrNull { it.bidDepthUsdt } ?: bidDepthUsdt
        val peakAsk = history.maxOfOrNull { it.askDepthUsdt } ?: askDepthUsdt
        val refPrice = history.firstOrNull()?.midPrice
        val priceMovedIntoWall = if (midPrice != null && refPrice != null && refPrice > 0.0) {
            abs(midPrice - refPrice) / refPrice >= 0.0025
        } else {
            false
        }

        if (!priceMovedIntoWall) {
            if (peakBid >= MIN_WALL_SPOOF_USDT && bidDepthUsdt < peakBid * 0.35) {
                spoofingActiveUntilBySymbol[key] =
                    (timestampMs + SPOOF_HOLD_MS) to "احتمال Spoofing في الدفتر: سحب جدار شراء سريع"
            } else if (peakAsk >= MIN_WALL_SPOOF_USDT && askDepthUsdt < peakAsk * 0.35) {
                spoofingActiveUntilBySymbol[key] =
                    (timestampMs + SPOOF_HOLD_MS) to "احتمال Spoofing في الدفتر: سحب جدار بيع سريع"
            }
        }

        val activeSpoof = spoofingActiveUntilBySymbol[key]?.takeIf { it.first >= timestampMs }
        if (activeSpoof == null) {
            spoofingActiveUntilBySymbol.remove(key)
        }

        depthImbalanceBySymbol[key] = OrderBookImbalanceSnapshot(
            bidDepthUsdt = bidDepthUsdt,
            askDepthUsdt = askDepthUsdt,
            imbalancePct = imbalance.coerceIn(-100.0, 100.0),
            updatedAtMs = timestampMs,
            spoofingDetected = activeSpoof != null,
            spoofingNoteAr = activeSpoof?.second
        )
    }

    @Synchronized
    fun getOrderBookImbalance(
        symbol: String,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = 120_000L
    ): OrderBookImbalanceSnapshot? {
        val snap = depthImbalanceBySymbol[symbol.uppercase(Locale.US)] ?: return null
        return if ((nowMs - snap.updatedAtMs) <= maxAgeMs) snap else null
    }

    @Synchronized
    fun snapshotCount(symbol: String): Int =
        snapshotsBySymbol[symbol.uppercase(Locale.US)]?.size ?: 0

    @Synchronized
    fun clear() {
        snapshotsBySymbol.clear()
        liquidationsBySymbol.clear()
        aggTradesBySymbol.clear()
        depthImbalanceBySymbol.clear()
        depthHistoryBySymbol.clear()
        spoofingActiveUntilBySymbol.clear()
        isForceOrderStreamActive = false
    }

    companion object {
        const val LIQUIDATION_WINDOW_MS = 15L * 60_000L
        const val WHALE_PRINT_THRESHOLD_USDT = 25_000.0
        private const val MAX_AGG_TRADES_PER_SYMBOL = 1500
        private const val SPOOF_WINDOW_MS = 10_000L
        private const val SPOOF_HOLD_MS = 45_000L
        private const val MIN_WALL_SPOOF_USDT = 25_000.0
    }
}
