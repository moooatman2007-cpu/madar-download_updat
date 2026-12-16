package com.example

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
import com.example.ui.students.StudentBulkSelectionFilter
import com.example.ui.students.StudentListViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class StudentBulkSelectionFilterTest {

    private val testDispatcher = StandardTestDispatcher()

    private val grade1 = Grade(id = "g1", name = "الأول الإعدادي", displayOrder = 1)
    private val grade2 = Grade(id = "g2", name = "الثاني الإعدادي", displayOrder = 2)

    private val grp1A = Group(id = "grp_1a", teacherId = "t1", gradeId = "g1", name = "الأحد والثلاثاء", startTime = "16:00", endTime = "17:30", active = true)
    private val grp1B = Group(id = "grp_1b", teacherId = "t1", gradeId = "g1", name = "الاثنين والأربعاء", startTime = "16:00", endTime = "17:30", active = true)
    private val grp2A = Group(id = "grp_2a", teacherId = "t1", gradeId = "g2", name = "السبت والثلاثاء", startTime = "18:00", endTime = "19:30", active = true)
    private val grpInactive = Group(id = "grp_off", teacherId = "t1", gradeId = "g1", name = "مجموعة موقوفة", startTime = "20:00", endTime = "21:30", active = false)

    private val students = listOf(
        Student(studentId = "s1", studentCode = "ST-001", fullName = "أحمد محمد", gradeId = "g1", groupId = "grp_1a", parentPhone = "01011111111"),
        Student(studentId = "s2", studentCode = "ST-002", fullName = "سلمى علي", gradeId = "g1", groupId = "grp_1a", parentPhone = "01022222222"),
        Student(studentId = "s3", studentCode = "ST-003", fullName = "يوسف حسن", gradeId = "g1", groupId = "grp_1b", parentPhone = "01033333333"),
        Student(studentId = "s4", studentCode = "ST-004", fullName = "مريم خالد", gradeId = "g1", groupId = null, parentPhone = "01044444444"),
        Student(studentId = "s5", studentCode = "ST-005", fullName = "عمر طارق", gradeId = "g2", groupId = "grp_2a", parentPhone = "01055555555"),
        Student(studentId = "s6", studentCode = "ST-006", fullName = "نور محمود", gradeId = "g2", groupId = null, parentPhone = "01066666666"),
        Student(studentId = "s_arch", studentCode = "ST-099", fullName = "طالب مؤرشف", gradeId = "g1", groupId = "grp_1a", parentPhone = "01099999999", deletedAt = "2026-12-01T00:00:00Z")
    )

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun buildVm(
        initialStudents: List<Student> = students,
        offline: Boolean = false
    ): Pair<StudentListViewModel, FakeStudentRepo> {
        val studentRepo = FakeStudentRepo(initialStudents, offline)
        val gradeRepo = FakeGradeRepo(listOf(grade1, grade2))
        val groupRepo = FakeGroupRepo(listOf(grp1A, grp1B, grp2A, grpInactive))
        val teacherRepo = FakeTeacherRepo(Teacher(id = "t1", fullName = "مدرس تجريبي", email = "t@example.com"))
        val vm = StudentListViewModel(
            savedStateHandle = null,
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            groupRepository = groupRepo,
            teacherRepository = teacherRepo,
            defaultDispatcher = testDispatcher,
            ioDispatcher = testDispatcher
        )
        return vm to studentRepo
    }

    @Test
    fun filtersByGradeGroupCombinedNoGroupSearchAndExcludesArchived() = runTest {
        val (vm, _) = buildVm()
        advanceUntilIdle()

        // 1. All active students exclude archived
        val all = vm.filterStudentsForSelection()
        assertEquals(6, all.size)
        assertFalse(all.any { it.studentId == "s_arch" })

        // 2. Filter by grade
        val g1Only = vm.filterStudentsForSelection(gradeFilterId = "g1")
        assertEquals(setOf("s1", "s2", "s3", "s4"), g1Only.map { it.studentId }.toSet())

        // 3. Filter by group
        val grp1BOnly = vm.filterStudentsForSelection(groupFilterId = "grp_1b")
        assertEquals(setOf("s3"), grp1BOnly.map { it.studentId }.toSet())

        // 4. Combined grade + group
        val g1Grp1A = vm.filterStudentsForSelection(gradeFilterId = "g1", groupFilterId = "grp_1a")
        assertEquals(setOf("s1", "s2"), g1Grp1A.map { it.studentId }.toSet())
        val mismatch = vm.filterStudentsForSelection(gradeFilterId = "g2", groupFilterId = "grp_1a")
        assertTrue(mismatch.isEmpty())

        // 5. No-group filter (global and grade-scoped)
        val noGroupAll = vm.filterStudentsForSelection(groupFilterId = StudentBulkSelectionFilter.NO_GROUP_FILTER_VALUE)
        assertEquals(setOf("s4", "s6"), noGroupAll.map { it.studentId }.toSet())
        val noGroupG1 = vm.filterStudentsForSelection(gradeFilterId = "g1", groupFilterId = StudentBulkSelectionFilter.NO_GROUP_FILTER_VALUE)
        assertEquals(setOf("s4"), noGroupG1.map { it.studentId }.toSet())

        // 6. Respect search (name, code, phone) with filters
        val byName = vm.filterStudentsForSelection(query = "احمد", gradeFilterId = "g1", groupFilterId = "grp_1a")
        assertEquals(listOf("s1"), byName.map { it.studentId })
        val byCode = vm.filterStudentsForSelection(query = "ST-002", gradeFilterId = "g1", groupFilterId = "grp_1a")
        assertEquals(listOf("s2"), byCode.map { it.studentId })
        val byPhone = vm.filterStudentsForSelection(query = "0102222", gradeFilterId = "g1", groupFilterId = "grp_1a")
        assertEquals(listOf("s2"), byPhone.map { it.studentId })
    }

    @Test
    fun gradeChangeClearsIncompatibleGroupButPreservesNoGroupAndAvailableGroupsExcludeInactive() = runTest {
        val (vm, _) = buildVm()
        advanceUntilIdle()

        val g1Groups = StudentBulkSelectionFilter.availableGroupsForGrade(vm.uiState.value.groups, "g1")
        assertEquals(setOf("grp_1a", "grp_1b"), g1Groups.map { it.id }.toSet())

        vm.onSelectionGradeFilterChanged("g1")
        vm.onSelectionGroupFilterChanged("grp_1a")
        assertEquals("grp_1a", vm.uiState.value.selectionGroupFilterId)

        // Switching to g2 clears incompatible grp_1a
        vm.onSelectionGradeFilterChanged("g2")
        assertEquals("g2", vm.uiState.value.selectionGradeFilterId)
        assertNull(vm.uiState.value.selectionGroupFilterId)

        // NO_GROUP stays preserved across grade changes
        vm.onSelectionGroupFilterChanged(StudentBulkSelectionFilter.NO_GROUP_FILTER_VALUE)
        vm.onSelectionGradeFilterChanged("g1")
        assertEquals(StudentBulkSelectionFilter.NO_GROUP_FILTER_VALUE, vm.uiState.value.selectionGroupFilterId)

        // Clearing filters resets both
        vm.clearSelectionFilters()
        assertNull(vm.uiState.value.selectionGradeFilterId)
        assertNull(vm.uiState.value.selectionGroupFilterId)
    }

    @Test
    fun toggleSelectVisibleSelectsFilteredOnlyAndPreservesOtherFilterSelections() {
        val group1Ids = setOf("s1", "s2")
        val group2Ids = setOf("s3")

        // Select group 1 visible results only
        var selected = StudentBulkSelectionFilter.toggleSelectVisible(emptySet(), group1Ids)
        assertEquals(setOf("s1", "s2"), selected)

        // Switch filter to group 2 and select visible -> preserves group 1
        selected = StudentBulkSelectionFilter.toggleSelectVisible(selected, group2Ids)
        assertEquals(setOf("s1", "s2", "s3"), selected)

        // Deselect currently visible (group 2) -> MUST NOT clear group 1!
        selected = StudentBulkSelectionFilter.toggleSelectVisible(selected, group2Ids)
        assertEquals(setOf("s1", "s2"), selected)

        // Individual exclusion of s1 keeps s2, toggling group 1 again selects both
        selected = selected - "s1"
        assertEquals(setOf("s2"), selected)
        selected = StudentBulkSelectionFilter.toggleSelectVisible(selected, group1Ids)
        assertEquals(setOf("s1", "s2"), selected)
    }

    @Test
    fun bulkAssignGroupUpdatesSelectedOnlyAndRejectsWrongGrade() = runTest {
        val (vm, studentRepo) = buildVm()
        advanceUntilIdle()

        // Valid: assign only s4 (g1) to grp_1b (g1)
        vm.bulkAssignGroup(setOf("s4"), "grp_1b")
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isBulkError)
        assertEquals("grp_1b", studentRepo.currentList().first { it.studentId == "s4" }.groupId)
        assertEquals("grp_1a", studentRepo.currentList().first { it.studentId == "s1" }.groupId)

        // Invalid: try assigning s5 (g2) to grp_1a (g1)
        vm.bulkAssignGroup(setOf("s5"), "grp_1a")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isBulkError)
        assertEquals("grp_2a", studentRepo.currentList().first { it.studentId == "s5" }.groupId)

        // Invalid: mixed grades (s1 from g1 + s5 from g2) to grp_1a (g1)
        vm.bulkAssignGroup(setOf("s1", "s5"), "grp_1a")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isBulkError)
    }

    @Test
    fun worksOfflineAndDoesNotAffectNormalBrowsingOrArchive() = runTest {
        val (vm, _) = buildVm(offline = true)
        advanceUntilIdle()

        // Local Room-like stream still populates allActiveStudents & normal grades browsing
        assertEquals(6, vm.uiState.value.allActiveStudents.size)
        assertEquals(2, vm.uiState.value.grades.size)
        assertEquals(1, vm.uiState.value.archivedStudents.size)

        // Normal browsing scoped to g2 stays unaffected by selectionGradeFilterId = g1
        vm.onGradeSelected("g2")
        advanceUntilIdle()
        vm.onSelectionGradeFilterChanged("g1")
        advanceUntilIdle()

        assertEquals(setOf("s5", "s6"), vm.uiState.value.students.map { it.studentId }.toSet())
        assertEquals(setOf("s1", "s2", "s3", "s4"), vm.filterStudentsForSelection().map { it.studentId }.toSet())
    }

    private class FakeStudentRepo(initial: List<Student>, private val offline: Boolean) : StudentRepository {
        private val flow = MutableStateFlow(initial)
        fun currentList(): List<Student> = flow.value
        override fun getStudents(): Flow<List<Student>> = flow.map { list -> list.filter { it.deletedAt == null } }
        override fun getStudentsByGrade(gradeId: String): Flow<List<Student>> = getStudents().map { list -> list.filter { it.gradeId == gradeId } }
        override fun getArchivedStudents(): Flow<List<Student>> = flow.map { list -> list.filter { it.deletedAt != null } }
        override fun searchStudents(query: String, gradeId: String?): Flow<List<Student>> = getStudents()
        override fun getStats(): Flow<TeacherStats> = MutableStateFlow(TeacherStats())
        override suspend fun getStudentById(studentId: String): Student? = flow.value.firstOrNull { it.studentId == studentId }
        override suspend fun getStudentByCode(studentCode: String): Student? = flow.value.firstOrNull { it.studentCode == studentCode }
        override suspend fun addStudent(
            fullName: String,
            gradeId: String,
            parentPhone: String,
            hasWhatsApp: Boolean,
            alternativePhone: String?
        ): Result<SyncResult<Student>> = Result.failure(UnsupportedOperationException())
        override suspend fun addStudentsBulk(students: List<Student>): Result<Int> = Result.success(students.size)
        override suspend fun updateStudent(student: Student): Result<Student> = Result.success(student)
        override suspend fun updateStudentsBulk(students: List<Student>): Result<Int> {
            val byId = students.associateBy { it.studentId }
            flow.value = flow.value.map { byId[it.studentId] ?: it }
            return Result.success(students.size)
        }
        override suspend fun deleteStudent(studentId: String): Result<SyncResult<Unit>> =
            Result.success(SyncResult(Unit, com.example.core.model.BatchSyncStatus.SAVED_TO_CLOUD))
        override suspend fun archiveStudentsBulk(studentIds: List<String>): Result<Int> = Result.success(studentIds.size)
        override suspend fun restoreStudent(studentId: String): Result<SyncResult<Student>> =
            Result.failure(UnsupportedOperationException())
        override suspend fun restoreStudentsBulk(studentIds: List<String>): Result<Int> = Result.success(studentIds.size)
        override suspend fun refreshStudents(): Result<List<Student>> =
            if (offline) Result.failure(IOException("offline")) else Result.success(flow.value)
    }

    private class FakeGradeRepo(private val grades: List<Grade>) : GradeRepository {
        private val flow = MutableStateFlow(grades)
        override fun getGrades(): Flow<List<Grade>> = flow
        override suspend fun getGradeById(gradeId: String): Grade? = grades.firstOrNull { it.id == gradeId }
        override suspend fun addGrade(grade: Grade): Boolean = false
        override suspend fun updateGrade(grade: Grade): Boolean = true
        override suspend fun deleteGrade(id: String): Boolean = true
        override suspend fun refreshGrades(stage: String?): List<Grade> = grades
    }

    private class FakeGroupRepo(private val groups: List<Group>) : GroupRepository {
        private val flow = MutableStateFlow(groups)
        override fun observeGroups(teacherId: String): Flow<List<Group>> = flow
        override fun observeActiveGroups(teacherId: String): Flow<List<Group>> = flow.map { list -> list.filter { it.active } }
        override fun observeGroupsByGrade(teacherId: String, gradeId: String): Flow<List<Group>> = flow.map { list -> list.filter { it.gradeId == gradeId } }
        override fun observeAllGroupDays(teacherId: String): Flow<List<GroupDay>> = MutableStateFlow(emptyList())
        override fun observeGroupDays(teacherId: String, groupId: String): Flow<List<GroupDay>> = MutableStateFlow(emptyList())
        override suspend fun getGroupById(teacherId: String, groupId: String): Group? = groups.firstOrNull { it.id == groupId }
        override suspend fun refreshGroups(teacherId: String): Result<Unit> = Result.success(Unit)
        override suspend fun createGroup(group: Group): Result<Group> = Result.success(group)
        override suspend fun updateGroup(group: Group): Result<Group> = Result.success(group)
        override suspend fun deactivateGroup(teacherId: String, groupId: String): Result<Unit> = Result.success(Unit)
        override suspend fun deleteGroup(teacherId: String, groupId: String): Result<Unit> = Result.success(Unit)
        override suspend fun assignStudentToGroup(teacherId: String, studentId: String, groupId: String?): Result<Unit> = Result.success(Unit)
        override suspend fun replaceGroupDays(teacherId: String, groupId: String, days: List<String>): Result<Unit> = Result.success(Unit)
    }

    private class FakeTeacherRepo(private val teacher: Teacher) : TeacherRepository {
        override fun getCurrentTeacher(): Flow<Teacher?> = MutableStateFlow(teacher)
        override suspend fun fetchCurrentTeacher(): Teacher? = teacher
        override suspend fun updateTeacherProfile(
            fullName: String,
            phoneNumber: String?,
            subject: String?,
            centerName: String?,
            educationalStage: String?,
            avatarUrl: String?
        ): Result<Teacher> = Result.success(teacher)
        override suspend fun uploadAvatar(bytes: ByteArray, fileName: String, mimeType: String): Result<String> =
            Result.failure(UnsupportedOperationException())
        override suspend fun deleteAvatar(): Result<Unit> = Result.success(Unit)
    }
}
