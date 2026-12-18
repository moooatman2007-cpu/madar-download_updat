package com.example

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.AttendanceStatus
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.GroupDayMapper
import com.example.core.model.LessonCalendarEngine
import com.example.core.model.LessonPayment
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
import com.example.data.repository.ThemeMode
import com.example.ui.calendar.LessonCalendarMode
import com.example.ui.calendar.LessonCalendarScreen
import com.example.ui.calendar.LessonCalendarViewModel
import com.example.ui.groups.AddEditGroupFormContent
import com.example.ui.groups.GroupDetailsScreen
import com.example.ui.groups.GroupsScreen
import com.example.ui.groups.GroupsUiState
import com.example.ui.groups.GroupsViewModel
import com.example.ui.theme.StudentManagerTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h780dp-xhdpi", sdk = [36])
class CalendarAndGroupsRedesignScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var db: AppDatabase
    private val teacherId = "teacher_screenshot"
    private val today = LocalDate.now(ZoneId.of("Africa/Cairo"))
    private val todayCanonical = GroupDayMapper.canonicalEnglishForCalendarDay(
        LessonCalendarEngine.dayOffsetForCalendar(today)
    )!!
    private val nextCanonical = GroupDayMapper.canonicalEnglishForCalendarDay(
        LessonCalendarEngine.dayOffsetForCalendar(today.plusDays(2))
    )!!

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
    }

    private fun buildRichCalendarViewModel(emptyDay: Boolean = false): LessonCalendarViewModel {
        val gradeRepo = MockGradeRepository().apply {
            runBlocking { addGrade(Grade("grade_sec_1", "الأول الثانوي", displayOrder = 4)) }
        }
        val grp1 = Group(
            id = "00000000-0000-0000-0000-000000000201",
            teacherId = teacherId,
            gradeId = "grade_prep_1",
            name = "مجموعة التفوق - صباحي",
            active = true,
            startTime = "09:00:00",
            endTime = "10:30:00",
            location = "سنتر النور - قاعة أ"
        )
        val grp2 = Group(
            id = "00000000-0000-0000-0000-000000000202",
            teacherId = teacherId,
            gradeId = "grade_sec_1",
            name = "مجموعة الأوائل - مسائي",
            active = true,
            startTime = "16:00:00",
            endTime = "17:30:00",
            location = "قاعة المستقبل"
        )
        val grp3 = Group(
            id = "00000000-0000-0000-0000-000000000203",
            teacherId = teacherId,
            gradeId = "grade_prep_1",
            name = "مجموعة الفجر",
            active = true,
            startTime = "20:00:00",
            endTime = "21:30:00"
        )
        runBlocking {
            db.groupDao().insertGroup(grp1.toEntity())
            db.groupDao().insertGroup(grp2.toEntity())
            db.groupDao().insertGroup(grp3.toEntity())
        }

        val days = if (emptyDay) {
            listOf(GroupDay(teacherId, grp1.id, nextCanonical))
        } else {
            listOf(
                GroupDay(teacherId, grp1.id, todayCanonical),
                GroupDay(teacherId, grp2.id, todayCanonical),
                GroupDay(teacherId, grp3.id, todayCanonical),
                GroupDay(teacherId, grp2.id, nextCanonical)
            )
        }

        val students = listOf(
            Student("st1", "ST-1", "أحمد محمود", "grade_prep_1", "01011111111", teacherId = teacherId, groupId = grp1.id),
            Student("st2", "ST-2", "سلمى خالد", "grade_prep_1", "01022222222", teacherId = teacherId, groupId = grp1.id),
            Student("st3", "ST-3", "يوسف عماد", "grade_sec_1", "01033333333", teacherId = teacherId, groupId = grp2.id)
        )
        val attendanceRepo = MockAttendanceRepository().apply {
            runBlocking {
                recordOrUpdateAttendance("st1", today.toString(), AttendanceStatus.PRESENT, groupId = grp1.id)
                recordOrUpdateAttendance("st2", today.toString(), AttendanceStatus.PRESENT, groupId = grp1.id)
            }
        }
        val completedId = LessonCalendarEngine.generateRegularSessions(teacherId, listOf(grp1), days, today, today).firstOrNull()?.id
        val lessonRepo = LessonSessionRepository(
            databaseProvider = { db },
            remote = FakeLessonRemote().apply {
                if (!emptyDay && completedId != null) {
                    rows += LessonSession(
                        id = completedId,
                        teacherId = teacherId,
                        groupId = grp1.id,
                        sessionDate = today.toString(),
                        startTime = "09:00",
                        endTime = "10:30",
                        status = LessonSession.STATUS_COMPLETED
                    )
                }
            },
            teacherIdProvider = { teacherId },
            sessionChecker = { it == teacherId },
            scheduleReminders = {}
        )
        return LessonCalendarViewModel(
            groupRepository = MockGroupRepository(initialGroups = listOf(grp1, grp2, grp3), initialGroupDays = days),
            lessonRepository = lessonRepo,
            teacherRepository = MockTeacherRepository(Teacher(id = teacherId, fullName = "أ. محمد", accountStatus = "active")),
            attendanceRepository = attendanceRepo,
            studentRepository = MockStudentRepository(gradeRepository = gradeRepo, customStudents = students),
            gradeRepository = gradeRepo
        )
    }

    private fun buildRichGroupsViewModel(emptyGroups: Boolean = false): GroupsViewModel {
        val gradeRepo = MockGradeRepository().apply {
            runBlocking { addGrade(Grade("grade_sec_1", "الأول الثانوي", displayOrder = 4)) }
        }
        val groups = if (emptyGroups) {
            emptyList()
        } else {
            listOf(
                Group("grp_1", teacherId, "grade_prep_1", "مجموعة التفوق", active = true, startTime = "13:00:00", endTime = "14:30:00", capacity = 25, location = "سنتر النور - قاعة 2"),
                Group("grp_2", teacherId, "grade_sec_1", "مجموعة الأوائل", active = true, startTime = "17:00:00", endTime = "18:30:00", capacity = 20),
                Group("grp_3", teacherId, "grade_prep_1", "مجموعة المراجعة", active = false, startTime = "19:00:00", endTime = "20:00:00")
            )
        }
        val days = if (emptyGroups) emptyList() else listOf(
            GroupDay(teacherId, "grp_1", "SATURDAY"),
            GroupDay(teacherId, "grp_1", "TUESDAY"),
            GroupDay(teacherId, "grp_1", todayCanonical),
            GroupDay(teacherId, "grp_2", "SUNDAY"),
            GroupDay(teacherId, "grp_2", "WEDNESDAY")
        )
        val students = listOf(
            Student("st1", "ST-101", "أحمد خالد منصور", "grade_prep_1", "01011111111", teacherId = teacherId, groupId = "grp_1"),
            Student("st2", "ST-102", "سارة محمود فتحي", "grade_prep_1", "01022222222", teacherId = teacherId, groupId = "grp_1"),
            Student("st3", "ST-103", "يوسف علي حسن", "grade_prep_1", "01033333333", teacherId = teacherId, groupId = null)
        )
        val payments = listOf(
            LessonPayment("p1", "st1", teacherId, year = today.year, month = today.monthValue, amount = 300.0, paidAmount = 300.0, isPaid = true),
            LessonPayment("p2", "st2", teacherId, year = today.year, month = today.monthValue, amount = 300.0, paidAmount = 150.0, isPaid = false)
        )
        val attendanceRepo = MockAttendanceRepository().apply {
            runBlocking {
                recordOrUpdateAttendance("st1", today.toString(), AttendanceStatus.PRESENT, groupId = "grp_1")
                recordOrUpdateAttendance("st2", today.toString(), AttendanceStatus.LATE, groupId = "grp_1")
            }
        }
        return GroupsViewModel(
            groupRepository = MockGroupRepository(initialGroups = groups, initialGroupDays = days),
            gradeRepository = gradeRepo,
            teacherRepository = MockTeacherRepository(Teacher(id = teacherId, fullName = "أ. محمد", accountStatus = "active")),
            studentRepository = MockStudentRepository(gradeRepository = gradeRepo, customStudents = students),
            attendanceRepository = attendanceRepo,
            paymentRepository = MockPaymentRepository(payments)
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun AddGroupFormPreview(themeMode: ThemeMode) {
        val grades = listOf(
            Grade("grade_prep_1", "الأول الإعدادي", displayOrder = 1),
            Grade("grade_sec_1", "الأول الثانوي", displayOrder = 4)
        )
        val state = GroupsUiState(
            isLoading = false,
            grades = grades,
            showAddEditDialog = true,
            formName = "مجموعة التفوق - إعدادي",
            formStage = "إعدادي",
            formGradeId = "grade_prep_1",
            formLocation = "سنتر النور - قاعة 2",
            formDays = listOf("السبت", "الثلاثاء"),
            formStartTime = "13:00",
            formEndTime = "14:30",
            formCapacity = "25",
            formActive = true,
            formConflictHint = null
        )
        StudentManagerTheme(themeMode = themeMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(BottomSheetDefaults.ScrimColor),
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AddEditGroupFormContent(
                        uiState = state,
                        onClose = {},
                        onNameChange = {},
                        onStageChange = {},
                        onGradeChange = {},
                        onLocationChange = {},
                        onDayToggle = {},
                        onStartTimeChange = {},
                        onEndTimeChange = {},
                        onDurationPreset = {},
                        onCapacityChange = {},
                        onActiveChange = {},
                        onViewGroup = {},
                        onSave = {}
                    )
                }
            }
        }
    }

    @Test
    fun captureCalendarDayWithSessions_light() {
        val vm = buildRichCalendarViewModel(emptyDay = false)
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                LessonCalendarScreen(onNavigateBack = {}, onRecordAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_calendar_day_light.png")
    }

    @Test
    fun captureCalendarDayWithSessions_dark() {
        val vm = buildRichCalendarViewModel(emptyDay = false)
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.DARK) {
                LessonCalendarScreen(onNavigateBack = {}, onRecordAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_calendar_day_dark.png")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi", sdk = [36])
    fun captureCalendarDayWithSessions_w320() {
        val vm = buildRichCalendarViewModel(emptyDay = false)
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                LessonCalendarScreen(onNavigateBack = {}, onRecordAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_calendar_day_w320.png")
    }

    @Test
    fun captureCalendarDayEmpty_light() {
        val vm = buildRichCalendarViewModel(emptyDay = true)
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                LessonCalendarScreen(onNavigateBack = {}, onRecordAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_calendar_empty_light.png")
    }

    @Test
    fun captureCalendarDayEmpty_dark() {
        val vm = buildRichCalendarViewModel(emptyDay = true)
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.DARK) {
                LessonCalendarScreen(onNavigateBack = {}, onRecordAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_calendar_empty_dark.png")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi", sdk = [36])
    fun captureCalendarDayEmpty_w320() {
        val vm = buildRichCalendarViewModel(emptyDay = true)
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                LessonCalendarScreen(onNavigateBack = {}, onRecordAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_calendar_empty_w320.png")
    }

    @Test
    fun captureCalendarWeekView_light() {
        val vm = buildRichCalendarViewModel(emptyDay = false).apply { selectMode(LessonCalendarMode.WEEK) }
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                LessonCalendarScreen(onNavigateBack = {}, onRecordAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_calendar_week_light.png")
    }

    @Test
    fun captureCalendarWeekView_dark() {
        val vm = buildRichCalendarViewModel(emptyDay = false).apply { selectMode(LessonCalendarMode.WEEK) }
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.DARK) {
                LessonCalendarScreen(onNavigateBack = {}, onRecordAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_calendar_week_dark.png")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi", sdk = [36])
    fun captureCalendarWeekView_w320() {
        val vm = buildRichCalendarViewModel(emptyDay = false).apply { selectMode(LessonCalendarMode.WEEK) }
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                LessonCalendarScreen(onNavigateBack = {}, onRecordAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_calendar_week_w320.png")
    }

    @Test
    fun captureCalendarMonthView_light() {
        val vm = buildRichCalendarViewModel(emptyDay = false).apply { selectMode(LessonCalendarMode.MONTH) }
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                LessonCalendarScreen(onNavigateBack = {}, onRecordAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_calendar_month_light.png")
    }

    @Test
    fun captureCalendarMonthView_dark() {
        val vm = buildRichCalendarViewModel(emptyDay = false).apply { selectMode(LessonCalendarMode.MONTH) }
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.DARK) {
                LessonCalendarScreen(onNavigateBack = {}, onRecordAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_calendar_month_dark.png")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi", sdk = [36])
    fun captureCalendarMonthView_w320() {
        val vm = buildRichCalendarViewModel(emptyDay = false).apply { selectMode(LessonCalendarMode.MONTH) }
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                LessonCalendarScreen(onNavigateBack = {}, onRecordAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_calendar_month_w320.png")
    }

    @Test
    fun captureGroupsList_light() {
        val vm = buildRichGroupsViewModel(emptyGroups = false)
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                GroupsScreen(onNavigateBack = {}, onStartAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_groups_list_light.png")
    }

    @Test
    fun captureGroupsList_dark() {
        val vm = buildRichGroupsViewModel(emptyGroups = false)
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.DARK) {
                GroupsScreen(onNavigateBack = {}, onStartAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_groups_list_dark.png")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi", sdk = [36])
    fun captureGroupsList_w320() {
        val vm = buildRichGroupsViewModel(emptyGroups = false)
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                GroupsScreen(onNavigateBack = {}, onStartAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_groups_list_w320.png")
    }

    @Test
    fun captureGroupsEmpty_light() {
        val vm = buildRichGroupsViewModel(emptyGroups = true)
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                GroupsScreen(onNavigateBack = {}, onStartAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_groups_empty_light.png")
    }

    @Test
    fun captureGroupsEmpty_dark() {
        val vm = buildRichGroupsViewModel(emptyGroups = true)
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.DARK) {
                GroupsScreen(onNavigateBack = {}, onStartAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_groups_empty_dark.png")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi", sdk = [36])
    fun captureGroupsEmpty_w320() {
        val vm = buildRichGroupsViewModel(emptyGroups = true)
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                GroupsScreen(onNavigateBack = {}, onStartAttendance = { _, _ -> }, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_groups_empty_w320.png")
    }

    @Test
    fun captureAddEditGroupForm_light() {
        composeTestRule.setContent { AddGroupFormPreview(ThemeMode.LIGHT) }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_group_form_light.png")
    }

    @Test
    fun captureAddEditGroupForm_dark() {
        composeTestRule.setContent { AddGroupFormPreview(ThemeMode.DARK) }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_group_form_dark.png")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi", sdk = [36])
    fun captureAddEditGroupForm_w320() {
        composeTestRule.setContent { AddGroupFormPreview(ThemeMode.LIGHT) }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_group_form_w320.png")
    }

    @Test
    fun captureGroupDetails_light() {
        val vm = buildRichGroupsViewModel(emptyGroups = false)
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                val state = vm.uiState.value
                val group = state.groups.firstOrNull()
                if (group != null) {
                    GroupDetailsScreen(
                        group = group,
                        uiState = state,
                        onNavigateBack = {},
                        onEditGroup = {},
                        onStartAttendance = {},
                        onManageAssessments = {},
                        onAssignStudentToGroup = { _, _ -> }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_group_details_light.png")
    }

    @Test
    fun captureGroupDetails_dark() {
        val vm = buildRichGroupsViewModel(emptyGroups = false)
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.DARK) {
                val state = vm.uiState.value
                val group = state.groups.firstOrNull()
                if (group != null) {
                    GroupDetailsScreen(
                        group = group,
                        uiState = state,
                        onNavigateBack = {},
                        onEditGroup = {},
                        onStartAttendance = {},
                        onManageAssessments = {},
                        onAssignStudentToGroup = { _, _ -> }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_group_details_dark.png")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi", sdk = [36])
    fun captureGroupDetails_w320() {
        val vm = buildRichGroupsViewModel(emptyGroups = false)
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                val state = vm.uiState.value
                val group = state.groups.firstOrNull()
                if (group != null) {
                    GroupDetailsScreen(
                        group = group,
                        uiState = state,
                        onNavigateBack = {},
                        onEditGroup = {},
                        onStartAttendance = {},
                        onManageAssessments = {},
                        onAssignStudentToGroup = { _, _ -> }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/redesign_group_details_w320.png")
    }
}
