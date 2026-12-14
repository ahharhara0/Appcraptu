package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.PaperTradeEntity
import com.example.data.local.PaperTradeStatus
import com.example.data.local.SuspicionEvent
import com.example.data.local.TrackedCall
import com.example.data.local.TrackedCallStatus
import com.example.domain.model.PaperTradeSummary
import com.example.ui.components.formatPrice
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TrackedCallsScreen(
    calls: List<TrackedCall>,
    paperTrades: List<PaperTradeEntity>,
    paperSummary: PaperTradeSummary,
    suspicionEvents: List<SuspicionEvent>,
    initialTab: Int = 0,
    callsTotalCount: Int,
    paperTradesTotalCount: Int,
    eventsTotalCount: Int,
    isVerifying: Boolean,
    onVerifyNow: () -> Unit,
    onClosePaperTradeManually: (String) -> Unit,
    onLoadMoreCalls: () -> Unit,
    onLoadMorePaperTrades: () -> Unit,
    onLoadMoreEvents: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var selectedStatus by remember { mutableStateOf<String?>(null) }
    var selectedSymbol by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(initialTab) {
        selectedTab = initialTab.coerceIn(0, 2)
    }

    val availableSymbols = remember(calls) {
        calls.map { it.symbol }.distinct().sorted()
    }

    val filtered = remember(calls, selectedStatus, selectedSymbol) {
        calls.filter { call ->
            (selectedStatus == null || call.status == selectedStatus) &&
                (selectedSymbol == null || call.symbol == selectedSymbol)
        }
    }

    val openCount = calls.count { it.status == TrackedCallStatus.OPEN.name }
    val hitTpCount = calls.count { it.status == TrackedCallStatus.HIT_TP.name }
    val hitSlCount = calls.count { it.status == TrackedCallStatus.HIT_SL.name }
    val expiredCount = calls.count { it.status == TrackedCallStatus.EXPIRED.name }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("tracked_calls_screen")
    ) {
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = cs.surface,
            contentColor = cs.primary
        ) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("التوصيات ($callsTotalCount)", maxLines = 1) },
                modifier = Modifier.testTag("log_tab_calls")
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("الورقية ($paperTradesTotalCount)", maxLines = 1) },
                modifier = Modifier.testTag("log_tab_paper")
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text("التحذيرات ($eventsTotalCount)", maxLines = 1) },
                modifier = Modifier.testTag("log_tab_suspicions")
            )
        }

        when (selectedTab) {
            1 -> {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("paper_trades_list")
                ) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "PAPER TRADING LAB",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = cs.primary
                                )
                                Text(
                                    text = "مختبر الصفقات الورقية (بدون مال حقيقي)",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = cs.onBackground
                                )
                            }
                            OutlinedButton(
                                onClick = onVerifyNow,
                                enabled = !isVerifying,
                                border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.6f)),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, tint = cs.primary, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("فحص 1m", color = cs.primary, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    item {
                        val pnlCol = if (paperSummary.totalPnlUsdt >= 0) cs.primary else cs.error
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            SummaryBadge("مفتوحة", "${paperSummary.openCount}", cs.secondary, Modifier.weight(1f))
                            SummaryBadge("رابح", "${paperSummary.winsCount}", cs.primary, Modifier.weight(1f))
                            SummaryBadge("خاسر", "${paperSummary.lossesCount}", cs.error, Modifier.weight(1f))
                            SummaryBadge(
                                "PnL",
                                String.format(Locale.US, "%+.1f$", paperSummary.totalPnlUsdt),
                                pnlCol,
                                Modifier.weight(1f)
                            )
                        }
                    }

                    if (paperTrades.isEmpty()) {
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
                                    Icon(Icons.Default.Science, contentDescription = null, tint = cs.primary, modifier = Modifier.size(44.dp))
                                    Spacer(Modifier.height(10.dp))
                                    Text("لا توجد صفقات ورقية مفتوحة أو منتهية", style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "اضغط \"فتح صفقة ورقية\" على أي توصية لمتابعتها تلقائياً بشموع Binance 1m والحصول على تنبيهات عند الهدف أو الوقف.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = cs.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(paperTrades, key = { it.id }) { trade ->
                            PaperTradeRowCard(
                                trade = trade,
                                onCloseManual = { onClosePaperTradeManually(trade.id) }
                            )
                        }
                        if (paperTrades.size < paperTradesTotalCount) {
                            item {
                                OutlinedButton(
                                    onClick = onLoadMorePaperTrades,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("load_more_paper_btn")
                                ) {
                                    Text("تحميل المزيد من الصفقات الورقية (${paperTrades.size}/$paperTradesTotalCount)")
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("suspicion_events_list")
                ) {
                    item {
                        Column {
                            Text(
                                text = "COORDINATION DETECTOR LOG",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = cs.error
                            )
                            Text(
                                text = "سجل تحذيرات الحملات المنسقة (SuspicionEvent)",
                                style = MaterialTheme.typography.headlineMedium,
                                color = cs.onBackground
                            )
                        }
                    }
                    if (suspicionEvents.isEmpty()) {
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
                                    Icon(Icons.Default.Warning, contentDescription = null, tint = cs.tertiary, modifier = Modifier.size(44.dp))
                                    Spacer(Modifier.height(10.dp))
                                    Text("لا توجد حملات مشبوهة مسجلة حالياً", style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "عند تجاوز درجة الاشتباه الحد المضبوط تُسجَّل الحالة هنا تلقائياً مع منع توصيات LONG.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = cs.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(suspicionEvents, key = { it.id }) { event ->
                            SuspicionEventRowCard(event = event)
                        }
                        if (suspicionEvents.size < eventsTotalCount) {
                            item {
                                OutlinedButton(
                                    onClick = onLoadMoreEvents,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("load_more_events_btn")
                                ) {
                                    Text("تحميل المزيد من التحذيرات (${suspicionEvents.size}/$eventsTotalCount)")
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "SIGNAL VERIFIER LOG",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = cs.secondary
                                )
                                Text(
                                    text = "سجل التوصيات المتحققة",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = cs.onBackground
                                )
                            }

                            OutlinedButton(
                                onClick = onVerifyNow,
                                enabled = !isVerifying,
                                border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.6f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("verify_calls_now_btn")
                            ) {
                                if (isVerifying) {
                                    CircularProgressIndicator(strokeWidth = 2.dp, color = cs.primary, modifier = Modifier.size(15.dp))
                                } else {
                                    Icon(Icons.Default.Refresh, contentDescription = null, tint = cs.primary, modifier = Modifier.size(16.dp))
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(if (isVerifying) "جاري التحقق..." else "تحقق 1m الآن", color = cs.primary, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    item {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            SummaryBadge("مفتوحة", "$openCount", cs.secondary, Modifier.weight(1f))
                            SummaryBadge("هدف TP", "$hitTpCount", cs.primary, Modifier.weight(1f))
                            SummaryBadge("وقف SL", "$hitSlCount", cs.error, Modifier.weight(1f))
                            SummaryBadge("منتهية", "$expiredCount", cs.tertiary, Modifier.weight(1f))
                        }
                    }

                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val statusOptions = listOf(
                                null to "كل الحالات (${calls.size})",
                                TrackedCallStatus.OPEN.name to "مفتوحة",
                                TrackedCallStatus.HIT_TP.name to "تحقق الهدف",
                                TrackedCallStatus.HIT_SL.name to "ضرب الوقف",
                                TrackedCallStatus.EXPIRED.name to "منتهية"
                            )
                            items(statusOptions) { (key, label) ->
                                FilterChip(
                                    selected = selectedStatus == key,
                                    onClick = { selectedStatus = key },
                                    label = { Text(label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = cs.primaryContainer,
                                        selectedLabelColor = cs.onPrimaryContainer
                                    )
                                )
                            }
                        }
                    }

                    if (availableSymbols.isNotEmpty()) {
                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item {
                                    FilterChip(
                                        selected = selectedSymbol == null,
                                        onClick = { selectedSymbol = null },
                                        label = { Text("كل العملات") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = cs.secondaryContainer,
                                            selectedLabelColor = cs.onSecondaryContainer
                                        )
                                    )
                                }
                                items(availableSymbols) { sym ->
                                    FilterChip(
                                        selected = selectedSymbol == sym,
                                        onClick = { selectedSymbol = if (selectedSymbol == sym) null else sym },
                                        label = { Text(sym.replace("USDT", "/USDT"), fontFamily = JetBrainsMonoFontFamily, fontSize = 12.sp) }
                                    )
                                }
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
                                    Icon(Icons.AutoMirrored.Filled.FactCheck, contentDescription = null, tint = cs.secondary, modifier = Modifier.size(44.dp))
                                    Spacer(Modifier.height(10.dp))
                                    Text("لا توجد توصيات مسجلة تطابق الفلتر", style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "أي منشور يحتوي اتجاهاً وهدفاً ووقفاً يُسجَّل تلقائياً هنا وتتم مراقبته كل 15 دقيقة بشموع 1 دقيقة.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = cs.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(filtered, key = { it.id }) { call ->
                            TrackedCallRowCard(call = call)
                        }
                        if (calls.size < callsTotalCount) {
                            item {
                                OutlinedButton(
                                    onClick = onLoadMoreCalls,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("load_more_calls_btn")
                                ) {
                                    Text("تحميل المزيد من التوصيات (${calls.size}/$callsTotalCount)")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PaperTradeRowCard(
    trade: PaperTradeEntity,
    onCloseManual: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val isLong = trade.side == "LONG"
    val statusEnum = runCatching { PaperTradeStatus.valueOf(trade.status) }.getOrDefault(PaperTradeStatus.OPEN)
    val (statusBg, statusFg) = when (statusEnum) {
        PaperTradeStatus.OPEN -> cs.secondaryContainer to cs.onSecondaryContainer
        PaperTradeStatus.HIT_TP -> cs.primaryContainer to cs.onPrimaryContainer
        PaperTradeStatus.HIT_SL -> cs.errorContainer to cs.onErrorContainer
        PaperTradeStatus.CLOSED_MANUAL -> cs.tertiaryContainer to cs.onTertiaryContainer
        PaperTradeStatus.EXPIRED -> cs.surfaceVariant to cs.onSurfaceVariant
        PaperTradeStatus.INVALIDATED -> cs.errorContainer.copy(alpha = 0.65f) to cs.onErrorContainer
    }
    val dirColor = if (isLong) cs.primary else cs.error

    Card(
        colors = CardDefaults.cardColors(containerColor = cs.surface),
        border = BorderStroke(1.dp, cs.outline),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("paper_trade_${trade.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = dirColor.copy(alpha = 0.16f), shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = "${trade.side} ${trade.leverage}x",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            color = dirColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = trade.displayPair,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = cs.onSurface
                    )
                }

                Surface(color = statusBg, shape = RoundedCornerShape(8.dp)) {
                    Text(
                        text = if (statusEnum == PaperTradeStatus.OPEN && trade.orderType == "LIMIT" && !trade.isFilled) {
                            "Limit بانتظار التفعيل"
                        } else {
                            statusEnum.labelAr
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = statusFg,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (trade.orderType == "LIMIT" || trade.breakevenReached || trade.partialTp1Hit || trade.effectiveSl != null) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (trade.orderType == "LIMIT") {
                        Surface(color = cs.surfaceVariant, shape = RoundedCornerShape(6.dp)) {
                            Text(
                                text = if (trade.isFilled) "LIMIT • مفعّلة" else "LIMIT • معلّقة",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 10.sp,
                                color = if (trade.isFilled) cs.primary else cs.tertiary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (trade.partialTp1Hit) {
                        Surface(color = cs.primaryContainer, shape = RoundedCornerShape(6.dp)) {
                            Text(
                                text = "✓ جُني 50% عند TP1 • الوقف @ الدخول",
                                fontSize = 10.sp,
                                color = cs.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    } else if (trade.breakevenReached) {
                        Surface(color = cs.primaryContainer, shape = RoundedCornerShape(6.dp)) {
                            Text(
                                text = "✓ تأمين +1R (Breakeven)",
                                fontSize = 10.sp,
                                color = cs.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                PriceColumn("الدخول", formatPrice(trade.entryPrice), cs.onSurface)
                PriceColumn("TP", formatPrice(trade.tp), cs.primary)
                PriceColumn(
                    if (trade.effectiveSl != null) "SL (مؤمّن)" else "SL",
                    formatPrice(trade.effectiveSl ?: trade.sl),
                    if (trade.effectiveSl != null) cs.primary else cs.error
                )
                if (statusEnum == PaperTradeStatus.OPEN) {
                    PriceColumn("الحجم", "$${trade.sizeUsdt.toInt()}", cs.secondary)
                } else {
                    val col = if (trade.realizedPnlUsdt >= 0) cs.primary else cs.error
                    PriceColumn("النتيجة", String.format(Locale.US, "%+.1f$", trade.realizedPnlUsdt), col)
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "فُتحت: ${formatTimestamp(trade.openedAtMs)}",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 10.sp,
                    color = cs.onSurfaceVariant
                )
                if (statusEnum == PaperTradeStatus.OPEN) {
                    OutlinedButton(
                        onClick = onCloseManual,
                        border = BorderStroke(1.dp, cs.tertiary.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null, tint = cs.tertiary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إغلاق يدوي بالسعر الحالي", color = cs.tertiary, fontSize = 11.sp)
                    }
                } else {
                    Text(
                        text = "أُغلقت: ${trade.closedAtMs?.let { formatTimestamp(it) } ?: "—"} (${String.format(Locale.US, "%+.2fR", trade.realizedRr)})",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        color = cs.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryBadge(label: String, valueText: String, color: Color, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outline),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)
        ) {
            Text(
                text = valueText,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = color
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun TrackedCallRowCard(call: TrackedCall) {
    val cs = MaterialTheme.colorScheme
    val isLong = call.direction == "LONG"
    val statusEnum = runCatching { TrackedCallStatus.valueOf(call.status) }.getOrDefault(TrackedCallStatus.OPEN)
    val (statusBg, statusFg) = when (statusEnum) {
        TrackedCallStatus.OPEN -> cs.secondaryContainer to cs.onSecondaryContainer
        TrackedCallStatus.HIT_TP -> cs.primaryContainer to cs.onPrimaryContainer
        TrackedCallStatus.HIT_SL -> cs.errorContainer to cs.onErrorContainer
        TrackedCallStatus.EXPIRED -> cs.tertiaryContainer to cs.onTertiaryContainer
        TrackedCallStatus.INVALIDATED -> cs.errorContainer.copy(alpha = 0.65f) to cs.onErrorContainer
    }
    val dirColor = if (isLong) cs.primary else cs.error
    val realizedRr = call.realizedRr()

    Card(
        colors = CardDefaults.cardColors(containerColor = cs.surface),
        border = BorderStroke(1.dp, cs.outline),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tracked_call_${call.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = dirColor.copy(alpha = 0.16f), shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = call.direction,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            color = dirColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = call.symbol.replace("USDT", "/USDT"),
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = cs.onSurface
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = call.creatorId,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                }

                Surface(color = statusBg, shape = RoundedCornerShape(8.dp)) {
                    Text(
                        text = if (statusEnum == TrackedCallStatus.OPEN && call.orderType == "LIMIT" && !call.isFilled) {
                            "Limit بانتظار الدخول"
                        } else {
                            statusEnum.labelAr
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = statusFg,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp)
            ) {
                PriceColumn("الدخول", formatPrice(call.entryPrice), cs.onSurface)
                PriceColumn("الهدف TP", formatPrice(call.tp), cs.primary)
                PriceColumn("الوقف SL", formatPrice(call.sl), cs.error)
                if (realizedRr != null) {
                    val rrSign = if (realizedRr >= 0) "+" else ""
                    val rrCol = if (realizedRr >= 0) cs.primary else cs.error
                    PriceColumn("النتيجة", "$rrSign${String.format(Locale.US, "%.2f", realizedRr)}R", rrCol)
                } else {
                    PriceColumn("النتيجة", "قيد الرصد", cs.secondary)
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "نُشرت: ${formatTimestamp(call.postedAt)}",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 10.sp,
                    color = cs.onSurfaceVariant
                )
                Text(
                    text = if (call.resolvedAt != null) {
                        "حُسمت: ${formatTimestamp(call.resolvedAt)} @ ${call.resolvedPrice?.let { formatPrice(it) } ?: "—"}"
                    } else {
                        "تنتهي: ${formatTimestamp(call.expiresAt)}"
                    },
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 10.sp,
                    color = cs.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PriceColumn(label: String, value: String, color: Color) {
    val cs = MaterialTheme.colorScheme
    Surface(color = cs.surfaceVariant, shape = RoundedCornerShape(8.dp)) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, fontSize = 10.sp)
            Text(text = value, fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = color)
        }
    }
}

private fun formatTimestamp(ms: Long): String {
    val sdf = SimpleDateFormat("MM/dd HH:mm", Locale.US)
    return sdf.format(Date(ms))
}

@Composable
private fun SuspicionEventRowCard(event: SuspicionEvent) {
    val cs = MaterialTheme.colorScheme
    val reasons = event.reasonsJoined.split("||").filter { it.isNotBlank() }
    Card(
        colors = CardDefaults.cardColors(containerColor = cs.surface),
        border = BorderStroke(1.dp, cs.error.copy(alpha = 0.55f)),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("suspicion_event_${event.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = cs.error, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = event.displayPair,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = cs.onSurface
                    )
                }
                Surface(color = cs.errorContainer, shape = RoundedCornerShape(8.dp)) {
                    Text(
                        text = "اشتباه ${event.suspicionScore}/100 (الحد ${event.thresholdUsed})",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        color = cs.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "حجم العينة: ${event.samplePostCount} منشور • حسابات جديدة (<30 يوم): ${event.newAccountsPercent}% • ${formatTimestamp(event.detectedAtMs)}",
                style = MaterialTheme.typography.bodyMedium,
                fontSize = 11.sp,
                color = cs.onSurfaceVariant
            )
            if (reasons.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                reasons.forEach { reason ->
                    Text(
                        text = "• $reason",
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 12.sp,
                        color = cs.onSurface
                    )
                }
            }
        }
    }
}
