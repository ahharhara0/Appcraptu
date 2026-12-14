package com.example.data.sources

import com.example.data.remote.ExternalFeedClient
import com.example.domain.model.RiskSettings
import com.example.domain.model.SourceId
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Wraps the manual Binance Square import flow (pasted text, imported JSON/CSV/TXT file, or external JSON URL).
 */
class ManualSource(
    private val externalFeedClient: ExternalFeedClient,
    private val externalUrlProvider: () -> String
) : SocialSource {

    override val sourceId: SourceId = SourceId.MANUAL
    override val displayNameAr: String = SourceId.MANUAL.labelAr
    override val requiresApiKey: Boolean = false
    override val minIntervalMs: Long = 10_000L
    override val initialTrustWeight: Double = SourceId.MANUAL.initialTrustWeight

    private val bufferedManualPosts = MutableStateFlow<List<RawPost>>(emptyList())

    fun enqueueRawContent(raw: String, sourceLabel: String = "Binance Square (يدوي)"): List<RawPost> {
        val parsed = externalFeedClient.parseRawContent(raw, sourceLabel).map { item ->
            RawPost(
                id = item.id,
                source = SourceId.MANUAL,
                authorName = item.authorDisplayName,
                authorId = item.authorHandle,
                authorFollowers = item.authorFollowers,
                isVerifiedAuthor = item.isVerifiedCreator,
                text = item.text,
                postUrl = null,
                engagementCount = 0,
                isTrendingOnly = false,
                sourceSentimentHint = null,
                authorAccountAgeDays = item.authorAccountAgeDays,
                createdAtMs = item.createdAtMs
            )
        }
        bufferedManualPosts.value = (parsed + bufferedManualPosts.value).distinctBy { it.id }.take(100)
        return parsed
    }

    override suspend fun fetchPosts(since: Long): List<RawPost> {
        val url = externalUrlProvider().trim()
        val fetched = if (url.startsWith("http://") || url.startsWith("https://")) {
            val res = externalFeedClient.fetchFromUrl(url)
            res.getOrThrow().map { item ->
                RawPost(
                    id = item.id,
                    source = SourceId.MANUAL,
                    authorName = item.authorDisplayName,
                    authorId = item.authorHandle,
                    authorFollowers = item.authorFollowers,
                    isVerifiedAuthor = item.isVerifiedCreator,
                    text = item.text,
                    postUrl = url,
                    engagementCount = 0,
                    isTrendingOnly = false,
                    sourceSentimentHint = null,
                    authorAccountAgeDays = item.authorAccountAgeDays,
                    createdAtMs = item.createdAtMs
                )
            }
        } else {
            emptyList()
        }
        return (fetched + bufferedManualPosts.value)
            .filter { since <= 0L || it.createdAtMs >= since }
            .distinctBy { it.id }
    }

    override suspend fun testConnection(): Result<String> {
        val url = externalUrlProvider().trim()
        if (url.isBlank()) {
            val count = bufferedManualPosts.value.size
            return Result.success("جاهز للاستيراد اليدوي ($count منشور مخزّن)")
        }
        return externalFeedClient.fetchFromUrl(url).map { list ->
            "متصل برابط Binance Square الخارجي — ${list.size} منشور"
        }
    }
}
