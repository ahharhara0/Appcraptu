package com.example.engine

import com.example.data.remote.BinanceSymbolInfoDto
import com.example.data.remote.BinanceTicker24hDto
import com.example.domain.model.MoverCandidateSeed
import com.example.domain.model.MoverDirectionFilter
import com.example.domain.model.RiskSettings
import java.util.Locale
import kotlin.math.abs

/**
 * Pure Kotlin selection filter for Movers Scan.
 * Selects USDT-M PERPETUAL contracts in TRADING state matching:
 * - |24h move %| >= minMovePct (default 10%)
 * - 24h quote volume >= minVolumeUsdt (default $15M)
 * - listing age >= 14 days from onboardDate
 * - direction filter (BOTH / GAINERS_ONLY / LOSERS_ONLY)
 * Sorted descending by 24h quoteVolume and capped at maxCoins (default 40).
 */
class MoversSelectionEngine {

    fun selectCandidates(
        tickers: List<BinanceTicker24hDto>,
        exchangeSymbols: List<BinanceSymbolInfoDto>,
        settings: RiskSettings,
        nowMs: Long = System.currentTimeMillis()
    ): List<MoverCandidateSeed> {
        val infoMap = exchangeSymbols.associateBy { it.symbol.uppercase(Locale.US) }
        val minMove = settings.moversMinMovePct.coerceAtLeast(1.0)
        val minVol = settings.moversMinVolumeUsdt.coerceAtLeast(100_000.0)
        val maxCoins = settings.moversMaxCoins.coerceIn(1, 100)
        val minAgeMs = MIN_LISTING_AGE_DAYS * DAY_MS

        return tickers.mapNotNull { dto ->
            val sym = dto.symbol.uppercase(Locale.US)
            if (!sym.endsWith("USDT") || sym.contains("_")) return@mapNotNull null

            val info = infoMap[sym] ?: return@mapNotNull null
            val isPerpTrading = info.contractType.equals("PERPETUAL", ignoreCase = true) &&
                info.status.equals("TRADING", ignoreCase = true) &&
                info.quoteAsset.equals("USDT", ignoreCase = true)
            if (!isPerpTrading) return@mapNotNull null

            if (info.onboardDate <= 0L || (nowMs - info.onboardDate) < minAgeMs) {
                return@mapNotNull null
            }

            val price = dto.lastPrice?.toDoubleOrNull() ?: return@mapNotNull null
            if (price <= 0.0) return@mapNotNull null
            val change24h = dto.priceChangePercent?.toDoubleOrNull() ?: return@mapNotNull null
            if (abs(change24h) < minMove) return@mapNotNull null

            val vol = dto.quoteVolume?.toDoubleOrNull() ?: return@mapNotNull null
            if (vol < minVol) return@mapNotNull null

            val isGainer = change24h >= 0.0
            when (settings.moversDirectionFilter) {
                MoverDirectionFilter.GAINERS_ONLY -> if (!isGainer) return@mapNotNull null
                MoverDirectionFilter.LOSERS_ONLY -> if (isGainer) return@mapNotNull null
                MoverDirectionFilter.BOTH -> Unit
            }

            val high = dto.highPrice?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: price
            val low = dto.lowPrice?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: price

            MoverCandidateSeed(
                symbol = sym,
                displayPair = sym.removeSuffix("USDT") + "/USDT",
                lastPrice = price,
                priceChangePercent24h = change24h,
                quoteVolume24hUsdt = vol,
                high24h = maxOf(high, price),
                low24h = minOf(low, price),
                onboardDateMs = info.onboardDate,
                isGainer = isGainer
            )
        }
            .sortedByDescending { it.quoteVolume24hUsdt }
            .take(maxCoins)
    }

    companion object {
        const val MIN_LISTING_AGE_DAYS = 14L
        const val DAY_MS = 24L * 60L * 60L * 1000L
    }
}
