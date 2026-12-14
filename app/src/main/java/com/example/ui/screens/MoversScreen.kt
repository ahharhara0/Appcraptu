package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.MoverResultEntity
import com.example.data.local.ScanRunEntity
import com.example.domain.model.MoverAnalysisDetail
import com.example.domain.model.MoverClassification
import com.example.domain.model.MoverStatus
import com.example.domain.model.RiskSettings
import com.example.domain.model.ScanRunStatus
import com.example.domain.model.SignalSide
import com.example.engine.MoversJsonCodec
import com.example.ui.components.formatPrice
import com.example.ui.components.formatVolumeCompact
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoversScreen(
    latestRun: ScanRunEntity?,
    results: List<MoverResultEntity>,
    isScanning: Boolean,
    settings: RiskSettings,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onOpenPaperTrade: (MoverAnalysisDetail) -> Unit,
    onOpenSettings: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var selectedTab by remember { mutableIntStateOf(0) } // 0: الصاعدة, 1: الهابطة
    var acceptedOnly by remember { mutableStateOf(false) }
    var selectedDetail by remember { mutableStateOf<MoverAnalysisDetail?>(null) }

    val gainers = remember(results, acceptedOnly) {
        results.filter { it.isGainer && (!acceptedOnly || it.status == MoverStatus.DONE.name) }
    }
    val losers = remember(results, acceptedOnly) {
        results.filter { !it.isGainer && (!acceptedOnly || it.status == MoverStatus.DONE.name) }
    }
    val activeList = if (selectedTab == 0) gainers else losers

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(8.dp))

        // Header card: Scan controls & progress bar (e.g. 7/23)
        Surface(
            color = cs.surfaceVariant,
            border = BorderStroke(1.dp, cs.outline),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ماسح المتحركين (Movers Scan)",
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface
                        )
                        Text(
                            text = "تصفية ±${settings.moversMinMovePct.toInt()}% • سيولة ≥ ${formatVolumeCompact(settings.moversMinVolumeUsdt)} • عمر ≥ 14د • ${settings.tradeHorizon.shortLabelAr}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 11.sp,
                            color = cs.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenSettings,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("الضبط", fontSize = 11.sp)
                    }
                }

                Spacer(Modifier.height(10.dp))

                val total = (latestRun?.totalCandidates ?: results.size).coerceAtLeast(0)
                val analyzed = latestRun?.analyzedCount ?: results.count {
                    it.status == MoverStatus.DONE.name || it.status == MoverStatus.REJECTED.name || it.status == MoverStatus.ERROR.name
                }
                val accepted = latestRun?.acceptedCount ?: results.count { it.status == MoverStatus.DONE.name }
                val progress = if (total > 0) (analyzed.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                val runStatusEnum = runCatching { ScanRunStatus.valueOf(latestRun?.status ?: "") }.getOrNull()

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (total > 0) {
                            "التقدم: $analyzed/$total • مقبولة: $accepted • ${runStatusEnum?.labelAr ?: ""}"
                        } else {
                            "جاهز لفحص عقود USDT-M الدائمة النشطة"
                        },
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = if (isScanning) cs.primary else cs.onSurfaceVariant
                    )
                }

                if (total > 0) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        color = cs.primary,
                        trackColor = cs.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(CircleShape)
                            .testTag("movers_progress_bar")
                    )
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isScanning) {
                        Button(
                            onClick = onStopScan,
                            colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("movers_stop_btn")
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("إيقاف")
                        }
                    } else {
                        Button(
                            onClick = onStartScan,
                            colors = ButtonDefaults.buttonColors(containerColor = cs.primary, contentColor = cs.onPrimary),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("movers_start_btn")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("ابدأ المسح")
                        }
                    }

                    FilterChip(
                        selected = acceptedOnly,
                        onClick = { acceptedOnly = !acceptedOnly },
                        label = { Text("المقبولة فقط", fontSize = 11.sp) },
                        modifier = Modifier.testTag("movers_accepted_only_chip")
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = cs.surface,
            contentColor = cs.primary,
            modifier = Modifier.clip(RoundedCornerShape(12.dp))
        ) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("الصاعدة (${gainers.size})", maxLines = 1) },
                icon = { Icon(Icons.AutoMirrored.Filled.TrendingUp, contentDescription = null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier.testTag("movers_tab_gainers")
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("الهابطة (${losers.size})", maxLines = 1) },
                icon = { Icon(Icons.AutoMirrored.Filled.TrendingDown, contentDescription = null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier.testTag("movers_tab_losers")
            )
        }

        Spacer(Modifier.height(10.dp))

        if (activeList.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Text(
                        text = if (isScanning) {
                            "جاري تصفية العملات وتحليل السيولة والتاريخ..."
                        } else if (acceptedOnly) {
                            "لا توجد عملات مقبولة في هذه القائمة حتى الآن."
                        } else {
                            "اضغط \"ابدأ المسح\" لفحص أبرز المتحركين على عقود USDT-M."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(activeList, key = { it.id }) { row ->
                    val parsedDetail = remember(row.detailJson) { MoversJsonCodec.decodeDetail(row.detailJson) }
                    MoverRowCard(
                        row = row,
                        detail = parsedDetail,
                        onClick = {
                            if (parsedDetail != null) {
                                selectedDetail = parsedDetail
                            }
                        }
                    )
                }
            }
        }
    }

    selectedDetail?.let { detail ->
        MoverDetailBottomSheet(
            detail = detail,
            onOpenPaperTrade = {
                onOpenPaperTrade(detail)
                selectedDetail = null
            },
            onDismiss = { selectedDetail = null }
        )
    }
}

