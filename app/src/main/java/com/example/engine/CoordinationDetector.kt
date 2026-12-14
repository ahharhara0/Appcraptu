package com.example.engine

import com.example.data.local.CreatorEntity
import com.example.data.local.SocialPostEntity
import com.example.domain.model.CoordinationReport
import com.example.domain.model.MarketTick
import kotlin.math.roundToInt

/**
 * Part A: Coordination Detector
 * Analyzes posts per coin in the last 15 minutes and outputs a 0..100 suspicion score
 * based on:
 * 1. Account age (< 30 days ratio)
 * 2. Synchrony (dense similar posts within < 3 minutes)
 * 3. Text & template similarity (hype phrases, hashtags, excessive emojis)
 * 4. Low-liquidity coin + sudden mention spike
 * 5. Authors' realized accuracy record in TrackedCall
 */
class CoordinationDetector {

    private val shillPhrases = listOf(
        "100x", "1000x", "50x", "gem", "to the moon", "buy fast", "join group",
        "pump now", "don't miss", "last chance", "guaranteed",
        "لا تفوتها", "لا تفوت", "فرصة العمر", "ادخل الآن", "مضمون", "انفجار 100x"
    )

    private val hypeEmojis = setOf("🚀", "🔥", "💎", "💰", "🤑", "⚡", "📈")

    fun analyzeCoin(
        symbol: String,
        postsInWindow15m: List<SocialPostEntity>,
        postsPrev15mCount: Int,
        tick: MarketTick?,
        creators: Map<String, CreatorEntity>,
        suspicionThreshold: Int = 60,
        lowLiquidityVolumeThresholdUsdt: Double = 40_000_000.0
    ): CoordinationReport {
        val directionalPosts = postsInWindow15m.filter { !it.isTrendingOnly }
        if (directionalPosts.size < 2) {
            return CoordinationReport(
                symbol = symbol,
                suspicionScore = 0,
                isSuspicious = false,
                reasons = emptyList(),
                analyzedPostsCount = directionalPosts.size
            )
        }

        val reasons = mutableListOf<String>()

        // 1. Account Age (< 30 days ratio among unique authors)
        val authorAges = directionalPosts
            .groupBy { it.authorHandle }
            .mapValues { (_, list) -> list.minOf { it.authorAccountAgeDays } }
        val uniqueAuthorCount = authorAges.size.coerceAtLeast(1)
        val newAuthorsCount = authorAges.values.count { it < 30 }
        val newAccountRatio = newAuthorsCount.toDouble() / uniqueAuthorCount.toDouble()
        val agePoints = (newAccountRatio * 24.0).roundToInt().coerceIn(0, 24)
        if (newAccountRatio >= 0.40) {
            reasons.add("نسبة الحسابات الجديدة (<30 يوماً) مرتفعة: ${(newAccountRatio * 100).roundToInt()}% ($newAuthorsCount/$uniqueAuthorCount)")
        }

        // 2. Synchrony (< 3 minutes cluster of similar / coordinated posts)
        val sorted = directionalPosts.sortedBy { it.createdAtMs }
        var maxCluster3m = 1
        var bestClusterPosts: List<SocialPostEntity> = emptyList()
        for (i in sorted.indices) {
            val start = sorted[i].createdAtMs
            val cluster = sorted.filter { it.createdAtMs in start..(start + 180_000L) }
            if (cluster.size > maxCluster3m) {
                maxCluster3m = cluster.size
                bestClusterPosts = cluster
            }
        }
        val synchrony3mRatio = if (maxCluster3m >= 3) {
            maxCluster3m.toDouble() / directionalPosts.size.toDouble()
        } else {
            0.0
        }
        val clusterSimilarity = computeAveragePairwiseSimilarity(bestClusterPosts)
        val synchronyPoints = when {
            maxCluster3m >= 3 && clusterSimilarity >= 0.35 ->
                ((synchrony3mRatio * 14.0) + minOf(8.0, maxCluster3m * 1.5)).roundToInt().coerceIn(0, 22)
            maxCluster3m >= 4 && synchrony3mRatio >= 0.65 -> 10
            else -> 0
        }
        if (synchronyPoints >= 10) {
            reasons.add("تزامن مريب لـ $maxCluster3m منشورات متقاربة في نافذة أقل من 3 دقائق")
        }

        // 3. Text similarity & repeated promotional templates (emojis / hashtags / hype phrases)
        val overallSimilarity = computeAveragePairwiseSimilarity(directionalPosts)
        val dupRatio = directionalPosts.count { it.isDuplicateOrSpam }.toDouble() / directionalPosts.size.toDouble()
        val templateHitsRatio = directionalPosts.count { hasPromotionalTemplate(it.rawText) }.toDouble() / directionalPosts.size.toDouble()
        val templateSimilarityScore = maxOf(overallSimilarity, dupRatio * 0.9, templateHitsRatio * 0.85)
        val similarityPoints = (
            (overallSimilarity * 12.0) +
                (dupRatio * 6.0) +
                (templateHitsRatio * 10.0)
            ).roundToInt().coerceIn(0, 26)
        if (similarityPoints >= 10) {
            reasons.add("تشابه نصوص وقوالب ترويجية متكررة (إيموجي/هاشتاقات/عبارات ضخ مثل 100x أو gem)")
        }

        // 4. Low liquidity + sudden mention spike correlation
        val isLowLiquidity = tick != null && tick.quoteVolume24hUsdt in 1.0..lowLiquidityVolumeThresholdUsdt
        val baseline = postsPrev15mCount.coerceAtLeast(1)
        val isSuddenSpike = directionalPosts.size >= 4 && (postsPrev15mCount == 0 || directionalPosts.size >= baseline * 3)
        val lowLiquiditySpike = isLowLiquidity && isSuddenSpike
        val liquidityPoints = if (lowLiquiditySpike) 16 else 0
        if (lowLiquiditySpike) {
            reasons.add("ارتباط قفزة ذكر مفاجئة (${directionalPosts.size} منشور) مع سيولة منخفضة")
        }

        // 5. Creators' verified accuracy in TrackedCall
        val uniqueHandles = authorAges.keys
        var lowAccCount = 0
        var knownTrackedCount = 0
        for (handle in uniqueHandles) {
            val creator = creators[handle] ?: continue
            val resolved = creator.correctCalls + creator.wrongCalls
            if (resolved >= 2 || creator.spamFlags >= 2) {
                knownTrackedCount++
                if (creator.accuracyPercent < 45 || creator.spamFlags >= 2 || creator.bayesianWeight < 0.45) {
                    lowAccCount++
                }
            }
        }
        val lowAccuracyCreatorsRatio = if (uniqueHandles.isNotEmpty() && knownTrackedCount > 0) {
            lowAccCount.toDouble() / uniqueHandles.size.toDouble()
        } else {
            0.0
        }
        val trackRecordPoints = (lowAccuracyCreatorsRatio * 16.0).roundToInt().coerceIn(0, 16)
        if (lowAccuracyCreatorsRatio >= 0.40) {
            reasons.add("سجل أغلب المتحدثين منخفض الدقة في TrackedCall (${(lowAccuracyCreatorsRatio * 100).roundToInt()}%)")
        }

        val totalScore = (agePoints + synchronyPoints + similarityPoints + liquidityPoints + trackRecordPoints)
            .coerceIn(0, 100)
        val isSuspicious = totalScore > suspicionThreshold

        return CoordinationReport(
            symbol = symbol,
            suspicionScore = totalScore,
            isSuspicious = isSuspicious,
            reasons = reasons,
            newAccountRatio = newAccountRatio,
            synchrony3mRatio = synchrony3mRatio,
            templateSimilarityScore = templateSimilarityScore,
            lowLiquiditySpike = lowLiquiditySpike,
            lowAccuracyCreatorsRatio = lowAccuracyCreatorsRatio,
            analyzedPostsCount = directionalPosts.size
        )
    }

