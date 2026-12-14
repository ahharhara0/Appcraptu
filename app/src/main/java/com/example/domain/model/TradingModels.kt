package com.example.domain.model

enum class SentimentDirection(val labelAr: String, val labelEn: String) {
    BULLISH("صعودي", "Bullish"),
    BEARISH("هبوطي", "Bearish"),
    CONFLICTED("متعارض", "Conflicted"),
    NEUTRAL("محايد", "Neutral")
}

enum class SignalSide(val label: String) {
    LONG("LONG"),
    SHORT("SHORT")
}

enum class SignalStatus(val labelAr: String) {
    PENDING("جاهزة للتنفيذ"),
    ACTIVE_MANUAL("منفذة يدوياً"),
    TP1_HIT("تحقق الهدف الأول"),
    CLOSED_PROFIT("مغلقة بربح"),
    CLOSED_LOSS("ضربت الوقف"),
    REJECTED_RISK("مرفوضة أمنياً")
}

enum class FeedSourceMode(val labelAr: String) {
    DEMO_STREAM("تدفق تجريبي (Demo)"),
    EXTERNAL_JSON("مصدر JSON خارجي"),
    IMPORTED_FILE("ملف مستورد / لصق يدوي")
}

enum class MarketDataSource(val labelAr: String, val labelEn: String) {
    FUTURES_LIVE("Binance Futures Live", "Futures Live"),
    SPOT_MIRROR("بيانات Spot (بلا OI/تمويل)", "Spot Mirror (No OI/Funding)")
}

enum class TradeHorizon(
    val labelAr: String,
    val shortLabelAr: String,
    val expiryHours: Int,
    val timeframes: List<String>,
    val stopTimeframe: String,
    val leverageTimeframe: String,
    val atrMultiplier: Double
) {
    SCALP(
        labelAr = "سكالبينج (2س • 1د/5د/15د)",
        shortLabelAr = "SCALP 2س",
        expiryHours = 2,
        timeframes = listOf("1m", "5m", "15m"),
        stopTimeframe = "5m",
        leverageTimeframe = "15m",
        atrMultiplier = 1.2
    ),
    INTRADAY(
        labelAr = "تداول يومي (24س • 5د/15د/1س)",
        shortLabelAr = "INTRADAY 24س",
        expiryHours = 24,
        timeframes = listOf("5m", "15m", "1h"),
        stopTimeframe = "1h",
        leverageTimeframe = "1h",
        atrMultiplier = 1.5
    ),
    SHORT_SWING(
        labelAr = "تداول قصير (48س • 15د/1س/4س)",
        shortLabelAr = "SWING 48س",
        expiryHours = 48,
        timeframes = listOf("15m", "1h", "4h"),
        stopTimeframe = "4h",
        leverageTimeframe = "4h",
        atrMultiplier = 1.5
    );

    val expiryMs: Long
        get() = expiryHours.toLong() * 60L * 60L * 1000L
}

