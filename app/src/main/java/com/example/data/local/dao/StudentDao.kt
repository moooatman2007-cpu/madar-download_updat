package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.entity.StudentEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface StudentDao {
    @Query("SELECT * FROM students WHERE teacherId = :teacherId AND deletedAt IS NULL ORDER BY createdAt DESC")
    fun getAllStudents(teacherId: String): Flow<List<StudentEntity>>

    @Query("SELECT * FROM students WHERE teacherId = :teacherId AND deletedAt IS NULL ORDER BY createdAt DESC")
    suspend fun getAllStudentsSync(teacherId: String): List<StudentEntity>

    @Query("SELECT * FROM students WHERE teacherId = :teacherId AND deletedAt IS NOT NULL ORDER BY createdAt DESC")
    fun getArchivedStudents(teacherId: String): Flow<List<StudentEntity>>

    @Query("SELECT * FROM students WHERE teacherId = :teacherId AND deletedAt IS NOT NULL ORDER BY createdAt DESC")
    suspend fun getArchivedStudentsSync(teacherId: String): List<StudentEntity>

    @Query("UPDATE students SET deletedAt = :deletedAt, updatedAtRaw = :updatedAtRaw WHERE teacherId = :teacherId AND studentId = :studentId")
    suspend fun archiveStudentById(teacherId: String, studentId: String, deletedAt: String, updatedAtRaw: String?)

    @Query("UPDATE students SET deletedAt = NULL, updatedAtRaw = :updatedAtRaw WHERE teacherId = :teacherId AND studentId = :studentId")
    suspend fun restoreStudentById(teacherId: String, studentId: String, updatedAtRaw: String?)

    @Query("SELECT * FROM students WHERE teacherId = :teacherId AND studentId = :studentId AND deletedAt IS NULL LIMIT 1")
    suspend fun getStudentByIdSync(teacherId: String, studentId: String): StudentEntity?

    @Query("SELECT * FROM students WHERE teacherId = :teacherId AND studentCode = :studentCode AND deletedAt IS NULL LIMIT 1")
    suspend fun getStudentByCodeSync(teacherId: String, studentCode: String): StudentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStudent(entity: StudentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStudents(entities: List<StudentEntity>)

    @Query("DELETE FROM students WHERE teacherId = :teacherId AND studentId = :studentId")
    suspend fun deleteStudentById(teacherId: String, studentId: String)
}
