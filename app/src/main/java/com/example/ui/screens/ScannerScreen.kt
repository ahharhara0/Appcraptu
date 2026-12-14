package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterAltOff
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.BriefSentiment
import com.example.domain.model.MarketDataSource
import com.example.domain.model.MomentumCandidate
import com.example.domain.model.SentimentDirection
import com.example.ui.components.SentimentPill
import com.example.ui.components.formatPrice
import com.example.ui.components.formatVolumeCompact
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.util.Locale

@Composable
fun ScannerScreen(
    candidates: List<MomentumCandidate>,
    watchlistSymbols: Set<String>,
    focusedSymbol: String?,
    countdownSeconds: Int,
    isScanning: Boolean,
    onRefreshNow: () -> Unit,
    onToggleWatchlist: (String) -> Unit,
    onGenerateSignal: (MomentumCandidate) -> Unit,
    onRequestDeepAnalysis: (MomentumCandidate) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    var selectedFilter by remember { mutableStateOf<SentimentDirection?>(null) }
    var watchlistOnly by remember { mutableStateOf(false) }
    var expandedSymbol by remember { mutableStateOf<String?>(focusedSymbol ?: candidates.firstOrNull()?.symbol) }

    LaunchedEffect(focusedSymbol) {
        if (!focusedSymbol.isNullOrBlank()) {
            expandedSymbol = focusedSymbol.uppercase(Locale.US)
            watchlistOnly = false
            selectedFilter = null
        }
    }

    val filtered = remember(candidates, selectedFilter, watchlistOnly, watchlistSymbols) {
        candidates.filter { cand ->
            val dirMatch = selectedFilter == null || cand.direction == selectedFilter
            val watchMatch = !watchlistOnly || cand.symbol.uppercase(Locale.US) in watchlistSymbols
            dirMatch && watchMatch
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxSize()
            .testTag("scanner_screen")
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Text(
                        text = "15-Minute Coin Scanner",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = cs.secondary
                    )
                    Text(
                        text = "ماسح العملات الرائجة (15د + تسارع 5د)",
                        style = MaterialTheme.typography.headlineMedium,
                        color = cs.onBackground
                    )
                }
                OutlinedButton(
                    onClick = onRefreshNow,
                    enabled = !isScanning,
                    border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("scanner_refresh_btn")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = cs.primary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("${countdownSeconds}s", fontFamily = JetBrainsMonoFontFamily, color = cs.primary)
                }
            }
        }

        // Filter Chips including "عملاتي فقط" (Watchlist Only)
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = watchlistOnly,
                        onClick = { watchlistOnly = !watchlistOnly },
                        leadingIcon = {
                            Icon(
                                imageVector = if (watchlistOnly) Icons.Default.Star else Icons.Default.StarBorder,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text("عملاتي فقط") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = cs.tertiaryContainer,
                            selectedLabelColor = cs.onTertiaryContainer,
                            selectedLeadingIconColor = cs.tertiary
                        ),
                        modifier = Modifier.testTag("chip_watchlist_only")
                    )
                }
                item {
                    FilterChip(
                        selected = selectedFilter == null,
                        onClick = { selectedFilter = null },
                        label = { Text("الكل (${candidates.size})") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = cs.secondaryContainer,
                            selectedLabelColor = cs.onSecondaryContainer
                        )
                    )
                }
                val filters = listOf(
                    SentimentDirection.BULLISH,
                    SentimentDirection.CONFLICTED,
                    SentimentDirection.BEARISH
                )
                itemsIndexed(filters) { _, dir ->
                    FilterChip(
                        selected = selectedFilter == dir,
                        onClick = { selectedFilter = if (selectedFilter == dir) null else dir },
                        label = { Text(dir.labelAr) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Surface(
                    color = cs.surface,
                    border = BorderStroke(1.dp, cs.outline),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(28.dp)
                    ) {
                        Icon(Icons.Default.Radar, contentDescription = null, tint = cs.secondary, modifier = Modifier.size(44.dp))
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = if (watchlistOnly) "لا توجد عملات من قائمة المراقبة في الزخم الحالي" else "لا توجد عملات تطابق التصفية الحالية",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "أضف عملات لقائمة المراقبة بالنجمة ★ أو أعد تشغيل الفحص لاكتشاف الزخم خلال 15 دقيقة.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            itemsIndexed(filtered, key = { _, c -> c.symbol }) { index, candidate ->
                val isExpanded = expandedSymbol == candidate.symbol
                val isWatched = candidate.symbol.uppercase(Locale.US) in watchlistSymbols
                ScannerCandidateCard(
                    rank = index + 1,
                    candidate = candidate,
                    isWatchlisted = isWatched,
                    isFocused = focusedSymbol.equals(candidate.symbol, ignoreCase = true),
                    isExpanded = isExpanded,
                    onToggleWatchlist = { onToggleWatchlist(candidate.symbol) },
                    onToggleExpand = {
                        expandedSymbol = if (isExpanded) null else candidate.symbol
                    },
                    onGenerateSignal = { onGenerateSignal(candidate) },
                    onDeepAnalyze = { onRequestDeepAnalysis(candidate) }
                )
            }
        }
    }
}

