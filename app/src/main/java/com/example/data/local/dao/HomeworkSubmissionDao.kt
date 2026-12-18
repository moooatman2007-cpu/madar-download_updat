package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.entity.HomeworkSubmissionEntity

@Dao
interface HomeworkSubmissionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: HomeworkSubmissionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<HomeworkSubmissionEntity>)

    @Query("SELECT * FROM homework_submission_cache WHERE teacherId = :teacherId AND studentId = :studentId ORDER BY cachedAt DESC")
    suspend fun getForStudent(teacherId: String, studentId: String): List<HomeworkSubmissionEntity>

    @Query("SELECT * FROM homework_submission_cache WHERE teacherId = :teacherId ORDER BY cachedAt DESC")
    suspend fun getForTeacher(teacherId: String): List<HomeworkSubmissionEntity>

    @Query("SELECT * FROM homework_submission_cache WHERE teacherId = :teacherId AND submissionId = :submissionId LIMIT 1")
    suspend fun getById(teacherId: String, submissionId: String): HomeworkSubmissionEntity?

    @Query("DELETE FROM homework_submission_cache WHERE teacherId = :teacherId")
    suspend fun clearForTeacher(teacherId: String)
}
