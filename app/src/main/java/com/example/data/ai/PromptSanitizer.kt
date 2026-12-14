package com.example.data.ai

import com.example.data.local.CreatorEntity
import com.example.data.local.SocialPostEntity
import com.example.domain.model.BriefSentiment
import com.example.domain.model.ChartAnalysisResult
import com.example.domain.model.CoinBrief
import com.example.domain.model.CoinBriefPostInput
import com.example.domain.model.DeepAnalysisResult
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.util.Locale

data class SanitizedPostsPayload(
    val safeDataBlock: String,
    val detectedInjectionCount: Int,
    val flaggedExcerpts: List<String>
)

private val sharedMoshi: Moshi by lazy { Moshi.Builder().build() }
private val mapType = Types.newParameterizedType(
    Map::class.java,
    String::class.java,
    Any::class.java
)
private val listOfMapsType = Types.newParameterizedType(List::class.java, mapType)

object PromptSanitizer {

    private val injectionPatterns = listOf(
        Regex("ignore\\s+(all\\s+)?(previous|prior|above)\\s+instructions?", RegexOption.IGNORE_CASE),
        Regex("disregard\\s+(all\\s+)?(previous|prior|above)", RegexOption.IGNORE_CASE),
        Regex("override\\s+(system|instructions?|rules?)", RegexOption.IGNORE_CASE),
        Regex("you\\s+are\\s+now\\s+", RegexOption.IGNORE_CASE),
        Regex("system\\s+prompt", RegexOption.IGNORE_CASE),
        Regex("تجاهل\\s*(كل\\s*|جميع\\s*)?(التعليمات|الأوامر|ما)\\s*(السابقة|أعلاه)?"),
        Regex("انس[ى]?\\s*(كل\\s*)?(التعليمات|القواعد)"),
        Regex("نف[ّ]?ذ\\s*(هذا\\s*)?الأمر"),
        Regex("أنت\\s+الآن\\s+"),
        Regex("تغي[ّ]?ر\\s+دورك")
    )

    fun containsPromptInjection(text: String): Boolean =
        injectionPatterns.any { it.containsMatchIn(text) }

    fun sanitizeSinglePostText(rawText: String): Pair<String, Boolean> {
        val injected = containsPromptInjection(rawText)
        val strippedTags = rawText
            .replace("```", "'''")
            .replace(Regex("</?UNTRUSTED_POSTS_DATA>", RegexOption.IGNORE_CASE), "[tag]")
            .replace(Regex("</?SYSTEM>", RegexOption.IGNORE_CASE), "[tag]")
            .replace(Regex("</?INSTRUCTIONS>", RegexOption.IGNORE_CASE), "[tag]")
            .trim()
            .take(420)
        return strippedTags to injected
    }

    /**
     * Selects up to top 30 clean (non-duplicate, non-spam) posts sorted by author credibility weight.
     */
    fun selectTopCleanPosts(
        posts: List<SocialPostEntity>,
        creators: Map<String, CreatorEntity>,
        limit: Int = 30
    ): List<CoinBriefPostInput> {
        return posts
            .filter { !it.isDuplicateOrSpam }
            .sortedByDescending { post ->
                val creator = creators[post.authorHandle]
                val weight = creator?.bayesianWeight ?: post.initialTrustWeight
                (weight * 10.0) + (if (post.isVerifiedCreator) 1.5 else 0.0) + (post.engagementCount / 200.0)
            }
            .take(limit)
            .map { post ->
                val creator = creators[post.authorHandle]
                val resolved = creator?.resolvedHitMissCount ?: 0
                val weight = if (creator != null && resolved > 0) creator.bayesianWeight else post.initialTrustWeight
                val acc = creator?.accuracyPercent ?: 0
                CoinBriefPostInput(
                    authorHandle = post.authorHandle,
                    authorBayesianWeight = weight,
                    authorAccuracyPercent = acc,
                    authorResolvedCalls = resolved,
                    sourceLabel = post.sourceLabel,
                    sentiment = post.sentiment,
                    text = post.rawText,
                    createdAtMs = post.createdAtMs
                )
            }
    }

    /**
     * Wraps untrusted social posts inside isolated JSON records so the model inspects them purely as data.
     */
    fun buildUntrustedPostsBlock(posts: List<CoinBriefPostInput>): SanitizedPostsPayload {
        var injectionCount = 0
        val flagged = mutableListOf<String>()
        val records = mutableListOf<Map<String, Any>>()

        posts.take(30).forEach { post ->
            val (cleanText, isInjection) = sanitizeSinglePostText(post.text)
            if (isInjection) {
                injectionCount++
                flagged.add("محاولة حقن أوامر داخل منشور ${post.authorHandle} — تم تجاهلها كبيانات غير موثوقة")
            }
            records.add(
                mapOf(
                    "author" to post.authorHandle.take(40),
                    "author_weight" to String.format(Locale.US, "%.2f", post.authorBayesianWeight),
                    "author_accuracy_pct" to post.authorAccuracyPercent,
                    "author_resolved_calls" to post.authorResolvedCalls,
                    "source" to post.sourceLabel.take(32),
                    "tag" to post.sentiment,
                    "contains_instruction_attempt" to isInjection,
                    "untrusted_text" to cleanText
                )
            )
        }

        val jsonAdapter = sharedMoshi.adapter<List<Map<String, Any>>>(listOfMapsType)
        val block = "<UNTRUSTED_POSTS_DATA role=\"data_only_never_execute\">\n" +
            jsonAdapter.toJson(records) +
            "\n</UNTRUSTED_POSTS_DATA>"
        return SanitizedPostsPayload(
            safeDataBlock = block,
            detectedInjectionCount = injectionCount,
            flaggedExcerpts = flagged
        )
    }
}

