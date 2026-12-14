package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.FeedSourceMode
import com.example.domain.model.GeminiQuotaStatus
import com.example.domain.model.RiskSettings
import com.example.domain.model.TradeHorizon
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Context.sentinelDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sentinel_risk_settings"
)

class SentinelPreferences(private val context: Context) {

    private object Keys {
        val CAPITAL = doublePreferencesKey("capital_usdt")
        val RISK_PCT = doublePreferencesKey("risk_pct")
        val MAX_LEVERAGE_CAP = intPreferencesKey("max_leverage_cap")
        val MIN_RR = doublePreferencesKey("min_rr")
        val FEED_URL = stringPreferencesKey("external_feed_url")
        val FEED_MODE = stringPreferencesKey("feed_mode")
        val AUTO_SCAN = booleanPreferencesKey("auto_scan")
        val USE_WEBSOCKET = booleanPreferencesKey("use_websocket")
        val SUSPICION_THRESHOLD = intPreferencesKey("suspicion_threshold")
        val OI_THRESHOLD_PCT = doublePreferencesKey("oi_threshold_pct")
        val FUNDING_THRESHOLD_PCT = doublePreferencesKey("funding_threshold_pct")
        val CROWDED_LONG_PCT = doublePreferencesKey("crowded_long_pct")
        val UNUSUAL_VOL_RATIO = doublePreferencesKey("unusual_vol_ratio")
        val STRONG_OPP_THRESHOLD = intPreferencesKey("strong_opp_threshold")
        val GEMINI_ENABLED = booleanPreferencesKey("gemini_enabled")
        val GEMINI_DAILY_LIMIT = intPreferencesKey("gemini_daily_limit")
        val GEMINI_USAGE_COUNT = intPreferencesKey("gemini_usage_count")
        val GEMINI_USAGE_DATE = stringPreferencesKey("gemini_usage_date")

        // Background, battery & smart alerts
        val BG_SERVICE_ENABLED = booleanPreferencesKey("bg_service_enabled")
        val BATTERY_SAVER_MODE = booleanPreferencesKey("battery_saver_mode")
        val BATTERY_EXEMPTION_DISMISSED = booleanPreferencesKey("battery_exemption_dismissed")
        val CH_STRONG_OPP = booleanPreferencesKey("ch_strong_opportunity")
        val CH_SUDDEN_MOMENTUM = booleanPreferencesKey("ch_sudden_momentum")
        val CH_WATCHLIST_SUSPICION = booleanPreferencesKey("ch_watchlist_suspicion")
        val CH_PAPER_TRADE = booleanPreferencesKey("ch_paper_trade")
        val STRONG_OPP_MIN_CONFIDENCE = intPreferencesKey("strong_opp_min_confidence")
        val MAX_ALERTS_PER_HOUR = intPreferencesKey("max_alerts_per_hour")
        val QUIET_HOURS_ENABLED = booleanPreferencesKey("quiet_hours_enabled")
        val QUIET_START_HOUR = intPreferencesKey("quiet_start_hour")
        val QUIET_END_HOUR = intPreferencesKey("quiet_end_hour")

        // Horizon, Stop Cap & Market Discovery settings
        val TRADE_HORIZON = stringPreferencesKey("trade_horizon")
        val MAX_STOP_DISTANCE_PCT = doublePreferencesKey("max_stop_distance_pct")
        val MARKET_DISCOVERY_ENABLED = booleanPreferencesKey("market_discovery_enabled")
        val MIN_DISCOVERY_VOLUME_USDT = doublePreferencesKey("min_discovery_volume_usdt")

        // Movers Scan settings
        val MOVERS_MIN_MOVE_PCT = doublePreferencesKey("movers_min_move_pct")
        val MOVERS_MIN_VOL_USDT = doublePreferencesKey("movers_min_vol_usdt")
        val MOVERS_DIRECTION_FILTER = stringPreferencesKey("movers_direction_filter")
        val MOVERS_MAX_COINS = intPreferencesKey("movers_max_coins")
        val MOVERS_AUTO_START = booleanPreferencesKey("movers_auto_start")
        val MOVERS_GEMINI_MAX = intPreferencesKey("movers_gemini_max")
        val CH_MOVERS_SCAN = booleanPreferencesKey("ch_movers_scan")

