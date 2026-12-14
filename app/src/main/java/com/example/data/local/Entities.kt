package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlin.math.abs

@Entity(
    tableName = "social_posts",
    indices = [
        Index(value = ["createdAtMs"]),
        Index(value = ["extractedSymbol", "createdAtMs"]),
        Index(value = ["isDuplicateOrSpam"])
    ]
)
data class SocialPostEntity(
    @PrimaryKey val id: String,
    val authorHandle: String,
    val authorDisplayName: String,
    val authorFollowers: Int,
    val isVerifiedCreator: Boolean,
    val authorAccountAgeDays: Int = 180,
    val rawText: String,
    val detectedLanguage: String, // "ar", "en", "mixed"
    val extractedSymbol: String, // e.g. "SOLUSDT"
    val sentiment: String, // "BULLISH", "BEARISH", "NEUTRAL"
    val sentimentConfidence: Double,
    val extractedEntryPrice: Double? = null,
    val extractedTargetPrice: Double?,
    val extractedStopPrice: Double?,
    val extractedTimeframe: String?,
    val isDuplicateOrSpam: Boolean,
    val duplicateClusterId: String?,
    val sourceLabel: String, // Human-readable label
    val sourceId: String = "DEMO", // SourceId.name
    val postUrl: String? = null,
    val engagementCount: Int = 0,
    val isTrendingOnly: Boolean = false,
    val initialTrustWeight: Double = 0.45,
    val createdAtMs: Long
)

@Entity(
    tableName = "trade_signals",
    indices = [
        Index(value = ["createdAtMs"]),
        Index(value = ["symbol", "createdAtMs"]),
        Index(value = ["status"])
    ]
)
data class TradeSignalEntity(
    @PrimaryKey val id: String,
    val symbol: String,
    val displayPair: String,
    val side: String, // "LONG" or "SHORT"
    val status: String, // SignalStatus.name
    val entryPrice: Double,
    val stopLoss: Double,
    val tp1: Double,
    val tp2: Double,
    val tp3: Double,
    val suggestedLeverage: Int,
    val maxBinanceLeverage: Int,
    val positionSizeUsdt: Double,
    val riskAmountUsdt: Double,
    val riskRewardRatio: Double,
    val supportingCount: Int,
    val opposingCount: Int,
    val socialMomentumPct: Int,
    val confidenceScore: Int, // 0..100
    val marketConfirmationScore: Int = 0, // -100..+100
    val confirmationReasonsJoined: String = "", // separated by "||"
    val suspicionScore: Int = 0, // 0..100
    val suspicionReasonsJoined: String = "", // separated by "||"
    val coinBriefSummary: String? = null,
    val coinBriefSentiment: String? = null, // "BULL", "BEAR", "MIXED"
    val coinBriefHypeRisk: Int? = null,
    val coinBriefIsLocal: Boolean = false,
    val coinBriefArgsForJoined: String = "",
    val coinBriefArgsAgainstJoined: String = "",
    val coinBriefClaimsJoined: String = "",
    val coinBriefCatalystsJoined: String = "",
    val reasonsJoined: String, // separated by "||"
    val rejectionReason: String?,
    val deepSummary: String?,
    val tradeHorizon: String = "INTRADAY",
    val dataSource: String = "FUTURES_LIVE",
    val signalTier: String = "B",
    val liquidationDistancePct: Double = 0.0,
    val source: String = "SCANNER",
    val createdAtMs: Long
)

@Entity(
    tableName = "TrackedCall",
    indices = [
        Index(value = ["status", "postedAt"]),
        Index(value = ["symbol", "postedAt"]),
        Index(value = ["creatorId"])
    ]
)
data class TrackedCall(
    @PrimaryKey val id: String,
    val creatorId: String,
    val symbol: String,
    val direction: String, // "LONG" or "SHORT"
    val entryPrice: Double,
    val tp: Double,
    val sl: Double,
    val postedAt: Long,
    val expiresAt: Long = postedAt + 24L * 60L * 60L * 1000L,
    val status: String = TrackedCallStatus.OPEN.name, // OPEN / HIT_TP / HIT_SL / EXPIRED
    val resolvedAt: Long? = null,
    val resolvedPrice: Double? = null,
    val source: String = "SCANNER",
    val orderType: String = "MARKET", // MARKET / LIMIT
    val isFilled: Boolean = true,
    val filledAtMs: Long? = null,
    val invalidationPrice: Double? = null,
    val setupType: String = "SCANNER",
    val signalTier: String = "B"
) {
    fun realizedRr(): Double? {
        val risk = abs(entryPrice - sl)
        if (risk <= 0.0) return null
        return when (status) {
            TrackedCallStatus.HIT_TP.name -> abs(tp - entryPrice) / risk
            TrackedCallStatus.HIT_SL.name -> -1.0
            TrackedCallStatus.INVALIDATED.name -> null
            TrackedCallStatus.EXPIRED.name -> {
                if (!isFilled) return null
                val close = resolvedPrice ?: return 0.0
                val sign = if (direction == "LONG") 1.0 else -1.0
                ((close - entryPrice) * sign) / risk
            }
            else -> null
        }
    }
}

enum class TrackedCallStatus(val labelAr: String) {
    OPEN("مفتوحة"),
    HIT_TP("تحقق الهدف"),
    HIT_SL("ضرب الوقف"),
    EXPIRED("منتهية (24h)"),
    INVALIDATED("ملغاة قبل الدخول")
}

