package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.SocialPostEntity
import com.example.data.local.TradeSignalEntity
import com.example.data.remote.WebSocketConnectionState
import com.example.data.repository.BinanceApiConnectionStatus
import com.example.domain.model.CalibrationProfileSummary
import com.example.domain.model.GeminiQuotaStatus
import com.example.domain.model.GlobalMacroSnapshot
import com.example.domain.model.HyperliquidWhaleSummary
import com.example.domain.model.MarketDataSource
import com.example.domain.model.MarketTick
import com.example.domain.model.MomentumCandidate
import com.example.domain.model.NeuralTrainingStatus
import com.example.domain.model.PaperTradeSummary
import com.example.domain.model.RiskSettings
import com.example.domain.model.SignalSide
import com.example.domain.model.SignalStatus
import com.example.domain.model.SniperOpportunity
import com.example.domain.model.SourceId
import com.example.domain.model.SourceRuntimeStatus
import com.example.ui.components.AiEngineStatusBanner
import com.example.ui.components.FeedSourceStatusBar
import com.example.ui.components.SentimentPill
import com.example.ui.components.SourceHealthStrip
import com.example.ui.components.SparklineChart
import com.example.ui.components.TradeSignalCard
import com.example.ui.components.formatPrice
import com.example.ui.components.formatVolumeCompact
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBg
import java.util.Locale