        // Short-term sniper, cross-exchange APIs & neural brain
        val CROSS_EXCHANGE_APIS = booleanPreferencesKey("cross_exchange_apis")
        val DEX_SCREENER_ENABLED = booleanPreferencesKey("dex_screener_enabled")
        val TELEGRAM_WEB_FALLBACK = booleanPreferencesKey("telegram_web_fallback")
        val CH_LIMIT_FILLED = booleanPreferencesKey("ch_limit_filled")
        val CH_SNIPER_RADAR = booleanPreferencesKey("ch_sniper_radar")
        val ON_DEVICE_NEURAL_AI = booleanPreferencesKey("on_device_neural_ai")
        val HYPERLIQUID_ENABLED = booleanPreferencesKey("hyperliquid_enabled")
        val KILLZONE_FILTER_ENABLED = booleanPreferencesKey("killzone_filter_enabled")
        val HYPERLIQUID_WHALE_WALLETS = stringPreferencesKey("hyperliquid_whale_wallets")
        val NEURAL_MODEL_WEIGHTS_JSON = stringPreferencesKey("neural_model_weights_json")

        // Retention, Theme, Language, Legal & Watchlist
        val POST_RETENTION_DAYS = intPreferencesKey("post_retention_days")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val LEGAL_ACCEPTED = booleanPreferencesKey("legal_accepted")
        val WATCHLIST_SYMBOLS = stringSetPreferencesKey("watchlist_symbols")
        val LAST_BG_SCAN_MS = longPreferencesKey("last_bg_scan_ms")
    }

    val settingsFlow: Flow<RiskSettings> = context.sentinelDataStore.data.map { prefs ->
        mapPrefsToSettings(prefs)
    }

    val lastBackgroundScanMsFlow: Flow<Long> = context.sentinelDataStore.data.map { prefs ->
        prefs[Keys.LAST_BG_SCAN_MS] ?: 0L
    }

    val quotaFlow: Flow<GeminiQuotaStatus> = context.sentinelDataStore.data.map { prefs ->
        val today = todayDateKey()
        val storedDate = prefs[Keys.GEMINI_USAGE_DATE] ?: ""
        val count = if (storedDate == today) (prefs[Keys.GEMINI_USAGE_COUNT] ?: 0) else 0
        val limit = prefs[Keys.GEMINI_DAILY_LIMIT] ?: 60
        GeminiQuotaStatus(usedToday = count, dailyLimit = limit, dateKey = today)
    }

    suspend fun getSettingsSnapshot(): RiskSettings {
        return mapPrefsToSettings(context.sentinelDataStore.data.first())
    }

