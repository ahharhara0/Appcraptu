package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.example.domain.model.SourceId
import com.example.domain.model.SourcesConfig

/**
 * Stores API keys, OAuth secrets, and Telegram Bot tokens encrypted via Android Keystore-backed
 * EncryptedSharedPreferences. Never logs or hardcodes secrets.
 */
class SecureSecretsStore(context: Context) {

    private val prefs: SharedPreferences by lazy {
        try {
            val masterKey = MasterKey.Builder(context.applicationContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context.applicationContext,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            com.example.security.SecretRedactor.safeLogWarn(
                "SecureSecretsStore",
                "Fallback to private prefs if Keystore unavailable in test env",
                throwable = e
            )
            context.applicationContext.getSharedPreferences(PREFS_NAME_FALLBACK, Context.MODE_PRIVATE)
        }
    }

    fun getApiKey(sourceId: SourceId): String = when (sourceId) {
        SourceId.CRYPTOPANIC -> prefs.getString(KEY_CRYPTOPANIC, "").orEmpty()
        SourceId.COINGECKO_TRENDING -> prefs.getString(KEY_COINGECKO, "").orEmpty()
        SourceId.REDDIT -> prefs.getString(KEY_REDDIT_CLIENT_ID, "").orEmpty()
        SourceId.TELEGRAM -> prefs.getString(KEY_TELEGRAM_BOT_TOKEN, "").orEmpty()
        else -> ""
    }

    fun getRedditClientSecret(): String = prefs.getString(KEY_REDDIT_CLIENT_SECRET, "").orEmpty()

    fun getCoinGlassApiKey(): String = prefs.getString(KEY_COINGLASS_API_KEY, "").orEmpty()

    fun saveCoinGlassApiKey(apiKey: String) {
        prefs.edit().putString(KEY_COINGLASS_API_KEY, apiKey.trim()).apply()
    }

    fun getAllNonBlankSecrets(): List<String> = listOf(
        getApiKey(SourceId.CRYPTOPANIC),
        getApiKey(SourceId.COINGECKO_TRENDING),
        getApiKey(SourceId.REDDIT),
        getRedditClientSecret(),
        getApiKey(SourceId.TELEGRAM),
        getCoinGlassApiKey()
    ).filter { it.isNotBlank() }

    fun clearAllSecrets() {
        prefs.edit().clear().commit()
    }

    fun saveCredentials(
        cryptoPanicKey: String,
        coinGeckoKey: String,
        redditClientId: String,
        redditClientSecret: String,
        telegramBotToken: String
    ) {
        prefs.edit()
            .putString(KEY_CRYPTOPANIC, cryptoPanicKey.trim())
            .putString(KEY_COINGECKO, coinGeckoKey.trim())
            .putString(KEY_REDDIT_CLIENT_ID, redditClientId.trim())
            .putString(KEY_REDDIT_CLIENT_SECRET, redditClientSecret.trim())
            .putString(KEY_TELEGRAM_BOT_TOKEN, telegramBotToken.trim())
            .apply()
    }

    fun loadSourcesConfig(): SourcesConfig = SourcesConfig(
        cryptoPanicEnabled = prefs.getBoolean(KEY_EN_CRYPTOPANIC, false),
        coinGeckoEnabled = prefs.getBoolean(KEY_EN_COINGECKO, false),
        redditEnabled = prefs.getBoolean(KEY_EN_REDDIT, false),
        telegramEnabled = prefs.getBoolean(KEY_EN_TELEGRAM, false),
        manualEnabled = prefs.getBoolean(KEY_EN_MANUAL, true),
        demoEnabled = prefs.getBoolean(KEY_EN_DEMO, true),
        telegramChannels = prefs.getString(KEY_TELEGRAM_CHANNELS, "").orEmpty()
    )

    fun saveSourcesConfig(config: SourcesConfig) {
        prefs.edit()
            .putBoolean(KEY_EN_CRYPTOPANIC, config.cryptoPanicEnabled)
            .putBoolean(KEY_EN_COINGECKO, config.coinGeckoEnabled)
            .putBoolean(KEY_EN_REDDIT, config.redditEnabled)
            .putBoolean(KEY_EN_TELEGRAM, config.telegramEnabled)
            .putBoolean(KEY_EN_MANUAL, config.manualEnabled)
            .putBoolean(KEY_EN_DEMO, config.demoEnabled)
            .putString(KEY_TELEGRAM_CHANNELS, config.telegramChannels.trim())
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "sentinel_encrypted_source_secrets"
        private const val PREFS_NAME_FALLBACK = "sentinel_source_secrets_fallback"

        private const val KEY_CRYPTOPANIC = "secret_cryptopanic_token"
        private const val KEY_COINGECKO = "secret_coingecko_key"
        private const val KEY_REDDIT_CLIENT_ID = "secret_reddit_client_id"
        private const val KEY_REDDIT_CLIENT_SECRET = "secret_reddit_client_secret"
        private const val KEY_TELEGRAM_BOT_TOKEN = "secret_telegram_bot_token"
        private const val KEY_COINGLASS_API_KEY = "secret_coinglass_api_key"

        private const val KEY_EN_CRYPTOPANIC = "enabled_cryptopanic"
        private const val KEY_EN_COINGECKO = "enabled_coingecko"
        private const val KEY_EN_REDDIT = "enabled_reddit"
        private const val KEY_EN_TELEGRAM = "enabled_telegram"
        private const val KEY_EN_MANUAL = "enabled_manual"
        private const val KEY_EN_DEMO = "enabled_demo"
        private const val KEY_TELEGRAM_CHANNELS = "telegram_channels_csv"
    }
}