@Composable
fun HomeScreen(
    settings: RiskSettings,
    binanceStatus: BinanceApiConnectionStatus,
    binanceLatencyMs: Long,
    wsState: WebSocketConnectionState,
    countdownSeconds: Int,
    isScanning: Boolean,
    posts: List<SocialPostEntity>,
    marketTicks: Map<String, MarketTick>,
    candidates: List<MomentumCandidate>,
    signals: List<TradeSignalEntity>,
    paperSummary: PaperTradeSummary,
    sourceStatuses: Map<SourceId, SourceRuntimeStatus>,
    geminiQuota: GeminiQuotaStatus,
    onRefreshNow: () -> Unit,
    onOpenImportFeed: () -> Unit,
    onOpenSourcesSettings: () -> Unit,
    onOpenSystemHealth: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenChartScanner: () -> Unit,
    onOpenAiChat: () -> Unit,
    onNavigateToScanner: (String?) -> Unit,
    onNavigateToPaperLab: () -> Unit,
    onToggleWatchlist: (String) -> Unit,
    onOpenPaperTrade: (TradeSignalEntity) -> Unit,
    onGenerateSignal: (MomentumCandidate) -> Unit,
    onExecuteManualOnBinance: (TradeSignalEntity) -> Unit,
    onUpdateSignalStatus: (String, SignalStatus) -> Unit,
    onRequestDeepAnalysis: (String) -> Unit,
    globalMacro: GlobalMacroSnapshot? = null,
    sniperOpportunities: List<SniperOpportunity> = emptyList(),
    calibrationProfile: CalibrationProfileSummary = CalibrationProfileSummary(),
    hyperliquidWhales: HyperliquidWhaleSummary? = null,
    neuralTrainingStatus: NeuralTrainingStatus = NeuralTrainingStatus(),
    onRefreshMacroAndSniper: () -> Unit = {},
    onOpenPaperTradeFromSniper: (SniperOpportunity) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val cleanPostsCount = posts.count { !it.isDuplicateOrSpam }
    val duplicatesCount = posts.count { it.isDuplicateOrSpam }
    val watchlistPriorityTicks = settings.watchlistSymbols
        .mapNotNull { marketTicks[it] }
        .ifEmpty {
            listOf("BTCUSDT", "ETHUSDT", "SOLUSDT", "XRPUSDT", "DOGEUSDT").mapNotNull { marketTicks[it] }
        }
    val top3Opportunities = candidates.take(3)
    val latestSignal = signals.firstOrNull()

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxSize()
            .testTag("home_screen")
    ) {
        // 1. Hero Radar Command Center + Binance Connection & Latency Summary
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .background(cs.surfaceVariant)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_sentinel_banner_1797179016982),
                    contentDescription = "Sentinel AI Radar Banner",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize()
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    ObsidianBg.copy(alpha = 0.60f),
                                    ObsidianBg.copy(alpha = 0.94f)
                                )
                            )
                        )
                )
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "SENTINEL AI ENGINE",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = EmeraldPrimary
                            )
                            Text(
                                text = "رادار الزخم الاجتماعي الذكي",
                                style = MaterialTheme.typography.headlineMedium,
                                color = Color.White
                            )
                        }
                        Surface(
                            color = ObsidianBg.copy(alpha = 0.78f),
                            border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .clickable(enabled = !isScanning, onClick = onRefreshNow)
                                .testTag("scan_now_button")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                if (isScanning) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = EmeraldPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                } else {
                                    Icon(Icons.Default.Refresh, contentDescription = "فحص الآن", tint = EmeraldPrimary, modifier = Modifier.size(16.dp))
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (isScanning) "جاري المسح..." else "${countdownSeconds}s",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = EmeraldPrimary
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Binance Connection + Latency (ms) + Live WebSocket pills
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val latencyLabel = if (binanceLatencyMs > 0L) " (${binanceLatencyMs}ms)" else ""
                        StatusChip(
                            label = "${binanceStatus.labelAr}$latencyLabel",
                            isActive = binanceStatus != BinanceApiConnectionStatus.UNAVAILABLE,
                            modifier = Modifier
                                .weight(1f)
                                .clickable(onClick = onOpenSystemHealth)
                        )
                        StatusChip(
                            label = if (wsState == WebSocketConnectionState.CONNECTED) "بث Live WS" else "REST دوري",
                            isActive = wsState == WebSocketConnectionState.CONNECTED,
                            modifier = Modifier.weight(0.75f)
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        MiniEngineStat("الأفق", settings.tradeHorizon.shortLabelAr)
                        MiniEngineStat("المنشورات", "$cleanPostsCount نظيف")
                        MiniEngineStat("مراقبة", "${settings.watchlistSymbols.size} عملة ★")
                    }
                }
            }
        }

        // 1b. Macro Regime Strip (BTC Dominance, Fear & Greed, Total Mcap 24h, Hyperliquid Whales)
        item {
            MacroRegimeStripCard(
                macro = globalMacro,
                hyperliquidWhales = hyperliquidWhales,
                onRefresh = onRefreshMacroAndSniper
            )
        }

        // 1c. Embedded On-Device Neural Brain (Sentinel-MiniNet v2) & Bayesian Calibration
        item {
            OnDeviceNeuralCalibrationCard(
                enabled = settings.onDeviceNeuralAiEnabled,
                calibration = calibrationProfile,
                trainingStatus = neuralTrainingStatus
            )
        }

        // 2. Compact Paper Lab Performance Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = cs.surface),
                border = BorderStroke(1.dp, cs.outline),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onNavigateToPaperLab)
                    .testTag("home_paper_lab_card")
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Science, contentDescription = null, tint = cs.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("مختبر الصفقات الورقية (Paper Lab)", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                        }
                        Text("السجل ←", style = MaterialTheme.typography.labelMedium, color = cs.secondary)
                    }
                    Spacer(Modifier.height(10.dp))
                    if (paperSummary.totalTrades == 0) {
                        Text(
                            text = "لا توجد صفقات ورقية بعد — افتح صفقة تجريبية من أي توصية لاختبار الأداء بشموع 1 دقيقة دون مخاطرة حقيقية.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    } else {
                        val pnlColor = if (paperSummary.totalPnlUsdt >= 0.0) cs.primary else cs.error
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            PaperStatChip("مفتوحة", "${paperSummary.openCount}", cs.secondary)
                            PaperStatChip("نسبة النجاح", "${paperSummary.winRatePercent}%", cs.primary)
                            PaperStatChip(
                                "العائد PnL",
                                String.format(Locale.US, "%+.1f$", paperSummary.totalPnlUsdt),
                                pnlColor
                            )
                            PaperStatChip(
                                "متوسط R:R",
                                String.format(Locale.US, "%+.2fR", paperSummary.avgRr),
                                pnlColor
                            )
                        }
                    }
                }
            }
        }

        // 3. Sources Health & Feed Bar
        item {
            FeedSourceStatusBar(
                mode = settings.feedSourceMode,
                totalPostsCount = posts.size,
                duplicatesFilteredCount = duplicatesCount,
                onOpenImport = onOpenImportFeed
            )
            Spacer(Modifier.height(10.dp))
            SourceHealthStrip(
                statuses = sourceStatuses,
                onOpenSources = onOpenSourcesSettings
            )
        }

        // 4. Gemini AI Logic & App Check Status Banner
        item {
            val isLocalFallback = !settings.geminiEnabled || geminiQuota.remaining <= 0 || settings.batterySaverMode
            AiEngineStatusBanner(
                isLocalFallback = isLocalFallback,
                quota = geminiQuota
            )
        }

        // 5. Quick Actions Grid (Import, Chart Vision, AI Chat, System Health, Privacy)
        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                QuickToolCard(
                    icon = Icons.Default.UploadFile,
                    title = "استيراد",
                    subtitle = "JSON / لصق",
                    accent = cs.secondary,
                    onClick = onOpenImportFeed,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_import_feed")
                )
                QuickToolCard(
                    icon = Icons.Default.DocumentScanner,
                    title = "تحليل شارت",
                    subtitle = "صورة AI",
                    accent = cs.primary,
                    onClick = onOpenChartScanner,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_chart_vision")
                )
                QuickToolCard(
                    icon = Icons.AutoMirrored.Filled.Chat,
                    title = "محلل AI",
                    subtitle = "محادثة",
                    accent = cs.secondary,
                    onClick = onOpenAiChat,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_ai_chat")
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                QuickToolCard(
                    icon = Icons.Default.MonitorHeart,
                    title = "حالة النظام",
                    subtitle = if (binanceLatencyMs > 0) "${binanceLatencyMs}ms • DB" else "التشخيص والأداء",
                    accent = cs.primary,
                    onClick = onOpenSystemHealth,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_system_health")
                )
                QuickToolCard(
                    icon = Icons.Default.PrivacyTip,
                    title = "الخصوصية والبيانات",
                    subtitle = "ما يُرسل لـ AI / الحذف",
                    accent = cs.tertiary,
                    onClick = onOpenPrivacy,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_privacy_sheet")
                )
            }
        }

        // 5b. Live Entry Sniper Radar (5m / 15m Microstructure Setups)
        if (sniperOpportunities.isNotEmpty()) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.GpsFixed, contentDescription = null, tint = cs.secondary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "رادار القنص اللحظي (5m/15m)",
                            style = MaterialTheme.typography.titleLarge,
                            color = cs.onBackground
                        )
                    }
                    Surface(color = cs.secondaryContainer, shape = RoundedCornerShape(8.dp)) {
                        Text(
                            text = "${sniperOpportunities.size} فرصة Limit",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            color = cs.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    sniperOpportunities.take(3).forEach { opp ->
                        SniperOpportunityCard(
                            opp = opp,
                            onOpenPaperTrade = { onOpenPaperTradeFromSniper(opp) }
                        )
                    }
                }
            }
        }

        // 6. Top 3 Momentum Opportunities (Explicit Top-3 summary with Watchlist toggles)
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "أفضل 3 فرص خلال 15 دقيقة",
                    style = MaterialTheme.typography.titleLarge,
                    color = cs.onBackground
                )
                Text(
                    text = "كل الماسح ←",
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.primary,
                    modifier = Modifier
                        .clickable { onNavigateToScanner(null) }
                        .padding(4.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
            if (isScanning && candidates.isEmpty()) {
                Surface(
                    color = cs.surface,
                    border = BorderStroke(1.dp, cs.outline),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(20.dp)
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("جاري مسح السوق والمنشورات...", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else if (top3Opportunities.isEmpty()) {
                Surface(
                    color = cs.surface,
                    border = BorderStroke(1.dp, cs.outline),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Text("لا توجد فرص زخم حالياً", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "اضغط على فحص الآن أو استورد منشورات لالتقاط العملات ذات الزخم المرتفع.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    top3Opportunities.forEachIndexed { idx, candidate ->
                        val isWatch = candidate.symbol.uppercase(Locale.US) in settings.watchlistSymbols
                        TopOpportunityCompactCard(
                            rank = idx + 1,
                            candidate = candidate,
                            isWatchlisted = isWatch,
                            onToggleWatchlist = { onToggleWatchlist(candidate.symbol) },
                            onOpenDetails = { onNavigateToScanner(candidate.symbol) },
                            onGenerateSignal = { onGenerateSignal(candidate) }
                        )
                    }
                }
            }
        }

        // 7. Live Watchlist / Market Pulse
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "نبض قائمة المراقبة (Binance Futures)",
                    style = MaterialTheme.typography.titleLarge,
                    color = cs.onBackground
                )
                Text(
                    text = "USDT-M",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    color = cs.secondary
                )
            }
            Spacer(Modifier.height(8.dp))
            if (watchlistPriorityTicks.isEmpty()) {
                Surface(
                    color = cs.surface,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (binanceStatus == BinanceApiConnectionStatus.UNAVAILABLE) {
                            "تعذر الاتصال بـ Binance — تحقق من الشبكة ثم اضغط فحص الآن."
                        } else {
                            "جاري جلب أسعار Binance المباشرة..."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(watchlistPriorityTicks, key = { it.symbol }) { tick ->
                        MarketTickerMiniCard(tick = tick)
                    }
                }
            }
        }

        // 8. Latest AI Trade Signal Preview
        if (latestSignal != null) {
            item {
                Text(
                    text = "أحدث توصية مولّدة",
                    style = MaterialTheme.typography.titleLarge,
                    color = cs.onBackground
                )
                Spacer(Modifier.height(8.dp))
                TradeSignalCard(
                    signal = latestSignal,
                    isWatchlisted = latestSignal.symbol.uppercase(Locale.US) in settings.watchlistSymbols,
                    onToggleWatchlist = onToggleWatchlist,
                    onOpenPaperTrade = onOpenPaperTrade,
                    onExecuteManualOnBinance = onExecuteManualOnBinance,
                    onUpdateStatus = onUpdateSignalStatus,
                    onRequestDeepAnalysis = onRequestDeepAnalysis
                )
            }
        }
    }
}

