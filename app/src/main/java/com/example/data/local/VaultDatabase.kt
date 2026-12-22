package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface SignalDao {
    @Query("SELECT * FROM signal_history ORDER BY timestampMs DESC LIMIT 200")
    fun observeSignals(): Flow<List<SignalEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(signal: SignalEntity): Long

    @Query("UPDATE signal_history SET status = :status, realizedR = :realizedR WHERE idempotencyKey = :key")
    suspend fun updateOutcome(key: String, status: String, realizedR: Double?)

    @Query("SELECT * FROM signal_history WHERE idempotencyKey = :key LIMIT 1")
    suspend fun findByKey(key: String): SignalEntity?

    @Query("SELECT * FROM signal_history WHERE status IN ('ACTIVE', 'EXECUTED') ORDER BY timestampMs ASC")
    suspend fun getOpenSignals(): List<SignalEntity>

    @Query("SELECT * FROM signal_history ORDER BY timestampMs DESC")
    suspend fun getAllSignalsOnce(): List<SignalEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIfAbsent(signals: List<SignalEntity>)
}

@Dao
interface SessionSnapshotDao {
    @Query("SELECT * FROM session_snapshots ORDER BY barTimestampMs ASC")
    suspend fun getAllAscending(): List<SessionSnapshotEntity>

    @Query("SELECT COUNT(*) FROM session_snapshots")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<SessionSnapshotEntity>)

    // Retain at least 600 M15 bars (~120+ active sessions equivalent) for rolling P50/P80/P95
    @Query("DELETE FROM session_snapshots WHERE barTimestampMs NOT IN (SELECT barTimestampMs FROM session_snapshots ORDER BY barTimestampMs DESC LIMIT 1200)")
    suspend fun pruneOldest()
}

@Dao
interface AuditLogDao {
    @Query("SELECT * FROM audit_logs ORDER BY timestampMs DESC LIMIT 150")
    fun observeLogs(): Flow<List<AuditLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: AuditLogEntity)

    @Query("DELETE FROM audit_logs WHERE id NOT IN (SELECT id FROM audit_logs ORDER BY timestampMs DESC LIMIT 400)")
    suspend fun pruneOldest()
}

@Database(
    entities = [SignalEntity::class, SessionSnapshotEntity::class, AuditLogEntity::class],
    version = 1,
    exportSchema = false
)
abstract class VaultDatabase : RoomDatabase() {
    abstract fun signalDao(): SignalDao
    abstract fun sessionSnapshotDao(): SessionSnapshotDao
    abstract fun auditLogDao(): AuditLogDao

    companion object {
        @Volatile
        private var INSTANCE: VaultDatabase? = null

        fun getInstance(context: Context): VaultDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VaultDatabase::class.java,
                    "zuhri_vault_v3.db"
                ).fallbackToDestructiveMigration(true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
