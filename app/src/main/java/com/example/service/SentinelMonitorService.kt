package com.example.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.alerts.SentinelNotificationManager
import com.example.alerts.SharedPrefsAlertHistoryStore
import com.example.alerts.SmartAlertCoordinator
import com.example.data.ai.GeminiAnalyst
import com.example.data.ai.GeminiQuotaGate
import com.example.data.ai.LocalAnalyst
import com.example.data.ai.ResilientAiAnalystService
import com.example.data.local.SecureSecretsStore
import com.example.data.local.SentinelDatabase
import com.example.data.local.SentinelPreferences
import com.example.data.repository.SentinelRepository
import com.example.security.SecretRedactor
import com.example.worker.SignalVerifierWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Optional Foreground Service (dataSync) for live 60-second market & social scanning.
 * Respects Battery Saver mode (reduces frequency to 3 minutes & skips heavy sources)
 * and Android Doze constraints.
 */
class SentinelMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            serviceScope.launch {
                runCatching {
                    SentinelPreferences(applicationContext).updateSettings {
                        it.copy(backgroundServiceEnabled = false)
                    }
                }
                SignalVerifierWorker.schedule(applicationContext)
                stopSelf()
            }
            return START_NOT_STICKY
        }

        SentinelNotificationManager.ensureChannelsCreated(applicationContext)
        val notification = SentinelNotificationManager.buildForegroundMonitorNotification(
            context = applicationContext,
            statusLine = "جاري تهيئة الفحص الخلفي...",
            lastScanLabel = "آخر فحص: قيد الانتظار",
            stopIntent = buildStopPendingIntent()
        )
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            SentinelNotificationManager.FOREGROUND_NOTIFICATION_ID,
            notification,
            fgType
        )
        _isRunning.value = true

        if (monitorJob?.isActive != true) {
            startMonitorLoop()
        }
        return START_STICKY
    }

    private fun startMonitorLoop() {
        val db = SentinelDatabase.getInstance(applicationContext)
        val prefs = SentinelPreferences(applicationContext)
        val secretsStore = SecureSecretsStore(applicationContext)
        val aiService = ResilientAiAnalystService(
            geminiAnalyst = GeminiAnalyst(),
            localAnalyst = LocalAnalyst(),
            quotaGate = object : GeminiQuotaGate {
                override suspend fun tryConsumeQuota(nowMs: Long): Boolean =
                    prefs.tryConsumeGeminiQuota(nowMs)
            }
        )
        val alertCoordinator = SmartAlertCoordinator(SharedPrefsAlertHistoryStore(applicationContext))
        val repository = SentinelRepository(
            postDao = db.socialPostDao(),
            signalDao = db.tradeSignalDao(),
            trackedCallDao = db.trackedCallDao(),
            creatorDao = db.creatorDao(),
            suspicionEventDao = db.suspicionEventDao(),
            paperTradeDao = db.paperTradeDao(),
            preferences = prefs,
            secretsStore = secretsStore,
            aiAnalyst = aiService,
            alertCoordinator = alertCoordinator
        )

        monitorJob = serviceScope.launch {
            while (isActive) {
                val settings = runCatching { prefs.getSettingsSnapshot() }.getOrNull()
                if (settings == null || !settings.backgroundServiceEnabled) {
                    stopSelf()
                    break
                }

                val powerManager = getSystemService(PowerManager::class.java)
                val systemPowerSave = powerManager?.isPowerSaveMode == true
                val batterySaverActive = settings.batterySaverMode || systemPowerSave
                val intervalMs = if (batterySaverActive) BATTERY_SAVER_INTERVAL_MS else NORMAL_INTERVAL_MS

                var scanCount = 0
                try {
                    val decisions = repository.runBackgroundMonitorCycle(
                        batterySaverActive = batterySaverActive
                    )
                    scanCount = decisions.size
                    SentinelNotificationManager.dispatchDecisions(applicationContext, decisions)
                    prefs.setLastBackgroundScanMs(System.currentTimeMillis())
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    SecretRedactor.safeLogWarn(
                        "SentinelMonitorService",
                        "Background monitor cycle failed",
                        secretsStore.getAllNonBlankSecrets(),
                        e
                    )
                }

                val statusText = if (batterySaverActive) {
                    "وضع توفير البطارية (كل 3د • مصادر خفيفة)"
                } else {
                    "فحص نشط كل 60 ثانية"
                }
                val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
                val lastScanText = if (scanCount > 0) {
                    "آخر فحص: $timeFmt (تم إرسال $scanCount تنبيه)"
                } else {
                    "آخر فحص: $timeFmt"
                }

                val updatedNotif = SentinelNotificationManager.buildForegroundMonitorNotification(
                    context = applicationContext,
                    statusLine = statusText,
                    lastScanLabel = lastScanText,
                    stopIntent = buildStopPendingIntent()
                )
                val nm = getSystemService(NotificationManager::class.java)
                runCatching {
                    nm?.notify(SentinelNotificationManager.FOREGROUND_NOTIFICATION_ID, updatedNotif)
                }

                delay(intervalMs)
            }
        }
    }

    private fun buildStopPendingIntent(): PendingIntent {
        val stopIntent = Intent(applicationContext, SentinelMonitorService::class.java).apply {
            action = ACTION_STOP
        }
        return PendingIntent.getService(
            applicationContext,
            202,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    override fun onDestroy() {
        _isRunning.value = false
        monitorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.example.action.STOP_SENTINEL_MONITOR"
        private const val NORMAL_INTERVAL_MS = 60_000L
        private const val BATTERY_SAVER_INTERVAL_MS = 180_000L

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun startOrStop(context: Context, enable: Boolean) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, SentinelMonitorService::class.java)
            if (enable) {
                ContextCompat.startForegroundService(appCtx, intent)
            } else {
                appCtx.stopService(intent)
                SignalVerifierWorker.schedule(appCtx)
            }
        }
    }
}
