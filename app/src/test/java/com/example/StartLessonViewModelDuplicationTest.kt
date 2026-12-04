package com.example

import com.example.core.model.*
import com.example.data.repository.*
import com.example.ui.start_lesson.StartLessonViewModel
import com.example.data.SupabaseClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StartLessonViewModelDuplicationTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testFinishLessonDuplicationPrevention() = runTest {
        val viewModel = StartLessonViewModel(
            gradeRepository = MockGradeRepository(),
            studentRepository = MockStudentRepository(),
            attendanceRepository = MockAttendanceRepository(),
            recitationRepository = MockRecitationRepository(),
            homeworkRepository = MockHomeworkRepository(),
            examRepository = MockExamRepository(),
            paymentRepository = MockPaymentRepository(),
            notificationEventRepository = NotificationEventRepositoryMock()
        )
        testDispatcher.scheduler.advanceUntilIdle()

        viewModel.finishLesson()
        
        // Assert saving state while background coroutine is pending
        assertTrue(viewModel.uiState.value.isSaving)
        
        // Assert that a second call while saving does nothing or is ignored
        viewModel.finishLesson()
        assertTrue(viewModel.uiState.value.isSaving)

        // Advance to let saving finish
        testDispatcher.scheduler.advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isSaving)
        assertTrue(viewModel.uiState.value.isFinished)
    }
    @Test
    fun groupScan_reportsPreviousLessonAbsenceAndRejectsOtherGroupStudents() = runTest {
        SupabaseClientProvider.mockTeacherId = "t1"
        try {
            val groupId = "start_lesson_group"
            val otherGroupId = "start_lesson_other_group"
            val group = Group(
                id = groupId,
                teacherId = "t1",
                gradeId = "grade_1",
                name = "مجموعة الحصة",
                startTime = "09:00",
                endTime = "10:00"
            )
            val previouslyAbsent = Student(
                studentId = "start_absent_student",
                teacherId = "t1",
                gradeId = "grade_1",
                groupId = groupId,
                fullName = "طالب غائب سابقًا",
                studentCode = "START_ABSENT"
            )
            val groupMember = Student(
                studentId = "start_present_student",
                teacherId = "t1",
                gradeId = "grade_1",
                groupId = groupId,
                fullName = "طالب من المجموعة",
                studentCode = "START_PRESENT"
            )
            val otherGroupStudent = Student(
                studentId = "start_other_student",
                teacherId = "t1",
                gradeId = "grade_1",
                groupId = otherGroupId,
                fullName = "طالب من مجموعة أخرى",
                studentCode = "START_OTHER"
            )
            val attendanceRepository = MockAttendanceRepository()
            val previousDate = LocalDate.now().minusDays(1).format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE)
            attendanceRepository.recordOrUpdateAttendance(
                previouslyAbsent.studentId,
                previousDate,
                AttendanceStatus.ABSENT,
                groupId = groupId
            )
            attendanceRepository.recordOrUpdateAttendance(
                groupMember.studentId,
                previousDate,
                AttendanceStatus.PRESENT,
                groupId = groupId
            )

            val gradeRepository = MockGradeRepository()
            val viewModel = StartLessonViewModel(
                gradeRepository = gradeRepository,
                studentRepository = MockStudentRepository(
                    gradeRepository = gradeRepository,
                    customStudents = listOf(previouslyAbsent, groupMember, otherGroupStudent)
                ),
                attendanceRepository = attendanceRepository,
                recitationRepository = MockRecitationRepository(),
                homeworkRepository = MockHomeworkRepository(),
                examRepository = MockExamRepository(),
                paymentRepository = MockPaymentRepository(),
                notificationEventRepository = NotificationEventRepositoryMock(),
                groupRepository = MockGroupRepository(initialGroups = listOf(group))
            )
            testDispatcher.scheduler.advanceUntilIdle()

            viewModel.selectGroup(groupId)
            testDispatcher.scheduler.advanceUntilIdle()

            assertTrue(viewModel.uiState.value.previousLessonAbsentStudentIds.contains(previouslyAbsent.studentId))
            assertFalse(viewModel.uiState.value.previousLessonAbsentStudentIds.contains(groupMember.studentId))

            viewModel.processScannedBarcode(previouslyAbsent.studentCode)
            assertTrue(
                viewModel.uiState.value.scanFeedback?.type ==
                    com.example.ui.attendance.ScanResultType.SUCCESS_PRESENT_AFTER_PREVIOUS_ABSENCE
            )
            assertTrue(viewModel.uiState.value.presentStudentIds.contains(previouslyAbsent.studentId))

            viewModel.processScannedBarcode(otherGroupStudent.studentCode)
            assertTrue(
                viewModel.uiState.value.scanFeedback?.type ==
                    com.example.ui.attendance.ScanResultType.WRONG_GROUP
            )
            assertFalse(viewModel.uiState.value.presentStudentIds.contains(otherGroupStudent.studentId))
        } finally {
            SupabaseClientProvider.mockTeacherId = null
        }
    }

}
