package com.example.engine

import com.example.data.local.CreatorEntity
import com.example.data.local.PaperTradeEntity
import com.example.data.local.PaperTradeStatus
import com.example.data.local.TrackedCall
import com.example.data.local.TrackedCallStatus
import kotlin.math.abs

data class KlineCandle(
    val openTimeMs: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val closeTimeMs: Long,
    val baseVolume: Double = 0.0,
    val quoteVolume: Double = 0.0,
    val takerBuyBaseVolume: Double = 0.0
)

class SignalVerifierEngine {

    /**
     * Evaluates an OPEN TrackedCall chronologically across 1-minute Binance candles.
     * Supports full LIMIT order lifecycle:
     *  - If orderType == "LIMIT" and !isFilled:
     *    1) Checks invalidationPrice (e.g. price reached TP1 before pullback fill) or SL break before fill -> INVALIDATED.
     *    2) Checks if candle touches entryPrice -> marks isFilled = true, filledAtMs = candle.closeTimeMs, then evaluates SL/TP conservatively.
     *    3) If expired unfilled -> INVALIDATED (unfilled orders never count as win/loss).
     * Conservative tie-breaking rule: if both SL and TP are touched within the same 1m candle,
     * the trade is conservatively resolved as HIT_SL.
     */
    fun evaluate(
        call: TrackedCall,
        candles: List<KlineCandle>,
        nowMs: Long = System.currentTimeMillis()
    ): TrackedCall {
        if (call.status != TrackedCallStatus.OPEN.name) return call

        val relevantCandles = candles
            .filter { it.closeTimeMs >= call.postedAt && it.openTimeMs <= call.expiresAt }
            .sortedBy { it.openTimeMs }

        val isLong = call.direction.equals("LONG", ignoreCase = true)
        var current = call

        for (candle in relevantCandles) {
            if (!current.isFilled) {
                val invPx = current.invalidationPrice
                val invalidatedByTpZone = invPx != null && if (isLong) {
                    invPx > current.entryPrice && candle.high >= invPx
                } else {
                    invPx < current.entryPrice && candle.low <= invPx
                }
                val invalidatedBySlBreak = if (isLong) candle.low <= current.sl else candle.high >= current.sl
                val touchedEntry = if (isLong) {
                    candle.low <= current.entryPrice
                } else {
                    candle.high >= current.entryPrice
                }

                // If price blew through SL or invalidated target zone before filling entry, cancel limit setup
                if (invalidatedByTpZone && !touchedEntry) {
                    return current.copy(
                        status = TrackedCallStatus.INVALIDATED.name,
                        resolvedAt = candle.closeTimeMs,
                        resolvedPrice = invPx
                    )
                }
                if (invalidatedBySlBreak && !touchedEntry) {
                    return current.copy(
                        status = TrackedCallStatus.INVALIDATED.name,
                        resolvedAt = candle.closeTimeMs,
                        resolvedPrice = current.sl
                    )
                }
                if (!touchedEntry) {
                    continue
                }
                // Entry filled on this candle
                current = current.copy(
                    isFilled = true,
                    filledAtMs = candle.closeTimeMs
                )
            }

            val hitSl: Boolean
            val hitTp: Boolean
            if (isLong) {
                hitSl = candle.low <= current.sl
                hitTp = candle.high >= current.tp
            } else {
                hitSl = candle.high >= current.sl
                hitTp = candle.low <= current.tp
            }

            // Conservative rule: if both TP and SL are touched in the same candle, resolve as HIT_SL
            if (hitSl) {
                return current.copy(
                    status = TrackedCallStatus.HIT_SL.name,
                    resolvedAt = candle.closeTimeMs,
                    resolvedPrice = current.sl
                )
            }
            if (hitTp) {
                return current.copy(
                    status = TrackedCallStatus.HIT_TP.name,
                    resolvedAt = candle.closeTimeMs,
                    resolvedPrice = current.tp
                )
            }
        }

        if (nowMs >= current.expiresAt) {
            if (!current.isFilled) {
                return current.copy(
                    status = TrackedCallStatus.INVALIDATED.name,
                    resolvedAt = current.expiresAt,
                    resolvedPrice = relevantCandles.lastOrNull()?.close ?: current.entryPrice
                )
            }
            val lastClose = relevantCandles.lastOrNull()?.close ?: current.entryPrice
            return current.copy(
                status = TrackedCallStatus.EXPIRED.name,
                resolvedAt = current.expiresAt,
                resolvedPrice = lastClose
            )
        }

        return current
    }

