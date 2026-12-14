package com.example.data.sources

import com.example.domain.model.MarketTick
import com.example.domain.model.SourceId
import com.example.engine.DemoSquareFeedGenerator

class DemoSource(
    private val marketTicksProvider: () -> Map<String, MarketTick>
) : SocialSource {

    override val sourceId: SourceId = SourceId.DEMO
    override val displayNameAr: String = SourceId.DEMO.labelAr
    override val requiresApiKey: Boolean = false
    override val minIntervalMs: Long = 5_000L
    override val initialTrustWeight: Double = SourceId.DEMO.initialTrustWeight

    override suspend fun fetchPosts(since: Long): List<RawPost> {
        val now = System.currentTimeMillis()
        return DemoSquareFeedGenerator.generateDemoPosts(now, marketTicksProvider())
            .map { item ->
                RawPost(
                    id = item.id,
                    source = SourceId.DEMO,
                    authorName = item.authorDisplayName,
                    authorId = item.authorHandle,
                    authorFollowers = item.authorFollowers,
                    isVerifiedAuthor = item.isVerifiedCreator,
                    text = item.text,
                    postUrl = null,
                    engagementCount = if (item.isVerifiedCreator) 120 else 25,
                    isTrendingOnly = false,
                    sourceSentimentHint = null,
                    authorAccountAgeDays = item.authorAccountAgeDays,
                    createdAtMs = item.createdAtMs
                )
            }
            .filter { since <= 0L || it.createdAtMs >= since }
    }

    override suspend fun testConnection(): Result<String> {
        return Result.success("مصدر البيانات التجريبية جاهز")
    }
}
