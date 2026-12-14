package com.example.data.sources

import com.example.data.local.SecureSecretsStore
import com.example.data.remote.BinanceNetworkModule
import com.example.domain.model.SourceId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Fetches latest posts from r/CryptoCurrency and r/binance via the official Reddit OAuth2 API.
 */
class RedditSource(
    private val secretsStore: SecureSecretsStore,
    private val client: OkHttpClient = BinanceNetworkModule.okHttpClient
) : SocialSource {

    override val sourceId: SourceId = SourceId.REDDIT
    override val displayNameAr: String = SourceId.REDDIT.labelAr
    override val requiresApiKey: Boolean = true
    override val minIntervalMs: Long = 15_000L
    override val initialTrustWeight: Double = SourceId.REDDIT.initialTrustWeight

    @Volatile
    private var cachedToken: String? = null

    @Volatile
    private var tokenExpiresAtMs: Long = 0L

    override suspend fun fetchPosts(since: Long): List<RawPost> = withContext(Dispatchers.IO) {
        val token = getOrRefreshAccessToken()
        val request = Request.Builder()
            .url("https://oauth.reddit.com/r/CryptoCurrency+binance/new.json?limit=25")
            .header("Authorization", "Bearer $token")
            .header("User-Agent", "android:com.aistudio.sentinel:v1.0")
            .header("Accept", "application/json")
            .build()

        client.newCall(request).execute().use { response ->
            if (response.code == 429) {
                throw RateLimitException("تم بلوغ حد الطلبات في Reddit (429)")
            }
            if (response.code == 401) {
                cachedToken = null
                throw IllegalStateException("رفض توكن Reddit OAuth (401)")
            }
            if (!response.isSuccessful) {
                throw IllegalStateException("خطأ Reddit HTTP ${response.code}")
            }

            val body = response.body?.string().orEmpty()
            parseListing(body, since)
        }
    }

    suspend fun searchCoinPosts(baseSymbol: String, since: Long): List<RawPost> = withContext(Dispatchers.IO) {
        val cleanBase = baseSymbol.trim().uppercase(java.util.Locale.US)
        if (cleanBase.isBlank()) return@withContext emptyList()
        runCatching {
            val token = getOrRefreshAccessToken()
            val encoded = java.net.URLEncoder.encode(cleanBase, "UTF-8")
            val request = Request.Builder()
                .url("https://oauth.reddit.com/r/CryptoCurrency+binance/search.json?q=$encoded&restrict_sr=1&sort=new&t=day&limit=20")
                .header("Authorization", "Bearer $token")
                .header("User-Agent", "android:com.aistudio.sentinel:v1.0")
                .header("Accept", "application/json")
                .build()
            client.newCall(request).execute().use { response ->
                if (response.code == 401) {
                    cachedToken = null
                    return@runCatching emptyList()
                }
                if (!response.isSuccessful) return@runCatching emptyList()
                parseListing(response.body?.string().orEmpty(), since)
            }
        }.getOrDefault(emptyList())
    }

    private fun parseListing(body: String, since: Long): List<RawPost> {
        val children = JSONObject(body)
            .optJSONObject("data")
            ?.optJSONArray("children")
            ?: return emptyList()

        val out = mutableListOf<RawPost>()
        for (i in 0 until children.length()) {
            val data = children.optJSONObject(i)?.optJSONObject("data") ?: continue
            val id = data.optString("id").ifBlank { "rd_$i" }
            val title = data.optString("title")
            val bodyText = data.optString("selftext").take(260)
            val fullText = "$title $bodyText".trim()
            if (fullText.isBlank()) continue

            val author = data.optString("author").ifBlank { "redditor" }
            if (author == "[deleted]" || author == "AutoModerator") continue

            val createdUtcSec = data.optDouble("created_utc", 0.0).toLong()
            val createdAtMs = if (createdUtcSec > 0L) createdUtcSec * 1000L else System.currentTimeMillis()
            if (since > 0L && createdAtMs < since) continue

            val permalink = data.optString("permalink")
            val ups = data.optInt("ups", 0)
            val comments = data.optInt("num_comments", 0)

            out.add(
                RawPost(
                    id = "rd_$id",
                    source = SourceId.REDDIT,
                    authorName = "u/$author",
                    authorId = "reddit_$author",
                    authorFollowers = (ups * 20).coerceAtLeast(500),
                    isVerifiedAuthor = ups >= 50,
                    text = fullText,
                    postUrl = if (permalink.isNotBlank()) "https://www.reddit.com$permalink" else null,
                    engagementCount = ups + comments,
                    isTrendingOnly = false,
                    sourceSentimentHint = null,
                    createdAtMs = createdAtMs
                )
            )
        }
        return out
    }

    override suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val posts = fetchPosts(0L)
            "متصل بـ Reddit OAuth — تم جلب ${posts.size} منشور"
        }.recoverCatching { err ->
            val secrets = listOf(
                secretsStore.getApiKey(SourceId.REDDIT),
                secretsStore.getRedditClientSecret()
            )
            throw IllegalStateException(
                com.example.security.SecretRedactor.safeErrorMessage(err, "فشل الاتصال بـ Reddit", secrets)
            )
        }
    }

    private fun getOrRefreshAccessToken(): String {
        val now = System.currentTimeMillis()
        val existing = cachedToken
        if (!existing.isNullOrBlank() && now < tokenExpiresAtMs - 30_000L) {
            return existing
        }

        val clientId = secretsStore.getApiKey(SourceId.REDDIT)
        val clientSecret = secretsStore.getRedditClientSecret()
        if (clientId.isBlank() || clientSecret.isBlank()) {
            throw IllegalStateException("مفاتيح Reddit OAuth مطلوبة (Client ID و Client Secret)")
        }

        val formBody = FormBody.Builder()
            .add("grant_type", "client_credentials")
            .build()
        val request = Request.Builder()
            .url("https://www.reddit.com/api/v1/access_token")
            .header("Authorization", Credentials.basic(clientId, clientSecret))
            .header("User-Agent", "android:com.aistudio.sentinel:v1.0")
            .post(formBody)
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("فشل مصادقة Reddit OAuth HTTP ${response.code}")
            }
            val json = JSONObject(response.body?.string().orEmpty())
            val token = json.optString("access_token")
            if (token.isBlank()) {
                throw IllegalStateException("لم يرجع Reddit رمز access_token")
            }
            val expiresInSec = json.optLong("expires_in", 3600L)
            cachedToken = token
            tokenExpiresAtMs = now + expiresInSec * 1000L
            return token
        }
    }
}
