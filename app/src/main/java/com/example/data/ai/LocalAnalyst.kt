package com.example.data.ai

import android.graphics.Bitmap
import com.example.data.local.CreatorEntity
import com.example.domain.model.BriefSentiment
import com.example.domain.model.ChartAnalysisResult
import com.example.domain.model.ChatMessage
import com.example.domain.model.CoinBrief
import com.example.domain.model.CoinBriefPostInput
import com.example.domain.model.DeepAnalysisResult
import com.example.domain.model.MarketTick
import com.example.domain.model.MomentumCandidate
import com.example.domain.model.SentimentDirection
import com.example.domain.model.SignalSide
import com.example.engine.SentinelMiniBrain
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Upgraded On-Device LocalAnalyst:
 * Combines:
 *  1) SentinelMiniBrain (Embedded MLP 16->24->12->3 neural model)
 *  2) Negation-aware Arabic/English crypto NLP scoring
 *  3) Live microstructure / OrderBook / Whale Top-Trader / Cross-Exchange synthesis
 * Marks all outputs cleanly with `isLocalFallback = true` when serving as Gemini fallback.
 */
class LocalAnalyst(
    private val miniBrain: SentinelMiniBrain = SentinelMiniBrain()
) : AiAnalystService {
    override val providerName: String = "Sentinel-MiniNet (Local On-Device AI)"

    private val hypeKeywords = listOf(
        "100x", "1000x", "50x", "gem", "to the moon", "guaranteed", "pump now",
        "لا تفوت", "لا تفوتها", "مضمون", "فرصة العمر", "صاروخ"
    )

    private val bullNegations = listOf(
        "not bullish", "no long", "fake breakout", "bull trap", "don't buy",
        "ليست صعودية", "فخ صعودي", "لا تشتري", "مو وقت شراء", "تجنب الشراء"
    )

    private val bearNegations = listOf(
        "not bearish", "bear trap", "don't short", "stop shorting",
        "ليست هبوطية", "فخ هبوطي", "لا تبيع", "توقف عن الشورت"
    )

    override suspend fun summarizeCoinBrief(
        symbol: String,
        displayPair: String,
        cleanPosts: List<CoinBriefPostInput>,
        marketTick: MarketTick?
    ): CoinBrief {
        val validPosts = cleanPosts.take(30)
        if (validPosts.isEmpty()) {
            val neuralNote = marketTick?.let { tick ->
                val side = if (tick.priceChange15mPct >= 0.0) SignalSide.LONG else SignalSide.SHORT
                val pred = miniBrain.predict(miniBrain.buildFeaturesFromTick(tick, side), side)
                " (${pred.modelVersion}: احتمال الاستمرار ${(pred.pContinuation * 100).roundToInt()}%)"
            }.orEmpty()
            return CoinBrief(
                symbol = symbol,
                sentiment = BriefSentiment.MIXED,
                summaryAr = "لا توجد منشورات نظيفة كافية لتلخيص $displayPair محلياً$neuralNote.",
                keyArgumentsFor = emptyList(),
                keyArgumentsAgainst = emptyList(),
                claimsUnverified = emptyList(),
                hypeRisk = 20,
                catalysts = buildMarketCatalysts(marketTick),
                isLocalFallback = true
            )
        }

        var bullScore = 0.0
        var bearScore = 0.0
        val argsFor = mutableListOf<String>()
        val argsAgainst = mutableListOf<String>()
        val unverified = mutableListOf<String>()
        val catalysts = mutableListOf<String>()
        var hypeHits = 0

        for (post in validPosts) {
            val (sanitized, isInjection) = PromptSanitizer.sanitizeSinglePostText(post.text)
            val lower = sanitized.lowercase()
            val weight = post.authorBayesianWeight.coerceIn(0.2, 0.95)

            // Negation-aware sentiment override to prevent bull/bear trap misreads
            val resolvedSentiment = when {
                bullNegations.any { lower.contains(it) } -> "BEARISH"
                bearNegations.any { lower.contains(it) } -> "BULLISH"
                else -> post.sentiment
            }

            when (resolvedSentiment) {
                "BULLISH" -> {
                    bullScore += weight
                    if (argsFor.size < 3 && !isInjection) {
                        argsFor.add("${post.authorHandle} (وزن ${fmt2(weight)}): ${sanitized.take(90)}")
                    }
                }
                "BEARISH" -> {
                    bearScore += weight
                    if (argsAgainst.size < 3 && !isInjection) {
                        argsAgainst.add("${post.authorHandle} (وزن ${fmt2(weight)}): ${sanitized.take(90)}")
                    }
                }
            }
            if (isInjection && unverified.size < 4) {
                unverified.add("نص تجاهل أوامر مشبوه من ${post.authorHandle} — تم تجاهله أمنياً")
                hypeHits += 2
            }
            if (hypeKeywords.any { lower.contains(it) }) {
                hypeHits++
                if (unverified.size < 4) {
                    unverified.add("ادعاء ترويجي غير موثق من ${post.authorHandle}: ${sanitized.take(70)}")
                }
            }
            if (post.sourceLabel.contains("CryptoPanic", ignoreCase = true) && catalysts.size < 3) {
                catalysts.add("خبر موثق: ${sanitized.take(85)}")
            }
        }

        val total = (bullScore + bearScore).coerceAtLeast(0.01)
        val bullShare = bullScore / total
        val sentiment = when {
            bullScore == 0.0 && bearScore == 0.0 -> BriefSentiment.MIXED
            bullShare >= 0.62 -> BriefSentiment.BULL
            bullShare <= 0.38 -> BriefSentiment.BEAR
            else -> BriefSentiment.MIXED
        }

        val hypeRatio = hypeHits.toDouble() / validPosts.size.toDouble()
        val lowAccuracyRatio = validPosts.count { it.authorResolvedCalls >= 2 && it.authorAccuracyPercent < 45 }
            .toDouble() / validPosts.size.toDouble()
        val hypeRisk = ((hypeRatio * 68.0) + (lowAccuracyRatio * 28.0)).roundToInt().coerceIn(8, 95)

        val neuralLine = marketTick?.let { tick ->
            val side = when (sentiment) {
                BriefSentiment.BEAR -> SignalSide.SHORT
                else -> SignalSide.LONG
            }
            val pred = miniBrain.predict(miniBrain.buildFeaturesFromTick(tick, side), side)
            " | MiniNet: نجاح ${pred.rawWinProbPct}% (استمرار ${(pred.pContinuation * 100).roundToInt()}%)"
        }.orEmpty()

        val priceInfo = marketTick?.let { " السعر $${formatPrice(it.lastPrice)}." } ?: ""
        val summaryAr = "ملخص محلي مدمج لـ $displayPair من ${validPosts.size} منشوراً نظيفاً: " +
            "الميل (${sentiment.labelAr})، ضجيج $hypeRisk/100.$priceInfo$neuralLine"

        val allCatalysts = (catalysts + buildMarketCatalysts(marketTick)).distinct().take(4)

        return CoinBrief(
            symbol = symbol,
            sentiment = sentiment,
            summaryAr = summaryAr,
            keyArgumentsFor = argsFor,
            keyArgumentsAgainst = argsAgainst,
            claimsUnverified = unverified,
            hypeRisk = hypeRisk,
            catalysts = allCatalysts,
            isLocalFallback = true
        )
    }

    override suspend fun analyzeCoinDeep(
        candidate: MomentumCandidate,
        cleanPosts: List<CoinBriefPostInput>,
        creators: Map<String, CreatorEntity>,
        coinBrief: CoinBrief?
    ): DeepAnalysisResult {
        val resolvedAuthors = cleanPosts.mapNotNull { creators[it.authorHandle] }.distinctBy { it.handle }
        val avgAcc = if (resolvedAuthors.isNotEmpty()) {
            resolvedAuthors.map { it.accuracyPercent }.average().roundToInt()
        } else 0
        val avgBayesian = if (resolvedAuthors.isNotEmpty()) {
            resolvedAuthors.map { it.bayesianWeight }.average()
        } else 0.30

        val coord = candidate.coordinationReport
        val fut = candidate.futuresConfirmation
        val directionLabel = when (candidate.direction) {
            SentimentDirection.BULLISH -> "صعودي"
            SentimentDirection.BEARISH -> "هبوطي"
            SentimentDirection.CONFLICTED -> "متعارض"
            SentimentDirection.NEUTRAL -> "حيادي"
        }

        val side = if (candidate.direction == SentimentDirection.BEARISH) SignalSide.SHORT else SignalSide.LONG
        val neuralPred = candidate.marketTick?.let { tick ->
            miniBrain.predict(
                features = miniBrain.buildFeaturesFromTick(
                    tick = tick,
                    side = side,
                    socialMomentumPct = candidate.momentumChangePct,
                    suspicionScore = coord?.suspicionScore ?: 0
                ),
                side = side
            )
        }

        val neuralHeadline = neuralPred?.let {
            " • نموذج ${it.modelVersion}: احتمال الاستمرار ${(it.pContinuation * 100).roundToInt()}% " +
                "ومعدل نجاح أولي ${it.rawWinProbPct}% (${it.inferenceLatencyMicros}μs)."
        }.orEmpty()

        val briefText = (coinBrief?.summaryAr
            ?: "رُصد ${candidate.mentions15m} منشوراً نظيفاً خلال 15 دقيقة باتجاه ($directionLabel) وزخم +${candidate.momentumChangePct}%.") + neuralHeadline

        val marketSummary = if (fut != null) {
            "درجة تأكيد السوق والبنية المجهرية: ${if (fut.score >= 0) "+" else ""}${fut.score}/100 — " +
                fut.reasons.take(2).joinToString(" | ").ifBlank { "ضمن النطاق الاعتيادي" }
        } else {
            "بيانات تأكيد Futures الجزئية غير مكتملة؛ الاعتماد على السيولة والسعر الفوري."
        }

        val coordSummary = if (coord != null) {
            if (coord.isSuspicious) {
                "تنبيه حملة مشبوهة (${coord.suspicionScore}/100): ${coord.reasons.joinToString("؛ ")}"
            } else {
                "لا توجد مؤشرات حملة منسقة (درجة الاشتباه ${coord.suspicionScore}/100)."
            }
        } else {
            "لم تُسجل اشتباهات تنسيق للعملة."
        }

        val creatorSummary = if (resolvedAuthors.isNotEmpty()) {
            "شارك ${resolvedAuthors.size} مؤلفين بسجل متحقق بمتوسط دقة $avgAcc% ووزن Bayesian ${fmt2(avgBayesian)}."
        } else {
            "أغلب المتحدثين في النافذة الحالية جدد أو بلا سجل متحقق كافٍ (يُعاملون بوزن تحفظي)."
        }

        val cautionFlags = buildList {
            add("تحليل محلي مدمج (Sentinel-MiniNet) — يعمل دون إنترنت/حصة Gemini")
            if (coord?.isSuspicious == true) add("تحذير: حملة مشبوهة مكتشفة (${coord.suspicionScore}/100)")
            if (fut?.isCrowdedReversalWarning == true) add("تحذير: تمويل مرتفع وازدحام مراكز")
            if (coinBrief != null && coinBrief.hypeRisk > 75) add("تحذير: مستوى ضجيج مرتفع (${coinBrief.hypeRisk}/100)")
        }

        val catalysts = (coinBrief?.catalysts.orEmpty() +
            neuralPred?.topDriversAr.orEmpty() +
            candidate.topReasons).distinct().take(4)

        return DeepAnalysisResult(
            symbol = candidate.displayPair,
            summaryAr = briefText,
            conflictResolutionAr = if (candidate.direction == SentimentDirection.CONFLICTED) {
                "تعارض واضح (${candidate.bullishCount} صعود مقابل ${candidate.bearishCount} هبوط)؛ يُرجّح انتظار حسم التأكيد السوقي."
            } else {
                "اتساق نسبي حول الاتجاه $directionLabel مع متابعة تأكيد Open Interest ودفتر الأوامر."
            },
            credibilityAssessmentAr = creatorSummary,
            marketConfirmationSummaryAr = marketSummary,
            coordinationSummaryAr = coordSummary,
            creatorTrackRecordSummaryAr = creatorSummary,
            keyCatalysts = catalysts,
            cautionFlags = cautionFlags,
            isLocalFallback = true,
            isPlaceholder = false
        )
    }

    override suspend fun analyzeChartImage(
        bitmap: Bitmap,
        symbolHint: String
    ): ChartAnalysisResult {
        val pair = symbolHint.ifBlank { "BTC/USDT" }
        val sizeText = runCatching { "${bitmap.width}×${bitmap.height}" }.getOrDefault("شارت")
        return ChartAnalysisResult(
            detectedSymbol = pair,
            trendSummaryAr = "تحليل محلي (بدون Gemini Vision): تم استلام صورة الشارت ($sizeText) لزوج $pair. اعتمد على بيانات الشموع الحية ودفتر الأوامر في التوصية.",
            keyLevelsAr = "يتطلب استخراج مستويات الدعم والمقاومة البصرية اتصال Gemini Vision عبر Firebase App Check.",
            riskNoteAr = "تحقق من مستويات السيولة ووقف الخسارة المحسوب من ATR قبل أي قرار يدوي.",
            isLocalFallback = true,
            isPlaceholder = false
        )
    }

    override suspend fun chatWithAnalyst(
        history: List<ChatMessage>,
        userQuestion: String,
        appContextSnapshot: String
    ): ChatAnalystReply {
        val cleanQuestion = PromptSanitizer.sanitizeSinglePostText(userQuestion).first
        val reply = "تحليل محلي مدمج (Sentinel-MiniNet AI):\n" +
            "بناءً على بيانات الماسح والتدفق الحي والمؤشرات الحالية:\n" +
            appContextSnapshot.take(650) +
            "\n\n• بخصوص سؤالك: \"$cleanQuestion\"\n" +
            "• التزم بوقف الخسارة الهيكلي ومراقبة دفتر الأوامر قبل الدخول."
        return ChatAnalystReply(text = reply, isLocalFallback = true)
    }

    override fun streamChatWithAnalyst(
        history: List<ChatMessage>,
        userQuestion: String,
        appContextSnapshot: String
    ): Flow<AnalystStreamChunk> = flow {
        val reply = chatWithAnalyst(history, userQuestion, appContextSnapshot)
        emit(AnalystStreamChunk(partialText = reply.text, isFinal = true, isLocalFallback = true))
    }

    private fun buildMarketCatalysts(tick: MarketTick?): List<String> {
        if (tick == null) return emptyList()
        val list = mutableListOf<String>()
        tick.oiChange15mPct?.let { list.add("تغير Open Interest 15د: ${fmt2(it)}%") }
        tick.orderBookImbalancePct?.let {
            list.add("عدم توازن دفتر الأوامر: ${if (it >= 0) "+" else ""}${fmt2(it)}%")
        }
        tick.topTraderLongAccountRatioPct?.let {
            list.add("انحياز كبار المتداولين Top 20%: ${fmt2(it)}% Long")
        }
        tick.crossExchangeAgreementScore?.let {
            list.add("توافق Bybit/OKX: ${if (it >= 0) "+" else ""}$it/100")
        }
        if (tick.whalePrintCount15m > 0) {
            list.add("صفقات حيتان >= $25K (15د): ${tick.whalePrintCount15m} (صافي ${fmt2(tick.whaleNetBuyUsdt15m)}$)")
        }
        return list.take(4)
    }

    private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)

    private fun formatPrice(value: Double): String = when {
        value >= 1000.0 -> String.format(Locale.US, "%,.2f", value)
        value >= 1.0 -> String.format(Locale.US, "%.2f", value)
        value >= 0.01 -> String.format(Locale.US, "%.4f", value)
        else -> String.format(Locale.US, "%.6f", value)
    }
}
