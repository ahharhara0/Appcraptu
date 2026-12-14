package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.ChartAnalysisResult
import com.example.domain.model.ChatMessage
import com.example.domain.model.DeepAnalysisResult
import com.example.domain.model.RiskSettings
import com.example.ui.AiPanelState
import com.example.ui.components.FirebasePlaceholderNoticeBanner
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldPrimary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedImportBottomSheet(
    currentUrl: String,
    onDismiss: () -> Unit,
    onLoadDemo: () -> Unit,
    onPickFile: () -> Unit,
    onFetchUrl: (String) -> Unit,
    onImportRawText: (String) -> Unit
) {
    var feedUrl by remember { mutableStateOf(currentUrl) }
    var rawText by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = "مصادر منشورات Binance Square",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "لأن واجهة Binance العامة لا تتيح قراءة منشورات Square مباشرة، يمكنك استيراد ملف JSON/TXT أو لصق المنشورات أو ربط مصدر خارجي مؤقتاً.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        onPickFile()
                        onDismiss()
                    },
                    border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sheet_pick_file_btn")
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("استيراد ملف", color = CyanAccent, style = MaterialTheme.typography.labelMedium)
                }

                OutlinedButton(
                    onClick = {
                        onLoadDemo()
                        onDismiss()
                    },
                    border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sheet_reload_demo_btn")
                ) {
                    Icon(Icons.Default.RestartAlt, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("تحديث Demo", color = EmeraldPrimary, style = MaterialTheme.typography.labelMedium)
                }
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Spacer(Modifier.height(12.dp))

            Text("جلب من رابط JSON خارجي", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = feedUrl,
                onValueChange = { feedUrl = it },
                placeholder = { Text("https://example.com/square-feed.json") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    if (feedUrl.isNotBlank()) {
                        onFetchUrl(feedUrl)
                        onDismiss()
                    }
                },
                enabled = feedUrl.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = Color(0xFF041C28)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("جلب وتحليل الرابط", style = MaterialTheme.typography.labelMedium)
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Spacer(Modifier.height(12.dp))

            Text("لصق منشورات نصية أو JSON مباشرة", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "مثال: @trader1 | SOL breakout bullish target 155 sl 140",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = rawText,
                onValueChange = { rawText = it },
                minLines = 4,
                maxLines = 7,
                placeholder = { Text("الصق منشورات عربية أو إنجليزية أو JSON هنا...") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("paste_posts_input")
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    if (rawText.isNotBlank()) {
                        onImportRawText(rawText)
                        onDismiss()
                    }
                },
                enabled = rawText.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = Color(0xFF031912)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("submit_pasted_posts_btn")
            ) {
                Text("تحليل وإضافة للمسح الفوري", style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RiskSettingsBottomSheet(
    settings: RiskSettings,
    onDismiss: () -> Unit,
    onSave: (Double, Double, Int, Double, Boolean, Boolean) -> Unit
) {
    var capitalStr by remember { mutableStateOf(settings.accountCapitalUsdt.toInt().toString()) }
    var riskPctStr by remember { mutableStateOf(settings.riskPercentPerTrade.toString()) }
    var maxLevStr by remember { mutableStateOf(settings.maxLeverageCap.toString()) }
    var minRrStr by remember { mutableStateOf(settings.minRiskReward.toString()) }
    var autoScan by remember { mutableStateOf(settings.autoScanEnabled) }
    var useWs by remember { mutableStateOf(settings.useWebSocketLive) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = "إعدادات محرك المخاطر و Binance",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "يحدد المحرك وقف الخسارة من التقلب أولاً ثم يحسب حجم الصفقة والرافعة الآمنة.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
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

            Spacer(Modifier.height(14.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("تحديث تلقائي كل 60 ثانية", style = MaterialTheme.typography.titleMedium)
                    Text("إعادة تقييم زخم 15 دقيقة و5 دقائق تلقائياً", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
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
                    Text("ربط مباشر بـ fstream.binance.com", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                }
                Switch(checked = useWs, onCheckedChange = { useWs = it })
            }

            Spacer(Modifier.height(16.dp))

            Button(
                onClick = {
                    val cap = capitalStr.toDoubleOrNull() ?: settings.accountCapitalUsdt
                    val risk = riskPctStr.toDoubleOrNull() ?: settings.riskPercentPerTrade
                    val lev = maxLevStr.toIntOrNull() ?: settings.maxLeverageCap
                    val rr = minRrStr.toDoubleOrNull() ?: settings.minRiskReward
                    onSave(cap, risk, lev, rr, autoScan, useWs)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = Color(0xFF031912)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_risk_settings_btn")
            ) {
                Text("حفظ وتطبيق على التوصيات", style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeepAnalysisBottomSheet(
    state: AiPanelState<DeepAnalysisResult>,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Psychology, contentDescription = null, tint = CyanAccent)
                    Spacer(Modifier.width(8.dp))
                    Text("التحليل العميق للعملة", style = MaterialTheme.typography.headlineMedium)
                }
                if (state is AiPanelState.Success) {
                    val isLocal = state.data.isLocalFallback
                    Surface(
                        color = if (isLocal) com.example.ui.theme.AmberContainer else MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = if (isLocal) "تحليل محلي" else "Gemini AI",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isLocal) com.example.ui.theme.AmberCaution else CyanAccent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            when (state) {
                is AiPanelState.Loading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp)
                    ) {
                        CircularProgressIndicator(color = CyanAccent)
                        Spacer(Modifier.width(12.dp))
                        Text("جاري دمج الملخص، التأكيد السوقي، الحملات المشبوهة، وسجل المؤلفين...")
                    }
                }
                is AiPanelState.Error -> {
                    Text(state.message, color = MaterialTheme.colorScheme.error)
                }
                is AiPanelState.Success -> {
                    val data = state.data
                    Text(data.symbol, style = MaterialTheme.typography.titleLarge, color = EmeraldPrimary)
                    Spacer(Modifier.height(8.dp))
                    Text(data.summaryAr, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(10.dp))

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("تحليل التعارض:", style = MaterialTheme.typography.labelMedium, color = CyanAccent)
                            Text(data.conflictResolutionAr, style = MaterialTheme.typography.bodyMedium)

                            if (data.marketConfirmationSummaryAr.isNotBlank()) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                                Text("التأكيد السوقي (Binance Futures):", style = MaterialTheme.typography.labelMedium, color = EmeraldPrimary)
                                Text(data.marketConfirmationSummaryAr, style = MaterialTheme.typography.bodyMedium)
                            }

                            if (data.coordinationSummaryAr.isNotBlank()) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                                Text("فحص الحملات المشبوهة:", style = MaterialTheme.typography.labelMedium, color = com.example.ui.theme.AmberCaution)
                                Text(data.coordinationSummaryAr, style = MaterialTheme.typography.bodyMedium)
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                            Text("سجل دقة المؤلفين والمصداقية:", style = MaterialTheme.typography.labelMedium, color = CyanAccent)
                            Text(
                                text = data.creatorTrackRecordSummaryAr.ifBlank { data.credibilityAssessmentAr },
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    if (data.keyCatalysts.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text("العوامل والمحفزات:", style = MaterialTheme.typography.labelMedium, color = EmeraldPrimary)
                        data.keyCatalysts.forEach { c ->
                            Text("• $c", style = MaterialTheme.typography.bodyMedium, fontSize = 12.sp)
                        }
                    }
                    if (data.cautionFlags.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("ملاحظات الحذر:", style = MaterialTheme.typography.labelMedium, color = com.example.ui.theme.AmberCaution)
                        data.cautionFlags.forEach { f ->
                            Text("• $f", style = MaterialTheme.typography.bodyMedium, fontSize = 12.sp)
                        }
                    }
                }
                AiPanelState.Idle -> Unit
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChartVisionBottomSheet(
    selectedBitmap: Bitmap?,
    state: AiPanelState<ChartAnalysisResult>,
    onPickImage: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("تحليل صورة الشارت (Gemini Vision)", style = MaterialTheme.typography.headlineMedium)
                if (state is AiPanelState.Success) {
                    val isLocal = state.data.isLocalFallback
                    Surface(
                        color = if (isLocal) com.example.ui.theme.AmberContainer else MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = if (isLocal) "تحليل محلي" else "Gemini Vision",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isLocal) com.example.ui.theme.AmberCaution else CyanAccent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            if (selectedBitmap != null) {
                Image(
                    bitmap = selectedBitmap.asImageBitmap(),
                    contentDescription = "لقطة الشارت المحددة",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
                Spacer(Modifier.height(12.dp))
            }

            OutlinedButton(
                onClick = onPickImage,
                border = BorderStroke(1.dp, CyanAccent),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pick_chart_image_btn")
            ) {
                Icon(Icons.Default.Image, contentDescription = null, tint = CyanAccent)
                Spacer(Modifier.width(8.dp))
                Text(if (selectedBitmap == null) "اختر صورة شارت من المعرض" else "اختيار صورة أخرى", color = CyanAccent)
            }

            Spacer(Modifier.height(12.dp))

            when (state) {
                is AiPanelState.Loading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxWidth().padding(16.dp)
                    ) {
                        CircularProgressIndicator(color = CyanAccent)
                        Spacer(Modifier.width(10.dp))
                        Text("جاري قراءة الشارت بصرياً عبر Gemini...")
                    }
                }
                is AiPanelState.Success -> {
                    val res = state.data
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("الزوج: ${res.detectedSymbol}", style = MaterialTheme.typography.titleMedium, color = EmeraldPrimary)
                            Text("الاتجاه: ${res.trendSummaryAr}", style = MaterialTheme.typography.bodyMedium)
                            Text("الدعم والمقاومة المحتملة: ${res.keyLevelsAr}", style = MaterialTheme.typography.bodyMedium, color = CyanAccent)
                            if (res.riskNoteAr.isNotBlank()) {
                                Text("ملاحظات بصرية: ${res.riskNoteAr}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                            Surface(
                                color = com.example.ui.theme.AmberContainer.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = res.fixedDisclaimerAr,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = com.example.ui.theme.AmberOnContainer,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }
                    }
                }
                is AiPanelState.Error -> {
                    Text(state.message, color = MaterialTheme.colorScheme.error)
                }
                AiPanelState.Idle -> Unit
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiAnalystChatBottomSheet(
    messages: List<ChatMessage>,
    isLoading: Boolean,
    geminiQuota: com.example.domain.model.GeminiQuotaStatus,
    geminiEnabled: Boolean,
    onSendMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("محادثة المحلل الذكي", style = MaterialTheme.typography.headlineMedium)
                val isLocal = !geminiEnabled || geminiQuota.remaining <= 0
                Surface(
                    color = if (isLocal) com.example.ui.theme.AmberContainer else MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = if (isLocal) "تحليل محلي" else "Gemini (${geminiQuota.usedToday}/${geminiQuota.dailyLimit})",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isLocal) com.example.ui.theme.AmberCaution else CyanAccent,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "السياق: نتائج الماسح الحية، التوصيات، وسجل دقة المؤلفين (الرد بالعربية افتراضياً).",
                style = MaterialTheme.typography.bodyMedium,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 200.dp, max = 340.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    val bubbleColor = if (msg.isUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                    val align = if (msg.isUser) Alignment.End else Alignment.Start
                    Column(
                        horizontalAlignment = align,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Surface(
                            color = bubbleColor,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(0.9f)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                if (!msg.isUser && msg.isLocalFallback) {
                                    Text(
                                        text = "تحليل محلي",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = com.example.ui.theme.AmberCaution,
                                        fontSize = 10.sp
                                    )
                                    Spacer(Modifier.height(4.dp))
                                }
                                Text(
                                    text = msg.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("اسأل عن الماسح أو التوصيات أو دقة المؤلفين...") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("chat_input_field")
                )
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        if (input.isNotBlank()) {
                            onSendMessage(input)
                            input = ""
                        }
                    },
                    enabled = input.isNotBlank() && !isLoading,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .testTag("chat_send_button")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(strokeWidth = 2.dp, color = CyanAccent, modifier = Modifier.size(18.dp))
                    } else {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "إرسال", tint = CyanAccent)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
