package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.alerts.SentinelNotificationManager
import com.example.data.local.SentinelPreferences
import com.example.security.SecretRedactor
import com.example.worker.SignalVerifierWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Restarts SentinelMonitorService on device boot if the user had background monitoring enabled,
 * and always re-schedules the 15-minute WorkManager verification job.
 */
class SentinelBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val pendingResult = goAsync()
        val appCtx = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                SignalVerifierWorker.schedule(appCtx)
                val settings = SentinelPreferences(appCtx).getSettingsSnapshot()
                if (settings.backgroundServiceEnabled &&
                    SentinelNotificationManager.hasPostNotificationPermission(appCtx)
                ) {
                    SentinelMonitorService.startOrStop(appCtx, true)
                }
            } catch (e: Exception) {
                SecretRedactor.safeLogWarn("SentinelBootReceiver", "Boot restart check failed", emptyList(), e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
