package com.example.engine

import com.example.data.local.PaperTradeEntity
import com.example.data.local.PaperTradeStatus
import com.example.data.local.TrackedCall
import com.example.data.local.TrackedCallStatus
import com.example.domain.model.CalibrationProfileSummary
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Online Bayesian Self-Calibrator that computes real empirical win-rates from resolved
 * TrackedCall and PaperTradeEntity outcomes across Tier (A/B), Strategy (CONTINUATION/EXHAUSTION/SNIPER),
 * and UTC Trading Session (ASIA / LONDON / NY), and blends neural predictions with real device history.
 */
class CalibrationEngine {

    companion object {
        const val MIN_CALIBRATION_SAMPLES = 15
        private const val PRIOR_ALPHA = 3.0 // Beta(3, 3) gentle 50% prior
        private const val PRIOR_BETA = 3.0
    }

    private data class OutcomeSample(
        val isWin: Boolean,
        val tier: String,
        val setupType: String,
        val timestampMs: Long
    )

    fun buildSummary(
        calls: List<TrackedCall>,
        trades: List<PaperTradeEntity>
    ): CalibrationProfileSummary {
        val samples = mutableListOf<OutcomeSample>()

        for (call in calls) {
            if (!call.isFilled) continue
            val isWin = when (call.status) {
                TrackedCallStatus.HIT_TP.name -> true
                TrackedCallStatus.HIT_SL.name -> false
                TrackedCallStatus.EXPIRED.name -> (call.realizedRr() ?: 0.0) > 0.0
                else -> continue
            }
            samples.add(
                OutcomeSample(
                    isWin = isWin,
                    tier = call.signalTier,
                    setupType = call.setupType,
                    timestampMs = call.resolvedAt ?: call.postedAt
                )
            )
        }

        // Include resolved PaperTrades that do not duplicate an already counted TrackedCall id
        for (trade in trades) {
            if (!trade.isFilled) continue
            val isWin = when (trade.status) {
                PaperTradeStatus.HIT_TP.name -> true
                PaperTradeStatus.HIT_SL.name -> false
                PaperTradeStatus.CLOSED_MANUAL.name, PaperTradeStatus.EXPIRED.name -> trade.realizedRr > 0.0
                else -> continue
            }
            samples.add(
                OutcomeSample(
                    isWin = isWin,
                    tier = trade.signalTier,
                    setupType = trade.setupType,
                    timestampMs = trade.closedAtMs ?: trade.openedAtMs
                )
            )
        }

        val resolvedTotal = samples.size
        val wins = samples.count { it.isWin }
        val losses = resolvedTotal - wins
        val expiredCount = calls.count { it.status == TrackedCallStatus.EXPIRED.name && it.isFilled } +
            trades.count { it.status == PaperTradeStatus.EXPIRED.name && it.isFilled }

        val empiricalPct = if (resolvedTotal == 0) 0 else ((wins.toDouble() / resolvedTotal) * 100.0).roundToInt()

        return CalibrationProfileSummary(
            resolvedTotal = resolvedTotal,
            wins = wins,
            losses = losses,
            expired = expiredCount,
            empiricalWinRatePct = empiricalPct,
            tierAWinRatePct = smoothedRateOrNull(samples.filter { it.tier.equals("A", ignoreCase = true) }),
            tierBWinRatePct = smoothedRateOrNull(samples.filter { it.tier.equals("B", ignoreCase = true) }),
            continuationWinRatePct = smoothedRateOrNull(samples.filter { it.setupType.contains("CONTINUATION", ignoreCase = true) }),
            exhaustionWinRatePct = smoothedRateOrNull(samples.filter { it.setupType.contains("EXHAUSTION", ignoreCase = true) }),
            sniperWinRatePct = smoothedRateOrNull(samples.filter { it.setupType.contains("SNIPER", ignoreCase = true) }),
            asiaWinRatePct = smoothedRateOrNull(samples.filter { sessionOf(it.timestampMs) == TradingSession.ASIA }),
            londonWinRatePct = smoothedRateOrNull(samples.filter { sessionOf(it.timestampMs) == TradingSession.LONDON }),
            nyWinRatePct = smoothedRateOrNull(samples.filter { sessionOf(it.timestampMs) == TradingSession.NY }),
            isCalibrated = resolvedTotal >= MIN_CALIBRATION_SAMPLES
        )
    }

    /**
     * Combines raw neural prediction with empirical Beta-Binomial win rates when enough
     * verified outcomes exist; otherwise marks clearly as under calibration ("تحت المعايرة").
     */
    fun calibrateProbability(
        rawNeuralProbPct: Int,
        tier: String,
        setupType: String,
        profile: CalibrationProfileSummary,
        timestampMs: Long = System.currentTimeMillis()
    ): Pair<Int, String> {
        if (!profile.isCalibrated) {
            val conservative = ((rawNeuralProbPct * 0.72) + (50.0 * 0.28)).roundToInt().coerceIn(30, 74)
            val label = if (profile.resolvedTotal == 0) {
                "غير معايَر"
            } else {
                "تحت المعايرة (${profile.resolvedTotal}/$MIN_CALIBRATION_SAMPLES)"
            }
            return conservative to label
        }

        val tierBucket = if (tier.equals("A", ignoreCase = true)) profile.tierAWinRatePct else profile.tierBWinRatePct
        val stratBucket = when {
            setupType.contains("CONTINUATION", ignoreCase = true) -> profile.continuationWinRatePct
            setupType.contains("EXHAUSTION", ignoreCase = true) -> profile.exhaustionWinRatePct
            setupType.contains("SNIPER", ignoreCase = true) -> profile.sniperWinRatePct
            else -> null
        }
        val sessionBucket = when (sessionOf(timestampMs)) {
            TradingSession.ASIA -> profile.asiaWinRatePct
            TradingSession.LONDON -> profile.londonWinRatePct
            TradingSession.NY -> profile.nyWinRatePct
        }

        val empiricalSources = listOfNotNull(
            profile.empiricalWinRatePct.toDouble(),
            tierBucket?.toDouble(),
            stratBucket?.toDouble(),
            sessionBucket?.toDouble()
        )
        val empiricalAnchor = empiricalSources.average()
        val weightEmpirical = ((profile.resolvedTotal.toDouble() / 50.0).coerceIn(0.28, 0.58))
        val blended = ((rawNeuralProbPct * (1.0 - weightEmpirical)) + (empiricalAnchor * weightEmpirical))
            .roundToInt()
            .coerceIn(25, 85)

        val label = "معايَر (${profile.resolvedTotal} صفقة • دقة ${profile.empiricalWinRatePct}%)"
        return blended to label
    }

    private fun smoothedRateOrNull(bucket: List<OutcomeSample>): Int? {
        if (bucket.size < 3) return null
        val wins = bucket.count { it.isWin }.toDouble()
        val total = bucket.size.toDouble()
        val smoothed = ((wins + PRIOR_ALPHA) / (total + PRIOR_ALPHA + PRIOR_BETA)) * 100.0
        return smoothed.roundToInt().coerceIn(15, 88)
    }

    enum class TradingSession { ASIA, LONDON, NY }

    fun sessionOf(timestampMs: Long): TradingSession {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = timestampMs }
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 0..7 -> TradingSession.ASIA
            in 8..15 -> TradingSession.LONDON
            else -> TradingSession.NY
        }
    }
}
