package com.example.engine

import com.example.domain.model.GlobalMacroSnapshot
import com.example.domain.model.MarketConfirmation
import com.example.domain.model.MarketDataSource
import com.example.domain.model.MarketTick
import com.example.domain.model.RiskSettings
import java.util.Locale
import kotlin.math.abs

/**
 * Part B: Multi-Exchange & Microstructure Market Confirmation Layer
 * Produces a confirmation score from -100 to +100 combining:
 * 1) 15m Open Interest change vs 15m Price change
 * 2) Extreme Funding Rate + Crowded Accounts ratio
 * 3) Order Book Imbalance % + Top-20% Whale Trader Positions + Taker Buy/Sell Ratio + Basis %
 * 4) Cross-exchange agreement (Bybit/OKX) + DexScreener on-chain liquidity + BTC.D macro filter
 * 5) Recent forced liquidations & SPOT_MIRROR downgrade
 */
class MarketConfirmationEngine {

    fun evaluate(
        tick: MarketTick,
        settings: RiskSettings,
        hasVerifiedNewsCatalyst: Boolean = false,
        macro: GlobalMacroSnapshot? = null
    ): MarketConfirmation {
        var score = 0
        val reasons = mutableListOf<String>()
        var isWeakRallyOrDrop = false
        var isCrowdedReversalWarning = false
        var isUnusualVolumeNoNews = false

        val isSpotMirror = tick.dataSource == MarketDataSource.SPOT_MIRROR
        if (isSpotMirror) {
            reasons.add("بيانات Spot (بلا OI/تمويل) — تم خفض درجة التأكيد ومنع الفئة A")
        }

        val oiChange = tick.oiChange15mPct
        val price15m = tick.priceChange15mPct
        val fundingPct = tick.fundingRate * 100.0
        val longRatioPct = tick.longAccountRatioPct
        val volRatio = tick.volumeVsAvgRatio
        val oiThresh = settings.oiChangeThresholdPct

        // 1. Open Interest + Price Regime
        if (!isSpotMirror && oiChange != null) {
            when {
                oiChange >= oiThresh && price15m >= 0.2 -> {
                    score += 50
                    reasons.add("ارتفاع OI (+${fmt(oiChange)}%) مع صعود السعر (+${fmt(price15m)}%) — تأكيد صعودي قوي")
                }
                oiChange >= oiThresh && price15m <= -0.2 -> {
                    score -= 50
                    reasons.add("ارتفاع OI (+${fmt(oiChange)}%) مع هبوط السعر (${fmt(price15m)}%) — تأكيد هبوطي قوي")
                }
                oiChange <= -oiThresh && price15m >= 0.2 -> {
                    isWeakRallyOrDrop = true
                    score -= 18
                    reasons.add("ارتفاع السعر مع هبوط OI (${fmt(oiChange)}%) — ارتفاع ضعيف ناتج عن إغلاق مراكز")
                }
                oiChange <= -oiThresh && price15m <= -0.2 -> {
                    isWeakRallyOrDrop = true
                    score += 18
                    reasons.add("هبوط السعر مع تراجع OI (${fmt(oiChange)}%) — تصفية مراكز قائمة وليس زخم بيع جديد")
                }
                else -> {
                    val delta = (price15m * 6.0).toInt().coerceIn(-12, 12)
                    score += delta
                    reasons.add("تغير OI هادئ (${fmt(oiChange)}%) ضمن النطاق الاعتيادي")
                }
            }
        } else if (!isSpotMirror) {
            val fallbackDelta = (price15m * 5.0).toInt().coerceIn(-15, 15)
            score += fallbackDelta
            reasons.add("بيانات OI غير متاحة حالياً (الاعتماد على تغير السعر ${fmt(price15m)}% والحجم)")
        } else {
            val spotDelta = (price15m * 4.0).toInt().coerceIn(-12, 12)
            score += spotDelta
        }

        // 2. Extreme Funding Rate + Crowded Accounts Ratio (Futures only)
        if (!isSpotMirror) {
            val isCrowdedLong = longRatioPct != null && longRatioPct >= settings.crowdedLongThresholdPct
            val isCrowdedShort = longRatioPct != null && (100.0 - longRatioPct) >= settings.crowdedLongThresholdPct

            if (fundingPct >= settings.highFundingThresholdPct &&
                (isCrowdedLong || (longRatioPct == null && fundingPct >= settings.highFundingThresholdPct * 1.5))
            ) {
                isCrowdedReversalWarning = true
                score -= 45
                val longDesc = longRatioPct?.let { "${it.toInt()}%" } ?: "مرتفع"
                reasons.add("تمويل مرتفع جداً (+${fmt(fundingPct)}%) + ازدحام Long ($longDesc) — تحذير من انعكاس")
            } else if (fundingPct <= -settings.highFundingThresholdPct &&
                (isCrowdedShort || (longRatioPct == null && fundingPct <= -settings.highFundingThresholdPct * 1.5))
            ) {
                isCrowdedReversalWarning = true
                score += 45
                val shortDesc = longRatioPct?.let { "${(100.0 - it).toInt()}%" } ?: "مرتفع"
                reasons.add("تمويل سلبي حاد (${fmt(fundingPct)}%) + ازدحام Short ($shortDesc) — تحذير من ارتداد عنيف")
            }
        }

        // 3. Microstructure: Order Book Imbalance, Top-20% Whale Positions, Taker Flow, Basis
        tick.orderBookImbalancePct?.let { imb ->
            when {
                imb >= 14.0 -> {
                    score += 10
                    reasons.add("دفتر الأوامر مائل للطلب (+${fmt(imb)}%) — دعم شرائي فوري")
                }
                imb <= -14.0 -> {
                    score -= 10
                    reasons.add("دفتر الأوامر مائل للعرض (${fmt(imb)}%) — ضغط بيع فوري")
                }
            }
        }

        tick.topTraderLongAccountRatioPct?.let { topLong ->
            when {
                topLong >= 60.0 -> {
                    score += 9
                    reasons.add("تمركز كبار المتداولين Top 20% صعودياً (${fmt(topLong)}% Long)")
                }
                topLong <= 40.0 -> {
                    score -= 9
                    reasons.add("تمركز كبار المتداولين Top 20% هبوطياً (${fmt(100.0 - topLong)}% Short)")
                }
            }
        }

        tick.takerBuySellRatio?.let { ratio ->
            when {
                ratio >= 1.15 -> score += 8
                ratio <= 0.85 -> score -= 8
            }
        }

        tick.basisPercent?.let { basis ->
            if (abs(basis) >= 0.45) {
                reasons.add("فرق Futures عن Spot (Basis): ${if (basis >= 0) "+" else ""}${fmt(basis)}%")
            }
        }

        if (tick.whalePrintCount15m >= 2 && abs(tick.whaleNetBuyUsdt15m) >= 50_000.0) {
            if (tick.whaleNetBuyUsdt15m > 0) {
                score += 9
                reasons.add("صفقات حيتان حية (15د): +$${formatCompactUsdt(tick.whaleNetBuyUsdt15m)} (${tick.whalePrintCount15m} صفقة)")
            } else {
                score -= 9
                reasons.add("تصريف حيتان حي (15د): -$${formatCompactUsdt(abs(tick.whaleNetBuyUsdt15m))} (${tick.whalePrintCount15m} صفقة)")
            }
        }

        // 4. Cross-Exchange Agreement & Macro BTC.D
        tick.crossExchangeAgreementScore?.let { cross ->
            if (abs(cross) >= 25) {
                score += (cross * 0.14).toInt().coerceIn(-12, 12)
                reasons.add("توافق المنصات (Bybit & OKX): ${if (cross >= 0) "+" else ""}$cross/100")
            }
        }

        tick.dexLiquidityUsdt?.let { dexLiq ->
            if (dexLiq >= 500_000.0) {
                reasons.add("سيولة On-Chain (DEX): $${formatCompactUsdt(dexLiq)}")
            }
        }

        if (macro?.isBtcDominanceRiskyForAlts == true && !tick.symbol.startsWith("BTC")) {
            score -= 8
            reasons.add("هيمنة البيتكوين مرتفعة (${fmt(macro.btcDominancePct ?: 57.5)}%) — ضغط نسبي على العملات البديلة")
        }

        // 5. Unusual Volume vs Average without Verified News Catalyst
        if (volRatio != null && volRatio >= settings.unusualVolumeRatioThreshold && !hasVerifiedNewsCatalyst) {
            isUnusualVolumeNoNews = true
            score = when {
                score > 0 -> score - 22
                score < 0 -> score + 22
                else -> score - 15
            }
            reasons.add("حجم تداول غير عادي (${fmt(volRatio)}x المتوسط) بلا خبر موثق — موضع شك")
        } else if (volRatio != null && volRatio >= 1.4 && hasVerifiedNewsCatalyst) {
            score += if (price15m >= 0) 12 else -12
            reasons.add("حجم التداول (${fmt(volRatio)}x المتوسط) يدعم الأخبار الموثقة")
        }

        // 6. Recent Liquidations from !forceOrder@arr
        val liq = tick.recentLiquidationsUsdt
        if (liq != null && liq >= 50_000.0) {
            val buyPart = tick.buyLiquidations15mUsdt?.let { "شراء $${formatCompactUsdt(it)}" }.orEmpty()
            val sellPart = tick.sellLiquidations15mUsdt?.let { "بيع $${formatCompactUsdt(it)}" }.orEmpty()
            val breakdown = listOf(buyPart, sellPart).filter { it.isNotEmpty() }.joinToString(" / ")
            val detail = if (breakdown.isNotEmpty()) " ($breakdown)" else ""
            reasons.add("تصفيات 15د: $${formatCompactUsdt(liq)}$detail")
        }

        val finalScore = if (isSpotMirror) {
            (score * 0.55).toInt().coerceIn(-35, 35)
        } else {
            score.coerceIn(-100, 100)
        }

        return MarketConfirmation(
            symbol = tick.symbol,
            score = finalScore,
            oiChange15mPct = oiChange,
            priceChange15mPct = price15m,
            fundingRatePct = fundingPct,
            longAccountRatioPct = longRatioPct,
            volumeVsAvgRatio = volRatio,
            recentLiquidationsUsdt = liq,
            isWeakRallyOrDrop = isWeakRallyOrDrop,
            isCrowdedReversalWarning = isCrowdedReversalWarning,
            isUnusualVolumeNoNews = isUnusualVolumeNoNews,
            reasons = reasons
        )
    }

    private fun fmt(v: Double): String = String.format(Locale.US, "%.2f", v)

    private fun formatCompactUsdt(v: Double): String = when {
        v >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", v / 1_000_000.0)
        v >= 1_000.0 -> String.format(Locale.US, "%.0fK", v / 1_000.0)
        else -> String.format(Locale.US, "%.0f", v)
    }
}
