package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.TradeSignalEntity
import com.example.domain.model.BriefSentiment
import com.example.domain.model.FeedSourceMode
import com.example.domain.model.GeminiQuotaStatus
import com.example.domain.model.MarketDataSource
import com.example.domain.model.SentimentDirection
import com.example.domain.model.SignalSide
import com.example.domain.model.SignalStatus
import com.example.domain.model.SourceHealthState
import com.example.domain.model.SourceId
import com.example.domain.model.SourceRuntimeStatus
import com.example.domain.model.TradeHorizon
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.util.Locale

fun formatPrice(value: Double): String {
    return when {
        value >= 1000.0 -> String.format(Locale.US, "%,.2f", value)
        value >= 1.0 -> String.format(Locale.US, "%.2f", value)
        value >= 0.01 -> String.format(Locale.US, "%.4f", value)
        else -> String.format(Locale.US, "%.6f", value)
    }
}

fun formatVolumeCompact(volume: Double): String {
    return when {
        volume >= 1_000_000_000.0 -> String.format(Locale.US, "$%.2fB", volume / 1_000_000_000.0)
        volume >= 1_000_000.0 -> String.format(Locale.US, "$%.1fM", volume / 1_000_000.0)
        volume >= 1_000.0 -> String.format(Locale.US, "$%.0fK", volume / 1_000.0)
        else -> String.format(Locale.US, "$%.0f", volume)
    }
}

@Composable
fun SparklineChart(
    prices: List<Double>,
    isPositive: Boolean,
    modifier: Modifier = Modifier
) {
    val lineColor = if (isPositive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    Canvas(modifier = modifier) {
        if (prices.size < 2) {
            val y = size.height / 2f
            drawLine(
                color = lineColor.copy(alpha = 0.4f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 3f,
                cap = StrokeCap.Round
            )
            return@Canvas
        }
        val minVal = prices.minOrNull() ?: return@Canvas
        val maxVal = prices.maxOrNull() ?: return@Canvas
        val range = (maxVal - minVal).coerceAtLeast(minVal * 0.0005)
        val stepX = size.width / (prices.size - 1).toFloat()

        val linePath = Path()
        val fillPath = Path()

        prices.forEachIndexed { idx, price ->
            val x = idx * stepX
            val normalizedY = ((price - minVal) / range).toFloat()
            val y = size.height - (normalizedY * (size.height * 0.84f)) - (size.height * 0.08f)
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, size.height)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            if (idx == prices.lastIndex) {
                fillPath.lineTo(x, size.height)
                fillPath.close()
            }
        }

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(lineColor.copy(alpha = 0.28f), Color.Transparent)
            )
        )
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(width = 4f, cap = StrokeCap.Round)
        )
    }
}

@Composable
fun SentimentPill(direction: SentimentDirection, modifier: Modifier = Modifier) {
    val (bg, fg, icon) = when (direction) {
        SentimentDirection.BULLISH -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            Icons.AutoMirrored.Filled.TrendingUp
        )
        SentimentDirection.BEARISH -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.AutoMirrored.Filled.TrendingDown
        )
        SentimentDirection.CONFLICTED -> Triple(
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            Icons.Default.Warning
        )
        SentimentDirection.NEUTRAL -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.Default.Info
        )
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                text = direction.labelAr,
                style = MaterialTheme.typography.labelMedium,
                color = fg
            )
        }
    }
}

