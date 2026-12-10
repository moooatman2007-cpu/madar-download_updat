package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.entity.LessonSessionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LessonSessionDao {
    @Query("SELECT * FROM lesson_sessions WHERE teacherId = :teacherId ORDER BY sessionDate, startTime")
    fun observeForTeacher(teacherId: String): Flow<List<LessonSessionEntity>>

    @Query("SELECT * FROM lesson_sessions WHERE teacherId = :teacherId AND sessionDate BETWEEN :fromDate AND :toDate ORDER BY sessionDate, startTime")
    suspend fun getForDateRange(teacherId: String, fromDate: String, toDate: String): List<LessonSessionEntity>

    @Query("SELECT * FROM lesson_sessions WHERE teacherId = :teacherId AND id = :sessionId LIMIT 1")
    suspend fun getById(teacherId: String, sessionId: String): LessonSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(session: LessonSessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(sessions: List<LessonSessionEntity>)

    @Query("DELETE FROM lesson_sessions WHERE teacherId = :teacherId AND id = :sessionId")
    suspend fun delete(teacherId: String, sessionId: String)
}