    /**
     * Evaluates an OPEN PaperTradeEntity against 1m candles with LIMIT lifecycle,
     * +1R Breakeven milestone tracking, and conservative SL-first resolution.
     */
    fun evaluatePaperTrade(
        trade: PaperTradeEntity,
        candles: List<KlineCandle>,
        nowMs: Long = System.currentTimeMillis()
    ): PaperTradeEntity {
        if (trade.status != PaperTradeStatus.OPEN.name) return trade

        val relevantCandles = candles
            .filter { it.closeTimeMs >= trade.openedAtMs && it.openTimeMs <= trade.expiresAtMs }
            .sortedBy { it.openTimeMs }

        val isLong = trade.side.equals("LONG", ignoreCase = true)
        val riskDist = abs(trade.entryPrice - trade.sl)
        var current = trade

        for (candle in relevantCandles) {
            if (!current.isFilled) {
                val invPx = current.invalidationPrice
                val invalidatedByTpZone = invPx != null && if (isLong) {
                    invPx > current.entryPrice && candle.high >= invPx
                } else {
                    invPx < current.entryPrice && candle.low <= invPx
                }
                val invalidatedBySlBreak = if (isLong) candle.low <= current.sl else candle.high >= current.sl
                val touchedEntry = if (isLong) {
                    candle.low <= current.entryPrice
                } else {
                    candle.high >= current.entryPrice
                }

                if (invalidatedByTpZone && !touchedEntry) {
                    return current.copy(
                        status = PaperTradeStatus.INVALIDATED.name,
                        closedAtMs = candle.closeTimeMs,
                        closePrice = invPx,
                        realizedRr = 0.0,
                        realizedPnlUsdt = 0.0
                    )
                }
                if (invalidatedBySlBreak && !touchedEntry) {
                    return current.copy(
                        status = PaperTradeStatus.INVALIDATED.name,
                        closedAtMs = candle.closeTimeMs,
                        closePrice = current.sl,
                        realizedRr = 0.0,
                        realizedPnlUsdt = 0.0
                    )
                }
                if (!touchedEntry) {
                    continue
                }
                current = current.copy(
                    isFilled = true,
                    filledAtMs = candle.closeTimeMs
                )
            }

            // Track +1R Breakeven milestone while open
            if (!current.breakevenReached && riskDist > 0.0) {
                val oneRTarget = if (isLong) current.entryPrice + riskDist else current.entryPrice - riskDist
                val hitOneR = if (isLong) candle.high >= oneRTarget else candle.low <= oneRTarget
                if (hitOneR) {
                    current = current.copy(breakevenReached = true)
                }
            }

            val tp2Price = current.tp2
            val activeSl = current.effectiveSl ?: current.sl
            val hitSl = if (isLong) candle.low <= activeSl else candle.high >= activeSl
            val hitTp1 = if (isLong) candle.high >= current.tp else candle.low <= current.tp
            val tp1Rr = if (riskDist > 0.0) abs(current.tp - current.entryPrice) / riskDist else 1.5

            if (tp2Price == null) {
                // Single-TP legacy mode (keeps 100% full TP1 R:R when tp2 == null)
                if (hitSl) {
                    return current.copy(
                        status = PaperTradeStatus.HIT_SL.name,
                        closedAtMs = candle.closeTimeMs,
                        closePrice = activeSl,
                        realizedRr = -1.0,
                        realizedPnlUsdt = -current.riskAmountUsdt
                    )
                }
                if (hitTp1) {
                    return current.copy(
                        status = PaperTradeStatus.HIT_TP.name,
                        closedAtMs = candle.closeTimeMs,
                        closePrice = current.tp,
                        realizedRr = tp1Rr,
                        realizedPnlUsdt = current.riskAmountUsdt * tp1Rr,
                        breakevenReached = true
                    )
                }
            } else {
                // Two-stage institutional exit: 50% Partial TP1 + SL automatically moved to Entry (Breakeven)
                val hitTp2 = if (isLong) candle.high >= tp2Price else candle.low <= tp2Price
                val tp2Rr = if (riskDist > 0.0) abs(tp2Price - current.entryPrice) / riskDist else (tp1Rr * 1.6)

                if (!current.partialTp1Hit) {
                    if (hitSl) {
                        return current.copy(
                            status = PaperTradeStatus.HIT_SL.name,
                            closedAtMs = candle.closeTimeMs,
                            closePrice = activeSl,
                            realizedRr = -1.0,
                            realizedPnlUsdt = -current.riskAmountUsdt
                        )
                    }
                    if (hitTp1) {
                        current = current.copy(
                            partialTp1Hit = true,
                            breakevenReached = true,
                            effectiveSl = current.entryPrice
                        )
                        if (hitTp2) {
                            val blendedRr = (0.5 * tp1Rr) + (0.5 * tp2Rr)
                            return current.copy(
                                status = PaperTradeStatus.HIT_TP.name,
                                closedAtMs = candle.closeTimeMs,
                                closePrice = tp2Price,
                                realizedRr = blendedRr,
                                realizedPnlUsdt = current.riskAmountUsdt * blendedRr
                            )
                        }
                    }
                } else {
                    // Partial TP1 already locked; remaining 50% protected at Entry (or effectiveSl)
                    if (hitSl) {
                        val sign = if (isLong) 1.0 else -1.0
                        val remRr = if (riskDist > 0.0) ((activeSl - current.entryPrice) * sign) / riskDist else 0.0
                        val blendedRr = (0.5 * tp1Rr) + (0.5 * remRr)
                        return current.copy(
                            status = PaperTradeStatus.HIT_TP.name,
                            closedAtMs = candle.closeTimeMs,
                            closePrice = activeSl,
                            realizedRr = blendedRr,
                            realizedPnlUsdt = current.riskAmountUsdt * blendedRr
                        )
                    }
                    if (hitTp2) {
                        val blendedRr = (0.5 * tp1Rr) + (0.5 * tp2Rr)
                        return current.copy(
                            status = PaperTradeStatus.HIT_TP.name,
                            closedAtMs = candle.closeTimeMs,
                            closePrice = tp2Price,
                            realizedRr = blendedRr,
                            realizedPnlUsdt = current.riskAmountUsdt * blendedRr
                        )
                    }
                }
            }
        }

        if (nowMs >= current.expiresAtMs) {
            if (!current.isFilled) {
                return current.copy(
                    status = PaperTradeStatus.INVALIDATED.name,
                    closedAtMs = current.expiresAtMs,
                    closePrice = relevantCandles.lastOrNull()?.close ?: current.entryPrice,
                    realizedRr = 0.0,
                    realizedPnlUsdt = 0.0
                )
            }
            val closePx = relevantCandles.lastOrNull()?.close ?: current.entryPrice
            val sign = if (isLong) 1.0 else -1.0
            val fullRr = if (riskDist > 0.0) ((closePx - current.entryPrice) * sign) / riskDist else 0.0
            val finalRr = if (current.partialTp1Hit && riskDist > 0.0) {
                val tp1Rr = abs(current.tp - current.entryPrice) / riskDist
                (0.5 * tp1Rr) + (0.5 * fullRr)
            } else {
                fullRr
            }
            return current.copy(
                status = if (current.partialTp1Hit) PaperTradeStatus.HIT_TP.name else PaperTradeStatus.EXPIRED.name,
                closedAtMs = current.expiresAtMs,
                closePrice = closePx,
                realizedRr = finalRr,
                realizedPnlUsdt = current.riskAmountUsdt * finalRr
            )
        }

        return current
    }

