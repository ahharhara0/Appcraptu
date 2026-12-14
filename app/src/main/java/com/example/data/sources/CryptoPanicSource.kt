package com.example.data.sources

import com.example.data.local.SecureSecretsStore
import com.example.data.remote.BinanceNetworkModule
import com.example.domain.model.SourceId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class CryptoPanicSource(
    private val secretsStore: SecureSecretsStore,
    private val client: OkHttpClient = BinanceNetworkModule.okHttpClient
) : SocialSource {

    override val sourceId: SourceId = SourceId.CRYPTOPANIC
    override val displayNameAr: String = SourceId.CRYPTOPANIC.labelAr
    override val requiresApiKey: Boolean = true
    override val minIntervalMs: Long = 30_000L
    override val initialTrustWeight: Double = SourceId.CRYPTOPANIC.initialTrustWeight

    override suspend fun fetchPosts(since: Long): List<RawPost> = withContext(Dispatchers.IO) {
        val token = secretsStore.getApiKey(SourceId.CRYPTOPANIC)
        if (token.isBlank()) {
            throw IllegalStateException("مفتاح CryptoPanic API غير مُدخل")
        }

        try {
            val importantPosts = fetchByFilter(token, "important", since)
            val hotPosts = runCatching { fetchByFilter(token, "hot", since) }.getOrDefault(emptyList())
            (importantPosts + hotPosts).distinctBy { it.id }
        } catch (e: RateLimitException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException(
                com.example.security.SecretRedactor.safeErrorMessage(
                    e,
                    "تعذر الاتصال بـ CryptoPanic",
                    listOf(token)
                )
            )
        }
    }

    override suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val token = secretsStore.getApiKey(SourceId.CRYPTOPANIC)
            if (token.isBlank()) {
                throw IllegalArgumentException("أدخل مفتاح CryptoPanic API أولاً")
            }
            val posts = fetchByFilter(token, "important", 0L)
            "متصل بنجاح — تم جلب ${posts.size} خبر مهم"
        }.recoverCatching { err ->
            val secrets = listOf(secretsStore.getApiKey(SourceId.CRYPTOPANIC))
            throw IllegalStateException(com.example.security.SecretRedactor.safeErrorMessage(err, "فشل الاتصال بـ CryptoPanic", secrets))
        }
    }

    suspend fun fetchCoinNews(baseSymbol: String, since: Long): List<RawPost> = withContext(Dispatchers.IO) {
        val token = secretsStore.getApiKey(SourceId.CRYPTOPANIC)
        if (token.isBlank()) return@withContext emptyList()
        val cleanBase = baseSymbol.trim().uppercase(Locale.US)
        if (cleanBase.isBlank()) return@withContext emptyList()
        runCatching {
            fetchByFilter(token, "hot", since, currencies = cleanBase)
        }.getOrDefault(emptyList())
    }

    private fun fetchByFilter(
        token: String,
        filter: String,
        since: Long,
        currencies: String? = null
    ): List<RawPost> {
        val currencyParam = if (!currencies.isNullOrBlank()) "&currencies=$currencies" else ""
        val url = "https://cryptopanic.com/api/v1/posts/?auth_token=$token&filter=$filter$currencyParam&public=true"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()

        client.newCall(request).execute().use { response ->
            if (response.code == 429) {
                throw RateLimitException("تم بلوغ حد الطلبات في CryptoPanic (429)")
            }
            if (!response.isSuccessful) {
                throw IllegalStateException("خطأ CryptoPanic HTTP ${response.code}")
            }
            val body = response.body?.string().orEmpty()
            val root = JSONObject(body)
            val results = root.optJSONArray("results") ?: return emptyList()
            val out = mutableListOf<RawPost>()

            for (i in 0 until results.length()) {
                val obj = results.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { "cp_${filter}_$i" }
                val title = obj.optString("title")
                if (title.isBlank()) continue
                val postUrl = obj.optString("url").takeIf { it.isNotBlank() }
                val domain = obj.optString("domain").ifBlank { "cryptopanic.com" }
                val sourceObj = obj.optJSONObject("source")
                val sourceTitle = sourceObj?.optString("title").orEmpty().ifBlank { domain }
                val publishedAt = parseIsoTimestamp(obj.optString("published_at"))
                if (since > 0L && publishedAt < since) continue

                val votes = obj.optJSONObject("votes")
                val pos = votes?.optInt("positive", 0) ?: 0
                val neg = votes?.optInt("negative", 0) ?: 0
                val imp = votes?.optInt("important", 0) ?: 0
                val liked = votes?.optInt("liked", 0) ?: 0
                val engagement = pos + neg + imp + liked

                val sentimentHint = when {
                    pos >= neg + 2 -> "BULLISH"
                    neg >= pos + 2 -> "BEARISH"
                    else -> null
                }

                val currencies = obj.optJSONArray("currencies")
                val codes = buildString {
                    if (currencies != null) {
                        for (c in 0 until currencies.length()) {
                            val code = currencies.optJSONObject(c)?.optString("code").orEmpty()
                            if (code.isNotBlank()) append(" $$code")
                        }
                    }
                }

                out.add(
                    RawPost(
                        id = "cp_$id",
                        source = SourceId.CRYPTOPANIC,
                        authorName = sourceTitle,
                        authorId = "cp_${domain.lowercase()}",
                        authorFollowers = 50_000,
                        isVerifiedAuthor = true,
                        text = "$title$codes".trim(),
                        postUrl = postUrl,
                        engagementCount = engagement,
                        isTrendingOnly = false,
                        sourceSentimentHint = sentimentHint,
                        createdAtMs = publishedAt
                    )
                )
            }
            return out
        }
    }

    private fun parseIsoTimestamp(iso: String): Long {
        if (iso.isBlank()) return System.currentTimeMillis()
        val formats = listOf(
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"
        )
        for (pattern in formats) {
            runCatching {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                return sdf.parse(iso)?.time ?: continue
            }
        }
        return System.currentTimeMillis()
    }
}

class RateLimitException(message: String) : IllegalStateException(message)
