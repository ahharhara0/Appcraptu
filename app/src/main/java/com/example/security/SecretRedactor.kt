package com.example.security

import android.util.Log

/**
 * Redacts API tokens, OAuth secrets, Bearer headers, and secret URL query parameters
 * from all error messages and diagnostic logs.
 */
object SecretRedactor {

    private val queryParamSecretRegex = Regex(
        """(?i)\b(auth_token|api_key|apikey|token|secret|client_secret|access_token|x-cg-demo-api-key|key)=([^&\s"']+)"""
    )
    private val telegramBotTokenRegex = Regex("""bot\d{5,}:[A-Za-z0-9_-]{8,}""")
    private val authHeaderRegex = Regex("""(?i)\b(Bearer|Basic)\s+[A-Za-z0-9._+/=-]{8,}""")
    private val googleKeyRegex = Regex("""AIza[0-9A-Za-z_-]{20,}""")
    private val skKeyRegex = Regex("""sk-[0-9A-Za-z_-]{16,}""")

    fun redact(
        raw: String?,
        knownSecrets: Collection<String> = emptyList()
    ): String {
        if (raw.isNullOrBlank()) return ""
        var sanitized: String = raw
        knownSecrets
            .map { it.trim() }
            .filter { it.length >= 4 }
            .sortedByDescending { it.length }
            .forEach { secret ->
                sanitized = sanitized.replace(secret, "[REDACTED]")
            }

        sanitized = sanitized
            .replace(telegramBotTokenRegex, "bot[REDACTED]")
            .replace(queryParamSecretRegex) { mr -> "${mr.groupValues[1]}=[REDACTED]" }
            .replace(authHeaderRegex) { mr -> "${mr.groupValues[1]} [REDACTED]" }
            .replace(googleKeyRegex, "[REDACTED]")
            .replace(skKeyRegex, "[REDACTED]")

        return sanitized
    }

    fun safeErrorMessage(
        throwable: Throwable?,
        fallback: String = "حدث خطأ غير متوقع",
        knownSecrets: Collection<String> = emptyList()
    ): String {
        val raw = throwable?.localizedMessage ?: throwable?.message ?: return fallback
        val cleaned = redact(raw, knownSecrets).trim()
        return cleaned.ifBlank { fallback }
    }

    fun safeLogWarn(
        tag: String,
        message: String,
        knownSecrets: Collection<String> = emptyList(),
        throwable: Throwable? = null
    ) {
        val suffix = if (throwable != null) {
            " (${throwable.javaClass.simpleName}: ${redact(throwable.message, knownSecrets)})"
        } else {
            ""
        }
        val safeLine = redact(message, knownSecrets) + suffix
        runCatching { Log.w(tag, safeLine) }
    }
}
