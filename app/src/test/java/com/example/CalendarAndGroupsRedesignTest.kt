package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.ArabicDateTimeFormatter
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.GroupDayMapper
import com.example.core.model.LessonCalendarEngine
import com.example.core.model.LessonSession
import com.example.core.model.Student
import com.example.core.model.Teacher
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseProvider
import com.example.data.local.mapper.toEntity
import com.example.data.repository.LessonSessionRemoteDataSource
import com.example.data.repository.LessonSessionRepository
import com.example.data.repository.MockAttendanceRepository
import com.example.data.repository.MockGradeRepository
import com.example.data.repository.MockGroupRepository
import com.example.data.repository.MockPaymentRepository
import com.example.data.repository.MockStudentRepository
import com.example.data.repository.MockTeacherRepository
import com.example.ui.calendar.LessonCalendarMode
import com.example.ui.calendar.LessonCalendarScreen
import com.example.ui.calendar.LessonCalendarViewModel
import com.example.ui.groups.GroupDetailsScreen
import com.example.ui.groups.GroupStatusFilter
import com.example.ui.groups.GroupsScreen
import com.example.ui.groups.GroupsUiState
import com.example.ui.groups.GroupsViewModel
import com.example.ui.theme.StudentManagerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CalendarAndGroupsRedesignTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var db: AppDatabase
    private val teacherId = "teacher_redesign_test"

    private class FakeLessonRemote : LessonSessionRemoteDataSource {
        val rows = mutableListOf<LessonSession>()
        override suspend fun fetchSessions(teacherId: String, fromDate: String, toDate: String) =
            rows.filter { it.teacherId == teacherId && it.sessionDate in fromDate..toDate }

        override suspend fun upsertSession(session: LessonSession): LessonSession {
            rows.removeAll { it.id == session.id }
            rows += session
            return session
        }

        override suspend fun deleteSession(teacherId: String, sessionId: String) {
            rows.removeAll { it.id == sessionId && it.teacherId == teacherId }
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor(Runnable::run)
            .setQueryExecutor(Runnable::run)
            .build()
        DatabaseProvider.setDatabase(db, context)
        SupabaseClientProvider.mockTeacherId = teacherId
        AccountSessionManager.setActiveTeacherId(teacherId)
    }

    @After
    fun tearDown() {
        runBlocking { AccountSessionManager.onSessionTerminated() }
        SupabaseClientProvider.mockTeacherId = null
        DatabaseProvider.resetForTesting()
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun arabicTimeFormatterFormatsWithoutSecondsOrOrphanHyphens() {
        assertEquals("1:00 م", ArabicDateTimeFormatter.formatTime12hAr("13:00:00"))
        assertEquals("9:05 ص", ArabicDateTimeFormatter.formatTime12hAr("09:05"))
        assertEquals("12:00 م", ArabicDateTimeFormatter.formatTime12hAr("12:00"))
        assertEquals("12:15 ص", ArabicDateTimeFormatter.formatTime12hAr("00:15"))
        assertEquals("1:00 م – 2:30 م", ArabicDateTimeFormatter.formatTimeRangeAr("13:00:00", "14:30:00"))
        assertEquals("1:00 م", ArabicDateTimeFormatter.formatTimeRangeAr("13:00", ""))
        assertEquals("", ArabicDateTimeFormatter.formatTimeRangeAr("", ""))
        assertEquals("ساعة ونصف", ArabicDateTimeFormatter.formatDurationAr("13:00:00", "14:30:00"))
    }

    @Test
    fun lessonCalendarPopulatesGradeLocationStudentCountAndHandlesEmptyDay() = runTest(testDispatcher) {
        val cairoZone = ZoneId.of("Africa/Cairo")
        val today = LocalDate.now(cairoZone)
        val tomorrow = today.plusDays(1)
        val todayCanonicalDay = GroupDayMapper.canonicalEnglishForCalendarDay(
            LessonCalendarEngine.dayOffsetForCalendar(today)
        )!!

        val group = Group(
            id = "00000000-0000-0000-0000-000000000101",
            teacherId = teacherId,
            gradeId = "grade_prep_1",
            name = "مجموعة التفوق",
            active = true,
            startTime = "13:00:00",
            endTime = "14:30:00",
            location = "سنتر النور"
        )
        runBlocking { db.groupDao().insertGroup(group.toEntity()) }

        val groupRepo = MockGroupRepository(
            initialGroups = listOf(group),
            initialGroupDays = listOf(GroupDay(teacherId, group.id, todayCanonicalDay))
        )
        val gradeRepo = MockGradeRepository()
        val studentRepo = MockStudentRepository(
            gradeRepository = gradeRepo,
            customStudents = listOf(
                Student("s1", "ST-1", "أحمد علي", "grade_prep_1", "01010000001", teacherId = teacherId, groupId = group.id),
                Student("s2", "ST-2", "سلمى حسن", "grade_prep_1", "01010000002", teacherId = teacherId, groupId = group.id)
            )
        )
        val lessonRepo = LessonSessionRepository(
            databaseProvider = { db },
            remote = FakeLessonRemote(),
            teacherIdProvider = { teacherId },
            sessionChecker = { it == teacherId },
            scheduleReminders = {}
        )
        val vm = LessonCalendarViewModel(
            groupRepository = groupRepo,
            lessonRepository = lessonRepo,
            teacherRepository = MockTeacherRepository(Teacher(id = teacherId, fullName = "أ. محمود", accountStatus = "active")),
            attendanceRepository = MockAttendanceRepository(),
            studentRepository = studentRepo,
            gradeRepository = gradeRepo
        )

        advanceUntilIdle()

        composeTestRule.setContent {
            StudentManagerTheme {
                LessonCalendarScreen(onNavigateBack = {}, onRecordAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        advanceUntilIdle()
        composeTestRule.waitForIdle()

        val item = vm.uiState.value.items.single()
        assertEquals("الأول الإعدادي", item.gradeName)
        assertEquals("سنتر النور", item.location)
        assertEquals(2, item.studentCount)

        composeTestRule.onNodeWithText("مجموعة التفوق").assertIsDisplayed()
        composeTestRule.onNodeWithText("الأول الإعدادي").assertIsDisplayed()
        composeTestRule.onNodeWithText("سنتر النور").assertIsDisplayed()

        vm.selectDate(tomorrow)
        advanceUntilIdle()
        composeTestRule.waitForIdle()

        assertTrue(vm.uiState.value.items.isEmpty())
        composeTestRule.onNodeWithTag("calendar_empty_state_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("calendar_date_picker_trigger").assertIsDisplayed()

        vm.selectMode(LessonCalendarMode.WEEK)
        advanceUntilIdle()
        assertEquals(tomorrow, vm.uiState.value.selectedDate)

        vm.createExtraSession(group.id, tomorrow.toString(), "16:00", "15:00", "مراجعة")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.errorMessage != null)
    }

    @Test
    fun groupsSearchFiltersSummaryAndStudentAssignmentWork() = runTest(testDispatcher) {
        val gradeRepo = MockGradeRepository().apply {
            runBlocking { addGrade(Grade("grade_sec_1", "الأول الثانوي", displayOrder = 4)) }
        }
        val grpA = Group("grp_a", teacherId, "grade_prep_1", "مجموعة الصباح", active = true, startTime = "09:00:00", endTime = "10:30:00", location = "قاعة 1")
        val grpB = Group("grp_b", teacherId, "grade_sec_1", "مجموعة المساء", active = false, startTime = "18:00:00", endTime = "19:30:00")

        val groupRepo = MockGroupRepository(
            initialGroups = listOf(grpA, grpB),
            initialGroupDays = listOf(GroupDay(teacherId, "grp_a", "SATURDAY"))
        )
        val s1 = Student("s1", "ST-1", "زياد طارق", "grade_prep_1", "01020000001", teacherId = teacherId, groupId = "grp_a")
        val s2 = Student("s2", "ST-2", "مريم سامي", "grade_prep_1", "01020000002", teacherId = teacherId, groupId = null)
        val studentRepo = MockStudentRepository(gradeRepository = gradeRepo, customStudents = listOf(s1, s2))

        val vm = GroupsViewModel(
            groupRepository = groupRepo,
            gradeRepository = gradeRepo,
            teacherRepository = MockTeacherRepository(Teacher(id = teacherId, fullName = "أ. محمود", accountStatus = "active")),
            studentRepository = studentRepo,
            attendanceRepository = MockAttendanceRepository(),
            paymentRepository = MockPaymentRepository()
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(1, state.activeGroupsCount)
        assertEquals(1, state.totalEnrolledStudentsCount)
        assertEquals(2, state.filteredGroups.size)

        vm.selectStatusFilter(GroupStatusFilter.ACTIVE)
        assertEquals(listOf("grp_a"), vm.uiState.value.filteredGroups.map { it.id })

        vm.selectStatusFilter(GroupStatusFilter.ALL)
        vm.selectDayFilter("السبت")
        assertEquals(listOf("grp_a"), vm.uiState.value.filteredGroups.map { it.id })

        vm.selectDayFilter(null)
        vm.onSearchQueryChange("المساء")
        assertEquals(listOf("grp_b"), vm.uiState.value.filteredGroups.map { it.id })
        vm.clearAllFilters()
        assertEquals(2, vm.uiState.value.filteredGroups.size)

        vm.assignStudentToGroup(s2, "grp_a")
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.groupStudentCounts["grp_a"])

        composeTestRule.setContent {
            StudentManagerTheme {
                GroupsScreen(onNavigateBack = {}, onStartAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("2 طالب").assertIsDisplayed()
        composeTestRule.onNodeWithText("9:00 ص – 10:30 ص").assertIsDisplayed()

        vm.onSearchQueryChange("غير موجود")
        advanceUntilIdle()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("groups_filtered_empty_card").assertExists()

    }

    @Test
    fun groupDetailsScreenShowsProtectedTotalsTab() {
        val grpA = Group("grp_a", teacherId, "grade_prep_1", "مجموعة الصباح", active = true, startTime = "09:00:00", endTime = "10:30:00", location = "قاعة 1")
        val state = GroupsUiState(
            groups = listOf(grpA),
            filteredGroups = listOf(grpA)
        )
        composeTestRule.setContent {
            StudentManagerTheme {
                GroupDetailsScreen(
                    group = grpA,
                    uiState = state,
                    onNavigateBack = {},
                    onEditGroup = {},
                    onStartAttendance = {},
                    onManageAssessments = {},
                    onAssignStudentToGroup = { _, _ -> },
                    isTotalsUnlocked = false
                )
            }
        }
        composeTestRule.onNodeWithTag("group_detail_tab_collections").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("الإجماليات المالية محمية برمز الخصوصية. افتح القفل من تبويب التحصيلات لعرض المبالغ الإجمالية.").assertIsDisplayed()
    }

    @Test
    fun calendarSessionDetailsAttendanceRoutingWeekMonthConsistencyAndConflictBlockingWork() = runTest(testDispatcher) {
        val cairoZone = ZoneId.of("Africa/Cairo")
        val today = LocalDate.now(cairoZone)
        val todayCanonicalDay = GroupDayMapper.canonicalEnglishForCalendarDay(
            LessonCalendarEngine.dayOffsetForCalendar(today)
        )!!

        val group = Group(
            id = "00000000-0000-0000-0000-000000000301",
            teacherId = teacherId,
            gradeId = "grade_prep_1",
            name = "مجموعة النخبة",
            active = true,
            startTime = "14:00:00",
            endTime = "15:30:00",
            location = "قاعة 3"
        )
        runBlocking { db.groupDao().insertGroup(group.toEntity()) }

        val groupRepo = MockGroupRepository(
            initialGroups = listOf(group),
            initialGroupDays = listOf(GroupDay(teacherId, group.id, todayCanonicalDay))
        )
        val gradeRepo = MockGradeRepository()
        val s1 = Student("st_t1", "ST-11", "عمر سامح", "grade_prep_1", "01030000001", teacherId = teacherId, groupId = group.id)
        val studentRepo = MockStudentRepository(gradeRepository = gradeRepo, customStudents = listOf(s1))
        val attendanceRepo = MockAttendanceRepository().apply {
            runBlocking {
                recordOrUpdateAttendance(s1.studentId, today.toString(), com.example.core.model.AttendanceStatus.PRESENT, groupId = group.id)
                // Re-recording on same date/student does not duplicate
                recordOrUpdateAttendance(s1.studentId, today.toString(), com.example.core.model.AttendanceStatus.LATE, groupId = group.id)
            }
        }
        val lessonRepo = LessonSessionRepository(
            databaseProvider = { db },
            remote = FakeLessonRemote(),
            teacherIdProvider = { teacherId },
            sessionChecker = { it == teacherId },
            scheduleReminders = {}
        )
        val calVm = LessonCalendarViewModel(
            groupRepository = groupRepo,
            lessonRepository = lessonRepo,
            teacherRepository = MockTeacherRepository(Teacher(id = teacherId, fullName = "أ. محمود", accountStatus = "active")),
            attendanceRepository = attendanceRepo,
            studentRepository = studentRepo,
            gradeRepository = gradeRepo
        )
        var capturedAttendanceArgs: Pair<String, String>? = null
        var capturedGroupDetailsId: String? = null
        composeTestRule.setContent {
            StudentManagerTheme {
                LessonCalendarScreen(
                    onNavigateBack = {},
                    onRecordAttendance = { gId, sDate -> capturedAttendanceArgs = gId to sDate },
                    viewModel = calVm,
                    onOpenGroupDetails = { gId -> capturedGroupDetailsId = gId }
                )
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            advanceUntilIdle()
            !calVm.uiState.value.isLoading && calVm.uiState.value.items.isNotEmpty()
        }
        composeTestRule.waitForIdle()

        val dayItems = calVm.uiState.value.items
        assertEquals(1, dayItems.size)
        assertEquals(1, dayItems.single().attendanceStats.recordedCount)

        calVm.selectMode(LessonCalendarMode.WEEK)
        advanceUntilIdle()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            advanceUntilIdle()
            calVm.uiState.value.mode == LessonCalendarMode.WEEK &&
                calVm.uiState.value.items.any { it.session.sessionDate == today.toString() }
        }
        val weekToday = calVm.uiState.value.items.filter { it.session.sessionDate == today.toString() }
        assertEquals(dayItems.map { it.session.id }, weekToday.map { it.session.id })

        calVm.selectMode(LessonCalendarMode.MONTH)
        advanceUntilIdle()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            advanceUntilIdle()
            calVm.uiState.value.mode == LessonCalendarMode.MONTH &&
                calVm.uiState.value.items.any { it.session.sessionDate == today.toString() }
        }
        val monthToday = calVm.uiState.value.items.filter { it.session.sessionDate == today.toString() }
        assertEquals(dayItems.map { it.session.id }, monthToday.map { it.session.id })
        calVm.selectMode(LessonCalendarMode.DAY)
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            advanceUntilIdle()
            calVm.uiState.value.mode == LessonCalendarMode.DAY &&
                calVm.uiState.value.items.isNotEmpty()
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("lesson_card_${dayItems.single().session.id}").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("lesson_session_details_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sheet_open_group_details_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(group.id, capturedGroupDetailsId)

        // Open sheet again and trigger attendance -> passes exact groupId and sessionDate
        composeTestRule.onNodeWithTag("lesson_card_${dayItems.single().session.id}").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sheet_record_attendance_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(group.id to today.toString(), capturedAttendanceArgs)

        // GroupsViewModel: saving conflicting active group is blocked & transferring student keeps attendance
        val group2 = Group("grp_target", teacherId, "grade_prep_1", "مجموعة بديلة", active = true, startTime = "18:00:00", endTime = "19:00:00")
        groupRepo.createGroup(group2)
        val groupsVm = GroupsViewModel(
            groupRepository = groupRepo,
            gradeRepository = gradeRepo,
            teacherRepository = MockTeacherRepository(Teacher(id = teacherId, fullName = "أ. محمود", accountStatus = "active")),
            studentRepository = studentRepo,
            attendanceRepository = attendanceRepo,
            lessonRepository = lessonRepo,
            paymentRepository = MockPaymentRepository()
        )
        advanceUntilIdle()

        groupsVm.openAddDialog()
        groupsVm.onFormNameChange("مجموعة متعارضة")
        groupsVm.onFormGradeChange("grade_prep_1")
        groupsVm.onFormDayToggle("السبت") // clear default if not today, ensure todayCanonicalDay selected
        val todayArabic = ArabicDateTimeFormatter.dayNameAr(today.dayOfWeek)
        if (!groupsVm.uiState.value.formDays.contains(todayArabic)) {
            groupsVm.onFormDayToggle(todayArabic)
        }
        groupsVm.onFormStartTimeChange("14:30")
        groupsVm.onFormEndTimeChange("16:00")
        groupsVm.saveGroup()
        advanceUntilIdle()
        assertTrue(groupsVm.uiState.value.formError != null)
        assertTrue(groupsVm.uiState.value.showAddEditDialog)
        assertEquals(2, groupsVm.uiState.value.groups.size)

        // Transfer student to grp_target: student moves, attendance history stays intact
        groupsVm.assignStudentToGroup(s1, "grp_target")
        advanceUntilIdle()
        assertEquals(0, groupsVm.uiState.value.groupStudentCounts[group.id])
        assertEquals(1, groupsVm.uiState.value.groupStudentCounts["grp_target"])
        assertEquals(1, groupsVm.uiState.value.allAttendanceRecords.count { it.studentId == s1.studentId })
    }
}