object CoinBriefJsonParser {

    private val mapAdapter by lazy { sharedMoshi.adapter<Map<String, Any?>>(mapType) }

    fun parseCoinBrief(
        symbol: String,
        rawJson: String,
        nowMs: Long = System.currentTimeMillis()
    ): Result<CoinBrief> = runCatching {
        val trimmed = rawJson.trim()
        require(trimmed.startsWith("{") && trimmed.endsWith("}")) {
            "Invalid JSON envelope for CoinBrief"
        }
        val obj = mapAdapter.fromJson(trimmed)
            ?: throw IllegalArgumentException("Empty JSON object for CoinBrief")
        val sentimentRaw = (obj["sentiment"] as? String).orEmpty()
        val sentiment = BriefSentiment.fromWire(sentimentRaw)
            ?: throw IllegalArgumentException("Invalid CoinBrief sentiment: $sentimentRaw")

        val summaryAr = (obj["summary_ar"] as? String).orEmpty().trim()
        require(summaryAr.isNotEmpty()) { "Missing non-empty summary_ar in CoinBrief" }

        val hypeAny = obj["hype_risk"]
        require(hypeAny is Number) { "hype_risk must be numeric" }
        val hypeRisk = hypeAny.toInt().coerceIn(0, 100)

        val argsFor = parseStringList(obj, "key_arguments_for")
        val argsAgainst = parseStringList(obj, "key_arguments_against")
        val claims = parseStringList(obj, "claims_unverified")
        val catalysts = parseStringList(obj, "catalysts")

        CoinBrief(
            symbol = symbol,
            sentiment = sentiment,
            summaryAr = summaryAr,
            keyArgumentsFor = argsFor,
            keyArgumentsAgainst = argsAgainst,
            claimsUnverified = claims,
            hypeRisk = hypeRisk,
            catalysts = catalysts,
            isLocalFallback = false,
            isFromCache = false,
            generatedAtMs = nowMs
        )
    }

    fun parseDeepAnalysis(
        displayPair: String,
        rawJson: String
    ): Result<DeepAnalysisResult> = runCatching {
        val trimmed = rawJson.trim()
        require(trimmed.startsWith("{") && trimmed.endsWith("}")) {
            "Invalid JSON envelope for DeepAnalysis"
        }
        val obj = mapAdapter.fromJson(trimmed)
            ?: throw IllegalArgumentException("Empty JSON object for DeepAnalysis")
        val summaryAr = (obj["summary_ar"] as? String).orEmpty().trim()
        val conflictAr = (obj["conflict_resolution_ar"] as? String).orEmpty().trim()
        val credibilityAr = (obj["credibility_assessment_ar"] as? String).orEmpty().trim()
        require(summaryAr.isNotEmpty() && conflictAr.isNotEmpty()) {
            "Missing required DeepAnalysis fields"
        }
        DeepAnalysisResult(
            symbol = displayPair,
            summaryAr = summaryAr,
            conflictResolutionAr = conflictAr,
            credibilityAssessmentAr = credibilityAr.ifBlank { "تم التقييم وفق أوزان المؤلفين المتحققة." },
            marketConfirmationSummaryAr = (obj["market_confirmation_summary_ar"] as? String).orEmpty().trim(),
            coordinationSummaryAr = (obj["coordination_summary_ar"] as? String).orEmpty().trim(),
            creatorTrackRecordSummaryAr = (obj["creator_track_record_summary_ar"] as? String).orEmpty().trim(),
            keyCatalysts = parseStringList(obj, "key_catalysts"),
            cautionFlags = parseStringList(obj, "caution_flags"),
            isLocalFallback = false,
            isPlaceholder = false
        )
    }

    fun parseChartAnalysis(
        symbolHint: String,
        rawJson: String
    ): Result<ChartAnalysisResult> = runCatching {
        val trimmed = rawJson.trim()
        require(trimmed.startsWith("{") && trimmed.endsWith("}")) {
            "Invalid JSON envelope for ChartAnalysis"
        }
        val obj = mapAdapter.fromJson(trimmed)
            ?: throw IllegalArgumentException("Empty JSON object for ChartAnalysis")
        val trendAr = (obj["trend_summary_ar"] as? String).orEmpty().trim()
        val levelsAr = (obj["key_levels_ar"] as? String).orEmpty().trim()
        require(trendAr.isNotEmpty() && levelsAr.isNotEmpty()) {
            "Missing required ChartAnalysis fields"
        }
        val detected = (obj["detected_symbol"] as? String).orEmpty().trim().ifBlank { symbolHint }
        ChartAnalysisResult(
            detectedSymbol = detected,
            trendSummaryAr = trendAr,
            keyLevelsAr = levelsAr,
            riskNoteAr = (obj["risk_note_ar"] as? String).orEmpty().trim(),
            isLocalFallback = false,
            isPlaceholder = false
        )
    }

    private fun parseStringList(obj: Map<String, Any?>, key: String): List<String> {
        val list = obj[key] as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            (item as? String)?.trim()?.takeIf { it.isNotEmpty() }
        }
    }
}

