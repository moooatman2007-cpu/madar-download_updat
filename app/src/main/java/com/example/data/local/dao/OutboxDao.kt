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

    @Query("SELECT * FROM outbox_operations WHERE teacherId = :teacherId AND status = 'PENDING' ORDER BY createdAt ASC")
    suspend fun getPendingOperationsForTeacher(teacherId: String): List<OutboxEntity>

    @Query("SELECT * FROM outbox_operations WHERE teacherId = :teacherId AND status IN ('PENDING', 'FAILED') ORDER BY createdAt ASC")
    suspend fun getUnsyncedOperationsForTeacher(teacherId: String): List<OutboxEntity>

    @Query("SELECT DISTINCT teacherId FROM outbox_operations WHERE status IN ('PENDING', 'FAILED')")
    suspend fun getTeachersWithUnsyncedOperations(): List<String>

    @Query("DELETE FROM outbox_operations WHERE teacherId = :teacherId AND status = 'SYNCED'")
    suspend fun purgeSyncedOperations(teacherId: String)

    @Query("SELECT COUNT(*) FROM outbox_operations WHERE status = 'PENDING'")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM outbox_operations WHERE status = 'FAILED'")
    fun observeFailedCount(): Flow<Int>
}