    suspend fun updateSettings(transform: (RiskSettings) -> RiskSettings) {
        context.sentinelDataStore.edit { prefs ->
            val current = mapPrefsToSettings(prefs)
            val next = transform(current)
            prefs[Keys.CAPITAL] = next.accountCapitalUsdt
            prefs[Keys.RISK_PCT] = next.riskPercentPerTrade
            prefs[Keys.MAX_LEVERAGE_CAP] = next.maxLeverageCap
            prefs[Keys.MIN_RR] = next.minRiskReward
            prefs[Keys.FEED_URL] = next.externalFeedUrl
            prefs[Keys.FEED_MODE] = next.feedSourceMode.name
            prefs[Keys.AUTO_SCAN] = next.autoScanEnabled
            prefs[Keys.USE_WEBSOCKET] = next.useWebSocketLive
            prefs[Keys.SUSPICION_THRESHOLD] = next.suspicionThreshold
            prefs[Keys.OI_THRESHOLD_PCT] = next.oiChangeThresholdPct
            prefs[Keys.FUNDING_THRESHOLD_PCT] = next.highFundingThresholdPct
            prefs[Keys.CROWDED_LONG_PCT] = next.crowdedLongThresholdPct
            prefs[Keys.UNUSUAL_VOL_RATIO] = next.unusualVolumeRatioThreshold
            prefs[Keys.STRONG_OPP_THRESHOLD] = next.strongConfirmationOppositionThreshold
            prefs[Keys.GEMINI_ENABLED] = next.geminiEnabled
            prefs[Keys.GEMINI_DAILY_LIMIT] = next.geminiDailyLimit

            prefs[Keys.BG_SERVICE_ENABLED] = next.backgroundServiceEnabled
            prefs[Keys.BATTERY_SAVER_MODE] = next.batterySaverMode
            prefs[Keys.BATTERY_EXEMPTION_DISMISSED] = next.batteryExemptionDismissed
            prefs[Keys.CH_STRONG_OPP] = next.channelStrongOpportunity
            prefs[Keys.CH_SUDDEN_MOMENTUM] = next.channelSuddenMomentum
            prefs[Keys.CH_WATCHLIST_SUSPICION] = next.channelWatchlistSuspicion
            prefs[Keys.CH_PAPER_TRADE] = next.channelPaperTrade
            prefs[Keys.STRONG_OPP_MIN_CONFIDENCE] = next.strongOpportunityMinConfidence
            prefs[Keys.MAX_ALERTS_PER_HOUR] = next.maxAlertsPerHour
            prefs[Keys.QUIET_HOURS_ENABLED] = next.quietHoursEnabled
            prefs[Keys.QUIET_START_HOUR] = next.quietStartHour
            prefs[Keys.QUIET_END_HOUR] = next.quietEndHour
            prefs[Keys.TRADE_HORIZON] = next.tradeHorizon.name
            prefs[Keys.MAX_STOP_DISTANCE_PCT] = next.maxStopDistancePct
            prefs[Keys.MARKET_DISCOVERY_ENABLED] = next.marketDiscoveryEnabled
            prefs[Keys.MIN_DISCOVERY_VOLUME_USDT] = next.minDiscoveryVolume24hUsdt
            prefs[Keys.MOVERS_MIN_MOVE_PCT] = next.moversMinMovePct
            prefs[Keys.MOVERS_MIN_VOL_USDT] = next.moversMinVolumeUsdt
            prefs[Keys.MOVERS_DIRECTION_FILTER] = next.moversDirectionFilter.name
            prefs[Keys.MOVERS_MAX_COINS] = next.moversMaxCoins
            prefs[Keys.MOVERS_AUTO_START] = next.moversAutoStartOnLaunch
            prefs[Keys.MOVERS_GEMINI_MAX] = next.moversGeminiMaxPerScan
            prefs[Keys.CH_MOVERS_SCAN] = next.channelMoversScan
            prefs[Keys.CROSS_EXCHANGE_APIS] = next.crossExchangeApisEnabled
            prefs[Keys.DEX_SCREENER_ENABLED] = next.dexScreenerEnabled
            prefs[Keys.TELEGRAM_WEB_FALLBACK] = next.telegramPublicWebFallbackEnabled
            prefs[Keys.CH_LIMIT_FILLED] = next.channelLimitFilled
            prefs[Keys.CH_SNIPER_RADAR] = next.channelSniperRadar
            prefs[Keys.ON_DEVICE_NEURAL_AI] = next.onDeviceNeuralAiEnabled
            prefs[Keys.HYPERLIQUID_ENABLED] = next.hyperliquidEnabled
            prefs[Keys.KILLZONE_FILTER_ENABLED] = next.killzoneFilterEnabled
            prefs[Keys.HYPERLIQUID_WHALE_WALLETS] = next.hyperliquidWhaleWallets
            prefs[Keys.POST_RETENTION_DAYS] = next.postRetentionDays
            prefs[Keys.THEME_MODE] = next.themeMode.name
            prefs[Keys.APP_LANGUAGE] = next.appLanguage.name
            prefs[Keys.LEGAL_ACCEPTED] = next.legalAccepted
            prefs[Keys.WATCHLIST_SYMBOLS] = next.watchlistSymbols
                .map { it.trim().uppercase() }
                .filter { it.isNotBlank() }
                .toSet()
        }
    }

    suspend fun setLastBackgroundScanMs(timestampMs: Long) {
        context.sentinelDataStore.edit { prefs ->
            prefs[Keys.LAST_BG_SCAN_MS] = timestampMs
        }
    }

    suspend fun getLastBackgroundScanMs(): Long {
        return context.sentinelDataStore.data.first()[Keys.LAST_BG_SCAN_MS] ?: 0L
    }

    suspend fun tryConsumeGeminiQuota(nowMs: Long = System.currentTimeMillis()): Boolean {
        val today = todayDateKey(nowMs)
        var allowed = false
        context.sentinelDataStore.edit { prefs ->
            val enabled = prefs[Keys.GEMINI_ENABLED] ?: true
            val limit = (prefs[Keys.GEMINI_DAILY_LIMIT] ?: 60).coerceAtLeast(0)
            val storedDate = prefs[Keys.GEMINI_USAGE_DATE] ?: ""
            val currentCount = if (storedDate == today) (prefs[Keys.GEMINI_USAGE_COUNT] ?: 0) else 0
            if (enabled && currentCount < limit) {
                prefs[Keys.GEMINI_USAGE_DATE] = today
                prefs[Keys.GEMINI_USAGE_COUNT] = currentCount + 1
                allowed = true
            } else if (storedDate != today) {
                prefs[Keys.GEMINI_USAGE_DATE] = today
                prefs[Keys.GEMINI_USAGE_COUNT] = 0
            }
        }
        return allowed
    }