    private fun hasPromotionalTemplate(text: String): Boolean {
        val lower = text.lowercase()
        val hasShillPhrase = shillPhrases.any { lower.contains(it) }
        val hashtagCount = Regex("#[\\p{L}\\p{Nd}_]+").findAll(text).count()
        val emojiCount = hypeEmojis.sumOf { emoji -> text.split(emoji).size - 1 }
        return hasShillPhrase || hashtagCount >= 2 || emojiCount >= 2
    }

    private fun computeAveragePairwiseSimilarity(posts: List<SocialPostEntity>): Double {
        if (posts.size < 2) return 0.0
        val tokenSets = posts.map { tokenize(it.rawText) }
        var total = 0.0
        var pairs = 0
        for (i in tokenSets.indices) {
            for (j in i + 1 until tokenSets.size) {
                total += jaccard(tokenSets[i], tokenSets[j])
                pairs++
            }
        }
        return if (pairs == 0) 0.0 else total / pairs.toDouble()
    }

    private fun tokenize(text: String): Set<String> {
        return text.lowercase()
            .replace(Regex("[^\\p{L}\\p{Nd}\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 }
            .toSet()
    }

    private fun jaccard(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val inter = a.intersect(b).size.toDouble()
        val union = a.union(b).size.toDouble()
        return if (union == 0.0) 0.0 else inter / union
    }
}
