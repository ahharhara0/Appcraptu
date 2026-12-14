package com.example.engine

import android.content.Context
import com.example.data.local.SocialPostDao

interface RetentionPostStore {
    suspend fun deletePostsOlderThan(cutoffMs: Long): Int
}

class RoomRetentionPostStore(
    private val socialPostDao: SocialPostDao
) : RetentionPostStore {
    override suspend fun deletePostsOlderThan(cutoffMs: Long): Int {
        return socialPostDao.deletePostsOlderThan(cutoffMs)
    }
}

/**
 * Deletes old raw social posts older than the configured retention period (default 14 days),
 * while strictly leaving TrackedCall and PaperTrade audit records untouched.
 */
class RetentionCleaner(
    private val postStore: RetentionPostStore
) {
    suspend fun cleanupOldPosts(
        retentionDays: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        val safeDays = retentionDays.coerceIn(1, 365)
        val cutoffMs = nowMs - safeDays.toLong() * DAY_MS
        return postStore.deletePostsOlderThan(cutoffMs)
    }

    companion object {
        const val DAY_MS = 24L * 60L * 60L * 1000L
    }
}

object SentinelDatabaseSizeHelper {
    fun computeDbSizeBytes(context: Context, dbName: String = "sentinel_ai_db"): Long {
        val dbFile = context.getDatabasePath(dbName)
        val walFile = context.getDatabasePath("$dbName-wal")
        val shmFile = context.getDatabasePath("$dbName-shm")
        var total = 0L
        if (dbFile.exists()) total += dbFile.length()
        if (walFile.exists()) total += walFile.length()
        if (shmFile.exists()) total += shmFile.length()
        return total
    }
}
