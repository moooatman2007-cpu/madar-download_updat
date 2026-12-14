package com.example.data.repository

import com.example.core.model.BatchSyncStatus
import com.example.core.model.Student
import com.example.core.model.StudentLinkInvitation
import com.example.core.model.SyncResult
import com.example.core.model.TeacherStats
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

interface StudentRepository {
    fun getStudents(): Flow<List<Student>>
    fun getStudentsByGrade(gradeId: String): Flow<List<Student>>
    suspend fun refreshStudents(): Result<List<Student>> = Result.success(emptyList())
    suspend fun getStudentById(studentId: String): Student?
    suspend fun createStudentLinkInvitation(studentId: String, ttlHours: Int = 72): Result<StudentLinkInvitation> =
        Result.failure(UnsupportedOperationException("إصدار كود ربط الأسرة غير مدعوم في هذا المستودع."))
    suspend fun createStudentRegistrationInvitation(studentId: String, ttlHours: Int = 72): Result<StudentLinkInvitation> =
        Result.failure(UnsupportedOperationException("إصدار كود تسجيل الطالب غير مدعوم في هذا المستودع."))
    suspend fun fetchStudentById(studentId: String): Result<Student?> =
        runCatching { getStudentById(studentId) }
    suspend fun getStudentByCode(studentCode: String): Student?
    suspend fun addStudent(
        fullName: String,
        gradeId: String,
        parentPhone: String,
        hasWhatsApp: Boolean,
        alternativePhone: String?
    ): Result<SyncResult<Student>>
    suspend fun updateStudent(student: Student): Result<Student>
    suspend fun deleteStudent(studentId: String): Result<SyncResult<Unit>>

    /** Archived students remain in local storage and can be restored. */
    fun getArchivedStudents(): Flow<List<Student>> = flowOf(emptyList())

    /** Adds a batch of students. Implementations should persist the batch atomically. */
    suspend fun addStudentsBulk(students: List<Student>): Result<Int> = runCatching {
        var added = 0
        students.forEach { draft ->
            val created = addStudent(
                fullName = draft.fullName,
                gradeId = draft.gradeId,
                parentPhone = draft.parentPhone,
                hasWhatsApp = draft.hasWhatsApp,
                alternativePhone = draft.alternativePhone
            ).getOrThrow().data
            if (!draft.groupId.isNullOrBlank()) {
                updateStudent(created.copy(groupId = draft.groupId)).getOrThrow()
            }
            added++
        }
        added
    }

    /** Applies bulk edits through the same repository path used by individual student edits. */
    suspend fun updateStudentsBulk(students: List<Student>): Result<Int> = runCatching {
        students.forEach { updateStudent(it).getOrThrow() }
        students.size
    }

    /** Archives the requested students instead of permanently deleting their records. */
    suspend fun archiveStudentsBulk(studentIds: List<String>): Result<Int> = runCatching {
        val uniqueIds = studentIds.distinct()
        uniqueIds.forEach { deleteStudent(it).getOrThrow() }
        uniqueIds.size
    }

    /** Restores one archived student, when the implementation supports archiving. */
    suspend fun restoreStudent(studentId: String): Result<SyncResult<Student>> =
        Result.failure(UnsupportedOperationException("استرجاع الأرشيف غير مدعوم في هذا المستودع."))

    /** Restores a selected archive batch and schedules synchronization once. */
    suspend fun restoreStudentsBulk(studentIds: List<String>): Result<Int> = runCatching {
        val ids = studentIds.distinct()
        ids.forEach { restoreStudent(it).getOrThrow() }
        ids.size
    }

    fun searchStudents(query: String, gradeId: String? = null): Flow<List<Student>>
    fun getStats(): Flow<TeacherStats>
}
