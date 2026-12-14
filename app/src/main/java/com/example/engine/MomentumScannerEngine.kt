package com.example.engine

import com.example.data.local.CreatorEntity
import com.example.data.local.SocialPostEntity
import com.example.domain.model.MarketTick
import com.example.domain.model.MomentumCandidate
import com.example.domain.model.RiskSettings
import com.example.domain.model.SentimentDirection
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class MomentumScannerEngine(
    private val coordinationDetector: CoordinationDetector = CoordinationDetector(),
    private val marketConfirmationEngine: MarketConfirmationEngine = MarketConfirmationEngine()
) {

    fun scan15MinuteWindow(
        posts: List<SocialPostEntity>,
        marketTicks: Map<String, MarketTick>,
        creators: Map<String, CreatorEntity>,
        nowMs: Long = System.currentTimeMillis(),
        settings: RiskSettings = RiskSettings(),
        discoveredCandidates: List<MarketDiscoveryCandidate> = emptyList()
    ): List<MomentumCandidate> {
        val window15mStart = nowMs - 15 * 60_000L
        val window5mStart = nowMs - 5 * 60_000L
        val baselineStart = nowMs - 30 * 60_000L

        val groupedBySymbol = posts.groupBy { it.extractedSymbol }
        val discoveryBySymbol = if (settings.marketDiscoveryEnabled) {
            discoveredCandidates.associateBy { it.symbol.uppercase(Locale.US) }
        } else {
            emptyMap()
        }
        val candidates = mutableListOf<MomentumCandidate>()
        val coveredSymbols = HashSet<String>()

        for ((symbol, symbolPosts) in groupedBySymbol) {
            val allIn15m = symbolPosts.filter { it.createdAtMs in window15mStart..nowMs }
            if (allIn15m.isEmpty()) continue

            val duplicatesRemoved = allIn15m.count { it.isDuplicateOrSpam }
            val clean15m = allIn15m.filter { !it.isDuplicateOrSpam }
            if (clean15m.isEmpty()) continue

            coveredSymbols.add(symbol.uppercase(Locale.US))
            val discMatch = discoveryBySymbol[symbol.uppercase(Locale.US)]

            val clean5m = clean15m.filter { it.createdAtMs >= window5mStart }
            val cleanPrev15m = symbolPosts.filter {
                !it.isDuplicateOrSpam && it.createdAtMs in baselineStart until window15mStart
            }

            val mentions15m = clean15m.size
            val mentions5m = clean5m.size
            val mentionsPrev15m = cleanPrev15m.size.coerceAtLeast(1)

            // 1. Mention Velocity (15m vs prev 15m + 5m burst)
            val velocityRatio = mentions15m.toDouble() / mentionsPrev15m.toDouble()
            val mentionVelocity = (velocityRatio / 4.0).coerceIn(0.05, 1.0)

            // 5-minute acceleration vs average 5m rate of earlier 10m
            val earlier10mCount = (mentions15m - mentions5m).coerceAtLeast(0)
            val earlier5mRate = (earlier10mCount / 2.0).coerceAtLeast(0.5)
            val accel5mPct = (((mentions5m - earlier5mRate) / earlier5mRate) * 100.0)
                .roundToInt()
                .coerceIn(-40, 220)

            // 2 & 3. Bullish & Bearish Momentum weighted by creator Bayesian accuracy or source initial trust weight
            val bullishPosts = clean15m.filter { !it.isTrendingOnly && it.sentiment == "BULLISH" }
            val bearishPosts = clean15m.filter { !it.isTrendingOnly && it.sentiment == "BEARISH" }
            val neutralPosts = clean15m.filter { it.isTrendingOnly || it.sentiment == "NEUTRAL" }

            val bullishWeight = bullishPosts.sumOf { post ->
                val authorWeight = computeAuthorWeight(creators[post.authorHandle], post.initialTrustWeight)
                post.sentimentConfidence * authorWeight
            }
            val bearishWeight = bearishPosts.sumOf { post ->
                val authorWeight = computeAuthorWeight(creators[post.authorHandle], post.initialTrustWeight)
                post.sentimentConfidence * authorWeight
            }

            val totalSentimentWeight = (bullishWeight + bearishWeight).coerceAtLeast(0.01)
            val bullishMomentum = (bullishWeight / (clean15m.size * 0.85)).coerceIn(0.0, 1.0)
            val bearishMomentum = (bearishWeight / (clean15m.size * 0.85)).coerceIn(0.0, 1.0)

            // 4. Influencer Momentum
            val verifiedCount = clean15m.count { it.isVerifiedCreator || it.authorFollowers >= 10_000 }
            val influencerMomentum = (verifiedCount.toDouble() / clean15m.size.toDouble().coerceAtLeast(1.0))
                .coerceIn(0.05, 1.0)

            // 5. Independent Authors
            val uniqueAuthors = clean15m.map { it.authorHandle }.distinct().size
            val independentAuthorsScore = (uniqueAuthors.toDouble() / clean15m.size.toDouble().coerceAtLeast(1.0))
                .coerceIn(0.1, 1.0)

            // 6. Consensus Shift (15m net ratio vs baseline net ratio)
            val currentNetRatio = (bullishPosts.size - bearishPosts.size).toDouble() / clean15m.size.toDouble()
            val prevBull = cleanPrev15m.count { it.sentiment == "BULLISH" }
            val prevBear = cleanPrev15m.count { it.sentiment == "BEARISH" }
            val prevNetRatio = if (cleanPrev15m.isEmpty()) 0.0
            else (prevBull - prevBear).toDouble() / cleanPrev15m.size.toDouble()
            val consensusShift = (abs(currentNetRatio - prevNetRatio) / 1.4).coerceIn(0.1, 1.0)

            // Part A: Coordination Detector (analyzes ALL posts including duplicates/bot clones)
            val tick = discMatch?.tick ?: marketTicks[symbol]
            val coordinationReport = coordinationDetector.analyzeCoin(
                symbol = symbol,
                postsInWindow15m = allIn15m,
                postsPrev15mCount = cleanPrev15m.size,
                tick = tick,
                creators = creators,
                suspicionThreshold = settings.suspicionThreshold
            )

            // Part B: Binance Futures Market Confirmation Layer
            val hasVerifiedNewsCatalyst = clean15m.any {
                it.sourceId == "CRYPTOPANIC" || (it.isVerifiedCreator && it.engagementCount >= 50)
            }
            val futuresConfirmation = tick?.let {
                marketConfirmationEngine.evaluate(
                    tick = it,
                    settings = settings,
                    hasVerifiedNewsCatalyst = hasVerifiedNewsCatalyst
                )
            }

            // 7. Market Confirmation Factor (0..1)
            val marketConfirmation = if (tick != null) {
                val basePriceMatch = when {
                    bullishWeight > bearishWeight && tick.priceChangePercent24h > 0.3 -> 0.80
                    bearishWeight > bullishWeight && tick.priceChangePercent24h < -0.3 -> 0.80
                    abs(tick.priceChangePercent24h) < 0.3 -> 0.55
                    else -> 0.30
                }
                val futNormalized = if (futuresConfirmation != null) {
                    val aligned = if (bullishWeight >= bearishWeight) futuresConfirmation.score else -futuresConfirmation.score
                    ((aligned + 100.0) / 200.0).coerceIn(0.05, 1.0)
                } else {
                    basePriceMatch
                }
                val liquidityBonus = if (tick.quoteVolume24hUsdt >= 50_000_000.0) 0.12 else 0.04
                ((basePriceMatch * 0.45) + (futNormalized * 0.55) + liquidityBonus).coerceIn(0.10, 1.0)
            } else {
                0.40
            }

            val bullShare = bullishWeight / totalSentimentWeight
            val direction = when {
                bullishPosts.isEmpty() && bearishPosts.isEmpty() -> SentimentDirection.NEUTRAL
                bullShare >= 0.64 -> SentimentDirection.BULLISH
                bullShare <= 0.36 -> SentimentDirection.BEARISH
                else -> SentimentDirection.CONFLICTED
            }

            var weightedScore = (
                mentionVelocity * 0.25 +
                    maxOf(bullishMomentum, bearishMomentum) * 0.22 +
                    influencerMomentum * 0.16 +
                    independentAuthorsScore * 0.17 +
                    consensusShift * 0.08 +
                    marketConfirmation * 0.12
                ) * 100.0

            if (discMatch != null) {
                weightedScore = (weightedScore + minOf(12.0, discMatch.discoveryScore * 0.12)).coerceAtMost(100.0)
            }

            if (coordinationReport.isSuspicious) {
                val penaltyMultiplier = (1.0 - (coordinationReport.suspicionScore / 170.0)).coerceIn(0.35, 0.72)
                weightedScore *= penaltyMultiplier
            }

            val momentumChangePct = (
                ((mentions15m - mentionsPrev15m).toDouble() / mentionsPrev15m.toDouble()) * 32.0 +
                    (independentAuthorsScore * 28.0) +
                    (influencerMomentum * 20.0)
                ).roundToInt().coerceIn(5, 195)

            val reasons = buildList {
                if (coordinationReport.isSuspicious) {
                    add("تحذير حملة مشبوهة (اشتباه ${coordinationReport.suspicionScore}/100): تم خصم وزن العملة")
                }
                if (discMatch != null) {
                    add("تأكيد اكتشاف السوق (درجة ${discMatch.discoveryScore.roundToInt()} • Z=${String.format(Locale.US, "%.2f", discMatch.zScore)})")
                }
                if (mentions15m > mentionsPrev15m) {
                    add("تسارع الذكر خلال 15 دقيقة ($mentions15m منشور مقابل $mentionsPrev15m سابقاً)")
                }
                if (accel5mPct >= 15) {
                    add("ارتفاع حاد في آخر 5 دقائق بمعدل +$accel5mPct%")
                }
                if (uniqueAuthors >= 3) {
                    add("تنوع $uniqueAuthors مؤلفين مستقلين بعد استبعاد $duplicatesRemoved مكرر")
                }
                if (futuresConfirmation != null && futuresConfirmation.reasons.isNotEmpty()) {
                    add(futuresConfirmation.reasons.first())
                } else if (tick != null && marketConfirmation >= 0.7) {
                    add("توافق حركة السعر في Binance (${formatPct(tick.priceChangePercent24h)}) مع الزخم")
                } else if (direction == SentimentDirection.CONFLICTED) {
                    add("انقسام وتعارض في الآراء يتطلب مراجعة التحليل العميق")
                }
            }

            candidates.add(
                MomentumCandidate(
                    symbol = symbol,
                    displayPair = symbol.replace("USDT", "/USDT"),
                    direction = direction,
                    momentumChangePct = momentumChangePct,
                    acceleration5mPct = accel5mPct,
                    weightedScore = weightedScore,
                    mentions15m = mentions15m,
                    mentions5m = mentions5m,
                    mentionsPrev15m = mentionsPrev15m,
                    bullishCount = bullishPosts.size,
                    bearishCount = bearishPosts.size,
                    neutralCount = neutralPosts.size,
                    uniqueAuthorsCount = uniqueAuthors,
                    duplicatesRemoved = duplicatesRemoved,
                    mentionVelocity = mentionVelocity,
                    bullishMomentum = bullishMomentum,
                    bearishMomentum = bearishMomentum,
                    influencerMomentum = influencerMomentum,
                    independentAuthorsScore = independentAuthorsScore,
                    consensusShift = consensusShift,
                    marketConfirmation = marketConfirmation,
                    topReasons = reasons,
                    marketTick = tick,
                    coordinationReport = coordinationReport,
                    futuresConfirmation = futuresConfirmation,
                    isMarketDiscoveryOnly = false,
                    discoveryScore = discMatch?.discoveryScore ?: 0.0
                )
            )
        }

        // Market-First Discovery Candidates (coins with no social posts required)
        if (settings.marketDiscoveryEnabled) {
            for (disc in discoveredCandidates) {
                val sym = disc.symbol.uppercase(Locale.US)
                if (sym in coveredSymbols) continue
                val tick = marketTicks[sym] ?: disc.tick
                val conf = marketConfirmationEngine.evaluate(tick = tick, settings = settings)

                val move15m = disc.shortHorizonMovePct
                val direction = when {
                    move15m >= 0.45 && conf.score >= -10 -> SentimentDirection.BULLISH
                    move15m <= -0.45 && conf.score <= 10 -> SentimentDirection.BEARISH
                    conf.score >= 22 -> SentimentDirection.BULLISH
                    conf.score <= -22 -> SentimentDirection.BEARISH
                    else -> SentimentDirection.NEUTRAL
                }
                if (direction == SentimentDirection.NEUTRAL && disc.discoveryScore < 35.0) continue

                val directionalStrength = (abs(move15m) * 18.0 + abs(conf.score) * 0.4).coerceIn(10.0, 100.0) / 100.0
                val bullMom = if (direction == SentimentDirection.BULLISH) directionalStrength else 0.1
                val bearMom = if (direction == SentimentDirection.BEARISH) directionalStrength else 0.1
                val mktConfFactor = ((abs(conf.score) + 40.0) / 140.0).coerceIn(0.25, 1.0)
                val adxBoost = tick.adx15m?.let { if (it >= 25.0) 8.0 else 0.0 } ?: 0.0
                val weightedScore = (disc.discoveryScore * 0.78 + mktConfFactor * 16.0 + adxBoost).coerceIn(15.0, 96.0)
                val momentumPct = (abs(move15m) * 20.0 + disc.relativeVolumeScore * 35.0).roundToInt().coerceIn(8, 180)

                val reasons = buildList {
                    add("اكتشاف سوقي تلقائي من Binance (Z=${String.format(Locale.US, "%.2f", disc.zScore)} • حركة ${formatPct(move15m)})")
                    if (tick.adx15m != null) {
                        add("قوة الاتجاه ADX(14): ${String.format(Locale.US, "%.1f", tick.adx15m)} | RSI: ${String.format(Locale.US, "%.1f", tick.rsi15m ?: 50.0)}")
                    }
                    if (conf.reasons.isNotEmpty()) {
                        add(conf.reasons.first())
                    }
                }

                candidates.add(
                    MomentumCandidate(
                        symbol = sym,
                        displayPair = sym.replace("USDT", "/USDT"),
                        direction = direction,
                        momentumChangePct = momentumPct,
                        acceleration5mPct = ((tick.priceChange5mPct ?: (move15m * 0.6)) * 15.0).roundToInt().coerceIn(-60, 180),
                        weightedScore = weightedScore,
                        mentions15m = 0,
                        mentions5m = 0,
                        mentionsPrev15m = 0,
                        bullishCount = 0,
                        bearishCount = 0,
                        neutralCount = 0,
                        uniqueAuthorsCount = 0,
                        duplicatesRemoved = 0,
                        mentionVelocity = 0.0,
                        bullishMomentum = bullMom,
                        bearishMomentum = bearMom,
                        influencerMomentum = 0.0,
                        independentAuthorsScore = 0.0,
                        consensusShift = 0.0,
                        marketConfirmation = mktConfFactor,
                        topReasons = reasons,
                        marketTick = tick,
                        coordinationReport = null,
                        futuresConfirmation = conf,
                        isMarketDiscoveryOnly = true,
                        discoveryScore = disc.discoveryScore
                    )
                )
            }
        }

        return candidates.sortedByDescending { it.weightedScore }
    }

    fun computeAuthorWeight(
        creator: CreatorEntity?,
        sourceInitialTrust: Double = 0.30
    ): Double {
        if (creator == null) return sourceInitialTrust.coerceIn(0.25, 0.85)
        val resolved = creator.correctCalls + creator.wrongCalls
        if (resolved == 0) {
            return if (creator.isVerified) sourceInitialTrust.coerceIn(0.30, 0.85) else 0.30
        }
        return (creator.correctCalls + 2.0) / (resolved + 4.0)
    }

    private fun formatPct(value: Double): String {
        val sign = if (value >= 0) "+" else ""
        return "$sign${String.format(Locale.US, "%.2f", value)}%"
    }
}
