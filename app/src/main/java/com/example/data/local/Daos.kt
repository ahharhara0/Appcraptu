package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SocialPostDao {
    @Query("SELECT * FROM social_posts ORDER BY createdAtMs DESC")
    fun observeAllPosts(): Flow<List<SocialPostEntity>>

    @Query("SELECT * FROM social_posts WHERE createdAtMs >= :sinceMs ORDER BY createdAtMs DESC")
    suspend fun getPostsSince(sinceMs: Long): List<SocialPostEntity>

    @Query("SELECT * FROM social_posts WHERE extractedSymbol = :symbol ORDER BY createdAtMs DESC LIMIT 50")
    suspend fun getPostsBySymbol(symbol: String): List<SocialPostEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPosts(posts: List<SocialPostEntity>)

    @Query("SELECT COUNT(*) FROM social_posts")
    suspend fun getPostsCount(): Int

    @Query("DELETE FROM social_posts WHERE createdAtMs < :cutoffMs")
    suspend fun deletePostsOlderThan(cutoffMs: Long): Int

    @Query("DELETE FROM social_posts")
    suspend fun clearAll()
}

@Dao
interface TradeSignalDao {
    @Query("SELECT * FROM trade_signals ORDER BY createdAtMs DESC")
    fun observeAllSignals(): Flow<List<TradeSignalEntity>>

