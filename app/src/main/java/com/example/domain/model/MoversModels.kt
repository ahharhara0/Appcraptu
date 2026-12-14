package com.example.domain.model

enum class MoverDirectionFilter(val labelAr: String) {
    BOTH("الاثنان"),
    GAINERS_ONLY("الصاعدة فقط"),
    LOSERS_ONLY("الهابطة فقط")
}

enum class ScanRunStatus(val labelAr: String) {
    RUNNING("جاري المسح"),
    STOPPED("متوقف"),
    COMPLETED("مكتمل"),
    ERROR("خطأ")
}

enum class MoverStatus(val labelAr: String) {
    QUEUED("في الانتظار"),
    ANALYZING("جاري التحليل"),
    DONE("مقبولة"),
    REJECTED("مرفوضة"),
    ERROR("تعذر التحليل")
}

enum class MoveShapeType(val labelAr: String) {
    SINGLE_SPIKE("قفزة واحدة"),
    STEPWISE("حركة درجية متدرجة")
}

enum class MoverClassification(val labelAr: String) {
    CONTINUATION("استمرار الاتجاه"),
    EXHAUSTION("تشبّع واحتمال ارتداد"),
    UNCLEAR("غير واضح")
}

enum class TimeframeTrend(val labelAr: String) {
    UP("صاعد"),
    DOWN("هابط"),
    SIDEWAYS("عرضي")
}

enum class DivergenceType(val labelAr: String) {
    NONE("لا يوجد"),
    BULLISH_DIVERGENCE("تباعد إيجابي (RSI/حجم)"),
    BEARISH_DIVERGENCE("تباعد سلبي (RSI/حجم)"),
    LOW_VOLUME_EXHAUSTION("ضعف زخم الحجم مقابل السعر")
}

data class MoverCandidateSeed(
    val symbol: String,
    val displayPair: String,
    val lastPrice: Double,
    val priceChangePercent24h: Double,
    val quoteVolume24hUsdt: Double,
    val high24h: Double,
    val low24h: Double,
    val onboardDateMs: Long,
    val isGainer: Boolean
)

data class MoveStructureAnalysis(
    val move24hPct: Double,
    val last1hChangePct: Double,
    val last1hMoveSharePct: Double,
    val shapeType: MoveShapeType,
    val distanceFromHigh24hPct: Double,
    val distanceFromLow24hPct: Double,
    val vwapDistanceAtr: Double?,
    val ema20DistanceAtr: Double?,
    val vwapPrice: Double?,
    val ema20Price: Double?
)

data class TimeframeAnalysis(
    val timeframe: String,
    val trend: TimeframeTrend,
    val rsi14: Double?,
    val adx14: Double?,
    val atrPct: Double?,
    val ema20: Double?,
    val divergence: DivergenceType,
    val supportLevels: List<Double>,
    val resistanceLevels: List<Double>
)

data class HistoricalFollowThroughStats(
    val thresholdPct: Double,
    val evaluatedDaysCount: Int,
    val sampleCount: Int,
    val continuationCount: Int,
    val reversalCount: Int,
    val continuationPct: Double,
    val reversalPct: Double,
    val medianNextDayMovePct: Double,
    val minNextDayMovePct: Double,
    val maxNextDayMovePct: Double,
    val lowSampleWarning: Boolean
)

data class LiquidityOrderFlowSnapshot(
    val quoteVolume24hUsdt: Double,
    val spreadPercent: Double,
    val bidDepth05PctUsdt: Double,
    val askDepth05PctUsdt: Double,
    val totalDepth05PctUsdt: Double,
    val takerBuyRatioPct: Double?,
    val cvdUsdt: Double?,
    val openInterestUsdt: Double?,
    val oiChange15mPct: Double?,
    val fundingRatePct: Double?,
    val longAccountRatioPct: Double?,
    val longShortRatio: Double?,
    val liquidations15mUsdt: Double?,
    val orderBookImbalancePct: Double? = null,
    val topTraderLongPct: Double? = null,
    val takerBuySellRatio: Double? = null,
    val basisPct: Double? = null,
    val crossExchangeScore: Int? = null,
    val dexLiquidityUsdt: Double? = null,
    val spotCvdUsdt: Double? = null,
    val spotPerpDivergenceAr: String? = null,
    val spoofingDetected: Boolean = false,
    val spoofingWarningAr: String? = null,
    val hyperliquidOiUsdt: Double? = null,
    val hyperliquidFundingPct: Double? = null,
    val hyperliquidWhaleBiasPct: Double? = null,
    val btcBeta60: Double? = null,
    val btcCorrelation60: Double? = null,
    val killzoneLabelAr: String? = null,
    val volumeProfilePoc: Double? = null,
    val volumeProfileVal: Double? = null,
    val volumeProfileVah: Double? = null,
    val vwapUpper15Sigma: Double? = null,
    val vwapLower15Sigma: Double? = null,
    val nearestShortLiqPrice: Double? = null,
    val nearestLongLiqPrice: Double? = null,
    val liquidationHeatmapSummaryAr: String? = null
)

data class BtcRegimeSnapshot(
    val trend1h: TimeframeTrend,
    val trend4h: TimeframeTrend,
    val atrPct1h: Double?,
    val atrPct4h: Double?,
    val adx1h: Double?,
    val summaryAr: String,
    val btcDominancePct: Double? = null,
    val fearGreedIndex: Int? = null
)

data class MoverSocialSummary(
    val posts6h: Int,
    val posts24h: Int,
    val uniqueAuthors: Int,
    val accelerationPct: Int,
    val weightedSentiment: SentimentDirection,
    val suspicionScore: Int,
    val suspicionReasons: List<String>,
    val hasSufficientData: Boolean,
    val statusLabelAr: String,
    val coinBrief: CoinBrief? = null
)

data class MoverTradeSetup(
    val side: SignalSide,
    val isLimitPullbackOnly: Boolean,
    val entryZoneLow: Double,
    val entryZoneHigh: Double,
    val suggestedLimitPrice: Double,
    val invalidationPrice: Double,
    val invalidationConditionAr: String,
    val stopLoss: Double,
    val tp1: Double,
    val tp2: Double?,
    val tp1RiskReward: Double,
    val tp2RiskReward: Double?,
    val tp1EtaAr: String,
    val tp2EtaAr: String?,
    val suggestedLeverage: Int,
    val liquidationDistancePct: Double,
    val uncalibratedWinProbPct: Int,
    val probabilityBadgeAr: String = "غير معايَر",
    val strengths: List<String>,
    val concerns: List<String>,
    val neuralWinProbPct: Int? = null,
    val quantileForecast: QuantileForecastResult? = null
)

data class MoverAnalysisDetail(
    val symbol: String,
    val displayPair: String,
    val lastPrice: Double,
    val isGainer: Boolean,
    val status: MoverStatus,
    val classification: MoverClassification,
    val classificationReasons: List<String>,
    val rejectionReason: String?,
    val qualityScore: Int,
    val moveStructure: MoveStructureAnalysis,
    val timeframes: List<TimeframeAnalysis>,
    val dailyHistory: HistoricalFollowThroughStats,
    val liquidityFlow: LiquidityOrderFlowSnapshot,
    val btcRegime: BtcRegimeSnapshot,
    val socialSummary: MoverSocialSummary,
    val tradeSetup: MoverTradeSetup?,
    val analyzedAtMs: Long,
    val backtestSummary: SniperBacktestSummary? = null
)
