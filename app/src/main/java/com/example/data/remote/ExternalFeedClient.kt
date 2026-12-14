package com.example.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

data class RawSquarePostInput(
    val id: String,
    val authorHandle: String,
    val authorDisplayName: String,
    val authorFollowers: Int,
    val isVerifiedCreator: Boolean,
    val text: String,
    val createdAtMs: Long,
    val sourceLabel: String,
    val authorAccountAgeDays: Int = 180
)

class ExternalFeedClient(
    private val client: OkHttpClient = BinanceNetworkModule.okHttpClient
) {
    suspend fun fetchFromUrl(url: String): Result<List<RawSquarePostInput>> = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://")) {
            return@withContext Result.failure(IllegalArgumentException("يُمنع HTTP غير المشفر — يجب أن يبدأ الرابط بـ https://"))
        }
        runCatching {
            val request = Request.Builder()
                .url(trimmed)
                .header("Accept", "application/json, text/plain")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("فشل جلب المصدر: HTTP ${response.code}")
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    throw IllegalStateException("المصدر الخارجي أعاد استجابة فارغة.")
                }
                parseRawContent(body, sourceLabel = "مصدر JSON خارجي")
            }
        }.recoverCatching { err ->
            throw IllegalStateException(com.example.security.SecretRedactor.safeErrorMessage(err, "تعذر جلب المصدر الخارجي"))
        }
    }

    fun parseRawContent(raw: String, sourceLabel: String): List<RawSquarePostInput> {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return emptyList()

        // Try JSON Array or JSON Object with "posts" / "data" / "items"
        if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            val parsedJson = runCatching { parseJsonFeed(trimmed, sourceLabel) }.getOrNull()
            if (!parsedJson.isNullOrEmpty()) return parsedJson
        }

        // Otherwise treat as newline/separator-delimited social posts
        val now = System.currentTimeMillis()
        val lines = trimmed
            .split(Regex("\\r?\\n---\\r?\\n|\\r?\\n"))
            .map { it.trim() }
            .filter { it.length >= 6 }

        return lines.mapIndexed { idx, line ->
            val parts = line.split("|").map { it.trim() }
            val author = if (parts.size >= 2 && parts[0].length <= 32) parts[0] else "@import_trader_${idx + 1}"
            val text = if (parts.size >= 2 && parts[0].length <= 32) parts.drop(1).joinToString(" ") else line
            RawSquarePostInput(
                id = "imp_${now}_$idx",
                authorHandle = if (author.startsWith("@")) author else "@$author",
                authorDisplayName = author.removePrefix("@"),
                authorFollowers = 1800,
                isVerifiedCreator = false,
                text = text,
                createdAtMs = now - (idx * 35_000L),
                sourceLabel = sourceLabel
            )
        }
    }

    private fun parseJsonFeed(jsonStr: String, sourceLabel: String): List<RawSquarePostInput> {
        val array = when {
            jsonStr.startsWith("[") -> JSONArray(jsonStr)
            else -> {
                val root = JSONObject(jsonStr)
                root.optJSONArray("posts")
                    ?: root.optJSONArray("data")
                    ?: root.optJSONArray("items")
                    ?: JSONArray()
            }
        }
        val now = System.currentTimeMillis()
        val result = mutableListOf<RawSquarePostInput>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val text = obj.optString("text")
                .ifBlank { obj.optString("content") }
                .ifBlank { obj.optString("body") }
            if (text.isBlank()) continue
            val handleRaw = obj.optString("authorHandle")
                .ifBlank { obj.optString("author") }
                .ifBlank { "trader_$i" }
            val handle = if (handleRaw.startsWith("@")) handleRaw else "@$handleRaw"
            val displayName = obj.optString("authorName").ifBlank { handle.removePrefix("@") }
            val followers = obj.optInt("followers", 1200)
            val verified = obj.optBoolean("verified", false)
            val accountAgeDays = obj.optInt("accountAgeDays", if (verified) 365 else 90)
            val ts = obj.optLong("timestampMs", 0L).let {
                if (it > 1_000_000_000_000L) it
                else if (it > 1_000_000_000L) it * 1000L
                else now - (i * 40_000L)
            }
            val id = obj.optString("id").ifBlank { "ext_${ts}_$i" }
            result.add(
                RawSquarePostInput(
                    id = id,
                    authorHandle = handle,
                    authorDisplayName = displayName,
                    authorFollowers = followers,
                    isVerifiedCreator = verified,
                    text = text,
                    createdAtMs = ts,
                    sourceLabel = sourceLabel,
                    authorAccountAgeDays = accountAgeDays
                )
            )
        }
        return result
    }
}
