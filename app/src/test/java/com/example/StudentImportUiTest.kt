package com.example

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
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
import com.example.ui.students.StudentListScreen
import com.example.ui.students.StudentListViewModel
import com.example.ui.theme.StudentManagerTheme
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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
class StudentImportUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun clickingImportButtonAndSelectingValidCsvOpensPreviewDialogWithAllCountsAndConfirmsImport() {
        val csvFile = tempFolder.newFile("valid_students.csv").apply {
            writeText(
                listOf(
                    "اسم الطالب,الصف,رقم ولي الأمر",
                    "محمد سامي,الصف الأول الابتدائي,01012345678",
                    "محمد سامي,الصف الأول الابتدائي,01012345678",
                    ",الصف الأول الابتدائي,01099998888"
                ).joinToString("\n"),
                StandardCharsets.UTF_8
            )
        }
        val studentRepo = UiFakeStudentRepo()
        val viewModel = buildViewModel(studentRepo)
        val registryOwner = TestPickerRegistryOwner { Uri.fromFile(csvFile) }

        setScreenContent(viewModel, registryOwner)

        composeTestRule.onNodeWithTag("students_import_file_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("student_import_preview_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("الإجمالي: 3").assertIsDisplayed()
        composeTestRule.onNodeWithText("جاهز: 1").assertIsDisplayed()
        composeTestRule.onNodeWithText("مكرر: 1").assertIsDisplayed()
        composeTestRule.onNodeWithText("خطأ: 1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("student_import_confirm_button").assertIsEnabled()

        // Confirm saves ONLY valid row and closes preview dialog
        composeTestRule.onNodeWithTag("student_import_confirm_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("student_import_preview_dialog").assertDoesNotExist()
        assertEquals(1, studentRepo.savedBatches.size)
        assertEquals("محمد سامي", studentRepo.savedBatches.single().single().fullName)
    }

    @Test
    fun showsLoadingIndicatorAndDisablesImportButtonWhileReadingFile() {
        val csvFile = tempFolder.newFile("slow_read.csv").apply {
            writeText("اسم الطالب,الصف\nيوسف عادل,الصف الأول الابتدائي", StandardCharsets.UTF_8)
        }
        val pausedIo = StandardTestDispatcher()
        val studentRepo = UiFakeStudentRepo()
        val viewModel = buildViewModel(studentRepo, ioDispatcher = pausedIo)
        val registryOwner = TestPickerRegistryOwner { Uri.fromFile(csvFile) }

        setScreenContent(viewModel, registryOwner)

        composeTestRule.onNodeWithTag("students_import_file_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("students_bulk_loading_indicator").assertIsDisplayed()
        composeTestRule.onNodeWithTag("student_import_loading_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("student_import_loading_spinner").assertIsDisplayed()
        composeTestRule.onNodeWithText("معاينة استيراد الطلاب").assertIsDisplayed()
        composeTestRule.onNodeWithTag("students_import_file_button").assertIsNotEnabled()

        pausedIo.scheduler.advanceUntilIdle()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("student_import_preview_dialog").assertIsDisplayed()
    }

    @Test
    fun showsExplicitErrorDialogOnCorruptedOrUnsupportedFileAndAllowsDismiss() {
        val pdfFile = tempFolder.newFile("invalid.pdf").apply {
            writeBytes(byteArrayOf(0x25, 0x50, 0x44, 0x46))
        }
        val studentRepo = UiFakeStudentRepo()
        val viewModel = buildViewModel(studentRepo)
        val registryOwner = TestPickerRegistryOwner { Uri.fromFile(pdfFile) }

        setScreenContent(viewModel, registryOwner)

        composeTestRule.onNodeWithTag("students_import_file_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("student_import_loading_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("معاينة استيراد الطلاب").assertIsDisplayed()
        composeTestRule.onNodeWithTag("student_import_preview_dialog").assertDoesNotExist()
        assertEquals(0, studentRepo.savedBatches.size)

        composeTestRule.onNodeWithTag("student_import_loading_close_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("student_import_loading_dialog").assertDoesNotExist()
        composeTestRule.onNodeWithTag("students_bulk_message_banner").assertDoesNotExist()
    }

    @Test
    fun importButtonLaunchesOpenDocumentWithWildcardMimeTypeAndReportsPickerLaunchFailure() {
        val studentRepo = UiFakeStudentRepo()
        val viewModel = buildViewModel(studentRepo)
        var shouldThrowOnLaunch = false
        val registryOwner = TestPickerRegistryOwner(
            onLaunchHook = {
                if (shouldThrowOnLaunch) {
                    throw ActivityNotFoundException("No document picker")
                }
            },
            resultProvider = { null }
        )

        setScreenContent(viewModel, registryOwner)

        composeTestRule.onNodeWithTag("students_import_file_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, registryOwner.launchedInputs.size)
        assertArrayEquals(arrayOf("*/*"), registryOwner.launchedInputs.single() as Array<*>)

        shouldThrowOnLaunch = true
        composeTestRule.onNodeWithTag("students_import_file_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("student_import_error_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("تعذر فتح مدير الملفات لاختيار ملف. تأكد من وجود تطبيق لإدارة الملفات على الجهاز أو جرّب «تصفح بديل».").assertIsDisplayed()

        composeTestRule.onNodeWithTag("student_import_error_dismiss_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("student_import_error_dialog").assertDoesNotExist()
        composeTestRule.onNodeWithTag("students_bulk_message_banner").assertDoesNotExist()
    }

    @Test
    fun cancelingFilePickerLeavesUiAndStudentsUntouched() {
        val studentRepo = UiFakeStudentRepo()
        val viewModel = buildViewModel(studentRepo)
        val registryOwner = TestPickerRegistryOwner { null }

        setScreenContent(viewModel, registryOwner)

        composeTestRule.onNodeWithTag("students_import_file_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("student_import_preview_dialog").assertDoesNotExist()
        composeTestRule.onNodeWithTag("student_import_error_dialog").assertDoesNotExist()
        assertEquals(0, studentRepo.savedBatches.size)
    }

    private fun setScreenContent(
        viewModel: StudentListViewModel,
        registryOwner: ActivityResultRegistryOwner
    ) {
        composeTestRule.setContent {
            StudentManagerTheme {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner) {
                    StudentListScreen(
                        onNavigateToStudentDetail = {},
                        onNavigateToAddStudent = {},
                        viewModel = viewModel
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    private fun buildViewModel(
        studentRepo: StudentRepository,
        ioDispatcher: CoroutineDispatcher = Dispatchers.Unconfined
    ): StudentListViewModel {
        return StudentListViewModel(
            studentRepository = studentRepo,
            gradeRepository = UiFakeGradeRepo(),
            groupRepository = UiFakeGroupRepo(),
            teacherRepository = UiFakeTeacherRepo(),
            defaultDispatcher = Dispatchers.Unconfined,
            ioDispatcher = ioDispatcher
        )
    }

    private class TestPickerRegistryOwner(
        private val onLaunchHook: (() -> Unit)? = null,
        private val resultProvider: () -> Uri?
    ) : ActivityResultRegistryOwner {
        val launchedInputs = mutableListOf<Any?>()
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?
            ) {
                launchedInputs.add(input)
                onLaunchHook?.invoke()
                @Suppress("UNCHECKED_CAST")
                dispatchResult(requestCode, resultProvider() as O)
            }
        }
    }

    private class UiFakeGradeRepo : GradeRepository {
        private val flow = MutableStateFlow(
            listOf(Grade(id = "grade-1", teacherId = "teacher-1", name = "الصف الأول الابتدائي", displayOrder = 1))
        )
        override fun getGrades(): Flow<List<Grade>> = flow
        override suspend fun getGradeById(id: String) = flow.value.find { it.id == id }
        override suspend fun addGrade(grade: Grade) = true
        override suspend fun updateGrade(grade: Grade) = true
        override suspend fun deleteGrade(id: String) = true
        override suspend fun refreshGrades(stage: String?) = flow.value
    }

    private class UiFakeGroupRepo : GroupRepository {
        private val flow = MutableStateFlow(emptyList<Group>())
        override fun observeGroups(teacherId: String): Flow<List<Group>> = flow
        override fun observeActiveGroups(teacherId: String): Flow<List<Group>> = flow
        override fun observeGroupsByGrade(teacherId: String, gradeId: String): Flow<List<Group>> = flow
        override suspend fun getGroupById(teacherId: String, groupId: String) = null
        override suspend fun createGroup(group: Group) = Result.success(group)
        override suspend fun updateGroup(group: Group) = Result.success(group)
        override suspend fun deleteGroup(teacherId: String, groupId: String) = Result.success(Unit)
        override suspend fun deactivateGroup(teacherId: String, groupId: String) = Result.success(Unit)
        override suspend fun refreshGroups(teacherId: String) = Result.success(Unit)
        override suspend fun assignStudentToGroup(teacherId: String, studentId: String, groupId: String?) = Result.success(Unit)
        override fun observeGroupDays(teacherId: String, groupId: String): Flow<List<GroupDay>> = flowOf(emptyList())
        override fun observeAllGroupDays(teacherId: String): Flow<List<GroupDay>> = flowOf(emptyList())
        override suspend fun replaceGroupDays(teacherId: String, groupId: String, days: List<String>) = Result.success(Unit)
    }

    private class UiFakeTeacherRepo : TeacherRepository {
        private val teacher = Teacher(id = "teacher-1", fullName = "أ. مريم", email = "t@example.com")
        override fun getCurrentTeacher(): Flow<Teacher?> = flowOf(teacher)
        override suspend fun fetchCurrentTeacher() = teacher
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

    private class UiFakeStudentRepo : StudentRepository {
        private val students = MutableStateFlow<List<Student>>(emptyList())
        val savedBatches = mutableListOf<List<Student>>()

        override fun getStudents(): Flow<List<Student>> = students
        override fun getStudentsByGrade(gradeId: String) = students.map { it.filter { s -> s.gradeId == gradeId } }
        override suspend fun refreshStudents(): Result<List<Student>> = Result.success(students.value)
        override suspend fun getStudentById(studentId: String) = students.value.find { it.studentId == studentId }
        override suspend fun getStudentByCode(studentCode: String) = null
        override suspend fun addStudent(fullName: String, gradeId: String, parentPhone: String, hasWhatsApp: Boolean, alternativePhone: String?) =
            Result.success(SyncResult(Student(fullName = fullName, gradeId = gradeId, parentPhone = parentPhone), BatchSyncStatus.QUEUED_OFFLINE))
        override suspend fun updateStudent(student: Student) = Result.success(student)
        override suspend fun deleteStudent(studentId: String) = Result.success(SyncResult(Unit, BatchSyncStatus.QUEUED_OFFLINE))
        override fun searchStudents(query: String, gradeId: String?) = students
        override fun getStats(): Flow<TeacherStats> = flowOf(TeacherStats())

        override suspend fun addStudentsBulk(students: List<Student>): Result<Int> {
            savedBatches.add(students)
            this.students.value = students + this.students.value
            return Result.success(students.size)
        }
    }
}