    suspend fun getCurrentQuotaStatus(nowMs: Long = System.currentTimeMillis()): GeminiQuotaStatus {
        val prefs = context.sentinelDataStore.data.first()
        val today = todayDateKey(nowMs)
        val storedDate = prefs[Keys.GEMINI_USAGE_DATE] ?: ""
        val count = if (storedDate == today) (prefs[Keys.GEMINI_USAGE_COUNT] ?: 0) else 0
        val limit = prefs[Keys.GEMINI_DAILY_LIMIT] ?: 60
        return GeminiQuotaStatus(usedToday = count, dailyLimit = limit, dateKey = today)
    }

    suspend fun clearAllPreferences() {
        context.sentinelDataStore.edit { prefs ->
            prefs.clear()
        }
    }

    suspend fun getNeuralWeightsJson(): String? {
        return context.sentinelDataStore.data.first()[Keys.NEURAL_MODEL_WEIGHTS_JSON]
    }

    suspend fun saveNeuralWeightsJson(json: String?) {
        context.sentinelDataStore.edit { prefs ->
            if (json.isNullOrBlank()) {
                prefs.remove(Keys.NEURAL_MODEL_WEIGHTS_JSON)
            } else {
                prefs[Keys.NEURAL_MODEL_WEIGHTS_JSON] = json
            }
        }
    }

