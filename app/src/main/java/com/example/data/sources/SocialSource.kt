package com.example.data.sources

import com.example.domain.model.SourceId

data class RawPost(
    val id: String,
    val source: SourceId,
    val authorName: String,
    val authorId: String,
    val authorFollowers: Int = 1000,
    val isVerifiedAuthor: Boolean = false,
    val text: String,
    val postUrl: String? = null,
    val engagementCount: Int = 0,
    val isTrendingOnly: Boolean = false,
    val sourceSentimentHint: String? = null, // "BULLISH", "BEARISH", or null
    val authorAccountAgeDays: Int = 180,
    val createdAtMs: Long = System.currentTimeMillis()
)

interface SocialSource {
    val sourceId: SourceId
    val displayNameAr: String
    val requiresApiKey: Boolean
    val minIntervalMs: Long
    val initialTrustWeight: Double

    suspend fun fetchPosts(since: Long): List<RawPost>

    suspend fun testConnection(): Result<String>
}
