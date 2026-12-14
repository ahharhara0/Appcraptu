package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.GeminiQuotaStatus
import com.example.domain.model.MoverDirectionFilter
import com.example.domain.model.NeuralTrainingStatus
import com.example.domain.model.RiskSettings
import com.example.domain.model.SourceHealthState
import com.example.domain.model.SourceId
import com.example.domain.model.SourceRuntimeStatus
import com.example.domain.model.SourcesConfig
import com.example.domain.model.TradeHorizon
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnifiedSettingsBottomSheet(
    initialTab: Int,
    settings: RiskSettings,
    geminiQuota: GeminiQuotaStatus,
    sourcesConfig: SourcesConfig,
    sourceStatuses: Map<SourceId, SourceRuntimeStatus>,
    sourceTestMessages: Map<SourceId, Pair<Boolean, String>>,
    testingSourceId: SourceId?,
    initialCryptoPanicKey: String,
    initialCoinGeckoKey: String,
    initialRedditClientId: String,
    initialRedditClientSecret: String,
    initialTelegramBotToken: String,
    initialCoinGlassKey: String = "",
    onDismiss: () -> Unit,
    onSaveRiskSettings: (RiskSettings) -> Unit,
    onToggleBackgroundService: (Boolean) -> Unit,
    onToggleWatchlist: (String) -> Unit,
    onSaveSources: (SourcesConfig, String, String, String, String, String) -> Unit,
    onSaveCoinGlassKey: (String) -> Unit = {},
    onTestSource: (SourceId, SourcesConfig, String, String, String, String, String) -> Unit,
    onOpenManualImport: () -> Unit,
    onOpenSystemHealth: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenLegal: () -> Unit,
    neuralTrainingStatus: NeuralTrainingStatus = NeuralTrainingStatus(),
    onResetNeuralWeights: () -> Unit = {}
) {
    val cs = MaterialTheme.colorScheme
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = cs.surface
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = cs.surface,
                contentColor = cs.primary
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("المصادر", maxLines = 1) },
                    icon = { Icon(Icons.Default.Sensors, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("settings_tab_sources")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("المخاطر", maxLines = 1) },
                    icon = { Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("settings_tab_risk")
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("التنبيهات والمظهر", maxLines = 1) },
                    icon = { Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("settings_tab_alerts")
                )
            }

            when (selectedTab) {
                0 -> SourcesSettingsTabContent(
                    initialConfig = sourcesConfig,
                    sourceStatuses = sourceStatuses,
                    sourceTestMessages = sourceTestMessages,
                    testingSourceId = testingSourceId,
                    initialCryptoPanicKey = initialCryptoPanicKey,
                    initialCoinGeckoKey = initialCoinGeckoKey,
                    initialRedditClientId = initialRedditClientId,
                    initialRedditClientSecret = initialRedditClientSecret,
                    initialTelegramBotToken = initialTelegramBotToken,
                    initialCoinGlassKey = initialCoinGlassKey,
                    onSaveSources = { cfg, cp, cg, rid, rsec, tg, cglass ->
                        onSaveCoinGlassKey(cglass)
                        onSaveSources(cfg, cp, cg, rid, rsec, tg)
                        onDismiss()
                    },
                    onTestSource = onTestSource,
                    onOpenManualImport = {
                        onDismiss()
                        onOpenManualImport()
                    }
                )
                1 -> RiskSettingsTabContent(
                    settings = settings,
                    geminiQuota = geminiQuota,
                    neuralTrainingStatus = neuralTrainingStatus,
                    onResetNeuralWeights = onResetNeuralWeights,
                    onSave = { updated ->
                        onSaveRiskSettings(updated)
                        onDismiss()
                    }
                )
                else -> AlertsAndAppSettingsTabContent(
                    settings = settings,
                    onToggleBackgroundService = onToggleBackgroundService,
                    onToggleWatchlist = onToggleWatchlist,
                    onSave = { updated ->
                        onSaveRiskSettings(updated)
                        onDismiss()
                    },
                    onOpenSystemHealth = {
                        onDismiss()
                        onOpenSystemHealth()
                    },
                    onOpenPrivacy = {
                        onDismiss()
                        onOpenPrivacy()
                    },
                    onOpenLegal = {
                        onDismiss()
                        onOpenLegal()
                    }
                )
            }
        }
    }
}

