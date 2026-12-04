package com.example.data.repository

import com.example.core.model.BatchSyncStatus
import com.example.core.model.Student
import com.example.core.model.SyncResult
import com.example.core.model.TeacherStats
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * Test-only in-memory [StudentRepository] used exclusively by JVM/Robolectric unit tests
 * under `app/src/test/` so production APKs remain completely free of mock student data.
 */
class MockStudentRepository(
    private val gradeRepository: GradeRepository? = null,
    customStudents: List<Student>? = null
) : StudentRepository {

    private val _students = MutableStateFlow(customStudents ?: seedDefaultStudents())
    private val codeSequence = AtomicInteger(10100)

    init {
        syncGradeStudentCounts(_students.value)
    }

    private companion object {
        fun seedDefaultStudents(): List<Student> = (1..86).map { index ->
            val gradeId = when {
                index <= 30 -> "grade_prep_1"
                index <= 58 -> "grade_prep_2"
                else -> "grade_prep_3"
            }
            Student(
                studentId = "s_" + String.format(java.util.Locale.ENGLISH, "%02d", index),
                studentCode = "ST-" + (10000 + index),
                fullName = "طالب تجريبي $index",
                gradeId = gradeId,
                parentPhone = "0100000" + String.format(java.util.Locale.ENGLISH, "%04d", index),
                hasWhatsApp = true
            )
        }
    }

    private fun syncGradeStudentCounts(students: List<Student>) {
        val mockGradeRepo = gradeRepository as? MockGradeRepository ?: return
        val counts = students.groupingBy { it.gradeId }.eachCount()
        mockGradeRepo.updateStudentCounts(counts)
    }

    override fun getStudents(): Flow<List<Student>> = _students.asStateFlow()

    override fun getStudentsByGrade(gradeId: String): Flow<List<Student>> =
        _students.map { list -> list.filter { it.gradeId == gradeId } }

    override suspend fun refreshStudents(): Result<List<Student>> = Result.success(_students.value)

    override suspend fun getStudentById(studentId: String): Student? =
        _students.value.find { it.studentId == studentId }

    override suspend fun getStudentByCode(studentCode: String): Student? {
        val trimmed = studentCode.trim()
        if (trimmed.isEmpty()) return null
        return _students.value.find { it.studentCode.equals(trimmed, ignoreCase = true) }
    }

    override suspend fun addStudent(
        fullName: String,
        gradeId: String,
        parentPhone: String,
        hasWhatsApp: Boolean,
        alternativePhone: String?
    ): Result<SyncResult<Student>> {
        val nextNum = codeSequence.incrementAndGet()
        val created = Student(
            studentId = "stu_${UUID.randomUUID()}",
            studentCode = "ST-$nextNum",
            fullName = fullName.trim(),
            gradeId = gradeId,
            parentPhone = parentPhone.trim(),
            hasWhatsApp = hasWhatsApp,
            alternativePhone = alternativePhone?.trim()?.takeIf { it.isNotEmpty() }
        )
        _students.update { current ->
            val updated = listOf(created) + current
            syncGradeStudentCounts(updated)
            updated
        }
        return Result.success(SyncResult(created, BatchSyncStatus.SAVED_TO_CLOUD))
    }

    override suspend fun updateStudent(student: Student): Result<Student> {
        var found = false
        _students.update { current ->
            val updated = current.map { existing ->
                if (existing.studentId == student.studentId) {
                    found = true
                    student
                } else {
                    existing
                }
            }
            if (found) {
                syncGradeStudentCounts(updated)
            }
            updated
        }
        return if (found) {
            Result.success(student)
        } else {
            Result.failure(NoSuchElementException("Student not found: ${student.studentId}"))
        }
    }

    override suspend fun deleteStudent(studentId: String): Result<SyncResult<Unit>> {
        _students.update { current ->
            val updated = current.filterNot { it.studentId == studentId }
            syncGradeStudentCounts(updated)
            updated
        }
        return Result.success(SyncResult(Unit, BatchSyncStatus.SAVED_TO_CLOUD))
    }

    override fun searchStudents(query: String, gradeId: String?): Flow<List<Student>> {
        val normalizedQuery = query.trim()
        return _students.map { list ->
            list.filter { student ->
                val matchesGrade = gradeId == null || student.gradeId == gradeId
                val matchesQuery = normalizedQuery.isEmpty() ||
                    student.fullName.contains(normalizedQuery, ignoreCase = true) ||
                    student.studentCode.contains(normalizedQuery, ignoreCase = true) ||
                    student.parentPhone.contains(normalizedQuery, ignoreCase = true) ||
                    (student.alternativePhone?.contains(normalizedQuery, ignoreCase = true) == true)
                matchesGrade && matchesQuery
            }
        }
    }

    override fun getStats(): Flow<TeacherStats> =
        _students.map { list ->
            TeacherStats(
                totalStudents = list.size,
                gradeCounts = list.groupingBy { it.gradeId }.eachCount(),
                whatsappEnabledCount = list.count { it.hasWhatsApp },
                hasAlternativePhoneCount = list.count { !it.alternativePhone.isNullOrBlank() }
            )
        }
}