data class MarketTick(
    val symbol: String, // e.g. "SOLUSDT"
    val displayPair: String, // e.g. "SOL/USDT"
    val lastPrice: Double,
    val priceChangePercent24h: Double,
    val quoteVolume24hUsdt: Double,
    val fundingRate: Double = 0.0,
    val markPrice: Double = lastPrice,
    val high24h: Double = lastPrice,
    val low24h: Double = lastPrice,
    val spreadPercent: Double = 0.04,
    val atrPercent: Double = 0.0,
    val atrPct5m: Double? = null,
    val atrPct15m: Double? = null,
    val atrPct1h: Double? = null,
    val atrPct4h: Double? = null,
    val priceChange1mPct: Double? = null,
    val priceChange5mPct: Double? = null,
    val priceChange15mPct: Double = 0.0,
    val priceChange1hPct: Double? = null,
    val oiChange15mPct: Double? = null,
    val openInterestUsdt: Double? = null,
    val longAccountRatioPct: Double? = null,
    val longShortRatio: Double? = null,
    val volumeVsAvgRatio: Double? = null,
    val recentLiquidationsUsdt: Double? = null,
    val buyLiquidations15mUsdt: Double? = null,
    val sellLiquidations15mUsdt: Double? = null,
    val rsi15m: Double? = null,
    val adx15m: Double? = null,
    val vwapDistancePct: Double? = null,
    val orderBookImbalancePct: Double? = null,
    val bidDepth05PctUsdt: Double? = null,
    val askDepth05PctUsdt: Double? = null,
    val topTraderLongAccountRatioPct: Double? = null,
    val takerBuySellRatio: Double? = null,
    val basisPercent: Double? = null,
    val whalePrintCount15m: Int = 0,
    val whaleNetBuyUsdt15m: Double = 0.0,
    val crossExchangeAgreementScore: Int? = null,
    val dexLiquidityUsdt: Double? = null,
    val spotCvdUsdt: Double? = null,
    val futuresCvdUsdt: Double? = null,
    val hasSpotPerpCvdDivergence: Boolean = false,
    val spoofingDetected: Boolean = false,
    val spoofingWarningAr: String? = null,
    val hyperliquidFundingPct: Double? = null,
    val hyperliquidOiUsdt: Double? = null,
    val hyperliquidWhaleBiasPct: Double? = null,
    val btcBeta60: Double? = null,
    val btcCorrelation60: Double? = null,
    val killzoneLabelAr: String? = null,
    val volumeProfilePoc: Double? = null,
    val volumeProfileVah: Double? = null,
    val volumeProfileVal: Double? = null,
    val vwapUpper15Sigma: Double? = null,
    val vwapLower15Sigma: Double? = null,
    val nearestShortLiqPrice: Double? = null,
    val nearestLongLiqPrice: Double? = null,
    val dataSource: MarketDataSource = MarketDataSource.FUTURES_LIVE,
    val sparkline: List<Double> = emptyList(),
    val isLiveFromBinance: Boolean = true,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun atrForTimeframe(timeframe: String): Double? = when (timeframe) {
        "5m" -> atrPct5m
        "15m" -> atrPct15m
        "1h" -> atrPct1h
        "4h" -> atrPct4h
        else -> atrPct15m
    }

    fun atrForStop(horizon: TradeHorizon): Double? {
        return atrForTimeframe(horizon.stopTimeframe)
            ?: atrPct15m
            ?: atrPct1h
            ?: atrPct5m
            ?: atrPct4h
            ?: atrPercent.takeIf { it > 0.0 }
    }

    fun atrForLeverage(horizon: TradeHorizon): Double? {
        return atrForTimeframe(horizon.leverageTimeframe)
            ?: atrPct1h
            ?: atrPct15m
            ?: atrPct4h
            ?: atrPct5m
            ?: atrPercent.takeIf { it > 0.0 }
    }
}

data class CoordinationReport(
    val symbol: String,
    val suspicionScore: Int, // 0..100
    val isSuspicious: Boolean,
    val reasons: List<String>,
    val newAccountRatio: Double = 0.0,
    val synchrony3mRatio: Double = 0.0,
    val templateSimilarityScore: Double = 0.0,
    val lowLiquiditySpike: Boolean = false,
    val lowAccuracyCreatorsRatio: Double = 0.0,
    val analyzedPostsCount: Int = 0
)

data class MarketConfirmation(
    val symbol: String,
    val score: Int, // -100..+100
    val oiChange15mPct: Double? = null,
    val priceChange15mPct: Double = 0.0,
    val fundingRatePct: Double = 0.0,
    val longAccountRatioPct: Double? = null,
    val volumeVsAvgRatio: Double? = null,
    val recentLiquidationsUsdt: Double? = null,
    val isWeakRallyOrDrop: Boolean = false,
    val isCrowdedReversalWarning: Boolean = false,
    val isUnusualVolumeNoNews: Boolean = false,
    val reasons: List<String>
)

enum class BriefSentiment(val wire: String, val labelAr: String) {
    BULL("BULL", "صعودي (AI)"),
    BEAR("BEAR", "هبوطي (AI)"),
    MIXED("MIXED", "متعارض (AI)");

    companion object {
        fun fromWire(value: String?): BriefSentiment? = when (value?.trim()?.uppercase()) {
            "BULL" -> BULL
            "BEAR" -> BEAR
            "MIXED" -> MIXED
            else -> null
        }
    }
}

data class CoinBriefPostInput(
    val authorHandle: String,
    val authorBayesianWeight: Double,
    val authorAccuracyPercent: Int,
    val authorResolvedCalls: Int,
    val sourceLabel: String,
    val sentiment: String,
    val text: String,
    val createdAtMs: Long
)