    /**
     * Parses raw Binance klines JSON array rows:
     * [0: openTime, 1: open, 2: high, 3: low, 4: close, 5: volume, 6: closeTime, ...]
     */
    fun parseBinanceKlines(rows: List<List<Any>>): List<KlineCandle> {
        return rows.mapNotNull { row ->
            val openTime = (row.getOrNull(0) as? Number)?.toLong()
                ?: row.getOrNull(0)?.toString()?.toDoubleOrNull()?.toLong()
                ?: return@mapNotNull null
            val open = row.getOrNull(1)?.toString()?.toDoubleOrNull() ?: return@mapNotNull null
            val high = row.getOrNull(2)?.toString()?.toDoubleOrNull() ?: return@mapNotNull null
            val low = row.getOrNull(3)?.toString()?.toDoubleOrNull() ?: return@mapNotNull null
            val close = row.getOrNull(4)?.toString()?.toDoubleOrNull() ?: return@mapNotNull null
            val baseVol = row.getOrNull(5)?.toString()?.toDoubleOrNull() ?: 0.0
            val closeTime = (row.getOrNull(6) as? Number)?.toLong()
                ?: row.getOrNull(6)?.toString()?.toDoubleOrNull()?.toLong()
                ?: (openTime + 60_000L - 1L)
            val quoteVol = row.getOrNull(7)?.toString()?.toDoubleOrNull() ?: (baseVol * close)
            val takerBuyBase = row.getOrNull(9)?.toString()?.toDoubleOrNull() ?: 0.0
            KlineCandle(
                openTimeMs = openTime,
                open = open,
                high = high,
                low = low,
                close = close,
                closeTimeMs = closeTime,
                baseVolume = baseVol,
                quoteVolume = quoteVol,
                takerBuyBaseVolume = takerBuyBase
            )
        }
    }

