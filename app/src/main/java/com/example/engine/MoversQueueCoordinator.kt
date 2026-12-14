package com.example.engine

import com.example.data.local.MoverResultEntity
import com.example.data.local.ScanRunEntity
import com.example.domain.model.MoverStatus
import com.example.domain.model.ScanRunStatus
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * Pure persistence abstraction for resumable Movers Scan queue execution,
 * allowing unit tests to verify resume-after-interruption & 10-minute skip cache on JVM.
 */
interface MoversQueueStore {
    suspend fun getActiveRunningRun(): ScanRunEntity?
    suspend fun getResultsForRun(runId: String): List<MoverResultEntity>
    suspend fun resetAnalyzingToQueued(runId: String)
    suspend fun getRecentFinishedForSymbol(symbol: String, cutoffMs: Long): MoverResultEntity?
    suspend fun upsertResult(result: MoverResultEntity)
    suspend fun updateRunProgress(
        runId: String,
        status: String,
        finishedAtMs: Long?,
        analyzedCount: Int,
        acceptedCount: Int
    )
}

class MoversQueueCoordinator(
    private val store: MoversQueueStore,
    private val maxConcurrency: Int = 2,
    private val skipRecentWindowMs: Long = TEN_MINUTES_MS,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    suspend fun processRunQueue(
        runId: String,
        analyzer: suspend (MoverResultEntity) -> MoverResultEntity
    ): ScanRunEntity {
        store.resetAnalyzingToQueued(runId)
        val initialAll = store.getResultsForRun(runId)
        val total = initialAll.size
        val queued = initialAll.filter { it.status == MoverStatus.QUEUED.name }
            .sortedByDescending { it.quoteVolume24hUsdt }

        val progressMutex = Mutex()
        val semaphore = Semaphore(maxConcurrency.coerceIn(1, 2))

        suspend fun syncRunProgress(finalStatus: ScanRunStatus? = null) {
            progressMutex.withLock {
                val all = store.getResultsForRun(runId)
                val analyzed = all.count {
                    it.status == MoverStatus.DONE.name ||
                        it.status == MoverStatus.REJECTED.name ||
                        it.status == MoverStatus.ERROR.name
                }
                val accepted = all.count { it.status == MoverStatus.DONE.name }
                val effectiveStatus = finalStatus ?: ScanRunStatus.RUNNING
                val finishedAt = if (finalStatus != null && finalStatus != ScanRunStatus.RUNNING) clock() else null
                store.updateRunProgress(
                    runId = runId,
                    status = effectiveStatus.name,
                    finishedAtMs = finishedAt,
                    analyzedCount = analyzed,
                    acceptedCount = accepted
                )
            }
        }

        coroutineScope {
            for (item in queued) {
                launch {
                    semaphore.withPermit {
                        val now = clock()
                        val recent = store.getRecentFinishedForSymbol(item.symbol, now - skipRecentWindowMs)
                        if (recent != null && recent.runId != runId && recent.detailJson != null) {
                            store.upsertResult(
                                item.copy(
                                    status = recent.status,
                                    classification = recent.classification,
                                    setupSide = recent.setupSide,
                                    qualityScore = recent.qualityScore,
                                    rejectionReason = recent.rejectionReason,
                                    detailJson = recent.detailJson,
                                    updatedAtMs = recent.updatedAtMs
                                )
                            )
                            syncRunProgress()
                            return@withPermit
                        }

                        store.upsertResult(item.copy(status = MoverStatus.ANALYZING.name, updatedAtMs = clock()))
                        val finished = try {
                            analyzer(item)
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            store.upsertResult(item.copy(status = MoverStatus.QUEUED.name, updatedAtMs = clock()))
                            throw ce
                        } catch (e: Exception) {
                            item.copy(
                                status = MoverStatus.ERROR.name,
                                rejectionReason = e.message ?: "خطأ في التحليل",
                                updatedAtMs = clock()
                            )
                        }
                        store.upsertResult(finished)
                        syncRunProgress()
                    }
                }
            }
        }

        val finalRows = store.getResultsForRun(runId)
        val analyzed = finalRows.count {
            it.status == MoverStatus.DONE.name ||
                it.status == MoverStatus.REJECTED.name ||
                it.status == MoverStatus.ERROR.name
        }
        val accepted = finalRows.count { it.status == MoverStatus.DONE.name }
        val finishedAt = clock()
        store.updateRunProgress(
            runId = runId,
            status = ScanRunStatus.COMPLETED.name,
            finishedAtMs = finishedAt,
            analyzedCount = analyzed,
            acceptedCount = accepted
        )
        return ScanRunEntity(
            id = runId,
            startedAtMs = 0L,
            finishedAtMs = finishedAt,
            totalCandidates = total,
            analyzedCount = analyzed,
            acceptedCount = accepted,
            status = ScanRunStatus.COMPLETED.name
        )
    }

    companion object {
        const val TEN_MINUTES_MS = 10L * 60L * 1000L
    }
}
