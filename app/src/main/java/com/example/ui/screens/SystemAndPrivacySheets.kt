package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.example.domain.model.SourceHealthState
import com.example.domain.model.SourceId
import com.example.domain.model.SystemHealthSnapshot
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LegalDisclaimerDialog(
    requireAcceptance: Boolean,
    onAccept: () -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = { if (!requireAcceptance) onDismiss() },
        icon = {
            Icon(Icons.Default.Gavel, contentDescription = null, tint = cs.tertiary, modifier = Modifier.size(28.dp))
        },
        title = {
            Text(
                text = "إخلاء المسؤولية القانوني / Legal Disclaimer",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = cs.tertiaryContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("العربية (AR):", style = MaterialTheme.typography.labelMedium, color = cs.onTertiaryContainer)
                        Text(
                            text = "• تطبيق Sentinel AI هو أداة تحليل ومراقبة لبيانات السوق والمحتوى العام فقط، ولا يُعد نصيحة استثمارية أو توصية مالية.",
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "• التداول بالعقود الآجلة والرافعة المالية ينطوي على مخاطر عالية وقد يؤدي إلى خسارة كامل رأس المال.",
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "• التنفيذ يدوي بالكامل من قِبل المستخدم على Binance؛ التطبيق لا يفتح صفقات حقيقية تلقائياً ولا يطلب مفاتيح تداول أو سحب.",
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 12.sp
                        )
                    }
                }

                Surface(
                    color = cs.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("English (EN):", style = MaterialTheme.typography.labelMedium, color = cs.secondary)
                        Text(
                            text = "• Sentinel AI is a market & social analytics tool only and does not provide financial or investment advice.",
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "• Leveraged futures trading carries substantial risk of total capital loss.",
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "• Execution is strictly manual by the user on Binance; this app never auto-trades and never requests Binance trading API keys.",
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onAccept,
                modifier = Modifier.testTag("legal_accept_button")
            ) {
                Text(if (requireAcceptance) "أوافق وأتفهم المخاطر" else "حسناً")
            }
        },
        dismissButton = if (!requireAcceptance) {
            { TextButton(onClick = onDismiss) { Text("إغلاق") } }
        } else null
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SystemHealthBottomSheet(
    snapshot: SystemHealthSnapshot,
    retentionDays: Int,
    onRefreshHealth: () -> Unit,
    onRunCleanupNow: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = cs.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .testTag("system_health_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.MonitorHeart, contentDescription = null, tint = cs.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("حالة النظام والتشخيص", style = MaterialTheme.typography.headlineMedium)
                }
                OutlinedButton(onClick = onRefreshHealth, shape = RoundedCornerShape(10.dp)) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("تحديث", style = MaterialTheme.typography.labelMedium)
                }
            }

            // Metrics Grid
            Surface(
                color = cs.surfaceVariant,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HealthMetricRow(
                        label = "اتصال Binance API",
                        value = if (snapshot.binanceOnline) "متصل (${snapshot.binanceLatencyMs} ms)" else "غير متصل",
                        valueColor = if (snapshot.binanceOnline) cs.primary else cs.error
                    )
                    HealthMetricRow(
                        label = "حصة Gemini اليومية",
                        value = "${snapshot.geminiQuota.usedToday} / ${snapshot.geminiQuota.dailyLimit}",
                        valueColor = cs.secondary
                    )
                    HealthMetricRow(
                        label = "حجم قاعدة بيانات Room",
                        value = formatBytes(snapshot.dbSizeBytes),
                        valueColor = cs.onSurface
                    )
                    HealthMetricRow(
                        label = "الخدمة بالخلفية (Foreground)",
                        value = if (snapshot.backgroundServiceRunning) "نشطة" else "متوقفة (WorkManager 15د)",
                        valueColor = if (snapshot.backgroundServiceRunning) cs.primary else cs.onSurfaceVariant
                    )
                    HealthMetricRow(
                        label = "آخر فحص بالخلفية",
                        value = if (snapshot.lastBackgroundScanMs > 0L) formatDateTime(snapshot.lastBackgroundScanMs) else "لم يعمل بعد",
                        valueColor = cs.onSurfaceVariant
                    )
                    HealthMetricRow(
                        label = "وضع توفير البطارية",
                        value = if (snapshot.batterySaverActive) "مفعّل (فحص كل 3د)" else "عادي (كل 60ث)",
                        valueColor = if (snapshot.batterySaverActive) cs.tertiary else cs.primary
                    )
                    HealthMetricRow(
                        label = "إذن الإشعارات (POST_NOTIFICATIONS)",
                        value = if (snapshot.postNotificationsGranted) "ممنوح" else "غير ممنوح",
                        valueColor = if (snapshot.postNotificationsGranted) cs.primary else cs.error
                    )
                    HealthMetricRow(
                        label = "إصدار التطبيق",
                        value = "v${snapshot.appVersionName} (${snapshot.appVersionCode})",
                        valueColor = cs.onSurfaceVariant
                    )
                }
            }

            if (snapshot.backgroundServiceRunning && !snapshot.batteryOptimizationIgnored) {
                OutlinedButton(
                    onClick = onOpenBatterySettings,
                    border = BorderStroke(1.dp, cs.tertiary.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.BatterySaver, contentDescription = null, tint = cs.tertiary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("إعدادات استثناء البطارية في النظام (اختياري)", color = cs.tertiary, style = MaterialTheme.typography.labelMedium)
                }
            }

            OutlinedButton(
                onClick = onRunCleanupNow,
                border = BorderStroke(1.dp, cs.secondary.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("run_retention_cleanup_btn")
            ) {
                Icon(Icons.Default.CleaningServices, contentDescription = null, tint = cs.secondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "تنظيف المنشورات الأقدم من $retentionDays يوم (مع حفظ السجلات)",
                    color = cs.secondary,
                    style = MaterialTheme.typography.labelMedium
                )
            }

            HorizontalDivider(color = cs.outline.copy(alpha = 0.6f))
            Text("آخر نجاح لكل مصدر بيانات:", style = MaterialTheme.typography.titleMedium)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SourceId.entries.forEach { srcId ->
                    val st = snapshot.sourceStatuses[srcId]
                    val stateColor = when (st?.state) {
                        SourceHealthState.WORKING -> cs.primary
                        SourceHealthState.DELAYED -> cs.tertiary
                        SourceHealthState.ERROR -> cs.error
                        else -> cs.onSurfaceVariant
                    }
                    Surface(
                        color = cs.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(srcId.labelAr, style = MaterialTheme.typography.labelMedium, color = cs.onSurface)
                                Text(
                                    text = st?.message ?: "لم يُشغّل بعد",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontSize = 11.sp,
                                    color = cs.onSurfaceVariant
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = st?.state?.labelAr ?: "معطّل",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = stateColor
                                )
                                Text(
                                    text = if ((st?.lastSuccessMs ?: 0L) > 0L) {
                                        "نجاح: ${formatDateTime(st!!.lastSuccessMs)}"
                                    } else {
                                        "—"
                                    },
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 10.sp,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyBottomSheet(
    onDeleteAllData: () -> Unit,
    onOpenLegal: () -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var showConfirmDelete by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = cs.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .testTag("privacy_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.PrivacyTip, contentDescription = null, tint = cs.tertiary)
                Spacer(Modifier.width(8.dp))
                Text("الخصوصية وحماية البيانات", style = MaterialTheme.typography.headlineMedium)
            }

            Surface(
                color = cs.primaryContainer.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = cs.primary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("ما يبقى محلياً على جهازك فقط:", style = MaterialTheme.typography.labelMedium, color = cs.onPrimaryContainer)
                    }
                    Text(
                        text = "• مفاتيح المصادر (CryptoPanic / CoinGecko / Reddit / Telegram) محفوظة مشفّرة عبر EncryptedSharedPreferences ولا تغادر جهازك لـ Gemini أو لأي خادم خارجي.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "• سجل التوصيات المتحققة (TrackedCall)، الصفقات الورقية (PaperTrade)، وقائمة المراقبة، وإعدادات المخاطر تبقى محلياً فقط.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "• التطبيق لا يجمع أي بيانات شخصية (لا اسم، لا بريد، لا موقع جغرافي، ولا مفاتيح تداول Binance).",
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 12.sp
                    )
                }
            }

            Surface(
                color = cs.secondaryContainer.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, cs.secondary.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = cs.secondary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("ما يُرسل إلى Gemini (Firebase AI Logic):", style = MaterialTheme.typography.labelMedium, color = cs.onSecondaryContainer)
                    }
                    Text(
                        text = "• نصوص المنشورات العامة النظيفة بعد إزالة المكرر والمشبوه لتلخيص العملات (CoinBrief)، أو لقطات الشارت عند اختيارك تحليل صورة شارت يدوياً.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "• مؤمّن عبر Firebase App Check، ويمكنك تعطيل Gemini في أي وقت ليعمل التطبيق محلياً 100%.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 12.sp
                    )
                }
            }

            OutlinedButton(
                onClick = onOpenLegal,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Gavel, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("عرض إخلاء المسؤولية القانوني (AR / EN)")
            }

            Button(
                onClick = { showConfirmDelete = true },
                colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("delete_all_data_btn")
            ) {
                Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("حذف كل بياناتي ومفاتيحي نهائياً")
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (showConfirmDelete) {
        AlertDialog(
            onDismissRequest = { showConfirmDelete = false },
            title = { Text("تأكيد حذف كل البيانات") },
            text = {
                Text("سيتم مسح قاعدة بيانات Room بالكامل، وجميع الصفقات الورقية، وسجل التوصيات، والمفاتيح المشفّرة، وإعادة ضبط الإعدادات. هل أنت متأكد؟")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmDelete = false
                        onDeleteAllData()
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
                    modifier = Modifier.testTag("confirm_delete_all_data_btn")
                ) {
                    Text("نعم، احذف الكل")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDelete = false }) { Text("إلغاء") }
            }
        )
    }
}

@Composable
private fun HealthMetricRow(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color
) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = valueColor)
    }
}

private fun formatBytes(bytes: Long): String {
    return when {
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

private fun formatDateTime(ms: Long): String {
    return SimpleDateFormat("MM/dd HH:mm:ss", Locale.US).format(Date(ms))
}