data class CoinBrief(
    val symbol: String,
    val sentiment: BriefSentiment,
    val summaryAr: String,
    val keyArgumentsFor: List<String>,
    val keyArgumentsAgainst: List<String>,
    val claimsUnverified: List<String>,
    val hypeRisk: Int, // 0..100
    val catalysts: List<String>,
    val isLocalFallback: Boolean = false,
    val isFromCache: Boolean = false,
    val generatedAtMs: Long = System.currentTimeMillis()
)

data class GeminiQuotaStatus(
    val usedToday: Int = 0,
    val dailyLimit: Int = 60,
    val dateKey: String = ""
) {
    val remaining: Int get() = (dailyLimit - usedToday).coerceAtLeast(0)
}

data class MomentumCandidate(
    val symbol: String,
    val displayPair: String,
    val direction: SentimentDirection,
    val momentumChangePct: Int, // e.g. +87%
    val acceleration5mPct: Int,
    val weightedScore: Double,
    val mentions15m: Int,
    val mentions5m: Int,
    val mentionsPrev15m: Int,
    val bullishCount: Int,
    val bearishCount: Int,
    val neutralCount: Int,
    val uniqueAuthorsCount: Int,
    val duplicatesRemoved: Int,
    // 7 Scanner Factors (0.0 to 1.0 normalized)
    val mentionVelocity: Double,
    val bullishMomentum: Double,
    val bearishMomentum: Double,
    val influencerMomentum: Double,
    val independentAuthorsScore: Double,
    val consensusShift: Double,
    val marketConfirmation: Double,
    val topReasons: List<String>,
    val marketTick: MarketTick?,
    val coordinationReport: CoordinationReport? = null,
    val futuresConfirmation: MarketConfirmation? = null,
    val coinBrief: CoinBrief? = null,
    val isMarketDiscoveryOnly: Boolean = false,
    val discoveryScore: Double = 0.0
)

data class RiskEvaluation(
    val isApproved: Boolean,
    val rejectionReason: String? = null,
    val recommendedLeverage: Int,
    val maxAllowedLeverage: Int,
    val riskAmountUsdt: Double,
    val positionSizeUsdt: Double,
    val stopDistancePercent: Double,
    val riskRewardRatio: Double,
    val volatilityLabel: String,
    val liquidityLabel: String,
    val liquidationDistancePct: Double = 0.0,
    val stopTimeframeLabel: String = "1h",
    val horizon: TradeHorizon = TradeHorizon.INTRADAY,
    val signalTier: String = "B"
)

data class DeepAnalysisResult(
    val symbol: String,
    val summaryAr: String,
    val conflictResolutionAr: String,
    val credibilityAssessmentAr: String,
    val marketConfirmationSummaryAr: String = "",
    val coordinationSummaryAr: String = "",
    val creatorTrackRecordSummaryAr: String = "",
    val keyCatalysts: List<String>,
    val cautionFlags: List<String>,
    val isLocalFallback: Boolean = false,
    val isPlaceholder: Boolean = false
)

data class ChartAnalysisResult(
    val detectedSymbol: String,
    val trendSummaryAr: String,
    val keyLevelsAr: String,
    val riskNoteAr: String,
    val fixedDisclaimerAr: String = "تنبيه: هذه قراءة بصرية للشارت فقط وليست توصية تداول ولا تغني عن إدارة المخاطر.",
    val isLocalFallback: Boolean = false,
    val isPlaceholder: Boolean = false
)

data class ChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val isLocalFallback: Boolean = false,
    val isPlaceholderNotice: Boolean = false
)

