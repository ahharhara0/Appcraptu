package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SocialPostEntity::class,
        TradeSignalEntity::class,
        TrackedCall::class,
        CreatorEntity::class,
        SuspicionEvent::class,
        PaperTradeEntity::class,
        ScanRunEntity::class,
        MoverResultEntity::class,
        DailyCandleCacheEntity::class
    ],
    version = 10,
    exportSchema = false
)
abstract class SentinelDatabase : RoomDatabase() {
    abstract fun socialPostDao(): SocialPostDao
    abstract fun tradeSignalDao(): TradeSignalDao
    abstract fun trackedCallDao(): TrackedCallDao
    abstract fun creatorDao(): CreatorDao
    abstract fun suspicionEventDao(): SuspicionEventDao
    abstract fun paperTradeDao(): PaperTradeDao
    abstract fun scanRunDao(): ScanRunDao
    abstract fun moverResultDao(): MoverResultDao
    abstract fun dailyCandleCacheDao(): DailyCandleCacheDao

    companion object {
        @Volatile
        private var INSTANCE: SentinelDatabase? = null

        fun getInstance(context: Context): SentinelDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SentinelDatabase::class.java,
                    "sentinel_ai_db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