@Composable
private fun PaperStatChip(label: String, value: String, color: Color) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Text(text = value, fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = color)
            Text(text = label, style = MaterialTheme.typography.bodyMedium, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TopOpportunityCompactCard(
    rank: Int,
    candidate: MomentumCandidate,
    isWatchlisted: Boolean,
    onToggleWatchlist: () -> Unit,
    onOpenDetails: () -> Unit,
    onGenerateSignal: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Card(
        colors = CardDefaults.cardColors(containerColor = cs.surface),
        border = BorderStroke(1.dp, if (rank == 1) cs.primary.copy(alpha = 0.45f) else cs.outline),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetails)
            .testTag("home_top_opportunity_${candidate.symbol}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = cs.primaryContainer,
                        shape = CircleShape,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "#$rank",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = cs.onPrimaryContainer
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = candidate.displayPair,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = cs.onSurface
                    )
                    Spacer(Modifier.width(6.dp))
                    SentimentPill(candidate.direction)
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "+${candidate.momentumChangePct}%",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = cs.primary
                    )
                    IconButton(onClick = onToggleWatchlist, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = if (isWatchlisted) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = "قائمة المراقبة",
                            tint = if (isWatchlisted) cs.tertiary else cs.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            val tagPrefix = if (candidate.isMarketDiscoveryOnly) "اكتشاف سوقي (${candidate.discoveryScore.toInt()})" else "${candidate.mentions15m} منشور (5د: +${candidate.acceleration5mPct}%)"
            val spotNote = if (candidate.marketTick?.dataSource == MarketDataSource.SPOT_MIRROR) " • Spot" else ""
            Text(
                text = "$tagPrefix • السوق: ${candidate.futuresConfirmation?.score ?: "—"} • اشتباه: ${candidate.coordinationReport?.suspicionScore ?: 0}$spotNote",
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
                fontSize = 11.sp
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onGenerateSignal,
                    colors = ButtonDefaults.buttonColors(containerColor = cs.primary, contentColor = cs.onPrimary),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("توليد توصية", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onOpenDetails,
                    border = BorderStroke(1.dp, cs.outline),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("التفاصيل", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun StatusChip(label: String, isActive: Boolean, modifier: Modifier = Modifier) {
    val dotColor = if (isActive) EmeraldPrimary else MaterialTheme.colorScheme.error
    Surface(
        color = ObsidianBg.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                fontSize = 11.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MiniEngineStat(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFF94A3B8),
            fontSize = 10.sp
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun QuickToolCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outline),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.height(6.dp))
            Text(text = title, style = MaterialTheme.typography.labelMedium, color = cs.onSurface)
            Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, fontSize = 11.sp)
        }
    }
}

@Composable
private fun MarketTickerMiniCard(tick: MarketTick) {
    val cs = MaterialTheme.colorScheme
    val isPositive = tick.priceChangePercent24h >= 0
    val pctColor = if (isPositive) cs.primary else cs.error
    Surface(
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outline),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.width(156.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = tick.displayPair,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = cs.onSurface
                )
                Surface(
                    color = if (isPositive) cs.primaryContainer else cs.errorContainer,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "${if (isPositive) "+" else ""}${String.format(Locale.US, "%.2f", tick.priceChangePercent24h)}%",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        color = pctColor,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "$${formatPrice(tick.lastPrice)}",
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = cs.onSurface
            )
            Spacer(Modifier.height(6.dp))
            SparklineChart(
                prices = tick.sparkline,
                isPositive = isPositive,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
            )
            Spacer(Modifier.height(4.dp))
            val extraTag = when {
                tick.orderBookImbalancePct != null -> "OB ${String.format(Locale.US, "%+.0f%%", tick.orderBookImbalancePct)}"
                tick.whalePrintCount15m > 0 -> "🐋 ${tick.whalePrintCount15m}"
                else -> "Vol ${formatVolumeCompact(tick.quoteVolume24hUsdt)}"
            }
            Text(
                text = extraTag,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.sp,
                color = cs.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MacroRegimeStripCard(
    macro: GlobalMacroSnapshot?,
    hyperliquidWhales: HyperliquidWhaleSummary?,
    onRefresh: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val btcDomRisk = macro?.isBtcDominanceRiskyForAlts == true
    Surface(
        color = cs.surface,
        border = BorderStroke(1.dp, if (btcDomRisk) cs.tertiary.copy(alpha = 0.55f) else cs.outline),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_macro_strip")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val btcD = macro?.btcDominancePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—"
                val fg = macro?.fearGreedIndex?.let { "$it (${macro.fearGreedLabel ?: "F&G"})" } ?: "—"
                val mcap = macro?.totalMarketCapChange24hPct?.let { String.format(Locale.US, "%+.1f%%", it) } ?: "—"
                Text(
                    text = "الماكرو: BTC.D $btcD • خوف/طمع $fg • Mcap $mcap",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    color = if (btcDomRisk) cs.tertiary else cs.onSurface
                )
                if (hyperliquidWhales != null && hyperliquidWhales.trackedWalletsCount > 0) {
                    val biasSign = String.format(Locale.US, "%+.0f%%", hyperliquidWhales.netWhaleBiasPct)
                    val notionalStr = formatVolumeCompact(hyperliquidWhales.totalNotionalUsdt)
                    Text(
                        text = "حيتان Hyperliquid: ${hyperliquidWhales.dominantBiasLabelAr} ($biasSign) • ${hyperliquidWhales.activePositionsCount} مركز ($notionalStr)",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        color = cs.secondary
                    )
                }
                if (btcDomRisk) {
                    Text(
                        text = "تنبيه هيمنة BTC مرتفعة (≥57.5%) — تم تشديد عقوبة صفقات Alt Long.",
                        fontSize = 10.sp,
                        color = cs.tertiary
                    )
                }
            }
            IconButton(onClick = onRefresh, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.Refresh, contentDescription = "تحديث الماكرو والقناص", tint = cs.secondary, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun OnDeviceNeuralCalibrationCard(
    enabled: Boolean,
    calibration: CalibrationProfileSummary,
    trainingStatus: NeuralTrainingStatus
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surface,
        border = BorderStroke(1.dp, cs.secondary.copy(alpha = 0.35f)),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_neural_calibration_card")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Psychology, contentDescription = null, tint = cs.secondary, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("الذكاء العصبي المدمج (Sentinel-MiniNet)", style = MaterialTheme.typography.labelMedium, color = cs.onSurface)
                }
                Surface(
                    color = if (enabled) cs.primaryContainer else cs.surfaceVariant,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = if (enabled) "نشط على الجهاز" else "معطّل",
                        fontSize = 10.sp,
                        color = if (enabled) cs.onPrimaryContainer else cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            val calText = if (calibration.isCalibrated) {
                "المعايرة البايزية: مفعّلة (${calibration.resolvedTotal} صفقة • دقة ${calibration.empiricalWinRatePct}% | Tier A ${calibration.tierAWinRatePct ?: "—"}% | Sniper ${calibration.sniperWinRatePct ?: "—"}%)"
            } else {
                "المعايرة البايزية: قيد التعلم (${calibration.resolvedTotal}/15 صفقة محسومة قبل تعديل الاحتمالات)"
            }
            Text(text = calText, fontSize = 11.sp, color = cs.onSurfaceVariant)
            Text(
                text = "التدريب الذاتي (SGD): ${trainingStatus.epochUpdates} دورة (${trainingStatus.trainingSamplesCount} عينة) • ${trainingStatus.topLearnedFactorAr}",
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.sp,
                color = cs.primary
            )
            if (calibration.asiaWinRatePct != null || calibration.londonWinRatePct != null || calibration.nyWinRatePct != null) {
                Text(
                    text = "الجلسات: آسيا ${calibration.asiaWinRatePct ?: "—"}% • لندن ${calibration.londonWinRatePct ?: "—"}% • نيويورك ${calibration.nyWinRatePct ?: "—"}%",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 10.sp,
                    color = cs.secondary
                )
            }
        }
    }
}

@Composable
private fun SniperOpportunityCard(
    opp: SniperOpportunity,
    onOpenPaperTrade: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val isLong = opp.side == SignalSide.LONG
    val accent = if (isLong) cs.primary else cs.error
    val clipboardManager = LocalClipboardManager.current
    var copied by remember(opp.id) { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = cs.surface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sniper_card_${opp.symbol}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(color = accent.copy(alpha = 0.16f), shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = "${opp.side.label} ${opp.suggestedLeverage}x",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            color = accent,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = opp.displayPair,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = cs.onSurface
                    )
                }
                Surface(color = cs.secondaryContainer, shape = RoundedCornerShape(6.dp)) {
                    Text(
                        text = "ثقة ${opp.confidenceScore}% • عصبي ${opp.neuralWinProbPct}%",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        color = cs.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            Text(
                text = "${opp.patternType.labelAr} • ${opp.calibrationBadgeAr}",
                style = MaterialTheme.typography.labelMedium,
                color = cs.secondary,
                fontSize = 11.sp
            )

            Text(
                text = "Limit: ${formatPrice(opp.entryLimitPrice)} | SL: ${formatPrice(opp.stopLoss)} | TP1: ${formatPrice(opp.tp1)} (R:R ${String.format(Locale.US, "%.1f", opp.riskRewardRatio)}x)",
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.sp,
                color = cs.onSurface
            )

            val obStr = opp.orderBookImbalancePct?.let { "توازن الدفتر: ${String.format(Locale.US, "%+.0f%%", it)}" }
            val crossStr = opp.crossExchangeScore?.let { "توافق المنصات: ${if (it >= 0) "+" else ""}$it" }
            val kzStr = opp.killzoneLabelAr
            val betaStr = opp.btcBeta60?.let { "Beta ${String.format(Locale.US, "%.2f", it)}" }
            val metaLine = listOfNotNull(obStr, crossStr, kzStr, betaStr).joinToString(" • ")
            if (metaLine.isNotBlank()) {
                Text(text = metaLine, fontSize = 10.sp, color = cs.onSurfaceVariant)
            }

            if (opp.spoofingDetected) {
                Surface(color = cs.errorContainer, shape = RoundedCornerShape(6.dp)) {
                    Text(
                        text = "⚠ اشتباه Spoofing: سحب مفاجئ لجدار سيولة في دفتر الأوامر",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = cs.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            val pocTxt = opp.volumeProfilePoc?.let { "POC ${formatPrice(it)}" }
            val valVahTxt = if (opp.volumeProfileVal != null && opp.volumeProfileVah != null) {
                "VA ${formatPrice(opp.volumeProfileVal)}–${formatPrice(opp.volumeProfileVah)}"
            } else null
            val liqMagTxt = listOfNotNull(
                opp.nearestShortLiqPrice?.let { "تصفية Short ${formatPrice(it)}" },
                opp.nearestLongLiqPrice?.let { "Long ${formatPrice(it)}" }
            ).joinToString(" | ").takeIf { it.isNotBlank() }
            val microLine = listOfNotNull(pocTxt, valVahTxt, liqMagTxt).joinToString(" • ")
            if (microLine.isNotBlank()) {
                Text(
                    text = microLine,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 10.sp,
                    color = cs.secondary
                )
            }

            opp.quantileForecast?.let { qf ->
                val noiseTag = if (qf.isStopInsideNoise) " ⚠ الوقف داخل الضوضاء" else ""
                Text(
                    text = "توقع ${qf.horizonMinutes / 60}س: P10 ${formatPrice(qf.p10Price)} | P50 ${formatPrice(qf.p50Price)} | P90 ${formatPrice(qf.p90Price)}$noiseTag",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 10.sp,
                    color = if (qf.isStopInsideNoise) cs.error else cs.onSurfaceVariant
                )
            }

            opp.backtestSummary?.takeIf { it.summaryAr.isNotBlank() }?.let { bt ->
                Text(
                    text = "اختبار 5m: ${bt.summaryAr}",
                    fontSize = 10.sp,
                    color = cs.primary
                )
            }

            opp.reasons.take(2).forEach { reason ->
                Text(text = "• $reason", fontSize = 11.sp, color = cs.onSurfaceVariant)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onOpenPaperTrade,
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = if (isLong) cs.onPrimary else cs.onError),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sniper_paper_btn_${opp.symbol}")
                ) {
                    Icon(Icons.Default.Science, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("قنص ورقي (Limit)", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        val copyText = buildString {
                            appendLine("${opp.displayPair} | ${opp.side.label} (${opp.patternType.labelAr})")
                            appendLine("Limit: ${formatPrice(opp.entryLimitPrice)} | SL: ${formatPrice(opp.stopLoss)}")
                            appendLine("TP1: ${formatPrice(opp.tp1)} | TP2: ${formatPrice(opp.tp2)}")
                            append("Invalidation: ${formatPrice(opp.invalidationPrice)} | ${opp.suggestedLeverage}x")
                        }
                        clipboardManager.setText(AnnotatedString(copyText))
                        copied = true
                    },
                    border = BorderStroke(1.dp, cs.secondary.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "نسخ", tint = cs.secondary, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (copied) "نُسخت ✓" else "نسخ", color = cs.secondary, fontSize = 11.sp)
                }
            }
        }
    }
}
