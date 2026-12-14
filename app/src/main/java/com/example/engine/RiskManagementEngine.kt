package com.example.engine

import com.example.data.local.TradeSignalEntity
import com.example.domain.model.BriefSentiment
import com.example.domain.model.MarketDataSource
import com.example.domain.model.MarketTick
import com.example.domain.model.MomentumCandidate
import com.example.domain.model.RiskEvaluation
import com.example.domain.model.RiskSettings
import com.example.domain.model.SentimentDirection
import com.example.domain.model.SignalSide
import com.example.domain.model.SignalStatus
import com.example.domain.model.TradeHorizon
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.round

class RiskManagementEngine(
    private val marketConfirmationEngine: MarketConfirmationEngine = MarketConfirmationEngine()
) {

    fun buildSignal(
        candidate: MomentumCandidate,
        tick: MarketTick,
        settings: RiskSettings,
        nowMs: Long = System.currentTimeMillis()
    ): TradeSignalEntity {
        val side = when (candidate.direction) {
            SentimentDirection.BEARISH -> SignalSide.SHORT
            else -> SignalSide.LONG
        }

        val horizon = settings.tradeHorizon
        val entry = tick.lastPrice
        val stopAtrPct = tick.atrForStop(horizon)
        val minStopFromSpread = maxOf(tick.spreadPercent * 3.0, 0.15)
        val maxStopPct = settings.maxStopDistancePct.coerceAtLeast(maxOf(minStopFromSpread, 1.0))

        // Horizon-based ATR stop distance, bounded below by 3x spread and above by configurable maxStopDistancePct
        val stopDistancePct = if (stopAtrPct != null && stopAtrPct > 0.0) {
            (horizon.atrMultiplier * stopAtrPct).coerceIn(minStopFromSpread, maxStopPct)
        } else {
            // Safe placeholder only for numeric display; evaluateRisk rejects when real ATR is absent
            minOf(2.0, maxStopPct)
        }
        val stopRatio = stopDistancePct / 100.0

        val stopLoss = if (side == SignalSide.LONG) {
            roundPrice(entry * (1.0 - stopRatio), entry)
        } else {
            roundPrice(entry * (1.0 + stopRatio), entry)
        }

        // Take profit levels based on Risk-Reward multiples
        val tp1Ratio = stopRatio * 1.9
        val tp2Ratio = stopRatio * 3.1
        val tp3Ratio = stopRatio * 4.5

        val tp1 = if (side == SignalSide.LONG) roundPrice(entry * (1.0 + tp1Ratio), entry)
        else roundPrice(entry * (1.0 - tp1Ratio), entry)
        val tp2 = if (side == SignalSide.LONG) roundPrice(entry * (1.0 + tp2Ratio), entry)
        else roundPrice(entry * (1.0 - tp2Ratio), entry)
        val tp3 = if (side == SignalSide.LONG) roundPrice(entry * (1.0 + tp3Ratio), entry)
        else roundPrice(entry * (1.0 - tp3Ratio), entry)

        val confirmation = candidate.futuresConfirmation
            ?: marketConfirmationEngine.evaluate(tick = tick, settings = settings)

        val evaluation = evaluateRisk(
            candidate = candidate.copy(futuresConfirmation = confirmation),
            tick = tick,
            entry = entry,
            stopLoss = stopLoss,
            tp1 = tp1,
            settings = settings
        )

        val coord = candidate.coordinationReport
        val brief = candidate.coinBrief
        val briefOpposes = (side == SignalSide.LONG && brief?.sentiment == BriefSentiment.BEAR) ||
            (side == SignalSide.SHORT && brief?.sentiment == BriefSentiment.BULL)
        val briefPenalty = (if (briefOpposes) 25.0 else 0.0) +
            (if (brief != null && brief.hypeRisk > 75) 20.0 else 0.0)
        val briefBonus = if (brief != null && !briefOpposes && brief.hypeRisk <= 55 &&
            ((side == SignalSide.LONG && brief.sentiment == BriefSentiment.BULL) ||
                (side == SignalSide.SHORT && brief.sentiment == BriefSentiment.BEAR))
        ) 6.0 else 0.0
        val spotPenalty = if (tick.dataSource == MarketDataSource.SPOT_MIRROR) 12.0 else 0.0

        val confidenceScore = (
            candidate.weightedScore * 0.60 +
                (if (evaluation.isApproved) 25.0 else 5.0) +
                (candidate.marketConfirmation * 15.0) -
                (if (coord?.isSuspicious == true) 25.0 else 0.0) -
                briefPenalty -
                spotPenalty +
                briefBonus
            ).toInt().coerceIn(15, 95)

        val signalTier = computeSignalTier(
            isApproved = evaluation.isApproved,
            confidenceScore = confidenceScore,
            riskReward = evaluation.riskRewardRatio,
            dataSource = tick.dataSource,
            isSuspicious = coord?.isSuspicious == true
        )

        val reasons = buildList {
            addAll(candidate.topReasons)
            if (tick.dataSource == MarketDataSource.SPOT_MIRROR) {
                add("بيانات Spot فقط (بلا OI/تمويل) — الفئة $signalTier ولا تصدر توصيات من فئة A")
            }
            if (evaluation.isApproved) {
                add("وقف ${horizon.stopTimeframe}: ${formatNum(horizon.atrMultiplier)}×ATR (${formatNum(evaluation.stopDistancePercent)}%) • التصفية ~${formatNum(evaluation.liquidationDistancePct)}%")
                add("نسبة العائد للمخاطرة ${formatNum(evaluation.riskRewardRatio)}x ضمن حدود الأمان")
                add("سيولة Binance جيدة (Spread ${formatNum(tick.spreadPercent)}%)")
            } else {
                add("تنبيه المخاطر: ${evaluation.rejectionReason}")
            }
        }

        val status = if (evaluation.isApproved) SignalStatus.PENDING else SignalStatus.REJECTED_RISK

        return TradeSignalEntity(
            id = "sig_${candidate.symbol}_${nowMs / 60_000L}",
            symbol = candidate.symbol,
            displayPair = candidate.displayPair,
            side = side.label,
            status = status.name,
            entryPrice = roundPrice(entry, entry),
            stopLoss = stopLoss,
            tp1 = tp1,
            tp2 = tp2,
            tp3 = tp3,
            suggestedLeverage = evaluation.recommendedLeverage,
            maxBinanceLeverage = evaluation.maxAllowedLeverage,
            positionSizeUsdt = evaluation.positionSizeUsdt,
            riskAmountUsdt = evaluation.riskAmountUsdt,
            riskRewardRatio = evaluation.riskRewardRatio,
            supportingCount = if (side == SignalSide.LONG) candidate.bullishCount else candidate.bearishCount,
            opposingCount = if (side == SignalSide.LONG) candidate.bearishCount else candidate.bullishCount,
            socialMomentumPct = candidate.momentumChangePct,
            confidenceScore = confidenceScore,
            marketConfirmationScore = confirmation.score,
            confirmationReasonsJoined = confirmation.reasons.joinToString("||"),
            suspicionScore = coord?.suspicionScore ?: 0,
            suspicionReasonsJoined = coord?.reasons?.joinToString("||").orEmpty(),
            coinBriefSummary = brief?.summaryAr,
            coinBriefSentiment = brief?.sentiment?.wire,
            coinBriefHypeRisk = brief?.hypeRisk,
            coinBriefIsLocal = brief?.isLocalFallback ?: false,
            coinBriefArgsForJoined = brief?.keyArgumentsFor?.joinToString("||").orEmpty(),
            coinBriefArgsAgainstJoined = brief?.keyArgumentsAgainst?.joinToString("||").orEmpty(),
            coinBriefClaimsJoined = brief?.claimsUnverified?.joinToString("||").orEmpty(),
            coinBriefCatalystsJoined = brief?.catalysts?.joinToString("||").orEmpty(),
            reasonsJoined = reasons.joinToString("||"),
            rejectionReason = evaluation.rejectionReason,
            deepSummary = null,
            tradeHorizon = horizon.name,
            dataSource = tick.dataSource.name,
            signalTier = signalTier,
            liquidationDistancePct = evaluation.liquidationDistancePct,
            createdAtMs = nowMs
        )
    }

    fun evaluateRisk(
        candidate: MomentumCandidate,
        tick: MarketTick,
        entry: Double,
        stopLoss: Double,
        tp1: Double,
        settings: RiskSettings,
        leverageOverride: Int? = null
    ): RiskEvaluation {
        val horizon = settings.tradeHorizon
        val stopDistPct = if (entry > 0) (abs(entry - stopLoss) / entry) * 100.0 else 2.0
        val rewardDistPct = if (entry > 0) (abs(tp1 - entry) / entry) * 100.0 else 3.0
        val rr = if (stopDistPct > 0.01) rewardDistPct / stopDistPct else 0.0

        val riskAmount = settings.accountCapitalUsdt * (settings.riskPercentPerTrade / 100.0)
        val rawPositionSize = if (stopDistPct > 0.01) riskAmount / (stopDistPct / 100.0) else riskAmount

        val binanceTierCap = when {
            tick.quoteVolume24hUsdt >= 500_000_000.0 -> 20
            tick.quoteVolume24hUsdt >= 100_000_000.0 -> 10
            else -> 5
        }
        val effectiveCap = minOf(settings.maxLeverageCap, binanceTierCap)

        // Leverage threshold measured against the LONGEST timeframe ATR% of the active TradeHorizon
        val levAtrPct = tick.atrForLeverage(horizon)
        val volatilityBasedLev = when {
            levAtrPct == null || levAtrPct <= 0.0 -> 1
            levAtrPct <= 1.5 -> 5
            levAtrPct <= 2.6 -> 3
            levAtrPct <= 4.0 -> 2
            else -> 1
        }
        val recommendedLev = (leverageOverride ?: volatilityBasedLev).coerceIn(1, effectiveCap.coerceAtLeast(1))
        val liqDistPct = estimateLiquidationDistancePct(recommendedLev)

        val maxCapPosition = settings.accountCapitalUsdt * recommendedLev * 0.85
        val finalPositionSize = minOf(rawPositionSize, maxCapPosition)

        val side = if (candidate.direction == SentimentDirection.BEARISH) SignalSide.SHORT else SignalSide.LONG
        val coord = candidate.coordinationReport
        val isCoordinatedSuspicious = coord != null && coord.suspicionScore > settings.suspicionThreshold
        val confirmation = candidate.futuresConfirmation
            ?: marketConfirmationEngine.evaluate(tick = tick, settings = settings)
        val oppThresh = settings.strongConfirmationOppositionThreshold.coerceAtLeast(10)
        val stronglyOpposesLong = side == SignalSide.LONG && confirmation.score <= -oppThresh
        val stronglyOpposesShort = side == SignalSide.SHORT && confirmation.score >= oppThresh
        val brief = candidate.coinBrief
        val briefOpposesLong = side == SignalSide.LONG && brief?.sentiment == BriefSentiment.BEAR
        val briefOpposesShort = side == SignalSide.SHORT && brief?.sentiment == BriefSentiment.BULL
        val highHypeRisk = brief != null && brief.hypeRisk > 75

        val missingAtr = tick.atrForStop(horizon) == null && tick.atrPercent <= 0.0
        val maxAllowedStop = settings.maxStopDistancePct.coerceAtLeast(1.0)
        val liquidationTooClose = liqDistPct < (stopDistPct * 3.0)

        val rejection = when {
            missingAtr ->
                "بيانات ATR الحقيقية لإطار ${horizon.stopTimeframe} غير متوفرة حالياً"
            isCoordinatedSuspicious && side == SignalSide.LONG ->
                "رفض أمني: حملة مشبوهة (اشتباه ${coord!!.suspicionScore}/100) — ${coord.reasons.firstOrNull() ?: "نشاط ترويجي منسق"}"
            candidate.direction == SentimentDirection.CONFLICTED ->
                "الآراء متعارضة بشدة (${candidate.bullishCount} صعود vs ${candidate.bearishCount} هبوط) — بانتظار تأكيد"
            candidate.direction == SentimentDirection.NEUTRAL ->
                "لا يوجد اتجاه واضح حالياً"
            stronglyOpposesLong ->
                "تأكيد السوق يعاكس LONG بقوة (الدرجة ${confirmation.score}) — ${confirmation.reasons.firstOrNull().orEmpty()}"
            stronglyOpposesShort ->
                "تأكيد السوق يعاكس SHORT بقوة (الدرجة +${confirmation.score}) — ${confirmation.reasons.firstOrNull().orEmpty()}"
            briefOpposesLong ->
                "تعارض تحليل AI (CoinBrief BEAR، ضجيج ${brief!!.hypeRisk}/100) يعارض LONG — ${brief.summaryAr}"
            briefOpposesShort ->
                "تعارض تحليل AI (CoinBrief BULL، ضجيج ${brief!!.hypeRisk}/100) يعارض SHORT — ${brief.summaryAr}"
            highHypeRisk ->
                "مخاطرة ضجيج وتضليل مرتفعة (${brief!!.hypeRisk}/100 > 75) في ملخص AI — رُفضت التوصية حفاظاً على رأس المال"
            tick.spreadPercent > 0.25 ->
                "فارق السعر (Spread) مرتفع (${formatNum(tick.spreadPercent)}%) — سيولة غير كافية"
            tick.quoteVolume24hUsdt in 1.0..15_000_000.0 ->
                "حجم التداول 24 ساعة أقل من الحد الآمن ($15M)"
            stopDistPct > maxAllowedStop + 0.01 ->
                "تقلب سعري مفرط يجعل مسافة وقف الخسارة (${formatNum(stopDistPct)}%) أكبر من الحد (${formatNum(maxAllowedStop)}%)"
            liquidationTooClose ->
                "رفض أمان الرافعة: مسافة التصفية (${formatNum(liqDistPct)}%) أقل من 3× مسافة الوقف (${formatNum(stopDistPct * 3.0)}%)"
            rr < settings.minRiskReward ->
                "نسبة العائد للمخاطرة (${formatNum(rr)}) أقل من الحد الأدنى (${settings.minRiskReward})"
            else -> null
        }

        val displayAtr = levAtrPct ?: tick.atrForStop(horizon) ?: tick.atrPercent
        val volLabel = when {
            displayAtr < 1.8 -> "تقلب منخفض (${horizon.leverageTimeframe})"
            displayAtr < 3.2 -> "تقلب متوسط (${horizon.leverageTimeframe})"
            else -> "تقلب مرتفع (${horizon.leverageTimeframe})"
        }
        val liqLabel = when {
            tick.quoteVolume24hUsdt >= 300_000_000.0 -> "سيولة عالية جداً"
            tick.quoteVolume24hUsdt >= 50_000_000.0 -> "سيولة جيدة"
            else -> "سيولة محدودة"
        }
        val tier = computeSignalTier(
            isApproved = rejection == null,
            confidenceScore = candidate.weightedScore.toInt(),
            riskReward = rr,
            dataSource = tick.dataSource,
            isSuspicious = isCoordinatedSuspicious
        )

        return RiskEvaluation(
            isApproved = rejection == null,
            rejectionReason = rejection,
            recommendedLeverage = recommendedLev,
            maxAllowedLeverage = binanceTierCap,
            riskAmountUsdt = floor(riskAmount * 100.0) / 100.0,
            positionSizeUsdt = floor(finalPositionSize * 100.0) / 100.0,
            stopDistancePercent = stopDistPct,
            riskRewardRatio = rr,
            volatilityLabel = volLabel,
            liquidityLabel = liqLabel,
            liquidationDistancePct = liqDistPct,
            stopTimeframeLabel = horizon.stopTimeframe,
            horizon = horizon,
            signalTier = tier
        )
    }

    fun computeSignalTier(
        isApproved: Boolean,
        confidenceScore: Int,
        riskReward: Double,
        dataSource: MarketDataSource,
        isSuspicious: Boolean
    ): String {
        if (!isApproved) return "C"
        if (dataSource == MarketDataSource.SPOT_MIRROR) {
            return if (confidenceScore >= 60) "B" else "C"
        }
        return when {
            !isSuspicious && confidenceScore >= 78 && riskReward >= 1.8 -> "A"
            confidenceScore >= 55 -> "B"
            else -> "C"
        }
    }

    /**
     * Approximate Binance isolated liquidation distance % for USD-M perpetuals:
     * (1 / leverage - maintenanceMarginRate) * 100
     */
    fun estimateLiquidationDistancePct(
        leverage: Int,
        maintenanceMarginRate: Double = 0.004
    ): Double {
        val lev = leverage.coerceAtLeast(1)
        return ((1.0 / lev.toDouble()) - maintenanceMarginRate).coerceAtLeast(0.0) * 100.0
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

    private fun formatNum(value: Double): String =
        String.format(Locale.US, "%.2f", value)
}
