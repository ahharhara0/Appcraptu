package com.example.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.alerts.SentinelNotificationManager
import com.example.alerts.SharedPrefsAlertHistoryStore
import com.example.alerts.SmartAlertCoordinator
import com.example.data.local.PaperTradeEntity
import com.example.data.local.SentinelDatabase
import com.example.data.local.SentinelPreferences
import com.example.data.local.TrackedCall
import com.example.data.remote.BinanceNetworkModule
import com.example.engine.KlineCandle
import com.example.engine.RetentionCleaner
import com.example.engine.RoomRetentionPostStore
import com.example.engine.SignalVerifierEngine
import com.example.security.SecretRedactor
import java.util.concurrent.TimeUnit

class SignalVerifierWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val db = SentinelDatabase.getInstance(applicationContext)
        val trackedCallDao = db.trackedCallDao()
        val creatorDao = db.creatorDao()
        val paperTradeDao = db.paperTradeDao()
        val prefs = SentinelPreferences(applicationContext)
        val verifier = SignalVerifierEngine()

        return try {
            val nowMs = System.currentTimeMillis()
            val settings = prefs.getSettingsSnapshot()

            // 1. Verify open TrackedCalls via 1m Binance candles
            val openCalls = trackedCallDao.getOpenCalls()
            if (openCalls.isNotEmpty()) {
                val updatedCalls = verifyCallsAgainstBinance(openCalls, verifier, nowMs)
                if (updatedCalls.isNotEmpty()) {
                    trackedCallDao.updateCalls(updatedCalls)
                }
                val allCalls = trackedCallDao.getAllCallsSnapshot()
                val existingCreators = creatorDao.getAllCreatorsSnapshot().associateBy { it.handle }
                val recomputed = verifier.recomputeCreatorStats(existingCreators, allCalls)
                creatorDao.insertCreators(recomputed)
            }

            // 2. Verify open PaperTrades via 1m Binance candles & send smart alerts on fill/TP/SL/Expire
            val openTrades = paperTradeDao.getOpenTrades()
            if (openTrades.isNotEmpty()) {
                val previousById = openTrades.associateBy { it.id }
                val updatedTrades = verifyPaperTradesAgainstBinance(openTrades, verifier, nowMs)
                if (updatedTrades.isNotEmpty()) {
                    paperTradeDao.updateTrades(updatedTrades)
                    val coordinator = SmartAlertCoordinator(SharedPrefsAlertHistoryStore(applicationContext))
                    val events = updatedTrades.map { trade ->
                        val prev = previousById[trade.id]
                        if (prev != null && !prev.isFilled && trade.isFilled && trade.status == com.example.data.local.PaperTradeStatus.OPEN.name) {
                            coordinator.buildLimitFillEvent(trade, settings.watchlistSymbols, nowMs)
                        } else {
                            coordinator.buildPaperTradeEvent(trade, settings.watchlistSymbols, nowMs)
                        }
                    }
                    val decisions = coordinator.evaluateAndDispatch(events, settings, nowMs)
                    SentinelNotificationManager.dispatchDecisions(applicationContext, decisions)
                }
            }

            // 3. Auto-cleanup old social posts while strictly preserving TrackedCall & PaperTrade
            RetentionCleaner(RoomRetentionPostStore(db.socialPostDao()))
                .cleanupOldPosts(retentionDays = settings.postRetentionDays, nowMs = nowMs)

            Result.success()
        } catch (e: Exception) {
            SecretRedactor.safeLogWarn("SignalVerifierWorker", "Verification pass failed", emptyList(), e)
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "sentinel_signal_verifier_15m"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<SignalVerifierWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        suspend fun verifyCallsAgainstBinance(
            openCalls: List<TrackedCall>,
            verifier: SignalVerifierEngine,
            nowMs: Long = System.currentTimeMillis()
        ): List<TrackedCall> {
            val grouped = openCalls.groupBy { it.symbol }
            val updated = mutableListOf<TrackedCall>()

            for ((symbol, callsForSymbol) in grouped) {
                val earliestPosted = callsForSymbol.minOf { it.postedAt }
                val latestEnd = minOf(nowMs, callsForSymbol.maxOf { it.expiresAt })
                val candles = fetch1mCandlesPaginated(
                    symbol = symbol,
                    startTimeMs = earliestPosted,
                    endTimeMs = latestEnd,
                    verifier = verifier
                )

                for (call in callsForSymbol) {
                    val evaluated = verifier.evaluate(call, candles, nowMs)
                    if (evaluated != call) {
                        updated.add(evaluated)
                    }
                }
            }
            return updated
        }

        suspend fun verifyPaperTradesAgainstBinance(
            openTrades: List<PaperTradeEntity>,
            verifier: SignalVerifierEngine,
            nowMs: Long = System.currentTimeMillis()
        ): List<PaperTradeEntity> {
            val grouped = openTrades.groupBy { it.symbol }
            val updated = mutableListOf<PaperTradeEntity>()

            for ((symbol, tradesForSymbol) in grouped) {
                val earliestOpened = tradesForSymbol.minOf { it.openedAtMs }
                val latestEnd = minOf(nowMs, tradesForSymbol.maxOf { it.expiresAtMs })
                val candles = fetch1mCandlesPaginated(
                    symbol = symbol,
                    startTimeMs = earliestOpened,
                    endTimeMs = latestEnd,
                    verifier = verifier
                )

                for (trade in tradesForSymbol) {
                    val evaluated = verifier.evaluatePaperTrade(trade, candles, nowMs)
                    if (evaluated != trade) {
                        updated.add(evaluated)
                    }
                }
            }
            return updated
        }

        private suspend fun fetch1mCandlesPaginated(
            symbol: String,
            startTimeMs: Long,
            endTimeMs: Long,
            verifier: SignalVerifierEngine
        ): List<KlineCandle> {
            val allCandles = mutableListOf<KlineCandle>()
            var cursor = startTimeMs
            var pages = 0

            while (cursor < endTimeMs && pages < 2) {
                val rawRows = runCatching {
                    com.example.data.remote.BinanceRateLimiter.shared.execute(estimatedWeight = 2) {
                        BinanceNetworkModule.futuresApi.getKlines(
                            symbol = symbol,
                            interval = "1m",
                            limit = 1000,
                            startTime = cursor,
                            endTime = endTimeMs
                        )
                    }
                }.recoverCatching {
                    BinanceNetworkModule.mirrorApi.getSpotKlines(
                        symbol = symbol,
                        interval = "1m",
                        limit = 1000,
                        startTime = cursor,
                        endTime = endTimeMs
                    )
                }.getOrNull() ?: break

                if (rawRows.isEmpty()) break
                val parsed = verifier.parseBinanceKlines(rawRows)
                if (parsed.isEmpty()) break
                allCandles.addAll(parsed)

                val lastClose = parsed.last().closeTimeMs
                if (lastClose <= cursor || parsed.size < 1000) break
                cursor = lastClose + 1L
                pages++
            }
            return allCandles
        }
    }
}