@Composable
private fun ScannerCandidateCard(
    rank: Int,
    candidate: MomentumCandidate,
    isWatchlisted: Boolean,
    isFocused: Boolean,
    isExpanded: Boolean,
    onToggleWatchlist: () -> Unit,
    onToggleExpand: () -> Unit,
    onGenerateSignal: () -> Unit,
    onDeepAnalyze: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val accent = when (candidate.direction) {
        SentimentDirection.BULLISH -> cs.primary
        SentimentDirection.BEARISH -> cs.error
        SentimentDirection.CONFLICTED -> cs.tertiary
        SentimentDirection.NEUTRAL -> cs.onSurfaceVariant
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = cs.surface),
        border = BorderStroke(
            width = if (isFocused) 2.dp else 1.dp,
            color = if (isExpanded || isFocused) accent.copy(alpha = 0.7f) else cs.outline
        ),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleExpand)
            .testTag("scanner_card_${candidate.symbol}")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Surface(
                        color = accent.copy(alpha = 0.16f),
                        shape = CircleShape,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "$rank",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = accent
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = candidate.displayPair,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                color = cs.onSurface
                            )
                            Spacer(Modifier.width(8.dp))
                            SentimentPill(candidate.direction)
                        }
                        Spacer(Modifier.height(2.dp))
                        val priceText = candidate.marketTick?.let { "$${formatPrice(it.lastPrice)}" } ?: "—"
                        val sourceDesc = if (candidate.isMarketDiscoveryOnly) {
                            "اكتشاف سوقي (${candidate.discoveryScore.toInt()}/100) • بلا ضجيج اجتماعي"
                        } else {
                            "${candidate.mentions15m} منشور (${candidate.uniqueAuthorsCount} مستقل)"
                        }
                        Text(
                            text = "السعر: $priceText • $sourceDesc",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onToggleWatchlist,
                        modifier = Modifier
                            .size(38.dp)
                            .testTag("watchlist_star_${candidate.symbol}")
                    ) {
                        Icon(
                            imageVector = if (isWatchlisted) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = if (isWatchlisted) "إزالة من المراقبة" else "إضافة للمراقبة",
                            tint = if (isWatchlisted) cs.tertiary else cs.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "+${candidate.momentumChangePct}%",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp,
                            color = accent
                        )
                        Icon(
                            imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    color = cs.surfaceVariant,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.Bolt, contentDescription = null, tint = cs.secondary, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "تسارع 5د: ${if (candidate.acceleration5mPct >= 0) "+" else ""}${candidate.acceleration5mPct}% (${candidate.mentions5m} منشور)",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.secondary,
                            fontSize = 11.sp
                        )
                    }
                }

                if (candidate.duplicatesRemoved > 0) {
                    Surface(
                        color = cs.tertiaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.FilterAltOff, contentDescription = null, tint = cs.onTertiaryContainer, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "استبعاد ${candidate.duplicatesRemoved} مكرر",
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onTertiaryContainer,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            val coord = candidate.coordinationReport
            val futConf = candidate.futuresConfirmation
            val brief = candidate.coinBrief
            val tick = candidate.marketTick
            val isSpotMirror = tick?.dataSource == MarketDataSource.SPOT_MIRROR
            if (candidate.isMarketDiscoveryOnly || isSpotMirror || coord?.isSuspicious == true || futConf != null || brief != null) {
                Spacer(Modifier.height(8.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (candidate.isMarketDiscoveryOnly) {
                        item {
                            Surface(
                                color = cs.secondaryContainer,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.testTag("scanner_discovery_badge_${candidate.symbol}")
                            ) {
                                Text(
                                    text = "اكتشاف سوقي",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = cs.onSecondaryContainer,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    if (isSpotMirror) {
                        item {
                            Surface(
                                color = cs.tertiaryContainer,
                                border = BorderStroke(1.dp, cs.tertiary.copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.testTag("scanner_spot_badge_${candidate.symbol}")
                            ) {
                                Text(
                                    text = "بيانات Spot (بلا OI/تمويل)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = cs.onTertiaryContainer,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    if (coord?.isSuspicious == true) {
                        item {
                            Surface(
                                color = cs.errorContainer.copy(alpha = 0.75f),
                                border = BorderStroke(1.dp, cs.error.copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.testTag("scanner_suspicion_badge_${candidate.symbol}")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Default.Warning, contentDescription = null, tint = cs.error, modifier = Modifier.size(13.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "حملة مشبوهة (${coord.suspicionScore}/100)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = cs.error,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                    if (futConf != null) {
                        item {
                            val cColor = when {
                                futConf.score >= 20 -> cs.primary
                                futConf.score <= -20 -> cs.error
                                else -> cs.tertiary
                            }
                            val cBg = when {
                                futConf.score >= 20 -> cs.primaryContainer.copy(alpha = 0.6f)
                                futConf.score <= -20 -> cs.errorContainer.copy(alpha = 0.6f)
                                else -> cs.tertiaryContainer.copy(alpha = 0.6f)
                            }
                            Surface(color = cBg, shape = RoundedCornerShape(8.dp)) {
                                Text(
                                    text = "تأكيد السوق: ${if (futConf.score >= 0) "+" else ""}${futConf.score}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    color = cColor,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    if (brief != null) {
                        item {
                            Surface(
                                color = if (brief.isLocalFallback) cs.tertiaryContainer else cs.secondaryContainer,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        tint = if (brief.isLocalFallback) cs.onTertiaryContainer else cs.onSecondaryContainer,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = if (brief.isLocalFallback) "تحليل محلي" else "Gemini: ${brief.sentiment.wire}",
                                        fontSize = 11.sp,
                                        color = if (brief.isLocalFallback) cs.onTertiaryContainer else cs.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (brief != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = brief.summaryAr,
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 12.sp,
                    color = cs.onSurfaceVariant,
                    maxLines = if (isExpanded) 5 else 2
                )
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    HorizontalDivider(color = cs.outline.copy(alpha = 0.6f))
                    Spacer(Modifier.height(10.dp))
                    if (brief != null) {
                        val bColor = when {
                            brief.hypeRisk > 75 -> cs.error
                            brief.sentiment == BriefSentiment.BULL -> cs.primary
                            brief.sentiment == BriefSentiment.BEAR -> cs.error
                            else -> cs.secondary
                        }
                        Surface(
                            color = cs.surfaceVariant,
                            border = BorderStroke(1.dp, bColor.copy(alpha = 0.35f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "ملخص CoinBrief (${brief.sentiment.wire})",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = bColor
                                    )
                                    Text(
                                        text = "ضجيج ${brief.hypeRisk}/100 • ${if (brief.isLocalFallback) "تحليل محلي" else "Gemini"}",
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 11.sp,
                                        color = if (brief.hypeRisk > 75) cs.error else cs.secondary
                                    )
                                }
                                if (brief.keyArgumentsFor.isNotEmpty()) {
                                    Text("مع: ${brief.keyArgumentsFor.take(2).joinToString(" • ")}", fontSize = 11.sp, color = cs.primary)
                                }
                                if (brief.keyArgumentsAgainst.isNotEmpty()) {
                                    Text("ضد: ${brief.keyArgumentsAgainst.take(2).joinToString(" • ")}", fontSize = 11.sp, color = cs.error)
                                }
                                if (brief.claimsUnverified.isNotEmpty()) {
                                    Text("غير موثق: ${brief.claimsUnverified.take(2).joinToString(" • ")}", fontSize = 11.sp, color = cs.tertiary)
                                }
                                if (brief.catalysts.isNotEmpty()) {
                                    Text("محفزات: ${brief.catalysts.take(2).joinToString(" • ")}", fontSize = 11.sp, color = cs.secondary)
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (coord?.isSuspicious == true && coord.reasons.isNotEmpty()) {
                        Surface(
                            color = cs.errorContainer.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text("أسباب تحذير الحملة المشبوهة:", style = MaterialTheme.typography.labelMedium, color = cs.error)
                                coord.reasons.forEach { r ->
                                    Text("• $r", style = MaterialTheme.typography.bodyMedium, fontSize = 11.sp)
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (futConf != null && futConf.reasons.isNotEmpty()) {
                        Surface(
                            color = cs.surfaceVariant,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text("إشارات تأكيد Binance (${futConf.score}/100):", style = MaterialTheme.typography.labelMedium, color = cs.secondary)
                                futConf.reasons.forEach { r ->
                                    Text("• $r", style = MaterialTheme.typography.bodyMedium, fontSize = 11.sp)
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (tick != null) {
                        val atrParts = buildList {
                            tick.atrPct5m?.let { add("5m: ${String.format(Locale.US, "%.2f", it)}%") }
                            tick.atrPct15m?.let { add("15m: ${String.format(Locale.US, "%.2f", it)}%") }
                            tick.atrPct1h?.let { add("1h: ${String.format(Locale.US, "%.2f", it)}%") }
                            tick.atrPct4h?.let { add("4h: ${String.format(Locale.US, "%.2f", it)}%") }
                        }
                        val liqTotal = tick.recentLiquidationsUsdt
                        val liqLine = if (liqTotal != null) {
                            val buyTxt = formatVolumeCompact(tick.buyLiquidations15mUsdt ?: 0.0)
                            val sellTxt = formatVolumeCompact(tick.sellLiquidations15mUsdt ?: 0.0)
                            "التصفيات (15د !forceOrder): ${formatVolumeCompact(liqTotal)} (شراء $buyTxt / بيع $sellTxt)"
                        } else {
                            "التصفيات (15د): غير متاح"
                        }
                        val rsiTxt = tick.rsi15m?.let { "RSI15m: ${String.format(Locale.US, "%.1f", it)}" }
                        val adxTxt = tick.adx15m?.let { "ADX15m: ${String.format(Locale.US, "%.1f", it)}" }
                        val vwapTxt = tick.vwapDistancePct?.let {
                            "VWAP: ${if (it >= 0) "+" else ""}${String.format(Locale.US, "%.2f", it)}%"
                        }
                        val techLine = listOfNotNull(rsiTxt, adxTxt, vwapTxt).joinToString(" • ")

                        Surface(
                            color = cs.surfaceVariant.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("scanner_indicators_${candidate.symbol}")
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = if (atrParts.isNotEmpty()) {
                                        "Wilder ATR(14): ${atrParts.joinToString(" | ")}"
                                    } else {
                                        "Wilder ATR(14): قيد الحساب من الشموع"
                                    },
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    color = cs.onSurface
                                )
                                if (techLine.isNotEmpty()) {
                                    Text(
                                        text = techLine,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 11.sp,
                                        color = cs.secondary
                                    )
                                }
                                Text(
                                    text = liqLine,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontSize = 11.sp,
                                    color = if (liqTotal != null) cs.onSurface else cs.tertiary
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    Text(
                        text = "عوامل الزخم السبعة (7-Factor Weighted Score: ${candidate.weightedScore.toInt()}/100)",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.secondary
                    )
                    Spacer(Modifier.height(8.dp))
                    FactorBar("Mention Velocity (سرعة الذكر)", candidate.mentionVelocity, cs.secondary)
                    FactorBar("Bullish Momentum (تسارع الصعود)", candidate.bullishMomentum, cs.primary)
                    FactorBar("Bearish Momentum (تسارع الهبوط)", candidate.bearishMomentum, cs.error)
                    FactorBar("Influencer Momentum (نشاط الموثقين)", candidate.influencerMomentum, cs.secondary)
                    FactorBar("Independent Authors (مؤلفون مستقلون)", candidate.independentAuthorsScore, cs.primary)
                    FactorBar("Consensus Shift (تغير الإجماع)", candidate.consensusShift, cs.tertiary)
                    FactorBar("Market Confirmation (تأكيد Binance)", candidate.marketConfirmation, cs.primary)

                    Spacer(Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = onGenerateSignal,
                            colors = ButtonDefaults.buttonColors(containerColor = cs.primary, contentColor = cs.onPrimary),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("gen_signal_${candidate.symbol}")
                        ) {
                            Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("توليد توصية", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = onDeepAnalyze,
                            border = BorderStroke(1.dp, cs.secondary.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Psychology, contentDescription = null, tint = cs.secondary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("تحليل عميق AI", color = cs.secondary, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FactorBar(label: String, value: Double, color: Color) {
    Column(modifier = Modifier.padding(vertical = 3.dp)) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp
            )
            Text(
                text = "${(value * 100).toInt()}%",
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.sp,
                color = color
            )
        }
        Spacer(Modifier.height(2.dp))
        LinearProgressIndicator(
            progress = { value.toFloat().coerceIn(0f, 1f) },
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(CircleShape)
        )
    }
}