@Composable
fun AiEngineStatusBanner(
    isLocalFallback: Boolean,
    quota: GeminiQuotaStatus? = null,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val bgColor = if (isLocalFallback) cs.tertiaryContainer.copy(alpha = 0.85f) else cs.secondaryContainer.copy(alpha = 0.65f)
    val borderColor = if (isLocalFallback) cs.tertiary.copy(alpha = 0.45f) else cs.secondary.copy(alpha = 0.45f)
    val fgColor = if (isLocalFallback) cs.onTertiaryContainer else cs.onSecondaryContainer
    val badgeBg = if (isLocalFallback) cs.tertiary else cs.secondary
    val badgeFg = if (isLocalFallback) cs.onTertiary else cs.onSecondary
    val badgeText = if (isLocalFallback) "تحليل محلي" else "Gemini AI"
    val bodyText = if (isLocalFallback) {
        "يعمل المحرك المحلي كاحتياط حالياً (بسبب تعطيل Gemini أو بلوغ السقف اليومي أو وضع توفير البطارية)."
    } else {
        val quotaInfo = quota?.let { " • الطلبات اليوم: ${it.usedToday}/${it.dailyLimit}" }.orEmpty()
        "Gemini عبر Firebase AI Logic مفعّل ومؤمّن بـ App Check$quotaInfo."
    }

    Surface(
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = bodyText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = fgColor,
                    fontSize = 12.sp
                )
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                color = badgeBg,
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = badgeFg,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
fun FirebasePlaceholderNoticeBanner(modifier: Modifier = Modifier) {
    AiEngineStatusBanner(isLocalFallback = true, modifier = modifier)
}

@Composable
fun DemoDataBanner(
    onOpenSources: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.tertiaryContainer,
        border = BorderStroke(1.dp, cs.tertiary.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenSources)
            .testTag("demo_mode_banner")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    color = cs.tertiary,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "بيانات تجريبية",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = cs.onTertiary,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "لا توجد مصادر خارجية حقيقية مفعّلة — لا تعتمد كتوصية تداول حقيقية.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onTertiaryContainer,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = "المصادر ←",
                style = MaterialTheme.typography.labelMedium,
                color = cs.tertiary,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
fun SourceHealthStrip(
    statuses: Map<SourceId, SourceRuntimeStatus>,
    onOpenSources: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val ordered = SourceId.entries.mapNotNull { id -> statuses[id] }
    if (ordered.isEmpty()) return

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Sensors, contentDescription = null, tint = cs.secondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "حالة طبقة المصادر (Source Layer)",
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant
                )
            }
            Text(
                text = "إدارة المصادر ←",
                style = MaterialTheme.typography.labelMedium,
                color = cs.secondary,
                modifier = Modifier
                    .clickable(onClick = onOpenSources)
                    .padding(4.dp)
            )
        }
        Spacer(Modifier.height(6.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.testTag("source_health_strip")
        ) {
            items(ordered, key = { it.sourceId.name }) { st ->
                val (dotColor, bgColor) = when (st.state) {
                    SourceHealthState.WORKING -> cs.primary to cs.primaryContainer.copy(alpha = 0.55f)
                    SourceHealthState.DELAYED -> cs.tertiary to cs.tertiaryContainer.copy(alpha = 0.65f)
                    SourceHealthState.ERROR -> cs.error to cs.errorContainer.copy(alpha = 0.65f)
                    SourceHealthState.DISABLED -> cs.onSurfaceVariant.copy(alpha = 0.5f) to cs.surfaceVariant
                }
                val shortName = when (st.sourceId) {
                    SourceId.CRYPTOPANIC -> "CryptoPanic"
                    SourceId.COINGECKO_TRENDING -> "CoinGecko"
                    SourceId.REDDIT -> "Reddit"
                    SourceId.TELEGRAM -> "Telegram"
                    SourceId.MANUAL -> "Manual"
                    SourceId.DEMO -> "Demo"
                }
                Surface(
                    color = bgColor,
                    border = BorderStroke(1.dp, dotColor.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.clickable(onClick = onOpenSources)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "$shortName • ${st.state.labelAr}",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurface,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FeedSourceStatusBar(
    mode: FeedSourceMode,
    totalPostsCount: Int,
    duplicatesFilteredCount: Int,
    onOpenImport: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.secondaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, cs.secondary.copy(alpha = 0.3f)),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenImport)
            .testTag("feed_source_bar")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "مصدر المنشورات: ${mode.labelAr}",
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSecondaryContainer
                )
                Text(
                    text = "$totalPostsCount منشور مرصود • استبعاد $duplicatesFilteredCount مكرر/ممول",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    fontSize = 12.sp
                )
            }
            Surface(
                color = cs.secondary.copy(alpha = 0.16f),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = "استيراد / تغيير",
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.secondary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
fun TradeSignalCard(
    signal: TradeSignalEntity,
    isWatchlisted: Boolean = false,
    onToggleWatchlist: ((String) -> Unit)? = null,
    onOpenPaperTrade: ((TradeSignalEntity) -> Unit)? = null,
    onExecuteManualOnBinance: (TradeSignalEntity) -> Unit,
    onUpdateStatus: (String, SignalStatus) -> Unit,
    onRequestDeepAnalysis: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val isLong = signal.side == SignalSide.LONG.label
    val isRejected = signal.status == SignalStatus.REJECTED_RISK.name
    val accentColor = when {
        isRejected -> cs.tertiary
        isLong -> cs.primary
        else -> cs.error
    }
    val statusEnum = runCatching { SignalStatus.valueOf(signal.status) }.getOrDefault(SignalStatus.PENDING)
    val reasons = signal.reasonsJoined.split("||").filter { it.isNotBlank() }
    val confirmationReasons = signal.confirmationReasonsJoined.split("||").filter { it.isNotBlank() }
    val suspicionReasons = signal.suspicionReasonsJoined.split("||").filter { it.isNotBlank() }

    Card(
        colors = CardDefaults.cardColors(containerColor = cs.surface),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("signal_card_${signal.symbol}")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = accentColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = if (isRejected) "RISK BLOCKED" else signal.side,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = accentColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = signal.displayPair,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = cs.onSurface
                    )
                    if (onToggleWatchlist != null) {
                        IconButton(
                            onClick = { onToggleWatchlist(signal.symbol) },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = if (isWatchlisted) Icons.Default.Star else Icons.Default.StarBorder,
                                contentDescription = if (isWatchlisted) "إزالة من قائمة المراقبة" else "إضافة لقائمة المراقبة",
                                tint = if (isWatchlisted) cs.tertiary else cs.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "AI TRADE SIGNAL",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        color = cs.secondary
                    )
                    Text(
                        text = "${statusEnum.labelAr} • ثقة ${signal.confidenceScore}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant
                    )
                }
            }

            val horizonEnum = runCatching { TradeHorizon.valueOf(signal.tradeHorizon) }
                .getOrDefault(TradeHorizon.INTRADAY)
            val isSpotMirror = signal.dataSource == MarketDataSource.SPOT_MIRROR.name
            val (tierBg, tierFg) = when (signal.signalTier) {
                "A" -> cs.primaryContainer to cs.onPrimaryContainer
                "B" -> cs.secondaryContainer to cs.onSecondaryContainer
                else -> cs.tertiaryContainer to cs.onTertiaryContainer
            }
            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    color = cs.surfaceVariant,
                    border = BorderStroke(1.dp, cs.outline.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.testTag("signal_horizon_badge_${signal.symbol}")
                ) {
                    Text(
                        text = horizonEnum.shortLabelAr,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        color = cs.secondary,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
                Surface(
                    color = tierBg,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.testTag("signal_tier_badge_${signal.symbol}")
                ) {
                    Text(
                        text = "الفئة ${signal.signalTier}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        color = tierFg,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
                if (signal.source == "MOVERS_SCAN") {
                    Surface(
                        color = cs.secondaryContainer,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.testTag("signal_movers_badge_${signal.symbol}")
                    ) {
                        Text(
                            text = "MOVERS",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            color = cs.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
                if (isSpotMirror) {
                    Surface(
                        color = cs.tertiaryContainer,
                        border = BorderStroke(1.dp, cs.tertiary.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.testTag("signal_spot_badge_${signal.symbol}")
                    ) {
                        Text(
                            text = "بيانات Spot (بلا OI/تمويل)",
                            style = MaterialTheme.typography.labelMedium,
                            fontSize = 10.sp,
                            color = cs.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                SignalMetricCell(
                    label = "الدخول",
                    value = formatPrice(signal.entryPrice),
                    valueColor = cs.onSurface,
                    modifier = Modifier.weight(1f)
                )
                SignalMetricCell(
                    label = "الرافعة المقترحة",
                    value = "${signal.suggestedLeverage}x",
                    valueColor = cs.secondary,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                SignalMetricCell(
                    label = "وقف الخسارة",
                    value = formatPrice(signal.stopLoss),
                    valueColor = cs.error,
                    modifier = Modifier.weight(1f)
                )
                SignalMetricCell(
                    label = "الهدف الأول",
                    value = formatPrice(signal.tp1),
                    valueColor = cs.primary,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(12.dp))

            Surface(
                color = cs.surfaceVariant.copy(alpha = 0.65f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp)
                ) {
                    TargetBadge("TP1", formatPrice(signal.tp1), cs.primary)
                    TargetBadge("TP2", formatPrice(signal.tp2), cs.primary)
                    TargetBadge("TP3", formatPrice(signal.tp3), cs.secondary)
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(cs.surfaceVariant)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Shield, contentDescription = null, tint = cs.secondary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "حجم الصفقة: $${String.format(Locale.US, "%.0f", signal.positionSizeUsdt)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurface
                    )
                }
                val liqText = if (signal.liquidationDistancePct > 0.0) {
                    " • تصفية ${String.format(Locale.US, "%.1f", signal.liquidationDistancePct)}%"
                } else ""
                Text(
                    text = "مخاطرة $${String.format(Locale.US, "%.1f", signal.riskAmountUsdt)} • R:R ${String.format(Locale.US, "%.1f", signal.riskRewardRatio)}$liqText",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    color = cs.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(10.dp))

            val totalOpinions = (signal.supportingCount + signal.opposingCount).coerceAtLeast(1)
            val supportRatio = signal.supportingCount.toFloat() / totalOpinions.toFloat()
            Column {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "آراء مؤيدة: ${signal.supportingCount}",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.primary
                    )
                    Text(
                        text = "زخم اجتماعي +${signal.socialMomentumPct}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.secondary
                    )
                    Text(
                        text = "معارضة: ${signal.opposingCount}",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.error
                    )
                }
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { supportRatio },
                    color = cs.primary,
                    trackColor = cs.error.copy(alpha = 0.35f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                )
            }

            val confScore = signal.marketConfirmationScore
            val confColor = when {
                confScore >= 20 -> cs.primary
                confScore <= -20 -> cs.error
                else -> cs.tertiary
            }
            val confBg = when {
                confScore >= 20 -> cs.primaryContainer.copy(alpha = 0.5f)
                confScore <= -20 -> cs.errorContainer.copy(alpha = 0.5f)
                else -> cs.tertiaryContainer.copy(alpha = 0.5f)
            }
            Spacer(Modifier.height(10.dp))
            Surface(
                color = confBg,
                border = BorderStroke(1.dp, confColor.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("signal_confirmation_box_${signal.symbol}")
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "تأكيد سوق Binance Futures",
                            style = MaterialTheme.typography.labelMedium,
                            color = confColor
                        )
                        Text(
                            text = "${if (confScore >= 0) "+" else ""}$confScore / 100",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = confColor
                        )
                    }
                    confirmationReasons.take(3).forEach { r ->
                        Text(
                            text = "• $r",
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 11.sp,
                            color = cs.onSurface
                        )
                    }
                }
            }

            if (signal.suspicionScore > 0 && (suspicionReasons.isNotEmpty() || signal.rejectionReason?.contains("حملة مشبوهة") == true)) {
                val highSuspicion = signal.rejectionReason?.contains("حملة مشبوهة") == true || signal.suspicionScore > 60
                val suspColor = if (highSuspicion) cs.error else cs.tertiary
                val suspBg = if (highSuspicion) cs.errorContainer.copy(alpha = 0.6f) else cs.tertiaryContainer.copy(alpha = 0.55f)
                Spacer(Modifier.height(8.dp))
                Surface(
                    color = suspBg,
                    border = BorderStroke(1.dp, suspColor.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("signal_suspicion_box_${signal.symbol}")
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = suspColor, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (highSuspicion) "حملة مشبوهة" else "مؤشر تنسيق منخفض",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = suspColor
                                )
                            }
                            Text(
                                text = "اشتباه ${signal.suspicionScore}/100",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = suspColor
                            )
                        }
                        suspicionReasons.take(3).forEach { sr ->
                            Text(
                                text = "• $sr",
                                style = MaterialTheme.typography.bodyMedium,
                                fontSize = 11.sp,
                                color = cs.onSurface
                            )
                        }
                    }
                }
            }

            if (!signal.coinBriefSummary.isNullOrBlank()) {
                val briefSent = BriefSentiment.fromWire(signal.coinBriefSentiment)
                val hypeRisk = signal.coinBriefHypeRisk ?: 0
                val briefColor = when {
                    hypeRisk > 75 -> cs.error
                    briefSent == BriefSentiment.BULL -> cs.primary
                    briefSent == BriefSentiment.BEAR -> cs.error
                    else -> cs.secondary
                }
                val briefArgsFor = signal.coinBriefArgsForJoined.split("||").filter { it.isNotBlank() }
                val briefArgsAgainst = signal.coinBriefArgsAgainstJoined.split("||").filter { it.isNotBlank() }
                val briefClaims = signal.coinBriefClaimsJoined.split("||").filter { it.isNotBlank() }

                Spacer(Modifier.height(8.dp))
                Surface(
                    color = cs.surfaceVariant,
                    border = BorderStroke(1.dp, briefColor.copy(alpha = 0.4f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("signal_coinbrief_box_${signal.symbol}")
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = briefColor, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "ملخص CoinBrief (${briefSent?.wire ?: "MIXED"})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = briefColor
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    color = if (signal.coinBriefIsLocal) cs.tertiaryContainer else cs.secondaryContainer,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = if (signal.coinBriefIsLocal) "تحليل محلي" else "Gemini AI",
                                        fontSize = 10.sp,
                                        color = if (signal.coinBriefIsLocal) cs.onTertiaryContainer else cs.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                Text(
                                    text = "ضجيج $hypeRisk/100",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    color = if (hypeRisk > 75) cs.error else cs.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = signal.coinBriefSummary.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 12.sp,
                            color = cs.onSurface
                        )
                        if (briefArgsFor.isNotEmpty()) {
                            Text(
                                text = "حجج مؤيدة: ${briefArgsFor.take(2).joinToString(" • ")}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontSize = 11.sp,
                                color = cs.primary
                            )
                        }
                        if (briefArgsAgainst.isNotEmpty()) {
                            Text(
                                text = "حجج معارضة: ${briefArgsAgainst.take(2).joinToString(" • ")}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontSize = 11.sp,
                                color = cs.error
                            )
                        }
                        if (briefClaims.isNotEmpty()) {
                            Text(
                                text = "ادعاءات غير موثقة: ${briefClaims.take(2).joinToString(" • ")}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontSize = 11.sp,
                                color = cs.tertiary
                            )
                        }
                    }
                }
            }

            if (reasons.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = cs.outline.copy(alpha = 0.6f))
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "أسباب التوصية:",
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                reasons.take(4).forEach { reason ->
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.padding(vertical = 2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(accentColor)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = reason,
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            AnimatedVisibility(visible = !signal.deepSummary.isNullOrBlank()) {
                Surface(
                    color = cs.secondaryContainer.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    Text(
                        text = signal.deepSummary.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSecondaryContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (!isRejected) {
                    Button(
                        onClick = { onExecuteManualOnBinance(signal) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isLong) cs.primary else cs.error,
                            contentColor = if (isLong) cs.onPrimary else cs.onError
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("execute_manual_${signal.symbol}")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (statusEnum == SignalStatus.ACTIVE_MANUAL) "منفذة — فتح Binance" else "تنفيذ يدوي (Binance)",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                OutlinedButton(
                    onClick = { onRequestDeepAnalysis(signal.symbol) },
                    border = BorderStroke(1.dp, cs.secondary.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("deep_ai_${signal.symbol}")
                ) {
                    Icon(Icons.Default.Psychology, contentDescription = null, tint = cs.secondary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("تحليل AI", color = cs.secondary, style = MaterialTheme.typography.labelMedium)
                }
            }

            if (!isRejected) {
                val clipboardManager = LocalClipboardManager.current
                var copiedSetup by remember(signal.id) { mutableStateOf(false) }
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (onOpenPaperTrade != null) {
                        OutlinedButton(
                            onClick = { onOpenPaperTrade(signal) },
                            border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("open_paper_trade_${signal.symbol}")
                        ) {
                            Icon(Icons.Default.Science, contentDescription = null, tint = cs.primary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("فتح صفقة ورقية", color = cs.primary, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            val copyText = buildString {
                                appendLine("${signal.displayPair} | ${signal.side} (${signal.suggestedLeverage}x)")
                                appendLine("Entry: ${formatPrice(signal.entryPrice)}")
                                appendLine("SL: ${formatPrice(signal.stopLoss)}")
                                appendLine("TP1: ${formatPrice(signal.tp1)} | TP2: ${formatPrice(signal.tp2)} | TP3: ${formatPrice(signal.tp3)}")
                                append("R:R ${String.format(Locale.US, "%.2f", signal.riskRewardRatio)} | Tier ${signal.signalTier}")
                            }
                            clipboardManager.setText(AnnotatedString(copyText))
                            copiedSetup = true
                        },
                        border = BorderStroke(1.dp, cs.secondary.copy(alpha = 0.55f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("copy_signal_setup_${signal.symbol}")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "نسخ الصفقة", tint = cs.secondary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (copiedSetup) "نُسخت ✓" else "نسخ",
                            color = cs.secondary,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }

            if (statusEnum == SignalStatus.ACTIVE_MANUAL) {
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = { onUpdateStatus(signal.id, SignalStatus.CLOSED_PROFIT) },
                        border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.6f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = cs.primary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إغلاق بربح", color = cs.primary, style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = { onUpdateStatus(signal.id, SignalStatus.CLOSED_LOSS) },
                        border = BorderStroke(1.dp, cs.error.copy(alpha = 0.6f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("ضربت الوقف", color = cs.error, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun SignalMetricCell(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.border(1.dp, cs.outline.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
                fontSize = 11.sp
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = valueColor
            )
        }
    }
}

@Composable
private fun TargetBadge(label: String, price: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = price,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            color = color
        )
    }
}
