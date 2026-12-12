package com.example

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.GroupDayMapper
import com.example.core.model.Student
import com.example.core.model.SupabaseGroupDayDto
import com.example.core.model.Teacher
import com.example.core.model.toSupabaseDto
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseProvider
import com.example.data.local.entity.OutboxEntity
import com.example.data.repository.GroupRemoteDataSource
import com.example.data.repository.MockAttendanceRepository
import com.example.data.repository.MockExamRepository
import com.example.data.repository.MockGradeRepository
import com.example.data.repository.MockHomeworkRepository
import com.example.data.repository.MockRecitationRepository
import com.example.data.repository.MockStudentRepository
import com.example.data.repository.MockTeacherRepository
import com.example.data.repository.SupabaseGroupRepository
import com.example.data.sync.OutboxRemoteDependencies
import com.example.data.sync.OutboxSyncWorker
import com.example.ui.groups.AddEditGroupFormContent
import com.example.ui.groups.GroupsScreen
import com.example.ui.groups.GroupsViewModel
import com.example.ui.home.HomeViewModel
import com.example.ui.theme.StudentManagerTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.UnknownHostException
import java.util.Calendar

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GroupDaysMappingAndSaveTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var db: AppDatabase
    private var activeTeacherId: String? = "teacher_A"

    private class InMemoryGroupBackend : GroupRemoteDataSource {
        val remoteGroups = mutableMapOf<String, Group>()
        val remoteGroupDays = mutableListOf<GroupDay>()
        var failNetwork: Boolean = false
        var insertGroupDaysCalls: Int = 0
        var deleteGroupDaysCalls: Int = 0

        override suspend fun fetchGroups(teacherId: String): List<Group> {
            if (failNetwork) throw UnknownHostException("offline")
            return remoteGroups.values.filter { it.teacherId == teacherId }
        }

        override suspend fun fetchGroupDays(teacherId: String): List<GroupDay> {
            if (failNetwork) throw UnknownHostException("offline")
            return remoteGroupDays.filter { it.teacherId == teacherId }
        }

        override suspend fun fetchGroupById(teacherId: String, groupId: String): Group? {
            if (failNetwork) throw UnknownHostException("offline")
            return remoteGroups[groupId]?.takeIf { it.teacherId == teacherId }
        }

        override suspend fun fetchGroupDaysForGroup(teacherId: String, groupId: String): List<GroupDay> {
            if (failNetwork) throw UnknownHostException("offline")
            return remoteGroupDays.filter { it.teacherId == teacherId && it.groupId == groupId }
        }

        override suspend fun createGroup(group: Group): Group {
            if (failNetwork) throw UnknownHostException("offline")
            remoteGroups[group.id] = group
            return group
        }

        override suspend fun updateGroup(group: Group): Group {
            if (failNetwork) throw UnknownHostException("offline")
            remoteGroups[group.id] = group
            return group
        }

        override suspend fun setGroupActive(teacherId: String, groupId: String, active: Boolean): Group? {
            if (failNetwork) throw UnknownHostException("offline")
            val existing = remoteGroups[groupId]?.takeIf { it.teacherId == teacherId } ?: return null
            val updated = existing.copy(active = active)
            remoteGroups[groupId] = updated
            return updated
        }

        override suspend fun hasStudentsInGroup(teacherId: String, groupId: String): Boolean = false
        override suspend fun hasAttendanceInGroup(teacherId: String, groupId: String): Boolean = false

        override suspend fun deleteGroupDays(teacherId: String, groupId: String) {
            deleteGroupDaysCalls++
            if (failNetwork) throw UnknownHostException("offline")
            remoteGroupDays.removeAll { it.teacherId == teacherId && it.groupId == groupId }
        }

        override suspend fun insertGroupDays(days: List<GroupDay>) {
            insertGroupDaysCalls++
            if (failNetwork) throw UnknownHostException("offline")
            val dtos = days.map { it.toSupabaseDto() }
            val allowed = GroupDayMapper.CANONICAL_ENGLISH_DAYS.toSet()
            dtos.forEach { dto ->
                require(dto.dayOfWeek in allowed) { "CHECK constraint violation: ${dto.dayOfWeek}" }
                remoteGroupDays.add(
                    GroupDay(teacherId = dto.teacherId, groupId = dto.groupId, dayOfWeek = dto.dayOfWeek)
                )
            }
        }

        override suspend fun deleteGroupRow(teacherId: String, groupId: String) {
            if (failNetwork) throw UnknownHostException("offline")
            remoteGroups.remove(groupId)
        }

        override suspend fun fetchStudentById(teacherId: String, studentId: String): Student? = null
        override suspend fun updateStudentGroup(teacherId: String, studentId: String, groupId: String?): Student {
            throw UnsupportedOperationException()
        }
    }

    private lateinit var backend: InMemoryGroupBackend
    private lateinit var groupRepo: SupabaseGroupRepository
    private lateinit var gradeRepo: MockGradeRepository
    private lateinit var teacherRepo: MockTeacherRepository
    private lateinit var studentRepo: MockStudentRepository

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

        activeTeacherId = "teacher_A"
        SupabaseClientProvider.mockTeacherId = "teacher_A"
        AccountSessionManager.setActiveTeacherId("teacher_A")

        backend = InMemoryGroupBackend()
        groupRepo = SupabaseGroupRepository(
            remoteDataSource = backend,
            teacherIdProvider = { activeTeacherId },
            sessionActiveChecker = { id -> activeTeacherId != null && activeTeacherId == id },
            ioDispatcher = testDispatcher,
            groupDaoProvider = { db.groupDao() },
            groupDayDaoProvider = { db.groupDayDao() },
            studentDaoProvider = { db.studentDao() },
            outboxDaoProvider = { db.outboxDao() },
            transactionRunner = { block -> db.withTransaction { block() } },
            outboxScheduler = { }
        )

        gradeRepo = MockGradeRepository()
        teacherRepo = MockTeacherRepository(
            Teacher(id = "teacher_A", email = "a@madar.test", fullName = "أ. أحمد", accountStatus = "active")
        )
        studentRepo = MockStudentRepository(gradeRepo, emptyList())
    }

    @After
    fun tearDown() {
        SupabaseClientProvider.mockTeacherId = null
        AccountSessionManager.setActiveTeacherId(null)
        db.close()
        DatabaseProvider.resetForTesting()
        Dispatchers.resetMain()
    }

    private fun createGroupsViewModel() = GroupsViewModel(
        groupRepository = groupRepo,
        gradeRepository = gradeRepo,
        teacherRepository = teacherRepo,
        studentRepository = studentRepo
    )

    @Test
    fun invalidGroupTimeIsRejectedBeforeSaving() = runTest(testDispatcher) {
        val vm = createGroupsViewModel()
        advanceUntilIdle()

        vm.openAddDialog()
        vm.onFormNameChange("مجموعة بوقت غير صالح")
        vm.onFormGradeChange("grade_prep_1")
        vm.onFormStartTimeChange("25:99")
        vm.onFormEndTimeChange("26:00")
        vm.saveGroup()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.formError?.contains("وقت البدء") == true)
        assertTrue(backend.remoteGroups.isEmpty())
    }

    @Test
    fun zeroGroupCapacityIsRejectedBeforeSaving() = runTest(testDispatcher) {
        val vm = createGroupsViewModel()
        advanceUntilIdle()

        vm.openAddDialog()
        vm.onFormNameChange("مجموعة بسعة غير صالحة")
        vm.onFormGradeChange("grade_prep_1")
        vm.onFormCapacityChange("0")
        vm.saveGroup()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.formError?.contains("السعة القصوى") == true)
        assertTrue(backend.remoteGroups.isEmpty())
    }

    @Test
    fun selectingSaturdaySavesCanonicalSATURDAYToRoomOutboxAndSupabase() = runTest(testDispatcher) {
        val vm = createGroupsViewModel()
        advanceUntilIdle()

        vm.openAddDialog()
        vm.onFormNameChange("مجموعة السبت")
        vm.onFormGradeChange("grade_prep_1")
        // openAddDialog selects "السبت" by default
        assertEquals(listOf("السبت"), vm.uiState.value.formDays)

        vm.saveGroup()
        advanceUntilIdle()

        assertNull(vm.uiState.value.formError)
        assertFalse(vm.uiState.value.showAddEditDialog)

        val savedGroup = backend.remoteGroups.values.single()
        // Supabase backend received SATURDAY (full uppercase CHECK value)
        assertEquals(listOf("SATURDAY"), backend.remoteGroupDays.filter { it.groupId == savedGroup.id }.map { it.dayOfWeek })
        // Room stored SATURDAY
        assertEquals(listOf("SATURDAY"), db.groupDayDao().getGroupDaysForGroupSync("teacher_A", savedGroup.id).map { it.dayOfWeek })
        // Outbox JSON stored day_of_week = SATURDAY
        val outboxOp = db.outboxDao().getOperationById("GROUP_DAYS_REPLACE_teacher_A_${savedGroup.id}")
        assertNotNull(outboxOp)
        assertEquals("SYNCED", outboxOp!!.status)
        val payloadDtos = Json.decodeFromString<List<SupabaseGroupDayDto>>(outboxOp.payload)
        assertEquals(listOf("SATURDAY"), payloadDtos.map { it.dayOfWeek })
    }

    @Test
    fun selectingMondayAndWednesdaySavesMONDAYAndWEDNESDAY() = runTest(testDispatcher) {
        val vm = createGroupsViewModel()
        advanceUntilIdle()

        vm.openAddDialog()
        vm.onFormNameChange("مجموعة الاثنين والأربعاء")
        vm.onFormGradeChange("grade_prep_1")
        // Uncheck default السبت, pick الاثنين والأربعاء
        vm.onFormDayToggle("السبت")
        vm.onFormDayToggle("الاثنين")
        vm.onFormDayToggle("الأربعاء")
        assertEquals(listOf("الاثنين", "الأربعاء"), vm.uiState.value.formDays)

        vm.saveGroup()
        advanceUntilIdle()

        assertNull(vm.uiState.value.formError)
        assertFalse(vm.uiState.value.showAddEditDialog)

        val savedGroup = backend.remoteGroups.values.single()
        assertEquals(listOf("MONDAY", "WEDNESDAY"), backend.remoteGroupDays.map { it.dayOfWeek })
        assertEquals(listOf("MONDAY", "WEDNESDAY"), db.groupDayDao().getGroupDaysForGroupSync("teacher_A", savedGroup.id).map { it.dayOfWeek })
        // ViewModel exposes Arabic labels for UI cards
        assertEquals(listOf("الاثنين", "الأربعاء"), vm.uiState.value.groupDays[savedGroup.id])
    }

    @Test
    fun selectingMultipleAllSevenDaysSavesAllSevenCanonicalValues() = runTest(testDispatcher) {
        val vm = createGroupsViewModel()
        advanceUntilIdle()

        vm.openAddDialog()
        vm.onFormNameChange("مجموعة كل الأسبوع")
        vm.onFormGradeChange("grade_prep_1")
        // Add remaining 6 days alongside default السبت
        listOf("الأحد", "الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة").forEach {
            vm.onFormDayToggle(it)
        }
        assertEquals(GroupDayMapper.ARABIC_WEEKDAYS, vm.uiState.value.formDays)

        vm.saveGroup()
        advanceUntilIdle()

        assertNull(vm.uiState.value.formError)
        assertFalse(vm.uiState.value.showAddEditDialog)

        val savedGroup = backend.remoteGroups.values.single()
        assertEquals(
            GroupDayMapper.CANONICAL_ENGLISH_DAYS,
            backend.remoteGroupDays.filter { it.groupId == savedGroup.id }.map { it.dayOfWeek }
        )
    }

    @Test
    fun unselectingAllDaysShowsValidationErrorAndDoesNotSave() = runTest(testDispatcher) {
        val vm = createGroupsViewModel()
        advanceUntilIdle()

        vm.openAddDialog()
        vm.onFormNameChange("مجموعة بلا أيام")
        vm.onFormGradeChange("grade_prep_1")
        // Toggle off default السبت
        vm.onFormDayToggle("السبت")
        assertTrue(vm.uiState.value.formDays.isEmpty())

        vm.saveGroup()
        advanceUntilIdle()

        assertEquals("يرجى اختيار يوم واحد على الأقل للمجموعة", vm.uiState.value.formError)
        assertTrue(vm.uiState.value.showAddEditDialog)
        assertTrue(backend.remoteGroups.isEmpty())
        assertTrue(backend.remoteGroupDays.isEmpty())
        assertTrue(db.groupDayDao().getGroupDaysByTeacher("teacher_A").isEmpty())
    }

    @Test
    fun readingSavedGroupFromSupabaseAndRoomDisplaysArabicInListAndEditDialog() = runTest(testDispatcher) {
        // Pre-seed Supabase with canonical English days (as in production DB)
        val group = Group(
            id = "grp_remote_1",
            teacherId = "teacher_A",
            gradeId = "grade_prep_1",
            name = "مجموعة محفوظة",
            startTime = "15:00",
            endTime = "16:00"
        )
        backend.remoteGroups[group.id] = group
        backend.remoteGroupDays.addAll(
            listOf(
                GroupDay("teacher_A", group.id, "WEDNESDAY"),
                GroupDay("teacher_A", group.id, "SATURDAY"),
                GroupDay("teacher_A", group.id, "FRIDAY")
            )
        )

        val vm = createGroupsViewModel()
        advanceUntilIdle()

        // Displayed in Arabic in canonical Saturday..Friday order
        assertEquals(listOf("السبت", "الأربعاء", "الجمعة"), vm.uiState.value.groupDays[group.id])

        // Opening Edit Dialog pre-selects the saved Arabic chips
        vm.openEditDialog(group)
        assertEquals(listOf("السبت", "الأربعاء", "الجمعة"), vm.uiState.value.formDays)

        // Room still keeps canonical English without converting Room/Supabase to Arabic
        assertEquals(
            setOf("SATURDAY", "WEDNESDAY", "FRIDAY"),
            db.groupDayDao().getGroupDaysForGroupSync("teacher_A", group.id).map { it.dayOfWeek }.toSet()
        )
    }

    @Test
    fun editingGroupDaysReplacesOldDaysCleanlyAcrossRoomOutboxAndSupabase() = runTest(testDispatcher) {
        val vm = createGroupsViewModel()
        advanceUntilIdle()

        // Create with السبت & الاثنين
        vm.openAddDialog()
        vm.onFormNameChange("مجموعة قابلة للتعديل")
        vm.onFormGradeChange("grade_prep_1")
        vm.onFormDayToggle("الاثنين")
        vm.saveGroup()
        advanceUntilIdle()

        val created = backend.remoteGroups.values.single()
        assertEquals(setOf("SATURDAY", "MONDAY"), backend.remoteGroupDays.map { it.dayOfWeek }.toSet())

        // Open Edit -> remove السبت & الاثنين, select الثلاثاء & الخميس
        vm.openEditDialog(created)
        assertEquals(listOf("السبت", "الاثنين"), vm.uiState.value.formDays)
        vm.onFormDayToggle("السبت")
        vm.onFormDayToggle("الاثنين")
        vm.onFormDayToggle("الثلاثاء")
        vm.onFormDayToggle("الخميس")
        assertEquals(listOf("الثلاثاء", "الخميس"), vm.uiState.value.formDays)

        vm.saveGroup()
        advanceUntilIdle()

        assertNull(vm.uiState.value.formError)
        assertFalse(vm.uiState.value.showAddEditDialog)
        assertEquals(listOf("TUESDAY", "THURSDAY"), backend.remoteGroupDays.filter { it.groupId == created.id }.map { it.dayOfWeek })
        assertEquals(setOf("TUESDAY", "THURSDAY"), db.groupDayDao().getGroupDaysForGroupSync("teacher_A", created.id).map { it.dayOfWeek }.toSet())
        assertEquals(listOf("TUESDAY", "THURSDAY"), groupRepo.observeGroupDays("teacher_A", created.id).first().map { it.dayOfWeek })
        assertEquals(listOf("الثلاثاء", "الخميس"), vm.uiState.value.groupDays[created.id])
    }

    @Test
    fun offlineSaveAndRepeatedOutboxSyncDoNotLoseOrDuplicateDays() = runTest(testDispatcher) {
        val vm = createGroupsViewModel()
        advanceUntilIdle()

        backend.failNetwork = true
        vm.openAddDialog()
        vm.onFormNameChange("مجموعة أوفلاين")
        vm.onFormGradeChange("grade_prep_1")
        vm.onFormDayToggle("الأربعاء")
        vm.saveGroup()
        advanceUntilIdle()

        assertNull(vm.uiState.value.formError)
        assertFalse(vm.uiState.value.showAddEditDialog)
        assertTrue(backend.remoteGroups.isEmpty())
        assertTrue(backend.remoteGroupDays.isEmpty())

        val localGroup = db.groupDao().observeGroupsByTeacher("teacher_A").first().single()
        val localDays = db.groupDayDao().getGroupDaysForGroupSync("teacher_A", localGroup.id)
        assertEquals(listOf("SATURDAY", "WEDNESDAY"), localDays.map { it.dayOfWeek })

        val pendingOps = db.outboxDao().getPendingOperationsForTeacher("teacher_A")
        assertEquals(2, pendingOps.size)
        assertEquals(setOf("GROUP", "GROUP_DAYS"), pendingOps.map { it.entityType }.toSet())

        // Restore network & sync via OutboxSyncWorker
        backend.failNetwork = false
        val report = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = OutboxRemoteDependencies(groupRemote = backend.groupRemote()),
            sessionChecker = { id -> activeTeacherId == id }
        )
        assertEquals(2, report.syncedCount)
        assertEquals(0, report.retryableFailureCount)
        assertEquals(listOf("SATURDAY", "WEDNESDAY"), backend.remoteGroupDays.filter { it.groupId == localGroup.id }.map { it.dayOfWeek })

        // Re-enqueue / re-run replace and sync again -> no duplicate rows in Room or Supabase
        groupRepo.replaceGroupDays("teacher_A", localGroup.id, listOf("الأربعاء", "السبت", "السبت")).getOrThrow()
        OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = OutboxRemoteDependencies(groupRemote = backend.groupRemote()),
            sessionChecker = { id -> activeTeacherId == id }
        )
        assertEquals(2, backend.remoteGroupDays.count { it.groupId == localGroup.id })
        assertEquals(2, db.groupDayDao().getGroupDaysForGroupSync("teacher_A", localGroup.id).size)
    }

    @Test
    fun strictTeacherIsolationPreventsCrossTeacherAccessOrLeakage() = runTest(testDispatcher) {
        val groupA = Group("grp_A", "teacher_A", "grade_prep_1", "أ", startTime = "10:00", endTime = "11:00")
        val groupB = Group("grp_B", "teacher_B", "grade_prep_1", "ب", startTime = "12:00", endTime = "13:00")
        groupRepo.createGroup(groupA).getOrThrow()
        groupRepo.replaceGroupDays("teacher_A", "grp_A", listOf("السبت", "الأحد")).getOrThrow()

        // Attempt to replace teacher_B's group while active teacher is teacher_A -> rejected
        backend.remoteGroups["grp_B"] = groupB
        val crossAttempt = groupRepo.replaceGroupDays("teacher_B", "grp_B", listOf("الجمعة"))
        assertTrue(crossAttempt.isFailure)
        assertTrue(crossAttempt.exceptionOrNull() is SecurityException)

        // Attempt to attach days to another teacher's group using teacher_A -> rejected
        val hijackAttempt = groupRepo.replaceGroupDays("teacher_A", "grp_B", listOf("الجمعة"))
        assertTrue(hijackAttempt.isFailure)

        // Switch to teacher_B: teacher_A's days do NOT leak
        activeTeacherId = "teacher_B"
        AccountSessionManager.setActiveTeacherId("teacher_B")
        groupRepo.createGroup(groupB).getOrThrow()
        groupRepo.replaceGroupDays("teacher_B", "grp_B", listOf("الجمعة")).getOrThrow()

        assertEquals(listOf("FRIDAY"), groupRepo.observeAllGroupDays("teacher_B").first().map { it.dayOfWeek })
        assertEquals(emptyList<GroupDay>(), groupRepo.observeAllGroupDays("teacher_A").first())
    }

    @Test
    fun rejectsAbbreviationsBlankAndInvalidValuesAndHandlesLegacyRecordsWithoutSupabaseWrites() = runTest(testDispatcher) {
        groupRepo.createGroup(Group("grp_val", "teacher_A", "grade_prep_1", "تحقق", startTime = "10:00", endTime = "11:00")).getOrThrow()

        assertTrue(groupRepo.replaceGroupDays("teacher_A", "grp_val", listOf("SAT")).isFailure)
        assertTrue(groupRepo.replaceGroupDays("teacher_A", "grp_val", listOf("SUN", "MON")).isFailure)
        assertTrue(groupRepo.replaceGroupDays("teacher_A", "grp_val", listOf("")).isFailure)
        assertTrue(groupRepo.replaceGroupDays("teacher_A", "grp_val", listOf("INVALID_DAY")).isFailure)
        assertTrue(groupRepo.replaceGroupDays("teacher_A", "grp_val", emptyList()).isFailure)

        // Legacy Arabic row on Supabase reads safely without firing write calls back to Supabase
        val todayCal = Calendar.getInstance(java.util.TimeZone.getTimeZone("Africa/Cairo")).get(Calendar.DAY_OF_WEEK)
        val todayEnglish = GroupDayMapper.canonicalEnglishForCalendarDay(todayCal)!!
        val todayArabic = GroupDayMapper.arabicForCalendarDay(todayCal)
        val nonTodayArabic = GroupDayMapper.ARABIC_WEEKDAYS.first { it != todayArabic }

        val callsBefore = backend.insertGroupDaysCalls + backend.deleteGroupDaysCalls
        backend.remoteGroups["grp_legacy_ar"] = Group("grp_legacy_ar", "teacher_A", "grade_prep_1", "قديمة", active = true, startTime = "14:00", endTime = "15:00")
        backend.remoteGroupDays.add(GroupDay("teacher_A", "grp_legacy_ar", nonTodayArabic))
        assertTrue(groupRepo.refreshGroups("teacher_A").isSuccess)
        assertEquals(callsBefore, backend.insertGroupDaysCalls + backend.deleteGroupDaysCalls)
        assertEquals(listOf(nonTodayArabic), GroupDayMapper.toArabicDisplayList(listOf(nonTodayArabic)))

        // HomeViewModel matches today whether stored in canonical English or legacy Arabic
        assertTrue(GroupDayMapper.matchesCalendarDay(todayEnglish, todayCal))
        assertTrue(GroupDayMapper.matchesCalendarDay(todayArabic, todayCal))
        assertFalse(GroupDayMapper.matchesCalendarDay(nonTodayArabic, todayCal))

        backend.remoteGroups["grp_legacy_today_ar"] = Group("grp_legacy_today_ar", "teacher_A", "grade_prep_1", "قديمة اليوم", active = true, startTime = "15:00", endTime = "16:00")
        backend.remoteGroupDays.add(GroupDay("teacher_A", "grp_legacy_today_ar", todayArabic))
        backend.remoteGroups["grp_today_en"] = Group("grp_today_en", "teacher_A", "grade_prep_1", "مجموعة اليوم", active = true, startTime = "16:00", endTime = "17:00")
        backend.remoteGroupDays.add(GroupDay("teacher_A", "grp_today_en", todayEnglish))
        assertTrue(groupRepo.refreshGroups("teacher_A").isSuccess)
        assertEquals(callsBefore, backend.insertGroupDaysCalls + backend.deleteGroupDaysCalls)

        val homeVm = HomeViewModel(
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            attendanceRepository = MockAttendanceRepository(),
            recitationRepository = MockRecitationRepository(),
            examRepository = MockExamRepository(),
            homeworkRepository = MockHomeworkRepository(),
            groupRepository = groupRepo,
            teacherRepository = teacherRepo
        )
        advanceUntilIdle()
        assertEquals(listOf("grp_legacy_today_ar", "grp_today_en"), homeVm.uiState.value.todayGroups.map { it.id })
    }

    @Test
    fun composeUiDayToggleChipsUpdateStateAndSaveCanonicalEnglishDays() = runTest(testDispatcher) {
        val vm = createGroupsViewModel()
        advanceUntilIdle()

        vm.openAddDialog()
        vm.onFormNameChange("مجموعة واجهة")
        vm.onFormGradeChange("grade_prep_1")
        assertEquals(listOf("السبت"), vm.uiState.value.formDays)

        vm.onFormDayToggle("الأربعاء")
        assertEquals(listOf("السبت", "الأربعاء"), vm.uiState.value.formDays)

        vm.saveGroup()
        advanceUntilIdle()

        assertNull(vm.uiState.value.formError)
        assertFalse(vm.uiState.value.showAddEditDialog)
        assertEquals(listOf("SATURDAY", "WEDNESDAY"), backend.remoteGroupDays.map { it.dayOfWeek })
    }

    private fun InMemoryGroupBackend.groupRemote(): GroupRemoteDataSource = this
}
