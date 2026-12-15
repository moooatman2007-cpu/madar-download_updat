package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.local.entity.OutboxEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface OutboxDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOperation(op: OutboxEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOperations(ops: List<OutboxEntity>)

    @Update
    suspend fun updateOperation(op: OutboxEntity)

    @Query("SELECT * FROM outbox_operations WHERE id = :id LIMIT 1")
    suspend fun getOperationById(id: String): OutboxEntity?

    @Query("DELETE FROM outbox_operations WHERE id = :id AND teacherId = :teacherId AND createdAt = :createdAt AND status != 'SYNCED'")
    suspend fun deleteUnfinishedOperation(id: String, teacherId: String, createdAt: Long): Int

    @Query("SELECT * FROM outbox_operations WHERE teacherId = :teacherId AND status = 'PENDING' ORDER BY createdAt ASC")
    suspend fun getPendingOperationsForTeacher(teacherId: String): List<OutboxEntity>

    @Query("UPDATE outbox_operations SET status = 'PENDING', lastError = 'Recovered after interrupted sync' WHERE teacherId = :teacherId AND status = 'SYNCING'")
    suspend fun recoverInterruptedOperationsForTeacher(teacherId: String): Int

    @Query("UPDATE outbox_operations SET status = 'SYNCING' WHERE id = :id AND teacherId = :teacherId AND status IN ('PENDING', 'FAILED')")
    suspend fun claimOperation(id: String, teacherId: String): Int

    @Query("UPDATE outbox_operations SET status = 'SYNCED', lastError = NULL WHERE id = :id AND teacherId = :teacherId AND createdAt = :createdAt AND status = 'SYNCING'")
    suspend fun markOperationSynced(id: String, teacherId: String, createdAt: Long): Int

    @Query("UPDATE outbox_operations SET status = :status, retryCount = :retryCount, lastError = :lastError WHERE id = :id AND teacherId = :teacherId AND createdAt = :createdAt AND status = 'SYNCING'")
    suspend fun markOperationFailed(
        id: String,
        teacherId: String,
        createdAt: Long,
        status: String,
        retryCount: Int,
        lastError: String
    ): Int

    // Include interrupted SYNCING rows so reconciliation can enqueue the recovery worker.
    @Query("SELECT * FROM outbox_operations WHERE teacherId = :teacherId AND status IN ('PENDING', 'FAILED', 'SYNCING') ORDER BY createdAt ASC")
    suspend fun getUnsyncedOperationsForTeacher(teacherId: String): List<OutboxEntity>

    // Include interrupted claims so app startup can enqueue a worker that recovers them.
    @Query("SELECT DISTINCT teacherId FROM outbox_operations WHERE status IN ('PENDING', 'FAILED', 'SYNCING')")
    suspend fun getTeachersWithUnsyncedOperations(): List<String>

    @Query("DELETE FROM outbox_operations WHERE teacherId = :teacherId AND status = 'SYNCED'")
    suspend fun purgeSyncedOperations(teacherId: String)

    @Query("SELECT COUNT(*) FROM outbox_operations WHERE teacherId = :teacherId AND status IN ('PENDING', 'SYNCING')")
    fun observePendingCount(teacherId: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM outbox_operations WHERE teacherId = :teacherId AND status = 'FAILED'")
    fun observeFailedCount(teacherId: String): Flow<Int>

    @Query("SELECT * FROM outbox_operations WHERE teacherId = :teacherId AND status IN ('PENDING', 'FAILED', 'SYNCING') ORDER BY CASE WHEN status = 'FAILED' THEN 0 WHEN status = 'SYNCING' THEN 1 ELSE 2 END, createdAt DESC")
    fun observeUnsyncedOperationsForTeacher(teacherId: String): Flow<List<OutboxEntity>>

    @Query("SELECT * FROM outbox_operations WHERE teacherId = :teacherId AND status = 'FAILED' ORDER BY createdAt DESC")
    fun observeFailedOperationsForTeacher(teacherId: String): Flow<List<OutboxEntity>>

    /**
     * Manually schedules a specific FAILED operation belonging to the active teacher for retry.
     * Preserves original id, entityId, payload, and createdAt for idempotency.
     * Never deletes the operation or marks it SYNCED.
     */
    @Query(
        """
        UPDATE outbox_operations
        SET status = 'PENDING', retryCount = 0
        WHERE id = :id AND teacherId = :teacherId AND status = 'FAILED'
        """
    )
    suspend fun retryFailedOperationForTeacher(id: String, teacherId: String): Int
}
