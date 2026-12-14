package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.local.CreatorEntity
import com.example.data.local.SocialPostEntity
import com.example.domain.model.ChartAnalysisResult
import com.example.domain.model.ChatMessage
import com.example.domain.model.CoinBrief
import com.example.domain.model.CoinBriefPostInput
import com.example.domain.model.DeepAnalysisResult
import com.example.domain.model.MarketTick
import com.example.domain.model.MomentumCandidate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val TAG = "ResilientAiAnalyst"
private const val COIN_BRIEF_CACHE_TTL_MS = 15 * 60_000L
private const val TOP_SCANNER_COIN_CAP = 8

/**
 * Coordinates GeminiAnalyst (Firebase AI Logic) with automatic fallback to LocalAnalyst,
 * 15-minute CoinBrief caching, top-8 scanner cap, and daily quota enforcement.
 */
class ResilientAiAnalystService(
    private val geminiAnalyst: AiAnalystService,
    private val localAnalyst: AiAnalystService = LocalAnalyst(),
    private val quotaGate: GeminiQuotaGate,
    private val timeProvider: () -> Long = { System.currentTimeMillis() },
    private val cacheTtlMs: Long = COIN_BRIEF_CACHE_TTL_MS,
    private val topCoinCap: Int = TOP_SCANNER_COIN_CAP
) : AiAnalystService {

    override val providerName: String = "ResilientAiAnalyst"

    private data class CacheEntry(
        val brief: CoinBrief,
        val storedAtMs: Long
    )

    private val cacheMutex = Mutex()
    private val briefCache = HashMap<String, CacheEntry>()

    suspend fun getCachedBriefIfValid(symbol: String): CoinBrief? {
        val now = timeProvider()
        return cacheMutex.withLock {
            val entry = briefCache[symbol] ?: return@withLock null
            if ((now - entry.storedAtMs) < cacheTtlMs) {
                entry.brief.copy(isFromCache = true)
            } else {
                briefCache.remove(symbol)
                null
            }
        }
    }

    /**
     * Summarizes up to top 8 momentum candidates using Gemini (with 15m cache & daily cap),
     * automatically falling back to LocalAnalyst on any failure or quota exhaustion.
     */
    suspend fun enrichTopCandidatesWithBriefs(
        candidates: List<MomentumCandidate>,
        postsBySymbol: Map<String, List<SocialPostEntity>>,
        creators: Map<String, CreatorEntity>
    ): List<MomentumCandidate> {
        if (candidates.isEmpty()) return candidates
        return candidates.mapIndexed { index, candidate ->
            if (index >= topCoinCap) {
                // Cost guard: never invoke Gemini beyond the top 8 ranked scanner coins
                val cached = getCachedBriefIfValid(candidate.symbol)
                if (cached != null) candidate.copy(coinBrief = cached) else candidate
            } else {
                val cleanPosts = PromptSanitizer.selectTopCleanPosts(
                    posts = postsBySymbol[candidate.symbol].orEmpty(),
                    creators = creators,
                    limit = 30
                )
                if (cleanPosts.isEmpty()) {
                    candidate
                } else {
                    val brief = summarizeCoinBrief(
                        symbol = candidate.symbol,
                        displayPair = candidate.displayPair,
                        cleanPosts = cleanPosts,
                        marketTick = candidate.marketTick
                    )
                    candidate.copy(coinBrief = brief)
                }
            }
        }
    }

    override suspend fun summarizeCoinBrief(
        symbol: String,
        displayPair: String,
        cleanPosts: List<CoinBriefPostInput>,
        marketTick: MarketTick?
    ): CoinBrief {
        getCachedBriefIfValid(symbol)?.let { return it }

        val top30 = cleanPosts.take(30)
        val now = timeProvider()
        val allowed = quotaGate.tryConsumeQuota(now)
        if (!allowed) {
            return localAnalyst.summarizeCoinBrief(symbol, displayPair, top30, marketTick)
                .copy(isLocalFallback = true, generatedAtMs = now)
        }

        return try {
            val brief = geminiAnalyst.summarizeCoinBrief(symbol, displayPair, top30, marketTick)
                .copy(isLocalFallback = false, isFromCache = false, generatedAtMs = now)
            cacheMutex.withLock {
                briefCache[symbol] = CacheEntry(brief, now)
            }
            brief
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logWarn("Gemini CoinBrief failed for $symbol, falling back to LocalAnalyst", e)
            localAnalyst.summarizeCoinBrief(symbol, displayPair, top30, marketTick)
                .copy(isLocalFallback = true, generatedAtMs = now)
        }
    }

    override suspend fun analyzeCoinDeep(
        candidate: MomentumCandidate,
        cleanPosts: List<CoinBriefPostInput>,
        creators: Map<String, CreatorEntity>,
        coinBrief: CoinBrief?
    ): DeepAnalysisResult {
        val now = timeProvider()
        val allowed = quotaGate.tryConsumeQuota(now)
        if (!allowed) {
            return localAnalyst.analyzeCoinDeep(candidate, cleanPosts, creators, coinBrief)
                .copy(isLocalFallback = true)
        }
        return try {
            geminiAnalyst.analyzeCoinDeep(candidate, cleanPosts, creators, coinBrief)
                .copy(isLocalFallback = false, isPlaceholder = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logWarn("Gemini DeepAnalysis failed for ${candidate.symbol}, falling back to LocalAnalyst", e)
            localAnalyst.analyzeCoinDeep(candidate, cleanPosts, creators, coinBrief)
                .copy(isLocalFallback = true)
        }
    }

    override suspend fun analyzeChartImage(
        bitmap: Bitmap,
        symbolHint: String
    ): ChartAnalysisResult {
        val now = timeProvider()
        val allowed = quotaGate.tryConsumeQuota(now)
        if (!allowed) {
            return localAnalyst.analyzeChartImage(bitmap, symbolHint)
                .copy(isLocalFallback = true)
        }
        return try {
            geminiAnalyst.analyzeChartImage(bitmap, symbolHint)
                .copy(isLocalFallback = false, isPlaceholder = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logWarn("Gemini ChartVision failed, falling back to LocalAnalyst", e)
            localAnalyst.analyzeChartImage(bitmap, symbolHint)
                .copy(isLocalFallback = true)
        }
    }

    override suspend fun chatWithAnalyst(
        history: List<ChatMessage>,
        userQuestion: String,
        appContextSnapshot: String
    ): ChatAnalystReply {
        val now = timeProvider()
        val allowed = quotaGate.tryConsumeQuota(now)
        if (!allowed) {
            return localAnalyst.chatWithAnalyst(history, userQuestion, appContextSnapshot)
                .copy(isLocalFallback = true)
        }
        return try {
            geminiAnalyst.chatWithAnalyst(history, userQuestion, appContextSnapshot)
                .copy(isLocalFallback = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logWarn("Gemini chat failed, falling back to LocalAnalyst", e)
            localAnalyst.chatWithAnalyst(history, userQuestion, appContextSnapshot)
                .copy(isLocalFallback = true)
        }
    }

    override fun streamChatWithAnalyst(
        history: List<ChatMessage>,
        userQuestion: String,
        appContextSnapshot: String
    ): Flow<AnalystStreamChunk> = flow {
        val now = timeProvider()
        val allowed = quotaGate.tryConsumeQuota(now)
        if (!allowed) {
            emitAll(localAnalyst.streamChatWithAnalyst(history, userQuestion, appContextSnapshot))
            return@flow
        }

        var emittedAny = false
        geminiAnalyst.streamChatWithAnalyst(history, userQuestion, appContextSnapshot)
            .catch { e ->
                if (e is CancellationException) throw e
                logWarn("Gemini streaming chat failed, falling back to LocalAnalyst", e)
                if (!emittedAny) {
                    emitAll(localAnalyst.streamChatWithAnalyst(history, userQuestion, appContextSnapshot))
                } else {
                    val local = localAnalyst.chatWithAnalyst(history, userQuestion, appContextSnapshot)
                    emit(AnalystStreamChunk(partialText = local.text, isFinal = true, isLocalFallback = true))
                }
            }
            .collect { chunk ->
                emittedAny = true
                emit(chunk)
            }
    }

    suspend fun clearCache() {
        cacheMutex.withLock { briefCache.clear() }
    }

    private fun logWarn(message: String, tr: Throwable? = null) {
        runCatching { Log.w(TAG, message, tr) }
    }
}