data class RiskSettings(
    val accountCapitalUsdt: Double = 1000.0,
    val riskPercentPerTrade: Double = 1.0,
    val maxLeverageCap: Int = 5,
    val minRiskReward: Double = 1.5,
    val externalFeedUrl: String = "",
    val feedSourceMode: FeedSourceMode = FeedSourceMode.DEMO_STREAM,
    val autoScanEnabled: Boolean = true,
    val useWebSocketLive: Boolean = true,
    // Part A & Part B editable thresholds
    val suspicionThreshold: Int = 60,
    val oiChangeThresholdPct: Double = 1.5,
    val highFundingThresholdPct: Double = 0.05,
    val crowdedLongThresholdPct: Double = 65.0,
    val unusualVolumeRatioThreshold: Double = 2.5,
    val strongConfirmationOppositionThreshold: Int = 25,
    // Gemini AI Logic quota settings
    val geminiEnabled: Boolean = true,
    val geminiDailyLimit: Int = 60,
    // Background monitoring, battery & smart alerts
    val backgroundServiceEnabled: Boolean = false,
    val batterySaverMode: Boolean = false,
    val batteryExemptionDismissed: Boolean = false,
    val channelStrongOpportunity: Boolean = true,
    val channelSuddenMomentum: Boolean = true,
    val channelWatchlistSuspicion: Boolean = true,
    val channelPaperTrade: Boolean = true,
    val strongOpportunityMinConfidence: Int = 75,
    val maxAlertsPerHour: Int = 6,
    val quietHoursEnabled: Boolean = false,
    val quietStartHour: Int = 23,
    val quietEndHour: Int = 7,
    // Horizon, Stop Cap & Market Discovery settings
    val tradeHorizon: TradeHorizon = TradeHorizon.INTRADAY,
    val maxStopDistancePct: Double = 6.0,
    val marketDiscoveryEnabled: Boolean = true,
    val minDiscoveryVolume24hUsdt: Double = 20_000_000.0,
    // Movers Scan settings
    val moversMinMovePct: Double = 10.0,
    val moversMinVolumeUsdt: Double = 15_000_000.0,
    val moversDirectionFilter: MoverDirectionFilter = MoverDirectionFilter.BOTH,
    val moversMaxCoins: Int = 40,
    val moversAutoStartOnLaunch: Boolean = false,
    val moversGeminiMaxPerScan: Int = 8,
    val channelMoversScan: Boolean = true,
    // Short-term sniper, cross-exchange APIs, and on-device neural brain
    val crossExchangeApisEnabled: Boolean = true,
    val dexScreenerEnabled: Boolean = true,
    val telegramPublicWebFallbackEnabled: Boolean = true,
    val channelLimitFilled: Boolean = true,
    val channelSniperRadar: Boolean = true,
    val onDeviceNeuralAiEnabled: Boolean = true,
    val hyperliquidEnabled: Boolean = true,
    val killzoneFilterEnabled: Boolean = true,
    val hyperliquidWhaleWallets: String = DEFAULT_HYPERLIQUID_WHALES,
    // Retention, Theme, Language, Legal & Watchlist
    val postRetentionDays: Int = 14,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val appLanguage: AppLanguage = AppLanguage.AR,
    val legalAccepted: Boolean = false,
    val watchlistSymbols: Set<String> = DEFAULT_WATCHLIST
) {
    companion object {
        val DEFAULT_WATCHLIST: Set<String> = setOf("BTCUSDT", "ETHUSDT", "SOLUSDT")
        const val DEFAULT_HYPERLIQUID_WHALES: String =
            "0xecb63caa47c7c4e77f60f1ce858cf28dc2b82b00,0x010461c14e146ac35fe42271bdc1134ee31c703a"
    }
}

enum class AppThemeMode(val labelAr: String, val labelEn: String) {
    DARK("داكن", "Dark"),
    LIGHT("فاتح", "Light"),
    SYSTEM("النظام", "System")
}

enum class AppLanguage(val code: String, val labelAr: String, val labelEn: String) {
    AR("ar", "العربية (RTL)", "Arabic (RTL)"),
    EN("en", "English (LTR)", "English (LTR)")
}

enum class AlertCategory(
    val channelId: String,
    val labelAr: String,
    val labelEn: String
) {
    STRONG_OPPORTUNITY("channel_strong_opportunity", "فرصة قوية", "Strong Opportunity"),
    SUDDEN_MOMENTUM("channel_sudden_momentum", "زخم مفاجئ", "Sudden Momentum"),
    WATCHLIST_SUSPICION("channel_suspicious_watchlist", "حملة مشبوهة", "Suspicious Campaign"),
    PAPER_TRADE_UPDATE("channel_paper_trade", "تحديث صفقة", "Paper Trade Update"),
    MOVERS_SCAN_COMPLETE("channel_movers_scan_complete", "ماسح المتحركين", "Movers Scan"),
    LIMIT_ENTRY_FILLED("channel_limit_filled", "تفعيل دخول Limit", "Limit Entry Filled"),
    LIQUIDITY_SWEEP_SNIPER("channel_sniper_radar", "قناص الفرص اللحظي", "Sniper Radar")
}