    /**
     * Recomputes real creator stats (correct, wrong, expired, open, avg realized R:R)
     * directly from verified TrackedCall records. INVALIDATED unfilled calls are ignored.
     */
    fun recomputeCreatorStats(
        existingCreators: Map<String, CreatorEntity>,
        allCalls: List<TrackedCall>
    ): List<CreatorEntity> {
        val grouped = allCalls.groupBy { it.creatorId }
        val allHandles = (existingCreators.keys + grouped.keys).distinct()

        return allHandles.map { handle ->
            val base = existingCreators[handle]
            val calls = grouped[handle].orEmpty()

            val hits = calls.count { it.status == TrackedCallStatus.HIT_TP.name }
            val misses = calls.count { it.status == TrackedCallStatus.HIT_SL.name }
            val expired = calls.count { it.status == TrackedCallStatus.EXPIRED.name && it.isFilled }
            val open = calls.count { it.status == TrackedCallStatus.OPEN.name }

            val realizedRrs = calls.mapNotNull { it.realizedRr() }
            val avgRr = if (realizedRrs.isNotEmpty()) realizedRrs.average() else 0.0

            val longCount = calls.count { it.direction == "LONG" }
            val shortCount = calls.count { it.direction == "SHORT" }
            val bias = when {
                calls.isEmpty() -> base?.primaryBias ?: "BALANCED"
                longCount > shortCount * 1.4 -> "BULLISH"
                shortCount > longCount * 1.4 -> "BEARISH"
                else -> "BALANCED"
            }

            CreatorEntity(
                handle = handle,
                displayName = base?.displayName ?: handle.removePrefix("@"),
                followers = base?.followers ?: 1200,
                isVerified = base?.isVerified ?: false,
                totalCalls = calls.count { it.status != TrackedCallStatus.INVALIDATED.name },
                correctCalls = hits,
                wrongCalls = misses,
                pendingCalls = open,
                expiredCalls = expired,
                avgRealizedRr = avgRr,
                avgConfidence = base?.avgConfidence ?: 0.70,
                primaryBias = bias,
                spamFlags = base?.spamFlags ?: 0,
                lastActiveMs = maxOf(
                    base?.lastActiveMs ?: 0L,
                    calls.maxOfOrNull { it.postedAt } ?: 0L
                )
            )
        }
    }
}
