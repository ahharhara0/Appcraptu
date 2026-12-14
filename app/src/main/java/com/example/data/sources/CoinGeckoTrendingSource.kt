package com.example.data.sources

import com.example.data.local.SecureSecretsStore
import com.example.data.remote.BinanceNetworkModule
import com.example.domain.model.SourceId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Fetches trending searches from CoinGecko.
 * Marked as isTrendingOnly = true so it boosts interest/controversy velocity without acting as a bullish/bearish call.
 */
class CoinGeckoTrendingSource(
    private val secretsStore: SecureSecretsStore,
    private val client: OkHttpClient = BinanceNetworkModule.okHttpClient
) : SocialSource {

    override val sourceId: SourceId = SourceId.COINGECKO_TRENDING
    override val displayNameAr: String = SourceId.COINGECKO_TRENDING.labelAr
    override val requiresApiKey: Boolean = false
    override val minIntervalMs: Long = 30_000L
    override val initialTrustWeight: Double = SourceId.COINGECKO_TRENDING.initialTrustWeight

    override suspend fun fetchPosts(since: Long): List<RawPost> = withContext(Dispatchers.IO) {
        val key = secretsStore.getApiKey(SourceId.COINGECKO_TRENDING)
        val reqBuilder = Request.Builder()
            .url("https://api.coingecko.com/api/v3/search/trending")
            .header("Accept", "application/json")
        if (key.isNotBlank()) {
            reqBuilder.header("x-cg-demo-api-key", key)
        }

        client.newCall(reqBuilder.build()).execute().use { response ->
            if (response.code == 429) {
                throw RateLimitException("تم بلوغ حد الطلبات في CoinGecko (429)")
            }
            if (!response.isSuccessful) {
                throw IllegalStateException("خطأ CoinGecko HTTP ${response.code}")
            }
            val body = response.body?.string().orEmpty()
            val coins = JSONObject(body).optJSONArray("coins") ?: return@withContext emptyList()
            val now = System.currentTimeMillis()
            val out = mutableListOf<RawPost>()

            for (i in 0 until coins.length()) {
                val item = coins.optJSONObject(i)?.optJSONObject("item") ?: continue
                val symbol = item.optString("symbol").uppercase()
                val name = item.optString("name")
                val slug = item.optString("id")
                val score = item.optInt("score", i)
                val marketRank = item.optInt("market_cap_rank", 0)
                if (symbol.isBlank()) continue

                out.add(
                    RawPost(
                        id = "cg_trend_${slug}_${now / 60_000L}",
                        source = SourceId.COINGECKO_TRENDING,
                        authorName = "CoinGecko Trending",
                        authorId = "@coingecko_trending",
                        authorFollowers = 100_000,
                        isVerifiedAuthor = true,
                        text = "$symbol ($name) trending #${score + 1} on CoinGecko search interest (MCap #$marketRank)",
                        postUrl = "https://www.coingecko.com/en/coins/$slug",
                        engagementCount = (20 - score).coerceAtLeast(1) * 100,
                        isTrendingOnly = true,
                        sourceSentimentHint = null,
                        createdAtMs = now - (i * 15_000L)
                    )
                )
            }
            out
        }
    }

    override suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val items = fetchPosts(0L)
            "متصل بنجاح — ${items.size} عملة رائجة حالياً في CoinGecko"
        }.recoverCatching { err ->
            val secrets = listOf(secretsStore.getApiKey(SourceId.COINGECKO_TRENDING))
            throw IllegalStateException(
                com.example.security.SecretRedactor.safeErrorMessage(err, "فشل الاتصال بـ CoinGecko", secrets)
            )
        }
    }
}