    private fun mapPrefsToSettings(prefs: Preferences): RiskSettings {
        val modeName = prefs[Keys.FEED_MODE] ?: FeedSourceMode.DEMO_STREAM.name
        val mode = runCatching { FeedSourceMode.valueOf(modeName) }
            .getOrDefault(FeedSourceMode.DEMO_STREAM)
        val themeName = prefs[Keys.THEME_MODE] ?: AppThemeMode.DARK.name
        val theme = runCatching { AppThemeMode.valueOf(themeName) }
            .getOrDefault(AppThemeMode.DARK)
        val langName = prefs[Keys.APP_LANGUAGE] ?: AppLanguage.AR.name
        val language = runCatching { AppLanguage.valueOf(langName) }
            .getOrDefault(AppLanguage.AR)
        val horizonName = prefs[Keys.TRADE_HORIZON] ?: TradeHorizon.INTRADAY.name
        val horizon = runCatching { TradeHorizon.valueOf(horizonName) }
            .getOrDefault(TradeHorizon.INTRADAY)
        val dirFilterName = prefs[Keys.MOVERS_DIRECTION_FILTER]
            ?: com.example.domain.model.MoverDirectionFilter.BOTH.name
        val dirFilter = runCatching {
            com.example.domain.model.MoverDirectionFilter.valueOf(dirFilterName)
        }.getOrDefault(com.example.domain.model.MoverDirectionFilter.BOTH)
        val watchlist = prefs[Keys.WATCHLIST_SYMBOLS] ?: RiskSettings.DEFAULT_WATCHLIST

        return RiskSettings(
            accountCapitalUsdt = prefs[Keys.CAPITAL] ?: 1000.0,
            riskPercentPerTrade = prefs[Keys.RISK_PCT] ?: 1.0,
            maxLeverageCap = prefs[Keys.MAX_LEVERAGE_CAP] ?: 5,
            minRiskReward = prefs[Keys.MIN_RR] ?: 1.5,
            externalFeedUrl = prefs[Keys.FEED_URL] ?: "",
            feedSourceMode = mode,
            autoScanEnabled = prefs[Keys.AUTO_SCAN] ?: true,
            useWebSocketLive = prefs[Keys.USE_WEBSOCKET] ?: true,
            suspicionThreshold = prefs[Keys.SUSPICION_THRESHOLD] ?: 60,
            oiChangeThresholdPct = prefs[Keys.OI_THRESHOLD_PCT] ?: 1.5,
            highFundingThresholdPct = prefs[Keys.FUNDING_THRESHOLD_PCT] ?: 0.05,
            crowdedLongThresholdPct = prefs[Keys.CROWDED_LONG_PCT] ?: 65.0,
            unusualVolumeRatioThreshold = prefs[Keys.UNUSUAL_VOL_RATIO] ?: 2.5,
            strongConfirmationOppositionThreshold = prefs[Keys.STRONG_OPP_THRESHOLD] ?: 25,
            geminiEnabled = prefs[Keys.GEMINI_ENABLED] ?: true,
            geminiDailyLimit = prefs[Keys.GEMINI_DAILY_LIMIT] ?: 60,
            backgroundServiceEnabled = prefs[Keys.BG_SERVICE_ENABLED] ?: false,
            batterySaverMode = prefs[Keys.BATTERY_SAVER_MODE] ?: false,
            batteryExemptionDismissed = prefs[Keys.BATTERY_EXEMPTION_DISMISSED] ?: false,
            channelStrongOpportunity = prefs[Keys.CH_STRONG_OPP] ?: true,
            channelSuddenMomentum = prefs[Keys.CH_SUDDEN_MOMENTUM] ?: true,
            channelWatchlistSuspicion = prefs[Keys.CH_WATCHLIST_SUSPICION] ?: true,
            channelPaperTrade = prefs[Keys.CH_PAPER_TRADE] ?: true,
            strongOpportunityMinConfidence = prefs[Keys.STRONG_OPP_MIN_CONFIDENCE] ?: 75,
            maxAlertsPerHour = prefs[Keys.MAX_ALERTS_PER_HOUR] ?: 6,
            quietHoursEnabled = prefs[Keys.QUIET_HOURS_ENABLED] ?: false,
            quietStartHour = prefs[Keys.QUIET_START_HOUR] ?: 23,
            quietEndHour = prefs[Keys.QUIET_END_HOUR] ?: 7,
            tradeHorizon = horizon,
            maxStopDistancePct = prefs[Keys.MAX_STOP_DISTANCE_PCT] ?: 6.0,
            marketDiscoveryEnabled = prefs[Keys.MARKET_DISCOVERY_ENABLED] ?: true,
            minDiscoveryVolume24hUsdt = prefs[Keys.MIN_DISCOVERY_VOLUME_USDT] ?: 20_000_000.0,
            moversMinMovePct = prefs[Keys.MOVERS_MIN_MOVE_PCT] ?: 10.0,
            moversMinVolumeUsdt = prefs[Keys.MOVERS_MIN_VOL_USDT] ?: 15_000_000.0,
            moversDirectionFilter = dirFilter,
            moversMaxCoins = prefs[Keys.MOVERS_MAX_COINS] ?: 40,
            moversAutoStartOnLaunch = prefs[Keys.MOVERS_AUTO_START] ?: false,
            moversGeminiMaxPerScan = prefs[Keys.MOVERS_GEMINI_MAX] ?: 8,
            channelMoversScan = prefs[Keys.CH_MOVERS_SCAN] ?: true,
            crossExchangeApisEnabled = prefs[Keys.CROSS_EXCHANGE_APIS] ?: true,
            dexScreenerEnabled = prefs[Keys.DEX_SCREENER_ENABLED] ?: true,
            telegramPublicWebFallbackEnabled = prefs[Keys.TELEGRAM_WEB_FALLBACK] ?: true,
            channelLimitFilled = prefs[Keys.CH_LIMIT_FILLED] ?: true,
            channelSniperRadar = prefs[Keys.CH_SNIPER_RADAR] ?: true,
            onDeviceNeuralAiEnabled = prefs[Keys.ON_DEVICE_NEURAL_AI] ?: true,
            hyperliquidEnabled = prefs[Keys.HYPERLIQUID_ENABLED] ?: true,
            killzoneFilterEnabled = prefs[Keys.KILLZONE_FILTER_ENABLED] ?: true,
            hyperliquidWhaleWallets = prefs[Keys.HYPERLIQUID_WHALE_WALLETS]
                ?: RiskSettings.DEFAULT_HYPERLIQUID_WHALES,
            postRetentionDays = prefs[Keys.POST_RETENTION_DAYS] ?: 14,
            themeMode = theme,
            appLanguage = language,
            legalAccepted = prefs[Keys.LEGAL_ACCEPTED] ?: false,
            watchlistSymbols = watchlist
        )
    }

    private fun todayDateKey(nowMs: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return sdf.format(Date(nowMs))
    }
}
