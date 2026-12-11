package com.example.data.repository

import com.example.core.model.Exam
import com.example.core.model.ExamSummary
import com.example.core.model.SyncResult
import kotlinx.coroutines.flow.Flow

interface ExamRepository {
    /** Pulls the student's whole history from the server into the local cache. */
    suspend fun refreshExamsForStudent(studentId: String): Result<Unit> = Result.success(Unit)
    fun getExamsForStudent(studentId: String): Flow<List<Exam>>
    fun getExamsForStudentByMonth(studentId: String, year: Int, month: Int): Flow<List<Exam>>
    suspend fun getExamSummaryForStudent(studentId: String, year: Int, month: Int): ExamSummary
    suspend fun fetchExamsForStudentByMonthResult(studentId: String, year: Int, month: Int): Result<List<Exam>> =
        runCatching { emptyList() }
    suspend fun getExamsCountThisMonth(year: Int, month: Int): Int
    suspend fun fetchExamsCountThisMonthResult(year: Int, month: Int): Result<Int> =
        runCatching { getExamsCountThisMonth(year, month) }
    fun getAllExamsForTeacher(): Flow<List<Exam>>
    suspend fun refreshAllExamsForTeacher(): Result<List<Exam>> =
        runCatching { emptyList() }
    suspend fun addExam(
        studentId: String,
        date: String,
        examName: String,
        subject: String?,
        score: Double,
        maxScore: Double,
        note: String? = null
    ): Result<SyncResult<Exam>>
    suspend fun updateExam(exam: Exam): Result<Exam>
    suspend fun deleteExam(examId: String): Result<Unit>
    suspend fun getExamById(examId: String): Exam?
}
