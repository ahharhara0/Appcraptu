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
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.TradeSignalEntity
import com.example.domain.model.GeminiQuotaStatus
import com.example.domain.model.SignalStatus
import com.example.ui.components.AiEngineStatusBanner
import com.example.ui.components.TradeSignalCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.util.Locale

@Composable
fun SignalsScreen(
    signals: List<TradeSignalEntity>,
    watchlistSymbols: Set<String>,
    focusedSymbol: String?,
    geminiQuota: GeminiQuotaStatus,
    geminiEnabled: Boolean,
    onToggleWatchlist: (String) -> Unit,
    onOpenPaperTrade: (TradeSignalEntity) -> Unit,
    onExecuteManualOnBinance: (TradeSignalEntity) -> Unit,
    onUpdateStatus: (String, SignalStatus) -> Unit,
    onRequestDeepAnalysis: (String) -> Unit,
    onOpenChartScanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    var filterStatus by remember { mutableStateOf<String?>(null) }
    var watchlistOnly by remember { mutableStateOf(false) }

    LaunchedEffect(focusedSymbol) {
        if (!focusedSymbol.isNullOrBlank()) {
            filterStatus = null
            watchlistOnly = false
        }
    }

    val filtered = remember(signals, filterStatus, watchlistOnly, watchlistSymbols, focusedSymbol) {
        val list = signals.filter { sig ->
            val statusOk = when (filterStatus) {
                null -> true
                "ACTIVE" -> sig.status == SignalStatus.ACTIVE_MANUAL.name
                "PENDING" -> sig.status == SignalStatus.PENDING.name
                "REJECTED" -> sig.status == SignalStatus.REJECTED_RISK.name
                else -> true
            }
            val watchOk = !watchlistOnly || sig.symbol.uppercase(Locale.US) in watchlistSymbols
            statusOk && watchOk
        }
        if (!focusedSymbol.isNullOrBlank()) {
            list.sortedByDescending { it.symbol.equals(focusedSymbol, ignoreCase = true) }
        } else {
            list
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxSize()
            .testTag("signals_screen")
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Text(
                        text = "AI TRADE SIGNALS",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = cs.primary
                    )
                    Text(
                        text = "التوصيات وإدارة المخاطر",
                        style = MaterialTheme.typography.headlineMedium,
                        color = cs.onBackground
                    )
                }

                OutlinedButton(
                    onClick = onOpenChartScanner,
                    border = BorderStroke(1.dp, cs.secondary.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("signals_chart_vision_btn")
                ) {
                    Icon(Icons.Default.DocumentScanner, contentDescription = null, tint = cs.secondary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("تحليل صورة شارت", color = cs.secondary, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        item {
            AiEngineStatusBanner(
                isLocalFallback = !geminiEnabled || geminiQuota.remaining <= 0,
                quota = geminiQuota
            )
        }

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
                        )
                    )
                }
                val tabs = listOf(
                    null to "الكل (${signals.size})",
                    "PENDING" to "جاهزة",
                    "ACTIVE" to "منفذة يدوياً",
                    "REJECTED" to "مرفوضة أمنياً"
                )
                items(tabs) { (key, label) ->
                    FilterChip(
                        selected = filterStatus == key,
                        onClick = { filterStatus = key },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = cs.primaryContainer,
                            selectedLabelColor = cs.onPrimaryContainer
                        )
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
                        Icon(Icons.Default.Shield, contentDescription = null, tint = cs.primary, modifier = Modifier.size(44.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("لا توجد توصيات في هذا التبويب", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "تُبنى التوصيات بعد التحقق من السيولة والوقف أولاً عبر محرك المخاطر.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { signal ->
                TradeSignalCard(
                    signal = signal,
                    isWatchlisted = signal.symbol.uppercase(Locale.US) in watchlistSymbols,
                    onToggleWatchlist = onToggleWatchlist,
                    onOpenPaperTrade = onOpenPaperTrade,
                    onExecuteManualOnBinance = onExecuteManualOnBinance,
                    onUpdateStatus = onUpdateStatus,
                    onRequestDeepAnalysis = onRequestDeepAnalysis
                )
            }
        }
    }
}
