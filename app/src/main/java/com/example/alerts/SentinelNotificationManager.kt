package com.example.alerts

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.domain.model.AlertCategory
import com.example.domain.model.AlertDeliveryDecision

object SentinelNotificationManager {

    const val CHANNEL_FOREGROUND_MONITOR = "channel_foreground_monitor"
    const val FOREGROUND_NOTIFICATION_ID = 4101
    const val EXTRA_OPEN_SYMBOL = "extra_open_symbol"
    const val EXTRA_OPEN_CATEGORY = "extra_open_category"

    fun ensureChannelsCreated(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val channels = listOf(
            NotificationChannel(
                AlertCategory.STRONG_OPPORTUNITY.channelId,
                AlertCategory.STRONG_OPPORTUNITY.labelAr,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "تنبيهات الفرص القوية ذات الثقة العالية وغير المرفوضة أمنياً"
            },
            NotificationChannel(
                AlertCategory.SUDDEN_MOMENTUM.channelId,
                AlertCategory.SUDDEN_MOMENTUM.labelAr,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "تنبيهات القفزات المفاجئة في ترتيب الماسح مع تأكيد سوقي"
            },
            NotificationChannel(
                AlertCategory.WATCHLIST_SUSPICION.channelId,
                AlertCategory.WATCHLIST_SUSPICION.labelAr,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "تحذيرات الحملات المنسقة على عملات قائمة المراقبة"
            },
            NotificationChannel(
                AlertCategory.PAPER_TRADE_UPDATE.channelId,
                AlertCategory.PAPER_TRADE_UPDATE.labelAr,
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "تحديثات الصفقات الورقية عند الفتح أو تحقق الهدف أو ضرب الوقف"
            },
            NotificationChannel(
                AlertCategory.MOVERS_SCAN_COMPLETE.channelId,
                AlertCategory.MOVERS_SCAN_COMPLETE.labelAr,
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "إشعار اكتمال مسح المتحركين وعدد الصفقات المقبولة"
            },
            NotificationChannel(
                AlertCategory.LIMIT_ENTRY_FILLED.channelId,
                AlertCategory.LIMIT_ENTRY_FILLED.labelAr,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "تنبيه عند تفعيل أمر الحد Limit أو إلغائه قبل الدخول"
            },
            NotificationChannel(
                AlertCategory.LIQUIDITY_SWEEP_SNIPER.channelId,
                AlertCategory.LIQUIDITY_SWEEP_SNIPER.labelAr,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "تنبيهات قناص الفرص اللحظي (Stop Hunt / VWAP / حيتان)"
            },
            NotificationChannel(
                CHANNEL_FOREGROUND_MONITOR,
                "المراقبة الدائمة بالخلفية",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "إشعار دائم يوضح حالة المراقبة ووقت آخر فحص"
                setShowBadge(false)
            }
        )
        manager.createNotificationChannels(channels)
    }

    fun hasPostNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun buildForegroundMonitorNotification(
        context: Context,
        statusLine: String,
        lastScanLabel: String,
        stopIntent: PendingIntent
    ): Notification {
        ensureChannelsCreated(context)
        val openIntent = PendingIntent.getActivity(
            context,
            100,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_FOREGROUND_MONITOR)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Sentinel AI — مراقبة السوق نشطة")
            .setContentText("$statusLine • $lastScanLabel")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$statusLine\n$lastScanLabel"))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "إيقاف المراقبة", stopIntent)
            .build()
    }

    fun dispatchDecisions(
        context: Context,
        decisions: List<AlertDeliveryDecision>
    ) {
        if (decisions.isEmpty()) return
        if (!hasPostNotificationPermission(context)) return
        ensureChannelsCreated(context)

        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return

        decisions.forEachIndexed { idx, decision ->
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_SYMBOL, decision.primarySymbol)
                putExtra(EXTRA_OPEN_CATEGORY, decision.category.name)
            }
            val requestCode = (decision.category.ordinal * 1000) +
                (decision.primarySymbol.hashCode() and 0x3FF) + idx
            val pendingIntent = PendingIntent.getActivity(
                context,
                requestCode,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, decision.category.channelId)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(decision.title)
                .setContentText(decision.body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(decision.body))
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setPriority(
                    if (decision.isWatchlistPriority || decision.category != AlertCategory.PAPER_TRADE_UPDATE) {
                        NotificationCompat.PRIORITY_HIGH
                    } else {
                        NotificationCompat.PRIORITY_DEFAULT
                    }
                )
                .build()

            val notifId = (decision.category.ordinal * 10_000) +
                ((decision.primarySymbol.hashCode() and 0x1FFF) + idx)
            runCatching { nm.notify(notifId, notification) }
        }
    }
}
