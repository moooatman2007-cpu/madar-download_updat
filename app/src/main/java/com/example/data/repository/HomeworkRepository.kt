package com.example.data.repository

import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.core.model.SyncResult
import kotlinx.coroutines.flow.Flow

interface HomeworkRepository {
    /** Pulls the student's whole history from the server into the local cache. */
    suspend fun refreshHomeworkForStudent(studentId: String): Result<Unit> = Result.success(Unit)
    fun getHomeworkForStudent(studentId: String): Flow<List<Homework>>
    fun getHomeworkForStudentByMonth(studentId: String, year: Int, month: Int): Flow<List<Homework>>
    suspend fun fetchHomeworkForStudentByMonthResult(studentId: String, year: Int, month: Int): Result<List<Homework>> =
        runCatching { emptyList() }
    fun getHomeworkForTeacher(): Flow<List<Homework>>
    suspend fun refreshHomeworkForTeacher(): Result<List<Homework>> =
        runCatching { emptyList() }
    suspend fun addHomework(
        studentId: String,
        date: String,
        title: String,
        status: HomeworkStatus,
        note: String? = null
    ): Result<SyncResult<Homework>>
    suspend fun updateHomework(homework: Homework): Result<Homework>
    suspend fun deleteHomework(homeworkId: String): Result<Unit>
    suspend fun getHomeworkById(homeworkId: String): Homework?
    suspend fun refreshHomeworkSubmissionsForTeacher(): Result<List<com.example.core.model.HomeworkSubmission>> = Result.success(emptyList())

    suspend fun fetchHomeworkSubmissionsForStudent(studentId: String): Result<List<com.example.core.model.HomeworkSubmission>> =
        Result.success(emptyList())

    suspend fun reviewHomeworkSubmission(
        submissionId: String,
        score: Double?,
        maxScore: Double?,
        feedback: String?,
        returnToStudent: Boolean,
    ): Result<Unit> = Result.failure(UnsupportedOperationException("مراجعة تسليمات الواجب غير متاحة في هذا المستودع."))

    suspend fun createSignedHomeworkSubmissionUrl(studentId: String, submissionId: String): Result<String> =
        Result.failure(UnsupportedOperationException("فتح مرفقات التسليم غير متاح في هذا المستودع."))

    suspend fun publishLearningMaterial(
        studentId: String,
        title: String,
        content: String?,
        resourceUrl: String?,
        shareWithGroup: Boolean,
    ): Result<Unit> = Result.failure(
        UnsupportedOperationException("نشر المواد التعليمية غير متاح في هذا المستودع.")
    )
}