    @Query("SELECT * FROM trade_signals WHERE symbol = :symbol ORDER BY createdAtMs DESC LIMIT 1")
    suspend fun getLatestSignalForSymbol(symbol: String): TradeSignalEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSignal(signal: TradeSignalEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSignals(signals: List<TradeSignalEntity>)

    @Query("UPDATE trade_signals SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query("UPDATE trade_signals SET deepSummary = :summary WHERE id = :id")
    suspend fun updateDeepSummary(id: String, summary: String)

    @Query("DELETE FROM trade_signals")
    suspend fun clearAll()
}

@Dao
interface TrackedCallDao {
    @Query("SELECT * FROM TrackedCall ORDER BY postedAt DESC")
    fun observeAllCalls(): Flow<List<TrackedCall>>

    @Query("SELECT * FROM TrackedCall ORDER BY postedAt DESC")
    suspend fun getAllCallsSnapshot(): List<TrackedCall>

    @Query("SELECT * FROM TrackedCall ORDER BY postedAt DESC LIMIT :limit OFFSET :offset")
    suspend fun getCallsPage(limit: Int, offset: Int): List<TrackedCall>

    @Query("SELECT COUNT(*) FROM TrackedCall")
    suspend fun getCallsCount(): Int

    @Query("SELECT * FROM TrackedCall WHERE status = 'OPEN' ORDER BY postedAt ASC")
    suspend fun getOpenCalls(): List<TrackedCall>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCallsIgnore(calls: List<TrackedCall>)

    @Update
    suspend fun updateCalls(calls: List<TrackedCall>)

    @Query("DELETE FROM TrackedCall")
    suspend fun clearAll()
}

@Dao
interface CreatorDao {
    @Query("SELECT * FROM creator_profiles ORDER BY ((correctCalls + 2.0) / (correctCalls + wrongCalls + 4.0)) DESC, totalCalls DESC")
    fun observeCreators(): Flow<List<CreatorEntity>>

    @Query("SELECT * FROM creator_profiles")
    suspend fun getAllCreatorsSnapshot(): List<CreatorEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCreators(creators: List<CreatorEntity>)

    @Query("DELETE FROM creator_profiles")
    suspend fun clearAll()
}

@Dao
interface SuspicionEventDao {
    @Query("SELECT * FROM SuspicionEvent ORDER BY detectedAtMs DESC")
    fun observeAllEvents(): Flow<List<SuspicionEvent>>

    @Query("SELECT * FROM SuspicionEvent ORDER BY detectedAtMs DESC LIMIT :limit OFFSET :offset")
    suspend fun getEventsPage(limit: Int, offset: Int): List<SuspicionEvent>

    @Query("SELECT COUNT(*) FROM SuspicionEvent")
    suspend fun getEventsCount(): Int

    @Query("SELECT * FROM SuspicionEvent WHERE symbol = :symbol ORDER BY detectedAtMs DESC LIMIT 1")
    suspend fun getLatestForSymbol(symbol: String): SuspicionEvent?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvents(events: List<SuspicionEvent>)

    @Query("DELETE FROM SuspicionEvent")
    suspend fun clearAll()
}

@Dao
interface PaperTradeDao {
    @Query("SELECT * FROM PaperTrade ORDER BY openedAtMs DESC")
    fun observeAllTrades(): Flow<List<PaperTradeEntity>>

    @Query("SELECT * FROM PaperTrade WHERE status = 'OPEN' ORDER BY openedAtMs ASC")
    suspend fun getOpenTrades(): List<PaperTradeEntity>

    @Query("SELECT * FROM PaperTrade ORDER BY openedAtMs DESC LIMIT :limit OFFSET :offset")
    suspend fun getTradesPage(limit: Int, offset: Int): List<PaperTradeEntity>

    @Query("SELECT COUNT(*) FROM PaperTrade")
    suspend fun getTradesCount(): Int

    @Query("SELECT * FROM PaperTrade WHERE id = :id LIMIT 1")
    suspend fun getTradeById(id: String): PaperTradeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrade(trade: PaperTradeEntity)

    @Update
    suspend fun updateTrades(trades: List<PaperTradeEntity>)

    @Query("DELETE FROM PaperTrade")
    suspend fun clearAll()
}

@Dao
interface ScanRunDao {
    @Query("SELECT * FROM ScanRun ORDER BY startedAtMs DESC LIMIT 1")
    fun observeLatestRun(): Flow<ScanRunEntity?>

    @Query("SELECT * FROM ScanRun ORDER BY startedAtMs DESC LIMIT 1")
    suspend fun getLatestRunSnapshot(): ScanRunEntity?

    @Query("SELECT * FROM ScanRun WHERE status = 'RUNNING' ORDER BY startedAtMs DESC LIMIT 1")
    suspend fun getActiveRunningRun(): ScanRunEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRun(run: ScanRunEntity)

    @Query("UPDATE ScanRun SET status = :status, finishedAtMs = :finishedAtMs, analyzedCount = :analyzedCount, acceptedCount = :acceptedCount WHERE id = :runId")
    suspend fun updateProgress(
        runId: String,
        status: String,
        finishedAtMs: Long?,
        analyzedCount: Int,
        acceptedCount: Int
    )

    @Query("DELETE FROM ScanRun")
    suspend fun clearAll()
}

@Dao
interface MoverResultDao {
    @Query("SELECT * FROM MoverResult WHERE runId = :runId ORDER BY qualityScore DESC, absMove24hPct DESC")
    fun observeResultsForRun(runId: String): Flow<List<MoverResultEntity>>

    @Query("SELECT * FROM MoverResult WHERE runId = :runId")
    suspend fun getResultsForRun(runId: String): List<MoverResultEntity>

    @Query("SELECT * FROM MoverResult WHERE runId = :runId AND status = 'QUEUED' ORDER BY quoteVolume24hUsdt DESC")
    suspend fun getQueuedForRun(runId: String): List<MoverResultEntity>

    @Query("UPDATE MoverResult SET status = 'QUEUED' WHERE runId = :runId AND status = 'ANALYZING'")
    suspend fun resetAnalyzingToQueued(runId: String)

    @Query("SELECT * FROM MoverResult WHERE symbol = :symbol AND status IN ('DONE', 'REJECTED') ORDER BY updatedAtMs DESC LIMIT 1")
    suspend fun getLatestFinishedForSymbol(symbol: String): MoverResultEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertResults(results: List<MoverResultEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertResult(result: MoverResultEntity)

    @Query("DELETE FROM MoverResult WHERE runId != :keepRunId AND updatedAtMs < :cutoffMs")
    suspend fun pruneOldRuns(keepRunId: String, cutoffMs: Long)

    @Query("DELETE FROM MoverResult")
    suspend fun clearAll()
}

@Dao
interface DailyCandleCacheDao {
    @Query("SELECT * FROM DailyCandleCache WHERE symbol = :symbol LIMIT 1")
    suspend fun getCache(symbol: String): DailyCandleCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putCache(cache: DailyCandleCacheEntity)

    @Query("DELETE FROM DailyCandleCache")
    suspend fun clearAll()
}