@Entity(tableName = "creator_profiles")
data class CreatorEntity(
    @PrimaryKey val handle: String,
    val displayName: String,
    val followers: Int,
    val isVerified: Boolean,
    val totalCalls: Int,
    val correctCalls: Int,
    val wrongCalls: Int,
    val pendingCalls: Int,
    val expiredCalls: Int = 0,
    val avgRealizedRr: Double = 0.0,
    val avgConfidence: Double,
    val primaryBias: String, // "BULLISH", "BEARISH", "BALANCED"
    val spamFlags: Int,
    val lastActiveMs: Long
) {
    val resolvedHitMissCount: Int
        get() = correctCalls + wrongCalls

    val totalVerifiedCount: Int
        get() = correctCalls + wrongCalls + expiredCalls

    val accuracyPercent: Int
        get() {
            val resolved = correctCalls + wrongCalls
            return if (resolved == 0) 0 else ((correctCalls.toDouble() / resolved) * 100).toInt()
        }

    val isSmallSample: Boolean
        get() = totalVerifiedCount < 10

    /**
     * Bayesian smoothed credibility weight: (hits + 2) / (total + 4).
     * Brand-new accounts with 0 resolved calls start at a conservative low weight (0.30).
     */
    val bayesianWeight: Double
        get() {
            val total = correctCalls + wrongCalls
            return if (total == 0) 0.30 else (correctCalls + 2.0) / (total + 4.0)
        }
}

@Entity(
    tableName = "SuspicionEvent",
    indices = [
        Index(value = ["detectedAtMs"]),
        Index(value = ["symbol", "detectedAtMs"])
    ]
)
data class SuspicionEvent(
    @PrimaryKey val id: String,
    val symbol: String,
    val displayPair: String,
    val suspicionScore: Int,
    val thresholdUsed: Int,
    val reasonsJoined: String, // separated by "||"
    val samplePostCount: Int,
    val newAccountsPercent: Int,
    val detectedAtMs: Long
)

enum class PaperTradeStatus(val labelAr: String, val labelEn: String) {
    OPEN("مفتوحة", "Open"),
    HIT_TP("تحقق الهدف", "Hit TP"),
    HIT_SL("ضرب الوقف", "Hit SL"),
    CLOSED_MANUAL("أُغلقت يدوياً", "Closed Manually"),
    EXPIRED("منتهية", "Expired"),
    INVALIDATED("ملغاة قبل الدخول", "Invalidated")
}

@Entity(
    tableName = "PaperTrade",
    indices = [
        Index(value = ["status", "openedAtMs"]),
        Index(value = ["symbol", "openedAtMs"])
    ]
)
data class PaperTradeEntity(
    @PrimaryKey val id: String,
    val signalId: String,
    val symbol: String,
    val displayPair: String,
    val side: String, // "LONG" or "SHORT"
    val entryPrice: Double,
    val tp: Double,
    val sl: Double,
    val leverage: Int,
    val sizeUsdt: Double,
    val riskAmountUsdt: Double,
    val status: String = PaperTradeStatus.OPEN.name,
    val openedAtMs: Long,
    val expiresAtMs: Long = openedAtMs + 48L * 60L * 60L * 1000L,
    val closedAtMs: Long? = null,
    val closePrice: Double? = null,
    val realizedPnlUsdt: Double = 0.0,
    val realizedRr: Double = 0.0,
    val orderType: String = "MARKET", // MARKET / LIMIT
    val isFilled: Boolean = true,
    val filledAtMs: Long? = null,
    val invalidationPrice: Double? = null,
    val breakevenReached: Boolean = false,
    val tp2: Double? = null,
    val setupType: String = "SCANNER",
    val signalTier: String = "B",
    val partialTp1Hit: Boolean = false,
    val effectiveSl: Double? = null
)

@Entity(
    tableName = "ScanRun",
    indices = [
        Index(value = ["startedAtMs"]),
        Index(value = ["status"])
    ]
)
data class ScanRunEntity(
    @PrimaryKey val id: String,
    val startedAtMs: Long,
    val finishedAtMs: Long? = null,
    val totalCandidates: Int,
    val analyzedCount: Int = 0,
    val acceptedCount: Int = 0,
    val status: String // RUNNING / STOPPED / COMPLETED / ERROR
)

@Entity(
    tableName = "MoverResult",
    indices = [
        Index(value = ["runId", "status"]),
        Index(value = ["symbol", "updatedAtMs"])
    ]
)
data class MoverResultEntity(
    @PrimaryKey val id: String, // "${runId}_${symbol}"
    val runId: String,
    val symbol: String,
    val displayPair: String,
    val isGainer: Boolean,
    val status: String, // QUEUED / ANALYZING / DONE / REJECTED / ERROR
    val move24hPct: Double,
    val absMove24hPct: Double,
    val quoteVolume24hUsdt: Double,
    val lastPrice: Double,
    val classification: String = "", // CONTINUATION / EXHAUSTION / UNCLEAR
    val setupSide: String? = null, // LONG / SHORT
    val qualityScore: Int = 0,
    val rejectionReason: String? = null,
    val detailJson: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "DailyCandleCache")
data class DailyCandleCacheEntity(
    @PrimaryKey val symbol: String,
    val fetchedAtMs: Long,
    val candlesJson: String
)

