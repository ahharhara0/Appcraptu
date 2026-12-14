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

/**
 * Reads public Telegram channel posts:
 * 1) Via official Bot API (`getUpdates`) when a Bot Token is provided
 * 2) Via public web preview bridge (`https://t.me/s/{channel}`) when no token is configured
 *    and `isPublicWebFallbackEnabled()` is true.
 */
class TelegramSource(
    private val secretsStore: SecureSecretsStore,
    private val client: OkHttpClient = BinanceNetworkModule.okHttpClient,
    private val isPublicWebFallbackEnabled: () -> Boolean = { true }
) : SocialSource {

    override val sourceId: SourceId = SourceId.TELEGRAM
    override val displayNameAr: String = SourceId.TELEGRAM.labelAr
    override val requiresApiKey: Boolean = false
    override val minIntervalMs: Long = 10_000L
    override val initialTrustWeight: Double = SourceId.TELEGRAM.initialTrustWeight

    override suspend fun fetchPosts(since: Long): List<RawPost> = withContext(Dispatchers.IO) {
        val token = secretsStore.getApiKey(SourceId.TELEGRAM)
        val channels = parseChannelHandles(secretsStore.loadSourcesConfig().telegramChannels)

        if (token.isNotBlank()) {
            return@withContext fetchViaBotApi(token, channels.toSet(), since)
        }

        if (!isPublicWebFallbackEnabled()) {
            throw IllegalStateException("توكن Telegram غير مُدخل وجسر القنوات العامة معطّل")
        }

        val targetChannels = channels.ifEmpty { DEFAULT_PUBLIC_CHANNELS }
        val allOut = mutableListOf<RawPost>()
        for (channel in targetChannels.take(5)) {
            runCatching {
                fetchViaPublicWeb(channel, since)
            }.getOrNull()?.let { allOut.addAll(it) }
        }
        allOut
    }

    private fun fetchViaBotApi(
        token: String,
        allowedChannels: Set<String>,
        since: Long
    ): List<RawPost> {
        val url = "https://api.telegram.org/bot$token/getUpdates?limit=50&allowed_updates=[\"channel_post\",\"message\"]"
        val request = Request.Builder().url(url).build()

        try {
            client.newCall(request).execute().use { response ->
                if (response.code == 429) {
                    throw RateLimitException("تم بلوغ حد الطلبات في Telegram (429)")
                }
                if (!response.isSuccessful) {
                    throw IllegalStateException("خطأ Telegram Bot API HTTP ${response.code}")
                }
                val root = JSONObject(response.body?.string().orEmpty())
                if (!root.optBoolean("ok", false)) {
                    throw IllegalStateException(root.optString("description").ifBlank { "فشل قراءة Telegram" })
                }
                val updates = root.optJSONArray("result") ?: return emptyList()
                val out = mutableListOf<RawPost>()

                for (i in 0 until updates.length()) {
                    val upd = updates.optJSONObject(i) ?: continue
                    val msg = upd.optJSONObject("channel_post") ?: upd.optJSONObject("message") ?: continue
                    val text = msg.optString("text").ifBlank { msg.optString("caption") }
                    if (text.isBlank()) continue

                    val chat = msg.optJSONObject("chat") ?: continue
                    val chatUsername = chat.optString("username").lowercase(Locale.US)
                    val chatId = chat.optLong("id", 0L).toString()
                    val chatTitle = chat.optString("title").ifBlank { "@$chatUsername" }

                    if (allowedChannels.isNotEmpty() &&
                        chatUsername !in allowedChannels &&
                        chatId !in allowedChannels
                    ) {
                        continue
                    }

                    val dateSec = msg.optLong("date", 0L)
                    val createdAtMs = if (dateSec > 0L) dateSec * 1000L else System.currentTimeMillis()
                    if (since > 0L && createdAtMs < since) continue

                    val messageId = msg.optLong("message_id", i.toLong())
                    val views = msg.optInt("views", 0)
                    val forwards = msg.optInt("forwards", 0)
                    val handle = if (chatUsername.isNotBlank()) "@$chatUsername" else "tg_$chatId"
                    val postUrl = if (chatUsername.isNotBlank()) "https://t.me/$chatUsername/$messageId" else null

                    out.add(
                        RawPost(
                            id = "tg_${chatId}_$messageId",
                            source = SourceId.TELEGRAM,
                            authorName = chatTitle,
                            authorId = handle,
                            authorFollowers = views.coerceAtLeast(1000),
                            isVerifiedAuthor = chatUsername.isNotBlank(),
                            text = text,
                            postUrl = postUrl,
                            engagementCount = views + forwards,
                            isTrendingOnly = false,
                            sourceSentimentHint = null,
                            createdAtMs = createdAtMs
                        )
                    )
                }
                return out
            }
        } catch (e: RateLimitException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException(
                com.example.security.SecretRedactor.safeErrorMessage(
                    e,
                    "تعذر الاتصال بـ Telegram",
                    listOf(token)
                )
            )
        }
    }

    private fun fetchViaPublicWeb(channelHandle: String, sinceMs: Long): List<RawPost> {
        val cleanHandle = channelHandle.removePrefix("@").lowercase(Locale.US)
        if (cleanHandle.isBlank()) return emptyList()
        val request = Request.Builder()
            .url("https://t.me/s/$cleanHandle")
            .header("User-Agent", "SentinelAI/2.0")
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 429) {
                throw RateLimitException("تم بلوغ حد طلبات Telegram Web (429)")
            }
            if (!response.isSuccessful) {
                throw IllegalStateException("تعذر فتح قناة @$cleanHandle (HTTP ${response.code})")
            }
            val html = response.body?.string().orEmpty()
            return parsePublicTelegramChannelHtml(cleanHandle, html, sinceMs)
        }
    }

    override suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val token = secretsStore.getApiKey(SourceId.TELEGRAM)
            val channels = parseChannelHandles(secretsStore.loadSourcesConfig().telegramChannels)
            if (token.isNotBlank()) {
                val req = Request.Builder().url("https://api.telegram.org/bot$token/getMe").build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("توكن Telegram غير صالح (HTTP ${resp.code})")
                    }
                    val json = JSONObject(resp.body?.string().orEmpty())
                    if (!json.optBoolean("ok", false)) {
                        throw IllegalStateException(json.optString("description").ifBlank { "فشل التحقق من البوت" })
                    }
                    val botUser = json.optJSONObject("result")?.optString("username").orEmpty()
                    "متصل بالبوت @$botUser (${channels.size} قنوات محددة)"
                }
            } else {
                val testChannel = channels.firstOrNull() ?: DEFAULT_PUBLIC_CHANNELS.first()
                val posts = fetchViaPublicWeb(testChannel, 0L)
                "متصل بجسر القنوات العامة @$testChannel (${posts.size} منشوراً مقروءاً بدون توكن)"
            }
        }.recoverCatching { err ->
            val secrets = listOf(secretsStore.getApiKey(SourceId.TELEGRAM))
            throw IllegalStateException(com.example.security.SecretRedactor.safeErrorMessage(err, "فشل التحقق من Telegram", secrets))
        }
    }

    companion object {
        private val DEFAULT_PUBLIC_CHANNELS = listOf("binance_announcements")

        private val MESSAGE_BLOCK_REGEX = Regex(
            """data-post="([^"]+)"(.*?)</div>\s*</div>\s*</div>""",
            setOf(RegexOption.DOT_MATCHES_ALL)
        )
        private val TEXT_REGEX = Regex(
            """<div class="tgme_widget_message_text[^"]*"[^>]*>(.*?)</div>""",
            setOf(RegexOption.DOT_MATCHES_ALL)
        )
        private val TIME_REGEX = Regex("""datetime="([^"]+)"""")
        private val VIEWS_REGEX = Regex("""<span class="tgme_widget_message_views">([^<]+)</span>""")
        private val HTML_TAG_REGEX = Regex("""<[^>]+>""")

        fun parseChannelHandles(raw: String): List<String> =
            raw.split(",", "\n", " ")
                .map { it.trim().removePrefix("@").removePrefix("https://t.me/s/").removePrefix("https://t.me/").trim('/').lowercase(Locale.US) }
                .filter { it.isNotBlank() }
                .distinct()

        /**
         * Pure parser for public Telegram channel HTML pages (`https://t.me/s/<channel>`).
         */
        fun parsePublicTelegramChannelHtml(
            channelHandle: String,
            html: String,
            sinceMs: Long = 0L,
            nowMs: Long = System.currentTimeMillis()
        ): List<RawPost> {
            if (html.isBlank()) return emptyList()
            val cleanChannel = channelHandle.removePrefix("@").lowercase(Locale.US)
            val blocks = html.split("class=\"tgme_widget_message_wrap")
            val out = mutableListOf<RawPost>()

            val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }

            for (block in blocks.drop(1)) {
                val postAttr = Regex("""data-post="([^"]+)"""").find(block)?.groupValues?.getOrNull(1) ?: continue
                val textHtml = TEXT_REGEX.find(block)?.groupValues?.getOrNull(1) ?: continue
                val cleanText = textHtml
                    .replace("<br/>", "\n")
                    .replace("<br />", "\n")
                    .replace("<br>", "\n")
                    .replace(HTML_TAG_REGEX, " ")
                    .replace("&amp;", "&")
                    .replace("&lt;", "<")
                    .replace("&gt;", ">")
                    .replace("&quot;", "\"")
                    .replace("&#39;", "'")
                    .replace(Regex("""\s+"""), " ")
                    .trim()
                if (cleanText.length < 8) continue

                val isoTime = TIME_REGEX.find(block)?.groupValues?.getOrNull(1)
                val createdMs = if (isoTime != null) {
                    runCatching { isoFormat.parse(isoTime)?.time }.getOrNull() ?: nowMs
                } else nowMs

                if (sinceMs > 0L && createdMs < sinceMs) continue

                val viewsStr = VIEWS_REGEX.find(block)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                val views = parseCompactCount(viewsStr)

                val msgId = postAttr.substringAfter('/', postAttr)
                out.add(
                    RawPost(
                        id = "tgweb_${cleanChannel}_$msgId",
                        source = SourceId.TELEGRAM,
                        authorName = "@$cleanChannel",
                        authorId = "@$cleanChannel",
                        authorFollowers = views.coerceAtLeast(1500),
                        isVerifiedAuthor = true,
                        text = cleanText,
                        postUrl = "https://t.me/$cleanChannel/$msgId",
                        engagementCount = views,
                        isTrendingOnly = false,
                        sourceSentimentHint = null,
                        createdAtMs = createdMs
                    )
                )
            }
            return out
        }

        private fun parseCompactCount(raw: String): Int {
            val s = raw.trim().uppercase(Locale.US)
            if (s.isBlank()) return 0
            return when {
                s.endsWith("M") -> ((s.dropLast(1).toDoubleOrNull() ?: 0.0) * 1_000_000.0).toInt()
                s.endsWith("K") -> ((s.dropLast(1).toDoubleOrNull() ?: 0.0) * 1_000.0).toInt()
                else -> s.toIntOrNull() ?: 0
            }
        }
    }
}
