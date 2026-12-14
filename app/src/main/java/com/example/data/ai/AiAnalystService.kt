package com.example.data.ai

import android.graphics.Bitmap
import com.example.data.local.CreatorEntity
import com.example.domain.model.ChartAnalysisResult
import com.example.domain.model.ChatMessage
import com.example.domain.model.CoinBrief
import com.example.domain.model.CoinBriefPostInput
import com.example.domain.model.DeepAnalysisResult
import com.example.domain.model.MarketTick
import com.example.domain.model.MomentumCandidate
import kotlinx.coroutines.flow.Flow

data class ChatAnalystReply(
    val text: String,
    val isLocalFallback: Boolean = false
)

data class AnalystStreamChunk(
    val partialText: String,
    val isFinal: Boolean = false,
    val isLocalFallback: Boolean = false
)

/**
 * Single AI Analyst boundary with cloud (GeminiAnalyst) and offline/fallback (LocalAnalyst) implementations.
 */
interface AiAnalystService {
    val providerName: String

    suspend fun summarizeCoinBrief(
        symbol: String,
        displayPair: String,
        cleanPosts: List<CoinBriefPostInput>,
        marketTick: MarketTick?
    ): CoinBrief

    suspend fun analyzeCoinDeep(
        candidate: MomentumCandidate,
        cleanPosts: List<CoinBriefPostInput>,
        creators: Map<String, CreatorEntity>,
        coinBrief: CoinBrief?
    ): DeepAnalysisResult

    suspend fun analyzeChartImage(
        bitmap: Bitmap,
        symbolHint: String
    ): ChartAnalysisResult

    suspend fun chatWithAnalyst(
        history: List<ChatMessage>,
        userQuestion: String,
        appContextSnapshot: String
    ): ChatAnalystReply

    fun streamChatWithAnalyst(
        history: List<ChatMessage>,
        userQuestion: String,
        appContextSnapshot: String
    ): Flow<AnalystStreamChunk>
}

interface GeminiQuotaGate {
    suspend fun tryConsumeQuota(nowMs: Long = System.currentTimeMillis()): Boolean
}
