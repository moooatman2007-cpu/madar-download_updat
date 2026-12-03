package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.entity.ExamEntity
import com.example.data.local.entity.GradeEntity
import com.example.data.local.entity.HomeworkEntity
import com.example.data.local.entity.RecitationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface GradeDao {
    @Query("SELECT * FROM grades WHERE teacherId = :teacherId ORDER BY displayOrder ASC")
    fun getAllGrades(teacherId: String): Flow<List<GradeEntity>>

    @Query("SELECT * FROM grades WHERE teacherId = :teacherId ORDER BY displayOrder ASC")
    suspend fun getAllGradesSync(teacherId: String): List<GradeEntity>

    @Query("SELECT * FROM grades WHERE teacherId = :teacherId AND id = :id LIMIT 1")
    suspend fun getGradeByIdSync(teacherId: String, id: String): GradeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGrade(entity: GradeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGrades(entities: List<GradeEntity>)

    @Query("DELETE FROM grades WHERE teacherId = :teacherId AND id = :id")
    suspend fun deleteGradeById(teacherId: String, id: String)
}

@Dao
interface ExamDao {
    @Query("SELECT * FROM exams WHERE teacherId = :teacherId AND studentId = :studentId ORDER BY date DESC")
    fun getExamsByStudent(teacherId: String, studentId: String): Flow<List<ExamEntity>>

    @Query("SELECT * FROM exams WHERE teacherId = :teacherId AND studentId = :studentId AND date >= :startDate AND date <= :endDate ORDER BY date DESC")
    fun getExamsByStudentAndRange(
        teacherId: String,
        studentId: String,
        startDate: String,
        endDate: String
    ): Flow<List<ExamEntity>>

    @Query("SELECT * FROM exams WHERE teacherId = :teacherId ORDER BY date DESC")
    fun getAllExamsByTeacher(teacherId: String): Flow<List<ExamEntity>>

    @Query("SELECT * FROM exams WHERE teacherId = :teacherId AND studentId = :studentId AND date >= :startDate AND date <= :endDate ORDER BY date DESC")
    suspend fun getExamsByStudentAndRangeSync(
        teacherId: String,
        studentId: String,
        startDate: String,
        endDate: String
    ): List<ExamEntity>

    @Query("SELECT * FROM exams WHERE teacherId = :teacherId AND examId = :examId LIMIT 1")
    suspend fun getExamByIdSync(teacherId: String, examId: String): ExamEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSingleExam(entity: ExamEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExams(entities: List<ExamEntity>)

    @Query("DELETE FROM exams WHERE teacherId = :teacherId AND examId = :examId")
    suspend fun deleteById(teacherId: String, examId: String)
}

@Dao
interface RecitationDao {
    @Query("SELECT * FROM recitations WHERE teacherId = :teacherId AND studentId = :studentId ORDER BY date DESC")
    fun getRecitationsByStudent(teacherId: String, studentId: String): Flow<List<RecitationEntity>>

    @Query("SELECT * FROM recitations WHERE teacherId = :teacherId AND studentId = :studentId AND date >= :startDate AND date <= :endDate ORDER BY date DESC")
    fun getRecitationsByStudentAndRange(
        teacherId: String,
        studentId: String,
        startDate: String,
        endDate: String
    ): Flow<List<RecitationEntity>>

    @Query("SELECT * FROM recitations WHERE teacherId = :teacherId ORDER BY date DESC")
    fun getAllRecitationsByTeacher(teacherId: String): Flow<List<RecitationEntity>>

    @Query("SELECT * FROM recitations WHERE teacherId = :teacherId AND studentId = :studentId AND date >= :startDate AND date <= :endDate ORDER BY date DESC")
    suspend fun getRecitationsByStudentAndRangeSync(
        teacherId: String,
        studentId: String,
        startDate: String,
        endDate: String
    ): List<RecitationEntity>

    @Query("SELECT * FROM recitations WHERE teacherId = :teacherId AND recitationId = :recitationId LIMIT 1")
    suspend fun getRecitationByIdSync(teacherId: String, recitationId: String): RecitationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSingleRecitation(entity: RecitationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecitations(entities: List<RecitationEntity>)

    @Query("DELETE FROM recitations WHERE teacherId = :teacherId AND recitationId = :recitationId")
    suspend fun deleteById(teacherId: String, recitationId: String)
}

@Dao
interface HomeworkDao {
    @Query("SELECT * FROM homework WHERE teacherId = :teacherId AND studentId = :studentId ORDER BY date DESC")
    fun getHomeworkByStudent(teacherId: String, studentId: String): Flow<List<HomeworkEntity>>

    @Query("SELECT * FROM homework WHERE teacherId = :teacherId AND studentId = :studentId AND date >= :startDate AND date <= :endDate ORDER BY date DESC")
    fun getHomeworkByStudentAndRange(
        teacherId: String,
        studentId: String,
        startDate: String,
        endDate: String
    ): Flow<List<HomeworkEntity>>

    @Query("SELECT * FROM homework WHERE teacherId = :teacherId ORDER BY date DESC")
    fun getHomeworkByTeacher(teacherId: String): Flow<List<HomeworkEntity>>

    @Query("SELECT * FROM homework WHERE teacherId = :teacherId AND studentId = :studentId AND date >= :startDate AND date <= :endDate ORDER BY date DESC")
    suspend fun getHomeworkByStudentAndRangeSync(
        teacherId: String,
        studentId: String,
        startDate: String,
        endDate: String
    ): List<HomeworkEntity>

    @Query("SELECT * FROM homework WHERE teacherId = :teacherId AND homeworkId = :homeworkId LIMIT 1")
    suspend fun getHomeworkByIdSync(teacherId: String, homeworkId: String): HomeworkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSingleHomework(entity: HomeworkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHomeworkList(entities: List<HomeworkEntity>)

    @Query("DELETE FROM homework WHERE teacherId = :teacherId AND homeworkId = :homeworkId")
    suspend fun deleteById(teacherId: String, homeworkId: String)
}