@Composable
private fun AlertsAndAppSettingsTabContent(
    settings: RiskSettings,
    onToggleBackgroundService: (Boolean) -> Unit,
    onToggleWatchlist: (String) -> Unit,
    onSave: (RiskSettings) -> Unit,
    onOpenSystemHealth: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenLegal: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var batterySaver by remember(settings.batterySaverMode) { mutableStateOf(settings.batterySaverMode) }
    var chStrong by remember(settings.channelStrongOpportunity) { mutableStateOf(settings.channelStrongOpportunity) }
    var chMomentum by remember(settings.channelSuddenMomentum) { mutableStateOf(settings.channelSuddenMomentum) }
    var chWatchSusp by remember(settings.channelWatchlistSuspicion) { mutableStateOf(settings.channelWatchlistSuspicion) }
    var chPaper by remember(settings.channelPaperTrade) { mutableStateOf(settings.channelPaperTrade) }
    var chMovers by remember(settings.channelMoversScan) { mutableStateOf(settings.channelMoversScan) }
    var chLimitFilled by remember(settings.channelLimitFilled) { mutableStateOf(settings.channelLimitFilled) }
    var chSniperRadar by remember(settings.channelSniperRadar) { mutableStateOf(settings.channelSniperRadar) }
    var minConfidenceStr by remember(settings.strongOpportunityMinConfidence) {
        mutableStateOf(settings.strongOpportunityMinConfidence.toString())
    }
    var maxHourlyStr by remember(settings.maxAlertsPerHour) {
        mutableStateOf(settings.maxAlertsPerHour.toString())
    }
    var quietEnabled by remember(settings.quietHoursEnabled) { mutableStateOf(settings.quietHoursEnabled) }
    var quietStartStr by remember(settings.quietStartHour) { mutableStateOf(settings.quietStartHour.toString()) }
    var quietEndStr by remember(settings.quietEndHour) { mutableStateOf(settings.quietEndHour.toString()) }
    var retentionDaysStr by remember(settings.postRetentionDays) { mutableStateOf(settings.postRetentionDays.toString()) }
    var themeMode by remember(settings.themeMode) { mutableStateOf(settings.themeMode) }
    var appLanguage by remember(settings.appLanguage) { mutableStateOf(settings.appLanguage) }
    var newWatchSymbol by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("التشغيل بالخلفية وتوفير البطارية", style = MaterialTheme.typography.titleMedium, color = cs.primary)

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("مراقبة الخلفية (كل 60ث)", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "تشغّل Foreground Service مع إشعار دائم؛ عند إيقافها يعود التطبيق لـ WorkManager كل 15د.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    fontSize = 11.sp
                )
            }
            Switch(
                checked = settings.backgroundServiceEnabled,
                onCheckedChange = onToggleBackgroundService,
                modifier = Modifier.testTag("switch_bg_service")
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("وضع توفير البطارية", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "يخفض الوتيرة إلى 3 دقائق ويوقف المصادر الثقيلة وWebSocket وGemini مؤقتاً.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    fontSize = 11.sp
                )
            }
            Switch(
                checked = batterySaver,
                onCheckedChange = { batterySaver = it },
                modifier = Modifier.testTag("switch_battery_saver")
            )
        }

        HorizontalDivider(color = cs.outline.copy(alpha = 0.5f))
        Text("قنوات التنبيهات الذكية", style = MaterialTheme.typography.titleMedium, color = cs.secondary)

        ChannelToggleRow("فرصة قوية (توصية غير مرفوضة)", chStrong, { chStrong = it })
        ChannelToggleRow("زخم مفاجئ مع تأكيد سوقي", chMomentum, { chMomentum = it })
        ChannelToggleRow("حملة مشبوهة على عملة مراقبة", chWatchSusp, { chWatchSusp = it })
        ChannelToggleRow("تحديث صفقة ورقية (فتح/هدف/وقف)", chPaper, { chPaper = it })
        ChannelToggleRow("اكتمال مسح المتحركين (Movers)", chMovers, { chMovers = it })
        ChannelToggleRow("تفعيل أو إلغاء أمر الحد Limit", chLimitFilled, { chLimitFilled = it })
        ChannelToggleRow("قناص الفرص اللحظي (Stop Hunt / VWAP)", chSniperRadar, { chSniperRadar = it })

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = minConfidenceStr,
                onValueChange = { minConfidenceStr = it },
                label = { Text("عتبة الثقة %") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = maxHourlyStr,
                onValueChange = { maxHourlyStr = it },
                label = { Text("سقف الساعة") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("ساعات الهدوء (Quiet Hours)", style = MaterialTheme.typography.titleMedium)
                Text("يُمنع إرسال التنبيهات خلال الفترة المحددة (تهدئة 30د لكل عملة دائماً مفعّلة).", fontSize = 11.sp, color = cs.onSurfaceVariant)
            }
            Switch(checked = quietEnabled, onCheckedChange = { quietEnabled = it })
        }

        if (quietEnabled) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = quietStartStr,
                    onValueChange = { quietStartStr = it },
                    label = { Text("من الساعة (0-23)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = quietEndStr,
                    onValueChange = { quietEndStr = it },
                    label = { Text("إلى الساعة (0-23)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        HorizontalDivider(color = cs.outline.copy(alpha = 0.5f))
        Text("قائمة المراقبة (Watchlist)", style = MaterialTheme.typography.titleMedium, color = cs.tertiary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val defaults = (settings.watchlistSymbols + setOf("BTCUSDT", "ETHUSDT", "SOLUSDT", "BNBUSDT", "XRPUSDT", "DOGEUSDT")).sorted()
            items(defaults) { sym ->
                val active = sym in settings.watchlistSymbols
                FilterChip(
                    selected = active,
                    onClick = { onToggleWatchlist(sym) },
                    label = { Text(sym.replace("USDT", "")) }
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = newWatchSymbol,
                onValueChange = { newWatchSymbol = it.uppercase(Locale.US) },
                label = { Text("إضافة رمز (مثلاً PEPEUSDT)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = {
                    val clean = newWatchSymbol.trim().uppercase(Locale.US)
                    if (clean.isNotBlank()) {
                        val normalized = if (clean.endsWith("USDT")) clean else "${clean}USDT"
                        if (normalized !in settings.watchlistSymbols) {
                            onToggleWatchlist(normalized)
                        }
                        newWatchSymbol = ""
                    }
                }
            ) {
                Icon(Icons.Default.Add, contentDescription = "إضافة", tint = cs.primary)
            }
        }

        HorizontalDivider(color = cs.outline.copy(alpha = 0.5f))
        OutlinedTextField(
            value = retentionDaysStr,
            onValueChange = { retentionDaysStr = it },
            label = { Text("مدة الاحتفاظ بالمنشورات القديمة (أيام)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Text("المظهر (Theme)", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppThemeMode.entries.forEach { mode ->
                FilterChip(
                    selected = themeMode == mode,
                    onClick = { themeMode = mode },
                    label = { Text(mode.labelAr) },
                    modifier = Modifier.testTag("theme_chip_${mode.name}")
                )
            }
        }

        Text("اللغة واتجاه الواجهة (RTL / LTR)", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppLanguage.entries.forEach { lang ->
                FilterChip(
                    selected = appLanguage == lang,
                    onClick = { appLanguage = lang },
                    label = { Text(lang.labelAr) },
                    modifier = Modifier.testTag("lang_chip_${lang.name}")
                )
            }
        }

        HorizontalDivider(color = cs.outline.copy(alpha = 0.5f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onOpenSystemHealth, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.MonitorHeart, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("حالة النظام", fontSize = 11.sp)
            }
            OutlinedButton(onClick = onOpenPrivacy, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.PrivacyTip, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("الخصوصية", fontSize = 11.sp)
            }
        }
        OutlinedButton(onClick = onOpenLegal, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Gavel, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("إخلاء المسؤولية القانوني (AR / EN)")
        }

        Button(
            onClick = {
                onSave(
                    settings.copy(
                        batterySaverMode = batterySaver,
                        channelStrongOpportunity = chStrong,
                        channelSuddenMomentum = chMomentum,
                        channelWatchlistSuspicion = chWatchSusp,
                        channelPaperTrade = chPaper,
                        channelMoversScan = chMovers,
                        channelLimitFilled = chLimitFilled,
                        channelSniperRadar = chSniperRadar,
                        strongOpportunityMinConfidence = (minConfidenceStr.toIntOrNull() ?: settings.strongOpportunityMinConfidence).coerceIn(30, 99),
                        maxAlertsPerHour = (maxHourlyStr.toIntOrNull() ?: settings.maxAlertsPerHour).coerceIn(1, 30),
                        quietHoursEnabled = quietEnabled,
                        quietStartHour = (quietStartStr.toIntOrNull() ?: settings.quietStartHour).coerceIn(0, 23),
                        quietEndHour = (quietEndStr.toIntOrNull() ?: settings.quietEndHour).coerceIn(0, 23),
                        postRetentionDays = (retentionDaysStr.toIntOrNull() ?: settings.postRetentionDays).coerceIn(1, 180),
                        themeMode = themeMode,
                        appLanguage = appLanguage
                    )
                )
            },
            colors = ButtonDefaults.buttonColors(containerColor = cs.primary, contentColor = cs.onPrimary),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("save_alerts_theme_btn")
        ) {
            Text("حفظ إعدادات التنبيهات والمظهر")
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun ChannelToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SourcesSettingsTabContent(
    initialConfig: SourcesConfig,
    sourceStatuses: Map<SourceId, SourceRuntimeStatus>,
    sourceTestMessages: Map<SourceId, Pair<Boolean, String>>,
    testingSourceId: SourceId?,
    initialCryptoPanicKey: String,
    initialCoinGeckoKey: String,
    initialRedditClientId: String,
    initialRedditClientSecret: String,
    initialTelegramBotToken: String,
    initialCoinGlassKey: String,
    onSaveSources: (SourcesConfig, String, String, String, String, String, String) -> Unit,
    onTestSource: (SourceId, SourcesConfig, String, String, String, String, String) -> Unit,
    onOpenManualImport: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var cpEnabled by remember { mutableStateOf(initialConfig.cryptoPanicEnabled) }
    var cgEnabled by remember { mutableStateOf(initialConfig.coinGeckoEnabled) }
    var redditEnabled by remember { mutableStateOf(initialConfig.redditEnabled) }
    var tgEnabled by remember { mutableStateOf(initialConfig.telegramEnabled) }
    var manualEnabled by remember { mutableStateOf(initialConfig.manualEnabled) }
    var demoEnabled by remember { mutableStateOf(initialConfig.demoEnabled) }
    var telegramChannels by remember { mutableStateOf(initialConfig.telegramChannels) }

    var cpKey by remember { mutableStateOf(initialCryptoPanicKey) }
    var cgKey by remember { mutableStateOf(initialCoinGeckoKey) }
    var redditClientId by remember { mutableStateOf(initialRedditClientId) }
    var redditClientSecret by remember { mutableStateOf(initialRedditClientSecret) }
    var tgBotToken by remember { mutableStateOf(initialTelegramBotToken) }
    var coinGlassKey by remember { mutableStateOf(initialCoinGlassKey) }

    fun currentConfig(): SourcesConfig = SourcesConfig(
        cryptoPanicEnabled = cpEnabled,
        coinGeckoEnabled = cgEnabled,
        redditEnabled = redditEnabled,
        telegramEnabled = tgEnabled,
        manualEnabled = manualEnabled,
        demoEnabled = demoEnabled,
        telegramChannels = telegramChannels
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            color = cs.secondaryContainer.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, cs.secondary.copy(alpha = 0.35f)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(10.dp)
            ) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = cs.secondary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "تُحفظ جميع مفاتيح API مشفّرة محلياً عبر EncryptedSharedPreferences ولا تُضمّن داخل الكود.",
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 11.sp,
                    color = cs.onSurface
                )
            }
        }

        SourceConfigCard(
            sourceId = SourceId.CRYPTOPANIC,
            subtitle = "أخبار ومشاعر الجمهور الرسمية (فلاتر important / hot) • ثقة ابتدائية عالية (0.82)",
            enabled = cpEnabled,
            onToggle = { cpEnabled = it },
            runtimeStatus = sourceStatuses[SourceId.CRYPTOPANIC],
            testResult = sourceTestMessages[SourceId.CRYPTOPANIC],
            isTesting = testingSourceId == SourceId.CRYPTOPANIC,
            onTestClick = {
                onTestSource(SourceId.CRYPTOPANIC, currentConfig(), cpKey, cgKey, redditClientId, redditClientSecret, tgBotToken)
            }
        ) {
            SecretInputField(
                value = cpKey,
                onValueChange = { cpKey = it },
                label = "CryptoPanic Auth Token",
                placeholder = "أدخل مفتاح CryptoPanic...",
                testTagName = "input_cryptopanic_key"
            )
        }

        SourceConfigCard(
            sourceId = SourceId.COINGECKO_TRENDING,
            subtitle = "العملات الأكثر بحثاً كإشارة جدل/اهتمام فقط (محايدة لا تُحسب كرأي صعودي أو هبوطي).",
            enabled = cgEnabled,
            onToggle = { cgEnabled = it },
            runtimeStatus = sourceStatuses[SourceId.COINGECKO_TRENDING],
            testResult = sourceTestMessages[SourceId.COINGECKO_TRENDING],
            isTesting = testingSourceId == SourceId.COINGECKO_TRENDING,
            onTestClick = {
                onTestSource(SourceId.COINGECKO_TRENDING, currentConfig(), cpKey, cgKey, redditClientId, redditClientSecret, tgBotToken)
            }
        ) {
            SecretInputField(
                value = cgKey,
                onValueChange = { cgKey = it },
                label = "CoinGecko Demo API Key (اختياري)",
                placeholder = "x-cg-demo-api-key أو اتركه فارغاً للعام",
                testTagName = "input_coingecko_key"
            )
        }

        SourceConfigCard(
            sourceId = SourceId.REDDIT,
            subtitle = "منشورات r/CryptoCurrency و r/binance عبر واجهة Reddit OAuth الرسمية.",
            enabled = redditEnabled,
            onToggle = { redditEnabled = it },
            runtimeStatus = sourceStatuses[SourceId.REDDIT],
            testResult = sourceTestMessages[SourceId.REDDIT],
            isTesting = testingSourceId == SourceId.REDDIT,
            onTestClick = {
                onTestSource(SourceId.REDDIT, currentConfig(), cpKey, cgKey, redditClientId, redditClientSecret, tgBotToken)
            }
        ) {
            SecretInputField(
                value = redditClientId,
                onValueChange = { redditClientId = it },
                label = "Reddit Client ID",
                placeholder = "أدخل Reddit OAuth Client ID",
                testTagName = "input_reddit_client_id",
                maskByDefault = false
            )
            Spacer(Modifier.height(8.dp))
            SecretInputField(
                value = redditClientSecret,
                onValueChange = { redditClientSecret = it },
                label = "Reddit Client Secret",
                placeholder = "أدخل Reddit OAuth Secret",
                testTagName = "input_reddit_client_secret"
            )
        }

        SourceConfigCard(
            sourceId = SourceId.TELEGRAM,
            subtitle = "قنوات عامة يحددها المستخدم عبر Bot API (يجب إضافة البوت كمشرف/عضو في القناة).",
            enabled = tgEnabled,
            onToggle = { tgEnabled = it },
            runtimeStatus = sourceStatuses[SourceId.TELEGRAM],
            testResult = sourceTestMessages[SourceId.TELEGRAM],
            isTesting = testingSourceId == SourceId.TELEGRAM,
            onTestClick = {
                onTestSource(SourceId.TELEGRAM, currentConfig(), cpKey, cgKey, redditClientId, redditClientSecret, tgBotToken)
            }
        ) {
            SecretInputField(
                value = tgBotToken,
                onValueChange = { tgBotToken = it },
                label = "Telegram Bot Token",
                placeholder = "123456:ABC-DEF...",
                testTagName = "input_telegram_bot_token"
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = telegramChannels,
                onValueChange = { telegramChannels = it },
                label = { Text("قائمة قنوات تيليجرام (مفصولة بفاصلة)") },
                placeholder = { Text("@channel_one, @channel_two") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("input_telegram_channels")
            )
        }

        SourceConfigCard(
            sourceId = SourceId.MANUAL,
            subtitle = "المسار المخصص لمنشورات Binance Square عبر لصق النص أو ملف أو رابط JSON.",
            enabled = manualEnabled,
            onToggle = { manualEnabled = it },
            runtimeStatus = sourceStatuses[SourceId.MANUAL],
            testResult = sourceTestMessages[SourceId.MANUAL],
            isTesting = testingSourceId == SourceId.MANUAL,
            onTestClick = {
                onTestSource(SourceId.MANUAL, currentConfig(), cpKey, cgKey, redditClientId, redditClientSecret, tgBotToken)
            }
        ) {
            OutlinedButton(
                onClick = onOpenManualImport,
                border = BorderStroke(1.dp, cs.secondary.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("فتح نافذة استيراد / لصق Binance Square", color = cs.secondary, style = MaterialTheme.typography.labelMedium)
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = cs.surfaceVariant),
            border = BorderStroke(1.dp, cs.outline),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("تكاملات السوق الإضافية و CoinGlass", style = MaterialTheme.typography.titleMedium, color = cs.secondary)
                Text(
                    text = "واجهات Bybit وOKX وCoinGecko Global وAlternative.me وDexScreener وt.me/s/ تعمل تلقائياً بدون مفاتيح. أضف مفتاح CoinGlass أدناه اختيارياً لبيانات التصفية المجمّعة.",
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 11.sp,
                    color = cs.onSurfaceVariant
                )
                SecretInputField(
                    value = coinGlassKey,
                    onValueChange = { coinGlassKey = it },
                    label = "CoinGlass API Key (اختياري)",
                    placeholder = "CG-API-Key...",
                    testTagName = "input_coinglass_key"
                )
            }
        }

        SourceConfigCard(
            sourceId = SourceId.DEMO,
            subtitle = "يعمل تلقائياً كاحتياطي إذا لم يتوفر مصدر حقيقي نشط، مع وسم \"بيانات تجريبية\".",
            enabled = demoEnabled,
            onToggle = { demoEnabled = it },
            runtimeStatus = sourceStatuses[SourceId.DEMO],
            testResult = sourceTestMessages[SourceId.DEMO],
            isTesting = testingSourceId == SourceId.DEMO,
            onTestClick = {
                onTestSource(SourceId.DEMO, currentConfig(), cpKey, cgKey, redditClientId, redditClientSecret, tgBotToken)
            }
        ) {}

        Button(
            onClick = {
                onSaveSources(currentConfig(), cpKey, cgKey, redditClientId, redditClientSecret, tgBotToken, coinGlassKey)
            },
            colors = ButtonDefaults.buttonColors(containerColor = cs.primary, contentColor = cs.onPrimary),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("save_sources_btn")
        ) {
            Text("حفظ المصادر والمفاتيح المشفّرة وتحديث المسح", style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SourceConfigCard(
    sourceId: SourceId,
    subtitle: String,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    runtimeStatus: SourceRuntimeStatus?,
    testResult: Pair<Boolean, String>?,
    isTesting: Boolean,
    onTestClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val state = runtimeStatus?.state ?: if (enabled) SourceHealthState.WORKING else SourceHealthState.DISABLED
    val badgeColor = when (state) {
        SourceHealthState.WORKING -> cs.primary
        SourceHealthState.DELAYED -> cs.tertiary
        SourceHealthState.ERROR -> cs.error
        SourceHealthState.DISABLED -> cs.onSurfaceVariant
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = cs.surfaceVariant),
        border = BorderStroke(1.dp, if (enabled) badgeColor.copy(alpha = 0.45f) else cs.outline),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(badgeColor)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = sourceId.labelAr,
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface
                        )
                    }
                    Text(
                        text = runtimeStatus?.message ?: state.labelAr,
                        style = MaterialTheme.typography.labelMedium,
                        color = badgeColor,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggle,
                    modifier = Modifier.testTag("source_switch_${sourceId.name}")
                )
            }

            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
                fontSize = 11.sp
            )

            Spacer(Modifier.height(10.dp))
            content()

            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onTestClick,
                enabled = !isTesting,
                border = BorderStroke(1.dp, cs.secondary.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("test_source_btn_${sourceId.name}")
            ) {
                if (isTesting) {
                    CircularProgressIndicator(strokeWidth = 2.dp, color = cs.secondary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("جاري اختبار الاتصال...", color = cs.secondary, style = MaterialTheme.typography.labelMedium)
                } else {
                    Text("اختبار الاتصال", color = cs.secondary, style = MaterialTheme.typography.labelMedium)
                }
            }

            if (testResult != null) {
                val (ok, msg) = testResult
                Spacer(Modifier.height(8.dp))
                Surface(
                    color = if (ok) cs.primaryContainer.copy(alpha = 0.7f) else cs.errorContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(10.dp)
                    ) {
                        Icon(
                            imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = if (ok) cs.primary else cs.error,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 12.sp,
                            color = cs.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SecretInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    testTagName: String,
    maskByDefault: Boolean = true
) {
    var revealed by remember { mutableStateOf(!maskByDefault) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        leadingIcon = { Icon(Icons.Default.Key, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp)) },
        trailingIcon = {
            if (maskByDefault) {
                IconButton(onClick = { revealed = !revealed }) {
                    Icon(
                        imageVector = if (revealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = if (revealed) "إخفاء المفتاح" else "إظهار المفتاح"
                    )
                }
            }
        },
        visualTransformation = if (revealed) VisualTransformation.None else PasswordVisualTransformation(),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTagName)
    )
}

@Composable
private fun RiskSettingsTabContent(
    settings: RiskSettings,
    geminiQuota: GeminiQuotaStatus,
    neuralTrainingStatus: NeuralTrainingStatus,
    onResetNeuralWeights: () -> Unit,
    onSave: (RiskSettings) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var capitalStr by remember(settings.accountCapitalUsdt) { mutableStateOf(settings.accountCapitalUsdt.toInt().toString()) }
    var riskPctStr by remember(settings.riskPercentPerTrade) { mutableStateOf(settings.riskPercentPerTrade.toString()) }
    var maxLevStr by remember(settings.maxLeverageCap) { mutableStateOf(settings.maxLeverageCap.toString()) }
    var minRrStr by remember(settings.minRiskReward) { mutableStateOf(settings.minRiskReward.toString()) }
    var autoScan by remember(settings.autoScanEnabled) { mutableStateOf(settings.autoScanEnabled) }
    var useWs by remember(settings.useWebSocketLive) { mutableStateOf(settings.useWebSocketLive) }

    var suspicionThreshStr by remember(settings.suspicionThreshold) { mutableStateOf(settings.suspicionThreshold.toString()) }
    var oiThreshStr by remember(settings.oiChangeThresholdPct) { mutableStateOf(settings.oiChangeThresholdPct.toString()) }
    var fundingThreshStr by remember(settings.highFundingThresholdPct) { mutableStateOf(settings.highFundingThresholdPct.toString()) }
    var crowdedLongStr by remember(settings.crowdedLongThresholdPct) { mutableStateOf(settings.crowdedLongThresholdPct.toString()) }
    var unusualVolStr by remember(settings.unusualVolumeRatioThreshold) { mutableStateOf(settings.unusualVolumeRatioThreshold.toString()) }
    var strongOppStr by remember(settings.strongConfirmationOppositionThreshold) { mutableStateOf(settings.strongConfirmationOppositionThreshold.toString()) }
    var geminiEnabled by remember(settings.geminiEnabled) { mutableStateOf(settings.geminiEnabled) }
    var geminiLimitStr by remember(settings.geminiDailyLimit) { mutableStateOf(settings.geminiDailyLimit.toString()) }
    var selectedHorizon by remember(settings.tradeHorizon) { mutableStateOf(settings.tradeHorizon) }
    var maxStopPctStr by remember(settings.maxStopDistancePct) { mutableStateOf(settings.maxStopDistancePct.toString()) }
    var marketDiscoveryEnabled by remember(settings.marketDiscoveryEnabled) { mutableStateOf(settings.marketDiscoveryEnabled) }
    var minDiscoveryMillionsStr by remember(settings.minDiscoveryVolume24hUsdt) {
        mutableStateOf((settings.minDiscoveryVolume24hUsdt / 1_000_000.0).toInt().toString())
    }
    var moversMinMoveStr by remember(settings.moversMinMovePct) { mutableStateOf(settings.moversMinMovePct.toString()) }
    var moversMinVolMillionsStr by remember(settings.moversMinVolumeUsdt) {
        mutableStateOf((settings.moversMinVolumeUsdt / 1_000_000.0).toInt().toString())
    }
    var moversDirFilter by remember(settings.moversDirectionFilter) { mutableStateOf(settings.moversDirectionFilter) }
    var moversMaxCoinsStr by remember(settings.moversMaxCoins) { mutableStateOf(settings.moversMaxCoins.toString()) }
    var moversAutoStart by remember(settings.moversAutoStartOnLaunch) { mutableStateOf(settings.moversAutoStartOnLaunch) }
    var moversGeminiMaxStr by remember(settings.moversGeminiMaxPerScan) { mutableStateOf(settings.moversGeminiMaxPerScan.toString()) }
    var neuralAiEnabled by remember(settings.onDeviceNeuralAiEnabled) { mutableStateOf(settings.onDeviceNeuralAiEnabled) }
    var crossExchangeEnabled by remember(settings.crossExchangeApisEnabled) { mutableStateOf(settings.crossExchangeApisEnabled) }
    var dexScreenerEnabled by remember(settings.dexScreenerEnabled) { mutableStateOf(settings.dexScreenerEnabled) }
    var tgWebBridgeEnabled by remember(settings.telegramPublicWebFallbackEnabled) { mutableStateOf(settings.telegramPublicWebFallbackEnabled) }
    var hyperliquidEnabled by remember(settings.hyperliquidEnabled) { mutableStateOf(settings.hyperliquidEnabled) }
    var killzoneFilterEnabled by remember(settings.killzoneFilterEnabled) { mutableStateOf(settings.killzoneFilterEnabled) }
    var hyperliquidWhalesStr by remember(settings.hyperliquidWhaleWallets) { mutableStateOf(settings.hyperliquidWhaleWallets) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Text(
            text = "إعدادات محرك المخاطر و Binance",
            style = MaterialTheme.typography.headlineMedium,
            color = cs.onSurface
        )
        Text(
            text = "يحدد المحرك وقف الخسارة من التقلب أولاً ثم يحسب حجم الصفقة والرافعة الآمنة.",
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant
        )

        Spacer(Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = capitalStr,
                onValueChange = { capitalStr = it },
                label = { Text("رأس المال (USDT)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = riskPctStr,
                onValueChange = { riskPctStr = it },
                label = { Text("المخاطرة %") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = maxLevStr,
                onValueChange = { maxLevStr = it },
                label = { Text("أقصى رافعة (x)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = minRrStr,
                onValueChange = { minRrStr = it },
                label = { Text("أدنى عائد/مخاطرة") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(10.dp))

        Text(
            text = "ملف تعريف الأفق (Trade Horizon)",
            style = MaterialTheme.typography.titleMedium,
            color = cs.primary
        )
        Text(
            text = "يحدد مهلة التحقق وإطارات ATR لوقف الخسارة والرافعة الآمنة (حتى 48 ساعة كحد أقصى).",
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
            fontSize = 11.sp
        )
        Spacer(Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(TradeHorizon.entries) { h ->
                FilterChip(
                    selected = selectedHorizon == h,
                    onClick = { selectedHorizon = h },
                    label = { Text(h.shortLabelAr) },
                    modifier = Modifier.testTag("horizon_chip_${h.name}")
                )
            }
        }
        Text(
            text = "${selectedHorizon.labelAr} • الوقف ${selectedHorizon.atrMultiplier}×ATR(${selectedHorizon.stopTimeframe}) • رافعة ${selectedHorizon.leverageTimeframe}",
            style = MaterialTheme.typography.bodyMedium,
            color = cs.secondary,
            fontSize = 11.sp
        )

        Spacer(Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = maxStopPctStr,
                onValueChange = { maxStopPctStr = it },
                label = { Text("سقف مسافة الوقف %") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("input_max_stop_pct")
            )
            OutlinedTextField(
                value = minDiscoveryMillionsStr,
                onValueChange = { minDiscoveryMillionsStr = it },
                label = { Text("أدنى سيولة اكتشاف (مليون $)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("input_min_discovery_vol")
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("اكتشاف السوق (Market Discovery)", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "يرصد أعلى 25 زوجاً سيولةً وتحركاً معدلّاً بالتقلب تلقائياً دون اشتراط منشورات.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    fontSize = 11.sp
                )
            }
            Switch(
                checked = marketDiscoveryEnabled,
                onCheckedChange = { marketDiscoveryEnabled = it },
                modifier = Modifier.testTag("switch_market_discovery")
            )
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = cs.outline)
        Spacer(Modifier.height(10.dp))

        Text(
            text = "إعدادات ماسح المتحركين (Movers Scan)",
            style = MaterialTheme.typography.titleMedium,
            color = cs.primary
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = moversMinMoveStr,
                onValueChange = { moversMinMoveStr = it },
                label = { Text("أدنى تغير 24س %") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("input_movers_min_move")
            )
            OutlinedTextField(
                value = moversMinVolMillionsStr,
                onValueChange = { moversMinVolMillionsStr = it },
                label = { Text("أدنى حجم 24س (مليون $)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("input_movers_min_vol")
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = moversMaxCoinsStr,
                onValueChange = { moversMaxCoinsStr = it },
                label = { Text("أقصى عدد عملات") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("input_movers_max_coins")
            )
            OutlinedTextField(
                value = moversGeminiMaxStr,
                onValueChange = { moversGeminiMaxStr = it },
                label = { Text("سقف Gemini للمتحركين") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("input_movers_gemini_max")
            )
        }
        Spacer(Modifier.height(8.dp))
        Text("اتجاه التصفية:", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MoverDirectionFilter.entries.forEach { df ->
                FilterChip(
                    selected = moversDirFilter == df,
                    onClick = { moversDirFilter = df },
                    label = { Text(df.labelAr, fontSize = 11.sp) },
                    modifier = Modifier.testTag("movers_dir_chip_${df.name}")
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("بدء ماسح المتحركين عند فتح التطبيق", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "يبدأ تلقائياً عند التشغيل مع استكمال أي مسح متوقف.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    fontSize = 11.sp
                )
            }
            Switch(
                checked = moversAutoStart,
                onCheckedChange = { moversAutoStart = it },
                modifier = Modifier.testTag("switch_movers_autostart")
            )
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = cs.outline)
        Spacer(Modifier.height(10.dp))

        Text(
            text = "عتبات كاشف الحملات وتأكيد Binance Futures",
            style = MaterialTheme.typography.titleMedium,
            color = cs.secondary
        )
        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = suspicionThreshStr,
                onValueChange = { suspicionThreshStr = it },
                label = { Text("عتبة الاشتباه (0–100)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("input_suspicion_threshold")
            )
            OutlinedTextField(
                value = oiThreshStr,
                onValueChange = { oiThreshStr = it },
                label = { Text("حد تغير OI %") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("input_oi_threshold")
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = fundingThreshStr,
                onValueChange = { fundingThreshStr = it },
                label = { Text("حد التمويل المرتفع %") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("input_funding_threshold")
            )
            OutlinedTextField(
                value = crowdedLongStr,
                onValueChange = { crowdedLongStr = it },
                label = { Text("حد ازدحام Long %") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("input_crowded_long")
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = unusualVolStr,
                onValueChange = { unusualVolStr = it },
                label = { Text("حد الحجم غير العادي (x)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("input_unusual_volume")
            )
            OutlinedTextField(
                value = strongOppStr,
                onValueChange = { strongOppStr = it },
                label = { Text("حد رفض التعارض (-/+)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("input_strong_opp_threshold")
            )
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = cs.outline)
        Spacer(Modifier.height(10.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("تحديث تلقائي كل 60 ثانية", style = MaterialTheme.typography.titleMedium)
                Text("إعادة تقييم زخم 15 دقيقة و5 دقائق والمصادر تلقائياً", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, fontSize = 12.sp)
            }
            Switch(checked = autoScan, onCheckedChange = { autoScan = it })
        }

        Spacer(Modifier.height(8.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("بث الأسعار المباشر WebSocket", style = MaterialTheme.typography.titleMedium)
                Text("ربط مباشر بـ fstream.binance.com", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, fontSize = 12.sp)
            }
            Switch(checked = useWs, onCheckedChange = { useWs = it })
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = cs.outline)
        Spacer(Modifier.height(10.dp))

        Text(
            text = "الذكاء العصبي المدمج ومصادر السوق المتعددة",
            style = MaterialTheme.typography.titleMedium,
            color = cs.primary
        )
        Spacer(Modifier.height(6.dp))
        ChannelToggleRow(
            label = "النموذج العصبي المدمج (Sentinel-MiniNet) + المعايرة البايزية",
            checked = neuralAiEnabled,
            onCheckedChange = { neuralAiEnabled = it }
        )
        ChannelToggleRow(
            label = "مقارنة المنصات (Bybit / OKX / هيمنة BTC / الخوف والطمع)",
            checked = crossExchangeEnabled,
            onCheckedChange = { crossExchangeEnabled = it }
        )
        ChannelToggleRow(
            label = "توافق Hyperliquid + تتبع محافظ الحيتان (بدون مفتاح)",
            checked = hyperliquidEnabled,
            onCheckedChange = { hyperliquidEnabled = it }
        )
        ChannelToggleRow(
            label = "فلتر الجلسات المؤسسية (Killzones) + BTC Beta",
            checked = killzoneFilterEnabled,
            onCheckedChange = { killzoneFilterEnabled = it }
        )
        ChannelToggleRow(
            label = "تحليل سيولة البلوكشين الفوري (DexScreener API)",
            checked = dexScreenerEnabled,
            onCheckedChange = { dexScreenerEnabled = it }
        )
        ChannelToggleRow(
            label = "جسر قنوات Telegram العامة تلقائياً بدون Bot Token",
            checked = tgWebBridgeEnabled,
            onCheckedChange = { tgWebBridgeEnabled = it }
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = hyperliquidWhalesStr,
            onValueChange = { hyperliquidWhalesStr = it },
            label = { Text("عناوين حيتان Hyperliquid (مفصولة بفاصلة)") },
            placeholder = { Text("0x..., 0x...") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("input_hyperliquid_whales")
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onResetNeuralWeights,
            border = BorderStroke(1.dp, cs.tertiary.copy(alpha = 0.55f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("btn_reset_neural_weights")
        ) {
            Text(
                text = "إعادة ضبط أوزان التدريب الذاتي (${neuralTrainingStatus.epochUpdates} دورة / ${neuralTrainingStatus.trainingSamplesCount} عينة)",
                color = cs.tertiary,
                style = MaterialTheme.typography.labelMedium
            )
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = cs.outline)
        Spacer(Modifier.height(10.dp))

        Text(
            text = "حصة Gemini AI اليومية (Firebase AI Logic)",
            style = MaterialTheme.typography.titleMedium,
            color = cs.secondary
        )
        Spacer(Modifier.height(6.dp))
        Surface(
            color = cs.surfaceVariant,
            border = BorderStroke(1.dp, cs.secondary.copy(alpha = 0.35f)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تفعيل Gemini عبر Firebase AI Logic", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "محمي بـ Firebase App Check دون أي مفتاح داخل الكود • الطلبات اليوم: ${geminiQuota.usedToday} / ${geminiQuota.dailyLimit}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            fontSize = 11.sp
                        )
                    }
                    Switch(
                        checked = geminiEnabled,
                        onCheckedChange = { geminiEnabled = it },
                        modifier = Modifier.testTag("switch_gemini_enabled")
                    )
                }
                OutlinedTextField(
                    value = geminiLimitStr,
                    onValueChange = { geminiLimitStr = it },
                    label = { Text("السقف اليومي لطلبات Gemini") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_gemini_daily_limit")
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        Button(
            onClick = {
                onSave(
                    settings.copy(
                        accountCapitalUsdt = capitalStr.toDoubleOrNull() ?: settings.accountCapitalUsdt,
                        riskPercentPerTrade = riskPctStr.toDoubleOrNull() ?: settings.riskPercentPerTrade,
                        maxLeverageCap = maxLevStr.toIntOrNull() ?: settings.maxLeverageCap,
                        minRiskReward = minRrStr.toDoubleOrNull() ?: settings.minRiskReward,
                        autoScanEnabled = autoScan,
                        useWebSocketLive = useWs,
                        suspicionThreshold = suspicionThreshStr.toIntOrNull() ?: settings.suspicionThreshold,
                        oiChangeThresholdPct = oiThreshStr.toDoubleOrNull() ?: settings.oiChangeThresholdPct,
                        highFundingThresholdPct = fundingThreshStr.toDoubleOrNull() ?: settings.highFundingThresholdPct,
                        crowdedLongThresholdPct = crowdedLongStr.toDoubleOrNull() ?: settings.crowdedLongThresholdPct,
                        unusualVolumeRatioThreshold = unusualVolStr.toDoubleOrNull() ?: settings.unusualVolumeRatioThreshold,
                        strongConfirmationOppositionThreshold = strongOppStr.toIntOrNull() ?: settings.strongConfirmationOppositionThreshold,
                        geminiEnabled = geminiEnabled,
                        geminiDailyLimit = geminiLimitStr.toIntOrNull() ?: settings.geminiDailyLimit,
                        tradeHorizon = selectedHorizon,
                        maxStopDistancePct = maxStopPctStr.toDoubleOrNull() ?: settings.maxStopDistancePct,
                        marketDiscoveryEnabled = marketDiscoveryEnabled,
                        minDiscoveryVolume24hUsdt = (minDiscoveryMillionsStr.toDoubleOrNull()
                            ?: (settings.minDiscoveryVolume24hUsdt / 1_000_000.0)) * 1_000_000.0,
                        moversMinMovePct = moversMinMoveStr.toDoubleOrNull() ?: settings.moversMinMovePct,
                        moversMinVolumeUsdt = (moversMinVolMillionsStr.toDoubleOrNull()
                            ?: (settings.moversMinVolumeUsdt / 1_000_000.0)) * 1_000_000.0,
                        moversDirectionFilter = moversDirFilter,
                        moversMaxCoins = moversMaxCoinsStr.toIntOrNull() ?: settings.moversMaxCoins,
                        moversAutoStartOnLaunch = moversAutoStart,
                        moversGeminiMaxPerScan = moversGeminiMaxStr.toIntOrNull() ?: settings.moversGeminiMaxPerScan,
                        onDeviceNeuralAiEnabled = neuralAiEnabled,
                        crossExchangeApisEnabled = crossExchangeEnabled,
                        dexScreenerEnabled = dexScreenerEnabled,
                        telegramPublicWebFallbackEnabled = tgWebBridgeEnabled,
                        hyperliquidEnabled = hyperliquidEnabled,
                        killzoneFilterEnabled = killzoneFilterEnabled,
                        hyperliquidWhaleWallets = hyperliquidWhalesStr.trim()
                    )
                )
            },
            colors = ButtonDefaults.buttonColors(containerColor = cs.primary, contentColor = cs.onPrimary),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("save_risk_settings_btn")
        ) {
            Text("حفظ وتطبيق على التوصيات", style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.height(24.dp))
    }
}