data class PendingAlertEvent(
    val category: AlertCategory,
    val symbol: String,
    val displayPair: String,
    val titleAr: String,
    val bodyAr: String,
    val isWatchlist: Boolean,
    val priorityScore: Int = 50,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class AlertDeliveryDecision(
    val category: AlertCategory,
    val primarySymbol: String,
    val mergedSymbols: List<String>,
    val title: String,
    val body: String,
    val isWatchlistPriority: Boolean
)

data class PaperTradeSummary(
    val totalTrades: Int = 0,
    val openCount: Int = 0,
    val winsCount: Int = 0,
    val lossesCount: Int = 0,
    val winRatePercent: Int = 0,
    val totalPnlUsdt: Double = 0.0,
    val avgRr: Double = 0.0
)

data class SystemHealthSnapshot(
    val sourceStatuses: Map<SourceId, SourceRuntimeStatus> = emptyMap(),
    val binanceLatencyMs: Long = 0L,
    val binanceOnline: Boolean = false,
    val geminiQuota: GeminiQuotaStatus = GeminiQuotaStatus(),
    val dbSizeBytes: Long = 0L,
    val appVersionName: String = "1.0",
    val appVersionCode: Int = 1,
    val backgroundServiceRunning: Boolean = false,
    val batterySaverActive: Boolean = false,
    val batteryOptimizationIgnored: Boolean = false,
    val postNotificationsGranted: Boolean = true,
    val lastBackgroundScanMs: Long = 0L
)

enum class SourceId(
    val labelAr: String,
    val isRealSource: Boolean,
    val initialTrustWeight: Double
) {
    CRYPTOPANIC("CryptoPanic (أخبار موثقة)", true, 0.82),
    COINGECKO_TRENDING("CoinGecko Trending (اهتمام)", true, 0.55),
    REDDIT("Reddit (مجتمعات)", true, 0.62),
    TELEGRAM("Telegram (قنوات)", true, 0.62),
    MANUAL("Manual / Binance Square", true, 0.58),
    DEMO("Demo Stream (تجريبي)", false, 0.45)
}

enum class SourceHealthState(val labelAr: String) {
    WORKING("يعمل"),
    DELAYED("متأخر"),
    ERROR("خطأ"),
    DISABLED("معطّل")
}

data class SourceRuntimeStatus(
    val sourceId: SourceId,
    val state: SourceHealthState,
    val message: String,
    val lastUpdatedMs: Long = 0L,
    val fetchedCount: Int = 0,
    val lastSuccessMs: Long = 0L
)

data class SourcesConfig(
    val cryptoPanicEnabled: Boolean = false,
    val coinGeckoEnabled: Boolean = false,
    val redditEnabled: Boolean = false,
    val telegramEnabled: Boolean = false,
    val manualEnabled: Boolean = true,
    val demoEnabled: Boolean = true,
    val telegramChannels: String = ""
) {
    fun isEnabled(id: SourceId): Boolean = when (id) {
        SourceId.CRYPTOPANIC -> cryptoPanicEnabled
        SourceId.COINGECKO_TRENDING -> coinGeckoEnabled
        SourceId.REDDIT -> redditEnabled
        SourceId.TELEGRAM -> telegramEnabled
        SourceId.MANUAL -> manualEnabled
        SourceId.DEMO -> demoEnabled
    }

    val hasAnyExternalRealSourceEnabled: Boolean
        get() = cryptoPanicEnabled || coinGeckoEnabled || redditEnabled || telegramEnabled
}

data class GlobalMacroSnapshot(
    val btcDominancePct: Double? = null,
    val ethDominancePct: Double? = null,
    val totalMarketCapChange24hPct: Double? = null,
    val fearGreedIndex: Int? = null,
    val fearGreedLabel: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val isBtcDominanceRiskyForAlts: Boolean
        get() = (btcDominancePct ?: 0.0) >= 57.5
}

data class CrossExchangeSnapshot(
    val symbol: String,
    val bybitOiUsdt: Double? = null,
    val bybitFundingPct: Double? = null,
    val okxOiUsdt: Double? = null,
    val okxFundingPct: Double? = null,
    val hyperliquidOiUsdt: Double? = null,
    val hyperliquidFundingPct: Double? = null,
    val agreementScore: Int = 0, // -100..+100
    val summaryAr: String = ""
)

data class HyperliquidWhaleSummary(
    val trackedWalletsCount: Int = 0,
    val activePositionsCount: Int = 0,
    val netWhaleBiasPct: Double = 0.0, // -100 (Short) .. +100 (Long)
    val totalNotionalUsdt: Double = 0.0,
    val dominantBiasLabelAr: String = "محايد",
    val perAssetLongSharePct: Map<String, Double> = emptyMap(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class DexOnChainSnapshot(
    val symbol: String,
    val dexLiquidityUsdt: Double = 0.0,
    val dexVolume1hUsdt: Double = 0.0,
    val dexVolume24hUsdt: Double = 0.0,
    val buyTxns1h: Int = 0,
    val sellTxns1h: Int = 0,
    val chainId: String = ""
) {
    val hasStrongOnChainBacking: Boolean
        get() = dexLiquidityUsdt >= 250_000.0 && dexVolume24hUsdt >= 500_000.0
}

data class CoinGlassSnapshot(
    val symbol: String,
    val totalLiqLong1hUsdt: Double? = null,
    val totalLiqShort1hUsdt: Double? = null,
    val totalOiAllExchangesUsdt: Double? = null
)

data class NeuralAiPrediction(
    val pContinuation: Double,
    val pReversal: Double,
    val rawWinProbPct: Int,
    val calibratedWinProbPct: Int,
    val calibrationLabelAr: String,
    val calibrationSamplesCount: Int,
    val modelVersion: String = "Sentinel-MiniNet-v2 (MLP 16→24→12→3)",
    val inferenceLatencyMicros: Long = 0L,
    val topDriversAr: List<String> = emptyList()
)

enum class SniperPatternType(val labelAr: String) {
    LIQUIDITY_SWEEP("سحب سيولة وارتداد (Stop Hunt)"),
    VWAP_PULLBACK("ارتداد VWAP + EMA20"),
    SQUEEZE_BREAKOUT("انفجار انضغاط + توسع OI"),
    WHALE_CVD_DIVERGENCE("تدفق حيتان CVD معاكس")
}

data class QuantileForecastResult(
    val p10Price: Double,
    val p50Price: Double,
    val p90Price: Double,
    val horizonMinutes: Int = 120,
    val isStopInsideNoise: Boolean = false,
    val noteAr: String = ""
)

data class SniperBacktestSummary(
    val tradesCount: Int = 0,
    val winsCount: Int = 0,
    val lossesCount: Int = 0,
    val winRatePct: Int = 0,
    val netRr: Double = 0.0,
    val candlesAnalyzed: Int = 0,
    val summaryAr: String = ""
)

data class NeuralTrainingStatus(
    val epochUpdates: Int = 0,
    val trainingSamplesCount: Int = 0,
    val lastUpdatedMs: Long = 0L,
    val topLearnedFactorAr: String = "الأوزان الأساسية (جاهز للتدريب الذاتي)",
    val averageLoss: Double = 0.0
)

data class SniperOpportunity(
    val id: String,
    val symbol: String,
    val displayPair: String,
    val side: SignalSide,
    val patternType: SniperPatternType,
    val horizonLabelAr: String,
    val currentPrice: Double,
    val entryLimitPrice: Double,
    val stopLoss: Double,
    val tp1: Double,
    val tp2: Double,
    val invalidationPrice: Double,
    val riskRewardRatio: Double,
    val suggestedLeverage: Int,
    val confidenceScore: Int,
    val neuralWinProbPct: Int,
    val calibrationBadgeAr: String,
    val orderBookImbalancePct: Double? = null,
    val topTraderLongPct: Double? = null,
    val crossExchangeScore: Int? = null,
    val reasons: List<String>,
    val detectedAtMs: Long = System.currentTimeMillis(),
    val nearestShortLiqPrice: Double? = null,
    val nearestLongLiqPrice: Double? = null,
    val volumeProfilePoc: Double? = null,
    val volumeProfileVal: Double? = null,
    val volumeProfileVah: Double? = null,
    val killzoneLabelAr: String? = null,
    val btcBeta60: Double? = null,
    val spoofingDetected: Boolean = false,
    val quantileForecast: QuantileForecastResult? = null,
    val backtestSummary: SniperBacktestSummary? = null
)

data class CalibrationProfileSummary(
    val resolvedTotal: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val expired: Int = 0,
    val empiricalWinRatePct: Int = 0,
    val tierAWinRatePct: Int? = null,
    val tierBWinRatePct: Int? = null,
    val continuationWinRatePct: Int? = null,
    val exhaustionWinRatePct: Int? = null,
    val sniperWinRatePct: Int? = null,
    val asiaWinRatePct: Int? = null,
    val londonWinRatePct: Int? = null,
    val nyWinRatePct: Int? = null,
    val isCalibrated: Boolean = false
)



