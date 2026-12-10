package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.BatchSyncStatus
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.Student
import com.example.core.model.SyncResult
import com.example.core.model.Teacher
import com.example.core.model.TeacherStats
import com.example.data.repository.GradeRepository
import com.example.data.repository.GroupRepository
import com.example.data.repository.StudentRepository
import com.example.data.repository.TeacherRepository
import com.example.ui.students.StudentListViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.charset.StandardCharsets

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StudentImportViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var studentRepo: FakeStudentRepository
    private lateinit var gradeRepo: FakeGradeRepository
    private lateinit var groupRepo: FakeGroupRepository
    private lateinit var teacherRepo: FakeTeacherRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        gradeRepo = FakeGradeRepository(
            listOf(
                Grade(id = "grade-1", teacherId = "teacher-1", name = "الصف الأول الابتدائي", displayOrder = 1),
                Grade(id = "grade-2", teacherId = "teacher-1", name = "الصف الثاني الإعدادي", displayOrder = 2)
            )
        )
        groupRepo = FakeGroupRepository(
            listOf(
                Group(id = "grp-1", teacherId = "teacher-1", gradeId = "grade-1", name = "مجموعة السبت", startTime = "16:00", endTime = "17:00"),
                Group(id = "grp-2", teacherId = "teacher-1", gradeId = "grade-2", name = "مجموعة الإعدادي", startTime = "18:00", endTime = "19:00")
            )
        )
        teacherRepo = FakeTeacherRepository(Teacher(id = "teacher-1", fullName = "أ. سلمى", email = "t@example.com"))
        studentRepo = FakeStudentRepository(
            active = listOf(
                Student(studentId = "existing-active", teacherId = "teacher-1", gradeId = "grade-1", fullName = "سارة علي", parentPhone = "01011111111")
            ),
            archived = listOf(
                Student(studentId = "existing-arch", teacherId = "teacher-1", gradeId = "grade-1", fullName = "يوسف عادل", parentPhone = "01022222222", deletedAt = "2026-01-01T00:00:00Z")
            )
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun buildViewModel(): StudentListViewModel {
        val vm = StudentListViewModel(
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            groupRepository = groupRepo,
            teacherRepository = teacherRepo,
            defaultDispatcher = testDispatcher,
            ioDispatcher = testDispatcher
        )
        testDispatcher.scheduler.advanceUntilIdle()
        return vm
    }

    @Test
    fun previewImportClassifiesValidDuplicatesAndErrorsWithoutSavingAnything() = runTest {
        val vm = buildViewModel()
        val csv = listOf(
            "اسم الطالب,الصف,رقم ولي الأمر,المجموعة",
            "خالد طارق,الصف الأول الابتدائي,01055556666,مجموعة السبت",
            "سارة علي,الصف الأول الابتدائي,01011111111,",
            "يوسف عادل,الصف الأول الابتدائي,01022222222,",
            "خالد طارق,الصف الأول الابتدائي,01055556666,",
            "طارق سمير,الصف غير موجود,01077778888,",
            "ملك حسن,الصف الأول الابتدائي,01099990000,مجموعة الإعدادي"
        ).joinToString("\n")

        vm.previewImport(csv.toByteArray(StandardCharsets.UTF_8), "students.csv")
        testDispatcher.scheduler.advanceUntilIdle()

        val preview = vm.uiState.value.importPreview
        assertNotNull(preview)
        assertEquals("students.csv", preview?.fileName)
        assertEquals(6, preview?.totalCount)
        assertEquals(1, preview?.validCount)
        assertEquals(3, preview?.duplicateCount)
        assertEquals(2, preview?.errorCount)
        assertEquals("grp-1", preview?.rows?.first()?.student?.groupId)
        assertEquals(0, studentRepo.addStudentsBulkCalls)
    }

    @Test
    fun importPreviewUsesLocalSnapshotsAndDoesNotWaitForOnlineTeacherOrGroupRefresh() = runTest {
        val vm = buildViewModel()
        val teacherFetchesBefore = teacherRepo.fetchCurrentTeacherCalls
        val groupRefreshesBefore = groupRepo.refreshCalls
        val csv = "اسم الطالب,الصف,رقم ولي الأمر\nسيف أحمد,الصف الأول الابتدائي,01012345678"

        vm.previewImport(csv.toByteArray(StandardCharsets.UTF_8), "students.csv")
        testDispatcher.scheduler.advanceUntilIdle()

        assertNotNull(vm.uiState.value.importPreview)
        assertEquals(1, vm.uiState.value.importPreview?.validCount)
        assertEquals(teacherFetchesBefore, teacherRepo.fetchCurrentTeacherCalls)
        assertEquals(groupRefreshesBefore, groupRepo.refreshCalls)
    }

    @Test
    fun importFromUriShowsExplicitErrorWhenFileIsUnsupportedOrCorrupt() = runTest {
        val vm = buildViewModel()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val badFile = tempFolder.newFile("broken.pdf").apply {
            writeBytes(byteArrayOf(0x25, 0x50, 0x44, 0x46))
        }

        vm.importFromUri(context, Uri.fromFile(badFile))

        // The preview shell must be visible immediately, before the file reader runs.
        assertTrue(vm.uiState.value.isImportDialogVisible)
        assertTrue(vm.uiState.value.isBulkProcessing)
        assertNull(vm.uiState.value.importPreview)

        testDispatcher.scheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.isImportDialogVisible)
        assertFalse(state.isBulkProcessing)
        assertNull(state.importPreview)
        assertTrue(state.isBulkError)
        assertTrue(state.importErrorMessage.orEmpty().contains("غير مدعوم"))
        assertEquals(0, studentRepo.addStudentsBulkCalls)

        vm.dismissImportError()
        assertNull(vm.uiState.value.importErrorMessage)
    }

    @Test
    fun usesSelectedValidGradeWhenGradeColumnOmittedAndNeverGuessesWithoutSelection() = runTest {
        val vm = buildViewModel()
        val csvWithoutGrade = "اسم الطالب,رقم ولي الأمر\nحسن إبراهيم,01033334444"

        // Without selected grade -> rejects clearly
        vm.previewImport(csvWithoutGrade.toByteArray(StandardCharsets.UTF_8), "no_grade.csv")
        testDispatcher.scheduler.advanceUntilIdle()
        assertNull(vm.uiState.value.importPreview)
        assertTrue(vm.uiState.value.importErrorMessage.orEmpty().contains("الصف"))

        vm.dismissImportError()

        // With valid selected grade -> populates grade-1 automatically
        vm.onGradeSelected("grade-1")
        testDispatcher.scheduler.advanceUntilIdle()

        vm.previewImport(csvWithoutGrade.toByteArray(StandardCharsets.UTF_8), "no_grade.csv")
        testDispatcher.scheduler.advanceUntilIdle()

        val preview = vm.uiState.value.importPreview
        assertNotNull(preview)
        assertEquals(1, preview?.validCount)
        assertEquals("grade-1", preview?.rows?.single()?.student?.gradeId)
    }

    @Test
    fun confirmImportSavesValidStudentsOncePreventsDoubleTapAndClearsPreview() = runTest {
        val gate = CompletableDeferred<Unit>()
        studentRepo.bulkGate = gate
        val vm = buildViewModel()
        val csv = listOf(
            "اسم الطالب,الصف,رقم ولي الأمر",
            "نور علي,الصف الأول الابتدائي,01066667777",
            "سارة علي,الصف الأول الابتدائي,01011111111" // duplicate
        ).joinToString("\n")

        vm.previewImport(csv.toByteArray(StandardCharsets.UTF_8), "batch.csv")
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, vm.uiState.value.importPreview?.validCount)

        // Rapid double-tap before repository completes
        vm.confirmImport()
        vm.confirmImport()
        testDispatcher.scheduler.runCurrent()

        assertTrue(vm.uiState.value.isBulkProcessing)
        assertEquals(1, studentRepo.addStudentsBulkCalls)

        gate.complete(Unit)
        testDispatcher.scheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(1, studentRepo.addStudentsBulkCalls)
        assertEquals(1, studentRepo.lastSavedBatch.size)
        assertEquals("نور علي", studentRepo.lastSavedBatch.single().fullName)
        assertNull(state.importPreview)
        assertFalse(state.isBulkProcessing)
        assertFalse(state.isBulkError)
        assertTrue(state.bulkMessage.orEmpty().contains("تم حفظ 1 طالب"))
    }

    @Test
    fun confirmImportFailurePreservesPreviewAndReportsErrorWithoutFalseSuccess() = runTest {
        studentRepo.bulkFailure = IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية.")
        val vm = buildViewModel()
        val csv = "اسم الطالب,الصف,رقم ولي الأمر\nعلي حسام,الصف الأول الابتدائي,01088889999"

        vm.previewImport(csv.toByteArray(StandardCharsets.UTF_8), "fail.csv")
        testDispatcher.scheduler.advanceUntilIdle()

        vm.confirmImport()
        testDispatcher.scheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.isBulkProcessing)
        assertTrue(state.isBulkError)
        assertTrue(state.bulkMessage.orEmpty().contains("تعذر الوصول إلى قاعدة البيانات المحلية"))
        assertNotNull(state.importPreview)
        assertTrue(studentRepo.lastSavedBatch.isEmpty())
    }

    private class FakeGradeRepository(initial: List<Grade>) : GradeRepository {
        private val flow = MutableStateFlow(initial)
        override fun getGrades(): Flow<List<Grade>> = flow
        override suspend fun getGradeById(id: String): Grade? = flow.value.find { it.id == id }
        override suspend fun addGrade(grade: Grade) = true
        override suspend fun updateGrade(grade: Grade) = true
        override suspend fun deleteGrade(id: String) = true
        override suspend fun refreshGrades(stage: String?) = flow.value
    }

    private class FakeGroupRepository(initial: List<Group>) : GroupRepository {
        private val flow = MutableStateFlow(initial)
        var refreshCalls = 0
        override fun observeGroups(teacherId: String): Flow<List<Group>> = flow
        override fun observeActiveGroups(teacherId: String): Flow<List<Group>> = flow.map { list -> list.filter { it.active } }
        override fun observeGroupsByGrade(teacherId: String, gradeId: String): Flow<List<Group>> = flow.map { list -> list.filter { it.gradeId == gradeId } }
        override suspend fun getGroupById(teacherId: String, groupId: String) = flow.value.find { it.id == groupId }
        override suspend fun createGroup(group: Group) = Result.success(group)
        override suspend fun updateGroup(group: Group) = Result.success(group)
        override suspend fun deleteGroup(teacherId: String, groupId: String) = Result.success(Unit)
        override suspend fun deactivateGroup(teacherId: String, groupId: String) = Result.success(Unit)
        override suspend fun refreshGroups(teacherId: String): Result<Unit> {
            refreshCalls++
            return Result.success(Unit)
        }
        override suspend fun assignStudentToGroup(teacherId: String, studentId: String, groupId: String?) = Result.success(Unit)
        override fun observeGroupDays(teacherId: String, groupId: String): Flow<List<GroupDay>> = flowOf(emptyList())
        override fun observeAllGroupDays(teacherId: String): Flow<List<GroupDay>> = flowOf(emptyList())
        override suspend fun replaceGroupDays(teacherId: String, groupId: String, days: List<String>) = Result.success(Unit)
    }

    private class FakeTeacherRepository(private val teacher: Teacher) : TeacherRepository {
        var fetchCurrentTeacherCalls = 0
        override fun getCurrentTeacher(): Flow<Teacher?> = flowOf(teacher)
        override suspend fun fetchCurrentTeacher(): Teacher {
            fetchCurrentTeacherCalls++
            return teacher
        }
        override suspend fun updateTeacherProfile(
            fullName: String,
            phoneNumber: String?,
            subject: String?,
            centerName: String?,
            educationalStage: String?,
            avatarUrl: String?
        ) = Result.success(teacher)
        override suspend fun uploadAvatar(bytes: ByteArray, fileName: String, mimeType: String) = Result.success("")
        override suspend fun deleteAvatar() = Result.success(Unit)
    }

    private class FakeStudentRepository(
        active: List<Student>,
        archived: List<Student>
    ) : StudentRepository {
        private val activeFlow = MutableStateFlow(active)
        private val archivedFlow = MutableStateFlow(archived)
        var addStudentsBulkCalls = 0
        var lastSavedBatch: List<Student> = emptyList()
        var bulkFailure: Throwable? = null
        var bulkGate: CompletableDeferred<Unit>? = null

        override fun getStudents(): Flow<List<Student>> = activeFlow
        override fun getArchivedStudents(): Flow<List<Student>> = archivedFlow
        override fun getStudentsByGrade(gradeId: String): Flow<List<Student>> = activeFlow.map { list -> list.filter { it.gradeId == gradeId } }
        override suspend fun refreshStudents(): Result<List<Student>> = Result.success(activeFlow.value)
        override suspend fun getStudentById(studentId: String) = activeFlow.value.find { it.studentId == studentId }
        override suspend fun getStudentByCode(studentCode: String) = activeFlow.value.find { it.studentCode == studentCode }
        override suspend fun addStudent(fullName: String, gradeId: String, parentPhone: String, hasWhatsApp: Boolean, alternativePhone: String?) =
            Result.success(SyncResult(Student(fullName = fullName, gradeId = gradeId, parentPhone = parentPhone), BatchSyncStatus.QUEUED_OFFLINE))
        override suspend fun updateStudent(student: Student) = Result.success(student)
        override suspend fun deleteStudent(studentId: String) = Result.success(SyncResult(Unit, BatchSyncStatus.QUEUED_OFFLINE))
        override fun searchStudents(query: String, gradeId: String?) = activeFlow
        override fun getStats(): Flow<TeacherStats> = flowOf(TeacherStats())

        override suspend fun addStudentsBulk(students: List<Student>): Result<Int> {
            addStudentsBulkCalls++
            bulkGate?.await()
            bulkFailure?.let { return Result.failure(it) }
            lastSavedBatch = students
            activeFlow.value = students + activeFlow.value
            return Result.success(students.size)
        }
    }
}