@Composable
private fun MoverRowCard(
    row: MoverResultEntity,
    detail: MoverAnalysisDetail?,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val statusEnum = runCatching { MoverStatus.valueOf(row.status) }.getOrDefault(MoverStatus.QUEUED)
    val statusColor = when (statusEnum) {
        MoverStatus.DONE -> cs.primary
        MoverStatus.ANALYZING -> cs.secondary
        MoverStatus.QUEUED -> cs.onSurfaceVariant
        MoverStatus.REJECTED -> cs.error
        MoverStatus.ERROR -> cs.tertiary
    }
    val moveColor = if (row.move24hPct >= 0.0) cs.primary else cs.error

    Card(
        colors = CardDefaults.cardColors(containerColor = cs.surface),
        border = BorderStroke(
            width = if (statusEnum == MoverStatus.DONE) 1.5.dp else 1.dp,
            color = if (statusEnum == MoverStatus.DONE) cs.primary.copy(alpha = 0.55f) else cs.outline
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = detail != null, onClick = onClick)
            .testTag("mover_card_${row.symbol}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = row.displayPair,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = cs.onSurface
                        )
                        Text(
                            text = String.format(Locale.US, "%+.1f%%", row.move24hPct),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = moveColor
                        )
                    }
                    Text(
                        text = "السعر: ${formatPrice(row.lastPrice)} • حجم 24س: ${formatVolumeCompact(row.quoteVolume24hUsdt)}",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = cs.onSurfaceVariant
                    )
                }

                Surface(
                    color = statusColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        when (statusEnum) {
                            MoverStatus.ANALYZING -> CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = statusColor,
                                modifier = Modifier.size(12.dp)
                            )
                            MoverStatus.DONE -> Icon(Icons.Default.CheckCircle, contentDescription = null, tint = statusColor, modifier = Modifier.size(13.dp))
                            MoverStatus.QUEUED -> Icon(Icons.Default.HourglassTop, contentDescription = null, tint = statusColor, modifier = Modifier.size(13.dp))
                            MoverStatus.REJECTED, MoverStatus.ERROR -> Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = statusColor, modifier = Modifier.size(13.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = statusEnum.labelAr,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColor
                        )
                    }
                }
            }

            if (detail != null) {
                Spacer(Modifier.height(8.dp))
                val classEnum = detail.classification
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = cs.surfaceVariant,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = classEnum.labelAr,
                            fontSize = 11.sp,
                            color = cs.secondary,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    detail.tradeSetup?.let { setup ->
                        Surface(
                            color = if (setup.side == SignalSide.LONG) cs.primaryContainer else cs.errorContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "${setup.side.label} ${if (setup.isLimitPullbackOnly) "• Limit" else ""} • R:R ${String.format(Locale.US, "%.1f", setup.tp1RiskReward)}x",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (setup.side == SignalSide.LONG) cs.onPrimaryContainer else cs.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (!detail.socialSummary.hasSufficientData) {
                        Text(
                            text = "لا بيانات اجتماعية كافية",
                            fontSize = 10.sp,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (statusEnum == MoverStatus.REJECTED && !row.rejectionReason.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "سبب الرفض: ${row.rejectionReason}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 11.sp,
                        color = cs.error
                    )
                } else if (statusEnum == MoverStatus.DONE && detail.tradeSetup != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "منطقة Limit: ${formatPrice(detail.tradeSetup.entryZoneLow)} – ${formatPrice(detail.tradeSetup.entryZoneHigh)} | وقف: ${formatPrice(detail.tradeSetup.stopLoss)} | TP1: ${formatPrice(detail.tradeSetup.tp1)}",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = cs.onSurface
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoverDetailBottomSheet(
    detail: MoverAnalysisDetail,
    onOpenPaperTrade: () -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = cs.surface
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Text(
                        text = "${detail.displayPair} (${detail.classification.labelAr})",
                        style = MaterialTheme.typography.headlineMedium,
                        color = cs.onSurface
                    )
                    Text(
                        text = "السعر: ${formatPrice(detail.lastPrice)} • التغير 24س: ${String.format(Locale.US, "%+.2f%%", detail.moveStructure.move24hPct)}",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.sp,
                        color = cs.secondary
                    )
                }
                Surface(
                    color = if (detail.status == MoverStatus.DONE) cs.primaryContainer else cs.errorContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = detail.status.labelAr,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (detail.status == MoverStatus.DONE) cs.onPrimaryContainer else cs.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            if (detail.rejectionReason != null) {
                Surface(
                    color = cs.errorContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "سبب الرفض: ${detail.rejectionReason}",
                        color = cs.onErrorContainer,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            // 1. Move Structure
            DetailSectionCard("بنية الحركة (Move Structure)") {
                val ms = detail.moveStructure
                Text("• نوع الحركة: ${ms.shapeType.labelAr}", fontSize = 12.sp)
                Text("• حصة آخر ساعة من حركة 24س: ${ms.last1hMoveSharePct.toInt()}% (${String.format(Locale.US, "%+.2f%%", ms.last1hChangePct)})", fontSize = 12.sp)
                Text("• البعد عن أعلى 24س: -${String.format(Locale.US, "%.2f%%", ms.distanceFromHigh24hPct)} | عن أدنى 24س: +${String.format(Locale.US, "%.2f%%", ms.distanceFromLow24hPct)}", fontSize = 12.sp)
                val vwapTxt = ms.vwapDistanceAtr?.let { "${String.format(Locale.US, "%+.2f", it)}×ATR" } ?: "—"
                val emaTxt = ms.ema20DistanceAtr?.let { "${String.format(Locale.US, "%+.2f", it)}×ATR" } ?: "—"
                Text("• المسافة عن VWAP: $vwapTxt | عن EMA20: $emaTxt", fontSize = 12.sp, fontFamily = JetBrainsMonoFontFamily)
            }

            // 2. Multi-Timeframe Table
            DetailSectionCard("الأطر المتعددة (5m / 15m / 1h / 4h)") {
                detail.timeframes.forEach { tf ->
                    val rsiTxt = tf.rsi14?.let { String.format(Locale.US, "%.1f", it) } ?: "—"
                    val adxTxt = tf.adx14?.let { String.format(Locale.US, "%.1f", it) } ?: "—"
                    val atrTxt = tf.atrPct?.let { String.format(Locale.US, "%.2f%%", it) } ?: "—"
                    Text(
                        text = "${tf.timeframe.padEnd(4)}: ${tf.trend.labelAr} | RSI $rsiTxt | ADX $adxTxt | ATR $atrTxt • ${tf.divergence.labelAr}",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp
                    )
                }
            }

            // 3. Self History (400d)
            DetailSectionCard("التاريخ الذاتي للعملة (حتى 400 يوم — دون تسريب مستقبلي)") {
                val dh = detail.dailyHistory
                Text(
                    text = "أيام مطابقة (≥${dh.thresholdPct.toInt()}%): ${dh.sampleCount} من ${dh.evaluatedDaysCount} يوم مغلق",
                    fontSize = 12.sp
                )
                Text(
                    text = "استمرار اليوم التالي: ${dh.continuationCount} (${String.format(Locale.US, "%.1f%%", dh.continuationPct)}) • انعكاس: ${dh.reversalCount} (${String.format(Locale.US, "%.1f%%", dh.reversalPct)})",
                    fontSize = 12.sp,
                    color = cs.primary
                )
                if (dh.lowSampleWarning) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = cs.tertiary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تحذير: العينة أقل من 8 أيام — الدلالة الإحصائية منخفضة", fontSize = 11.sp, color = cs.tertiary)
                    }
                }
            }

            // 4. Liquidity, Order Flow, Derivatives, Cross-Exchange & BTC
            DetailSectionCard("السيولة وتدفق الأوامر والمشتقات وفلتر BTC") {
                val lf = detail.liquidityFlow
                Text("• حجم 24س: ${formatVolumeCompact(lf.quoteVolume24hUsdt)} | Spread: ${String.format(Locale.US, "%.3f%%", lf.spreadPercent)}", fontSize = 12.sp)
                val obImbTxt = lf.orderBookImbalancePct?.let { " | توازن الدفتر: ${String.format(Locale.US, "%+.1f%%", it)}" }.orEmpty()
                Text("• عمق الدفتر ±0.5%: ${formatVolumeCompact(lf.totalDepth05PctUsdt)} (شراء ${formatVolumeCompact(lf.bidDepth05PctUsdt)} / بيع ${formatVolumeCompact(lf.askDepth05PctUsdt)})$obImbTxt", fontSize = 12.sp)
                val takerTxt = lf.takerBuyRatioPct?.let { "${String.format(Locale.US, "%.1f%%", it)}" } ?: "غير متوفر"
                val cvdTxt = lf.cvdUsdt?.let { formatVolumeCompact(it) } ?: "غير متوفر"
                Text("• Taker Buy: $takerTxt | CVD: $cvdTxt", fontSize = 12.sp)
                val oiTxt = lf.oiChange15mPct?.let { "${String.format(Locale.US, "%+.2f%%", it)}" } ?: "غير متوفر"
                val fundTxt = lf.fundingRatePct?.let { "${String.format(Locale.US, "%+.4f%%", it)}" } ?: "غير متوفر"
                val lsTxt = lf.longAccountRatioPct?.let { "${String.format(Locale.US, "%.1f%%", it)} Long" } ?: "غير متوفر"
                val liqTxt = lf.liquidations15mUsdt?.let { formatVolumeCompact(it) } ?: "غير متوفر"
                Text("• OI 15د: $oiTxt | تمويل: $fundTxt | L/S: $lsTxt | تصفيات 15د: $liqTxt", fontSize = 11.sp)
                val topWhaleTxt = lf.topTraderLongPct?.let { "${String.format(Locale.US, "%.1f%%", it)} L" } ?: "—"
                val takerRatioTxt = lf.takerBuySellRatio?.let { String.format(Locale.US, "%.2f", it) } ?: "—"
                val basisTxt = lf.basisPct?.let { String.format(Locale.US, "%+.2f%%", it) } ?: "—"
                val crossTxt = lf.crossExchangeScore?.let { "${if (it >= 0) "+" else ""}$it" } ?: "—"
                val dexTxt = lf.dexLiquidityUsdt?.let { formatVolumeCompact(it) } ?: "—"
                Text("• كبار المتداولين: $topWhaleTxt | Taker R: $takerRatioTxt | Basis: $basisTxt | توافق 4 منصات: $crossTxt | DEX: $dexTxt", fontSize = 11.sp, color = cs.onSurfaceVariant)
                if (!lf.spotPerpDivergenceAr.isNullOrBlank()) {
                    Text("• Spot vs Perp CVD: ${lf.spotPerpDivergenceAr}", fontSize = 11.sp, color = cs.secondary)
                }
                if (lf.spoofingDetected || !lf.spoofingWarningAr.isNullOrBlank()) {
                    Text("• تنبيه Spoofing: ${lf.spoofingWarningAr ?: "سحب جدران سيولة سريع في الدفتر"}", fontSize = 11.sp, color = cs.error, fontWeight = FontWeight.SemiBold)
                }
                if (lf.hyperliquidOiUsdt != null || lf.hyperliquidFundingPct != null || lf.hyperliquidWhaleBiasPct != null) {
                    val hlOi = lf.hyperliquidOiUsdt?.let { formatVolumeCompact(it) } ?: "—"
                    val hlFund = lf.hyperliquidFundingPct?.let { String.format(Locale.US, "%+.4f%%", it) } ?: "—"
                    val hlWhale = lf.hyperliquidWhaleBiasPct?.let { String.format(Locale.US, "%+.0f%%", it) } ?: "—"
                    Text("• Hyperliquid: OI $hlOi | تمويل $hlFund | حيتان $hlWhale", fontSize = 11.sp, color = cs.secondary)
                }
                if (lf.volumeProfilePoc != null || lf.vwapUpper15Sigma != null) {
                    val poc = lf.volumeProfilePoc?.let { formatPrice(it) } ?: "—"
                    val valP = lf.volumeProfileVal?.let { formatPrice(it) } ?: "—"
                    val vahP = lf.volumeProfileVah?.let { formatPrice(it) } ?: "—"
                    val vwLow = lf.vwapLower15Sigma?.let { formatPrice(it) } ?: "—"
                    val vwHigh = lf.vwapUpper15Sigma?.let { formatPrice(it) } ?: "—"
                    Text("• Volume Profile: POC $poc (VAL $valP – VAH $vahP) | VWAP ±1.5σ: $vwLow – $vwHigh", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp)
                }
                if (!lf.liquidationHeatmapSummaryAr.isNullOrBlank() || lf.nearestShortLiqPrice != null || lf.nearestLongLiqPrice != null) {
                    val sMag = lf.nearestShortLiqPrice?.let { "Short Liq ${formatPrice(it)}" } ?: ""
                    val lMag = lf.nearestLongLiqPrice?.let { "Long Liq ${formatPrice(it)}" } ?: ""
                    val magStr = listOf(sMag, lMag).filter { it.isNotBlank() }.joinToString(" | ")
                    Text("• خريطة التصفية: ${lf.liquidationHeatmapSummaryAr ?: magStr}", fontSize = 11.sp, color = cs.tertiary)
                }
                val kzPart = lf.killzoneLabelAr?.let { "الجلسة: $it" }
                val betaPart = lf.btcBeta60?.let { "Beta ${String.format(Locale.US, "%.2f", it)}" }
                val corrPart = lf.btcCorrelation60?.let { "Corr ${String.format(Locale.US, "%.2f", it)}" }
                val regimeMeta = listOfNotNull(kzPart, betaPart, corrPart).joinToString(" • ")
                if (regimeMeta.isNotBlank()) {
                    Text("• $regimeMeta", fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp, color = cs.onSurfaceVariant)
                }
                Spacer(Modifier.height(4.dp))
                Text("• نظام BTC: ${detail.btcRegime.summaryAr}", fontSize = 12.sp, color = cs.secondary)
            }

            // 5. Social Sentiment
            DetailSectionCard("النبض الاجتماعي (6س / 24س)") {
                val soc = detail.socialSummary
                if (!soc.hasSufficientData) {
                    Text("لا بيانات اجتماعية كافية (أقل من منشورين موجّهين نظيفين خلال 24س)", fontSize = 12.sp, color = cs.onSurfaceVariant)
                } else {
                    Text("• المنشورات: ${soc.posts6h} (6س) / ${soc.posts24h} (24س) • مؤلفون: ${soc.uniqueAuthors} • تسارع: +${soc.accelerationPct}%", fontSize = 12.sp)
                    Text("• الاتجاه المرجّح بالدقة: ${soc.weightedSentiment.labelAr} • الاشتباه: ${soc.suspicionScore}/100", fontSize = 12.sp)
                }
                soc.coinBrief?.let { brief ->
                    Spacer(Modifier.height(4.dp))
                    Text("• ملخص AI (${if (brief.isLocalFallback) "تحليل محلي" else "Gemini"}): ${brief.summaryAr}", fontSize = 11.sp, color = cs.secondary)
                }
            }

            // 6. Trade Setup (when accepted)
            detail.tradeSetup?.let { setup ->
                Surface(
                    color = cs.primaryContainer.copy(alpha = 0.32f),
                    border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "خطة التداول (${setup.side.label} • ${if (setup.isLimitPullbackOnly) "Limit ارتداد" else "Limit"})",
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.primary
                            )
                            val neuralSuffix = setup.neuralWinProbPct?.let { " | العصبي: $it%" }.orEmpty()
                            Surface(color = cs.tertiaryContainer, shape = RoundedCornerShape(6.dp)) {
                                Text(
                                    text = "${setup.uncalibratedWinProbPct}% • ${setup.probabilityBadgeAr}$neuralSuffix",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = cs.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }

                        Text("• منطقة الدخول Limit: ${formatPrice(setup.entryZoneLow)} – ${formatPrice(setup.entryZoneHigh)} (المقترح: ${formatPrice(setup.suggestedLimitPrice)})", fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp)
                        Text("• إبطال الفكرة: ${setup.invalidationConditionAr}", fontSize = 11.sp, color = cs.tertiary)
                        Text("• وقف الخسارة: ${formatPrice(setup.stopLoss)} | رافعة: ${setup.suggestedLeverage}x | التصفية ~${String.format(Locale.US, "%.1f%%", setup.liquidationDistancePct)}", fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp)
                        Text("• TP1: ${formatPrice(setup.tp1)} (R:R ${String.format(Locale.US, "%.2f", setup.tp1RiskReward)}x) • المدة المتوقعة: ${setup.tp1EtaAr}", fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp, color = cs.primary)
                        if (setup.tp2 != null && setup.tp2RiskReward != null) {
                            Text("• TP2: ${formatPrice(setup.tp2)} (R:R ${String.format(Locale.US, "%.2f", setup.tp2RiskReward)}x) • ${setup.tp2EtaAr.orEmpty()}", fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp, color = cs.primary)
                        }
                        setup.quantileForecast?.let { qf ->
                            val noiseFlag = if (qf.isStopInsideNoise) " ⚠ الوقف داخل نطاق الضوضاء" else ""
                            Text(
                                text = "• نطاق الاحتمال ${qf.horizonMinutes / 60}س: P10 ${formatPrice(qf.p10Price)} | P50 ${formatPrice(qf.p50Price)} | P90 ${formatPrice(qf.p90Price)}$noiseFlag",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 10.sp,
                                color = if (qf.isStopInsideNoise) cs.error else cs.secondary
                            )
                        }

                        HorizontalDivider(color = cs.outline.copy(alpha = 0.4f))
                        Text("3 أسباب قوة:", style = MaterialTheme.typography.labelMedium, color = cs.primary)
                        setup.strengths.forEach { s -> Text("✓ $s", fontSize = 11.sp) }

                        Text("3 أسباب قلق:", style = MaterialTheme.typography.labelMedium, color = cs.error)
                        setup.concerns.forEach { c -> Text("⚠ $c", fontSize = 11.sp, color = cs.onSurfaceVariant) }

                        Spacer(Modifier.height(6.dp))
                        val clipboardManager = LocalClipboardManager.current
                        var copiedPlan by remember(detail.symbol) { mutableStateOf(false) }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = onOpenPaperTrade,
                                colors = ButtonDefaults.buttonColors(containerColor = cs.primary, contentColor = cs.onPrimary),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("mover_detail_open_paper_btn")
                            ) {
                                Icon(Icons.Default.Science, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("صفقة ورقية (Paper Lab)")
                            }
                            OutlinedButton(
                                onClick = {
                                    val copyText = buildString {
                                        appendLine("${detail.displayPair} | ${setup.side.label} (${setup.suggestedLeverage}x)")
                                        appendLine("Limit Entry: ${formatPrice(setup.suggestedLimitPrice)}")
                                        appendLine("SL: ${formatPrice(setup.stopLoss)} | Inval: ${formatPrice(setup.invalidationPrice)}")
                                        append("TP1: ${formatPrice(setup.tp1)}")
                                        setup.tp2?.let { append(" | TP2: ${formatPrice(it)}") }
                                    }
                                    clipboardManager.setText(AnnotatedString(copyText))
                                    copiedPlan = true
                                },
                                border = BorderStroke(1.dp, cs.secondary.copy(alpha = 0.6f)),
                                modifier = Modifier.testTag("mover_detail_copy_btn")
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "نسخ الخطة", tint = cs.secondary, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (copiedPlan) "نُسخت ✓" else "نسخ", color = cs.secondary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            detail.backtestSummary?.takeIf { it.tradesCount > 0 || it.summaryAr.isNotBlank() }?.let { bt ->
                DetailSectionCard("اختبار رجعي 5m (Walk-Forward)") {
                    Text(
                        text = bt.summaryAr.ifBlank { "${bt.winsCount}/${bt.tradesCount} فوز (${bt.winRatePct}%) • صافي ${String.format(Locale.US, "%+.2fR", bt.netRr)}" },
                        fontSize = 12.sp,
                        color = if (bt.netRr >= 0) cs.primary else cs.error
                    )
                    Text(
                        text = "الشموع المختبرة: ${bt.candlesAnalyzed} • صفقات: ${bt.tradesCount} (ربح ${bt.winsCount} / خسارة ${bt.lossesCount})",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = cs.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun DetailSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surfaceVariant,
        border = BorderStroke(1.dp, cs.outline.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = cs.primary)
            content()
        }
    }
}
