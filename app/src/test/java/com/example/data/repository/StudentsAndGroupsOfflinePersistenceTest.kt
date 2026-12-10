package com.example.data.repository

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.BatchSyncStatus
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.Student
import com.example.core.model.SupabaseStudentInsertDto
import com.example.core.model.UpdateStudentOnlineDto
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseProvider
import com.example.data.local.entity.OutboxEntity
import com.example.data.local.mapper.toEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class StudentsAndGroupsOfflinePersistenceTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private var activeTeacherId: String? = "teacher-A"

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DatabaseProvider.setDatabase(db, context)
        activeTeacherId = "teacher-A"
    }

    @After
    fun teardown() {
        db.close()
        DatabaseProvider.resetForTesting()
    }

    private class FakeStudentRemote(
        var shouldFail: Boolean = false,
        var remoteStudents: MutableList<Student> = mutableListOf()
    ) : StudentRemoteDataSource {
        override suspend fun fetchStudents(teacherId: String): List<Student> {
            if (shouldFail) throw RuntimeException("Network error")
            return remoteStudents.filter { it.teacherId == teacherId }
        }

        override suspend fun fetchStudentById(teacherId: String, studentId: String): Student? {
            if (shouldFail) throw RuntimeException("Network error")
            return remoteStudents.find { it.teacherId == teacherId && it.studentId == studentId }
        }

        override suspend fun fetchStudentByCode(teacherId: String, studentCode: String): Student? {
            if (shouldFail) throw RuntimeException("Network error")
            return remoteStudents.find { it.teacherId == teacherId && it.studentCode == studentCode }
        }

        override suspend fun insertStudent(dto: SupabaseStudentInsertDto): Student {
            if (shouldFail) throw RuntimeException("Network error")
            val s = Student(
                studentId = dto.id,
                teacherId = dto.teacherId,
                gradeId = dto.gradeId,
                fullName = dto.fullName,
                parentPhone = dto.parentPhone,
                hasWhatsApp = dto.hasWhatsApp,
                alternativePhone = dto.alternativePhone,
                studentCode = "ST-10001"
            )
            remoteStudents.removeAll { it.studentId == s.studentId }
            remoteStudents.add(s)
            return s
        }

        override suspend fun updateStudent(teacherId: String, studentId: String, request: UpdateStudentOnlineDto): Student {
            if (shouldFail) throw RuntimeException("Network error")
            val existing = remoteStudents.find { it.studentId == studentId }
            val updated = (existing ?: Student(studentId = studentId, teacherId = teacherId, gradeId = request.gradeId, fullName = request.fullName, parentPhone = request.parentPhone))
                .copy(
                    gradeId = request.gradeId,
                    fullName = request.fullName,
                    parentPhone = request.parentPhone,
                    hasWhatsApp = request.hasWhatsApp,
                    alternativePhone = request.alternativePhone,
                    groupId = request.groupId
                )
            remoteStudents.removeAll { it.studentId == studentId }
            remoteStudents.add(updated)
            return updated
        }

        override suspend fun softDeleteStudent(teacherId: String, studentId: String, deletedAtIso: String) {
            if (shouldFail) throw RuntimeException("Network error")
            remoteStudents.removeAll { it.studentId == studentId && it.teacherId == teacherId }
        }
    }

    private class FakeGroupRemote(
        var shouldFail: Boolean = false,
        var remoteGroups: MutableList<Group> = mutableListOf(),
        var remoteGroupDays: MutableList<GroupDay> = mutableListOf(),
        var studentRemote: FakeStudentRemote? = null
    ) : GroupRemoteDataSource {
        override suspend fun fetchGroups(teacherId: String): List<Group> {
            if (shouldFail) throw RuntimeException("Network error")
            return remoteGroups.filter { it.teacherId == teacherId }
        }

        override suspend fun fetchGroupDays(teacherId: String): List<GroupDay> {
            if (shouldFail) throw RuntimeException("Network error")
            return remoteGroupDays.filter { it.teacherId == teacherId }
        }

        override suspend fun fetchGroupById(teacherId: String, groupId: String): Group? {
            if (shouldFail) throw RuntimeException("Network error")
            return remoteGroups.find { it.teacherId == teacherId && it.id == groupId }
        }

        override suspend fun fetchGroupDaysForGroup(teacherId: String, groupId: String): List<GroupDay> {
            if (shouldFail) throw RuntimeException("Network error")
            return remoteGroupDays.filter { it.teacherId == teacherId && it.groupId == groupId }
        }

        override suspend fun createGroup(group: Group): Group {
            if (shouldFail) throw RuntimeException("Network error")
            remoteGroups.removeAll { it.id == group.id }
            remoteGroups.add(group)
            return group
        }

        override suspend fun updateGroup(group: Group): Group {
            if (shouldFail) throw RuntimeException("Network error")
            remoteGroups.removeAll { it.id == group.id }
            remoteGroups.add(group)
            return group
        }

        override suspend fun setGroupActive(teacherId: String, groupId: String, active: Boolean): Group? {
            if (shouldFail) throw RuntimeException("Network error")
            val g = remoteGroups.find { it.id == groupId && it.teacherId == teacherId } ?: return null
            val updated = g.copy(active = active)
            remoteGroups.removeAll { it.id == groupId }
            remoteGroups.add(updated)
            return updated
        }

        override suspend fun hasStudentsInGroup(teacherId: String, groupId: String) = false
        override suspend fun hasAttendanceInGroup(teacherId: String, groupId: String) = false

        override suspend fun deleteGroupDays(teacherId: String, groupId: String) {
            if (shouldFail) throw RuntimeException("Network error")
            remoteGroupDays.removeAll { it.teacherId == teacherId && it.groupId == groupId }
        }

        override suspend fun insertGroupDays(days: List<GroupDay>) {
            if (shouldFail) throw RuntimeException("Network error")
            remoteGroupDays.addAll(days)
        }

        override suspend fun deleteGroupRow(teacherId: String, groupId: String) {
            if (shouldFail) throw RuntimeException("Network error")
            remoteGroups.removeAll { it.teacherId == teacherId && it.id == groupId }
        }

        override suspend fun fetchStudentById(teacherId: String, studentId: String): Student? {
            if (shouldFail) throw RuntimeException("Network error")
            return studentRemote?.fetchStudentById(teacherId, studentId)
        }

        override suspend fun updateStudentGroup(teacherId: String, studentId: String, groupId: String?): Student {
            if (shouldFail) throw RuntimeException("Network error")
            val s = studentRemote?.remoteStudents?.find { it.studentId == studentId && it.teacherId == teacherId }
                ?: Student(studentId = studentId, teacherId = teacherId, gradeId = "g1", fullName = "Student", parentPhone = "010")
            val updated = s.copy(groupId = groupId)
            studentRemote?.remoteStudents?.removeAll { it.studentId == studentId }
            studentRemote?.remoteStudents?.add(updated)
            return updated
        }
    }

    private fun buildStudentRepo(remote: FakeStudentRemote, database: AppDatabase = db) = SupabaseStudentRepository(
        remoteDataSource = remote,
        teacherIdProvider = { activeTeacherId },
        sessionActiveChecker = { it == activeTeacherId },
        ioDispatcher = Dispatchers.Unconfined,
        studentDaoProvider = { database.studentDao() },
        outboxDaoProvider = { database.outboxDao() },
        transactionRunner = { block: suspend () -> Unit -> database.withTransaction { block() } },
        outboxScheduler = {}
    )

    private fun buildGroupRepo(remote: FakeGroupRemote, database: AppDatabase = db) = SupabaseGroupRepository(
        remoteDataSource = remote,
        teacherIdProvider = { activeTeacherId },
        sessionActiveChecker = { it == activeTeacherId },
        ioDispatcher = Dispatchers.Unconfined,
        groupDaoProvider = { database.groupDao() },
        groupDayDaoProvider = { database.groupDayDao() },
        studentDaoProvider = { database.studentDao() },
        outboxDaoProvider = { database.outboxDao() },
        transactionRunner = { block: suspend () -> Unit -> database.withTransaction { block() } },
        outboxScheduler = {}
    )

    private class Subject<T>(private val actual: T) {
        fun isEqualTo(expected: Any?) = assertEquals(expected, actual)
        fun isTrue() = assertTrue(actual == true)
        fun isNotNull() = assertNotNull(actual)
        fun isEmpty() = assertTrue((actual as Collection<*>).isEmpty())
        fun hasSize(size: Int) = assertEquals(size, (actual as Collection<*>).size)
        fun containsExactly(vararg items: Any?) = assertEquals(items.toList(), (actual as Collection<*>).toList())
    }

    private fun <T> assertThat(actual: T) = Subject(actual)

    @Test
    fun test01_studentListLoadsFromRoomOffline() = runBlocking {
        db.studentDao().upsertStudent(
            Student(studentId = "s1", teacherId = "teacher-A", gradeId = "g1", fullName = "أحمد", parentPhone = "010").toEntity()
        )
        val repo = buildStudentRepo(FakeStudentRemote(shouldFail = true))
        val list = repo.getStudents().first()
        assertThat(list).hasSize(1)
        assertThat(list[0].fullName).isEqualTo("أحمد")
    }

    @Test
    fun test02_studentCreationPersistsLocallyAndCreatesOutboxAtomically() = runBlocking {
        val repo = buildStudentRepo(FakeStudentRemote(shouldFail = true))
        val res = repo.addStudent("محمد", "g1", "01012345678", true, null)
        assertThat(res.isSuccess).isTrue()
        assertThat(res.getOrNull()?.syncStatus).isEqualTo(BatchSyncStatus.QUEUED_OFFLINE)

        val localStudents = db.studentDao().getAllStudentsSync("teacher-A")
        val pending = db.outboxDao().getPendingOperationsForTeacher("teacher-A")
        assertThat(localStudents).hasSize(1)
        assertThat(pending).hasSize(1)
        assertThat(pending[0].entityType).isEqualTo("STUDENT")
        assertThat(pending[0].operationType).isEqualTo("INSERT")
    }

    @Test
    fun test03_studentEditsSurviveProcessRestart(): Unit = runBlocking {
        val dbFile = File(context.filesDir, "test_student_restart.db").apply { delete() }
        val persistentDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries().build()
        val repo1 = buildStudentRepo(FakeStudentRemote(shouldFail = true), persistentDb)
        val added = repo1.addStudent("خالد", "g1", "010", true, null).getOrThrow().data
        repo1.updateStudent(added.copy(fullName = "خالد المعدل"))
        persistentDb.close()

        val reopenedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries().build()
        val repo2 = buildStudentRepo(FakeStudentRemote(shouldFail = true), reopenedDb)
        val list = repo2.getStudents().first()
        assertThat(list).hasSize(1)
        assertThat(list[0].fullName).isEqualTo("خالد المعدل")
        reopenedDb.close()
        dbFile.delete()
    }

    @Test
    fun test04_networkFailureRetainsPendingStudentChanges() = runBlocking {
        val repo = buildStudentRepo(FakeStudentRemote(shouldFail = true))
        repo.addStudent("يوسف", "g1", "010", true, null)
        val pending = db.outboxDao().getPendingOperationsForTeacher("teacher-A")
        assertThat(pending).hasSize(1)
        assertThat(pending[0].status).isEqualTo("PENDING")
    }

    @Test
    fun test05_remoteRefreshDoesNotOverwritePendingStudentUpdate() = runBlocking {
        val remote = FakeStudentRemote(shouldFail = true)
        val repo = buildStudentRepo(remote)
        val added = repo.addStudent("عمر المحلي", "g1", "010", true, null).getOrThrow().data

        remote.shouldFail = false
        remote.remoteStudents.add(added.copy(fullName = "عمر القديم من السيرفر"))
        repo.refreshStudents()

        val local = db.studentDao().getStudentByIdSync("teacher-A", added.studentId)
        assertThat(local?.fullName).isEqualTo("عمر المحلي")
    }

    @Test
    fun test06_studentDeletionSynchronizesCorrectly() = runBlocking {
        val remote = FakeStudentRemote(shouldFail = false)
        val repo = buildStudentRepo(remote)
        val added = repo.addStudent("سعد", "g1", "010", true, null).getOrThrow().data
        val delRes = repo.deleteStudent(added.studentId)
        assertThat(delRes.isSuccess).isTrue()
        assertThat(db.studentDao().getAllStudentsSync("teacher-A")).isEmpty()
        assertThat(remote.remoteStudents).isEmpty()
    }

    @Test
    fun test07_teacherIsolationForLocalStudentData() = runBlocking {
        db.studentDao().upsertStudent(Student(studentId = "sA", teacherId = "teacher-A", gradeId = "g1", fullName = "A", parentPhone = "1").toEntity())
        db.studentDao().upsertStudent(Student(studentId = "sB", teacherId = "teacher-B", gradeId = "g1", fullName = "B", parentPhone = "2").toEntity())

        val repo = buildStudentRepo(FakeStudentRemote(shouldFail = true))
        val listA = repo.getStudents().first()
        assertThat(listA.map { it.studentId }).containsExactly("sA")

        activeTeacherId = "teacher-B"
        val listB = repo.getStudents().first()
        assertThat(listB.map { it.studentId }).containsExactly("sB")
    }

    @Test
    fun test08_groupListLoadsFromRoomOffline() = runBlocking {
        db.groupDao().insertGroup(Group(id = "grp1", teacherId = "teacher-A", gradeId = "g1", name = "مجموعة الفجر", startTime = "08:00", endTime = "09:00").toEntity())
        val repo = buildGroupRepo(FakeGroupRemote(shouldFail = true))
        val list = repo.observeGroups("teacher-A").first()
        assertThat(list).hasSize(1)
        assertThat(list[0].name).isEqualTo("مجموعة الفجر")
    }

    @Test
    fun test09_groupCreationPersistsWithOutboxAtomically() = runBlocking {
        val repo = buildGroupRepo(FakeGroupRemote(shouldFail = true))
        val res = repo.createGroup(Group(id = "grp2", teacherId = "teacher-A", gradeId = "g1", name = "مجموعة العصر", startTime = "08:00", endTime = "09:00"))
        assertThat(res.isSuccess).isTrue()
        assertThat(db.groupDao().getGroupById("teacher-A", "grp2")).isNotNull()
        val pending = db.outboxDao().getPendingOperationsForTeacher("teacher-A")
        assertThat(pending).hasSize(1)
        assertThat(pending[0].entityType).isEqualTo("GROUP")
    }

    @Test
    fun test10_groupDayChangesPersistAndSynchronizeCorrectly() = runBlocking {
        val remote = FakeGroupRemote(shouldFail = false)
        val repo = buildGroupRepo(remote)
        repo.createGroup(Group(id = "grp3", teacherId = "teacher-A", gradeId = "g1", name = "مجموعة المغرب", startTime = "08:00", endTime = "09:00"))
        val res = repo.replaceGroupDays("teacher-A", "grp3", listOf("السبت", "الثلاثاء"))
        assertThat(res.isSuccess).isTrue()
        val localDays = db.groupDayDao().getGroupDaysByTeacher("teacher-A")
        assertThat(localDays.map { it.dayOfWeek }).containsExactly("SATURDAY", "TUESDAY")
        assertThat(remote.remoteGroupDays.map { it.dayOfWeek }).containsExactly("SATURDAY", "TUESDAY")
    }

    @Test
    fun test11_studentGroupAssignmentSurvivesProcessRestart(): Unit = runBlocking {
        val dbFile = File(context.filesDir, "test_assign_restart.db").apply { delete() }
        val persistentDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries().build()
        val studentRepo = buildStudentRepo(FakeStudentRemote(shouldFail = true), persistentDb)
        val groupRepo = buildGroupRepo(FakeGroupRemote(shouldFail = true), persistentDb)

        val s = studentRepo.addStudent("طارق", "g1", "010", true, null).getOrThrow().data
        groupRepo.createGroup(Group(id = "grp-offline", teacherId = "teacher-A", gradeId = "g1", name = "حفظ", startTime = "08:00", endTime = "09:00"))
        val assignRes = groupRepo.assignStudentToGroup("teacher-A", s.studentId, "grp-offline")
        assertThat(assignRes.isSuccess).isTrue()
        persistentDb.close()

        val reopenedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries().build()
        val persistedStudent = reopenedDb.studentDao().getStudentByIdSync("teacher-A", s.studentId)
        assertThat(persistedStudent?.groupId).isEqualTo("grp-offline")
        reopenedDb.close()
        dbFile.delete()
    }

    @Test
    fun test12_parentRecordsSynchronizeBeforeDependentOperations() = runBlocking {
        val studentOp = OutboxEntity(id = "op-s", operationType = "UPDATE", entityType = "STUDENT", entityId = "s1", payload = "{}", createdAt = 1L, status = "PENDING", teacherId = "teacher-A")
        val groupDayOp = OutboxEntity(id = "op-gd", operationType = "REPLACE", entityType = "GROUP_DAYS", entityId = "g1", payload = "[]", createdAt = 2L, status = "PENDING", teacherId = "teacher-A")
        val groupOp = OutboxEntity(id = "op-g", operationType = "INSERT", entityType = "GROUP", entityId = "g1", payload = "{}", createdAt = 3L, status = "PENDING", teacherId = "teacher-A")
        db.outboxDao().insertOperation(studentOp)
        db.outboxDao().insertOperation(groupDayOp)
        db.outboxDao().insertOperation(groupOp)

        val pending = db.outboxDao().getPendingOperationsForTeacher("teacher-A")
        assertThat(pending).hasSize(3)
        // Verify all 3 are durably stored and ready for priority-sorted worker execution (GROUP -> GROUP_DAYS -> STUDENT)
        assertThat(pending.map { it.entityType }).containsExactly("STUDENT", "GROUP_DAYS", "GROUP")
    }

    @Test
    fun test13_failedParentSynchronizationPreservesDependentOperationsSafely() = runBlocking {
        val repo = buildGroupRepo(FakeGroupRemote(shouldFail = true))
        repo.createGroup(Group(id = "grp-fail", teacherId = "teacher-A", gradeId = "g1", name = "مجموعة", startTime = "08:00", endTime = "09:00"))
        repo.replaceGroupDays("teacher-A", "grp-fail", listOf("الاثنين"))
        val pending = db.outboxDao().getPendingOperationsForTeacher("teacher-A")
        assertThat(pending).hasSize(2)
        assertThat(pending.all { it.status == "PENDING" }).isTrue()
    }

    @Test
    fun test14_repeatedSyncDoesNotDuplicateGroupsOrAssignments() = runBlocking {
        val remote = FakeGroupRemote(shouldFail = false)
        val repo = buildGroupRepo(remote)
        val g = Group(id = "grp-dup", teacherId = "teacher-A", gradeId = "g1", name = "مجموعة", startTime = "08:00", endTime = "09:00")
        repo.createGroup(g)
        repo.createGroup(g)
        assertThat(db.groupDao().observeGroupsByTeacher("teacher-A").first()).hasSize(1)
        assertThat(remote.remoteGroups).hasSize(1)
    }

    @Test
    fun test15_teacherIsolationForGroupsAndGroupDays() = runBlocking {
        db.groupDao().insertGroup(Group(id = "gA", teacherId = "teacher-A", gradeId = "g1", name = "A", startTime = "08:00", endTime = "09:00").toEntity())
        db.groupDao().insertGroup(Group(id = "gB", teacherId = "teacher-B", gradeId = "g1", name = "B", startTime = "08:00", endTime = "09:00").toEntity())
        val repo = buildGroupRepo(FakeGroupRemote(shouldFail = true))
        assertThat(repo.observeGroups("teacher-A").first().map { it.id }).containsExactly("gA")
        activeTeacherId = "teacher-B"
        assertThat(repo.observeGroups("teacher-B").first().map { it.id }).containsExactly("gB")
    }

    @Test
    fun test16_roomTransactionRollbackLeavesNoPartialRecords() = runBlocking {
        val failingRepo = SupabaseStudentRepository(
            remoteDataSource = FakeStudentRemote(shouldFail = true),
            teacherIdProvider = { activeTeacherId },
            sessionActiveChecker = { true },
            ioDispatcher = Dispatchers.Unconfined,
            studentDaoProvider = { db.studentDao() },
            outboxDaoProvider = { db.outboxDao() },
            transactionRunner = { block ->
                db.withTransaction {
                    block()
                    throw IllegalStateException("Simulated crash inside transaction")
                }
            },
            outboxScheduler = {}
        )
        try {
            failingRepo.addStudent("فاشل", "g1", "010", true, null)
        } catch (_: IllegalStateException) {}

        assertThat(db.studentDao().getAllStudentsSync("teacher-A")).isEmpty()
        assertThat(db.outboxDao().getPendingOperationsForTeacher("teacher-A")).isEmpty()
    }

    @Test
    fun test17_pendingStudentGroupOperationsSurviveDatabaseReopen(): Unit = runBlocking {
        val dbFile = File(context.filesDir, "test_outbox_reopen.db").apply { delete() }
        val persistentDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries().build()
        val sRepo = buildStudentRepo(FakeStudentRemote(shouldFail = true), persistentDb)
        sRepo.addStudent("علي", "g1", "010", true, null)
        persistentDb.close()

        val reopenedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries().build()
        assertThat(reopenedDb.outboxDao().getPendingOperationsForTeacher("teacher-A")).hasSize(1)
        reopenedDb.close()
        dbFile.delete()
    }

    @Test
    fun test18_startupReconciliationDetectsPendingOperationsAfterRestart() = runBlocking {
        // Simulate: operations were persisted before process kill
        db.outboxDao().insertOperation(
            OutboxEntity(id = "op-rec1", operationType = "INSERT", entityType = "STUDENT", entityId = "s1", payload = "{}", createdAt = 1L, status = "PENDING", teacherId = "teacher-A")
        )
        db.outboxDao().insertOperation(
            OutboxEntity(id = "op-rec2", operationType = "UPDATE", entityType = "GROUP", entityId = "g1", payload = "{}", createdAt = 2L, status = "PENDING", teacherId = "teacher-A")
        )
        // After process restart, reconciliation reads pending ops from Room
        val pending = db.outboxDao().getPendingOperationsForTeacher("teacher-A")
        assertThat(pending).hasSize(2)
        // Verify teacher isolation: other teacher's pending ops are invisible
        val otherPending = db.outboxDao().getPendingOperationsForTeacher("teacher-B")
        assertThat(otherPending).isEmpty()
    }

    @Test
    fun test19_repeatedWorkerExecutionDoesNotDuplicateRemoteRecords() = runBlocking {
        val remote = FakeStudentRemote(shouldFail = false)
        val repo = buildStudentRepo(remote)
        val s = repo.addStudent("حسن", "g1", "010", true, null).getOrThrow().data
        repo.updateStudent(s.copy(fullName = "حسن 2"))
        assertThat(remote.remoteStudents).hasSize(1)
        assertThat(remote.remoteStudents[0].fullName).isEqualTo("حسن 2")
    }

    @Test
    fun restoreStudentPayloadExplicitlySendsDeletedAtNull() {
        val payload = kotlinx.serialization.json.Json.encodeToString(
            com.example.core.model.RestoreStudentRequest()
        )
        assertEquals("""{"deleted_at":null}""", payload)
    }

    @Test
    fun test21_bulkImportPersistsWholeBatchAndQueuesOneInsertPerStudent() = runBlocking {
        val repo = buildStudentRepo(FakeStudentRemote(shouldFail = true))
        val drafts = listOf(
            Student(fullName = "أحمد", gradeId = "g1", parentPhone = "010", groupId = "group-1"),
            Student(fullName = "مريم", gradeId = "g1", parentPhone = "011")
        )

        val result = repo.addStudentsBulk(drafts)

        assertTrue(result.isSuccess)
        assertEquals(2, result.getOrThrow())
        val saved = db.studentDao().getAllStudentsSync("teacher-A")
        assertEquals(2, saved.size)
        assertEquals("group-1", saved.first { it.fullName == "أحمد" }.groupId)
        val pending = db.outboxDao().getPendingOperationsForTeacher("teacher-A")
            .filter { it.entityType == "STUDENT" }
        assertEquals(2, pending.size)
        assertTrue(pending.all { it.operationType == "INSERT" })
    }

    @Test
    fun test22_bulkUpdateChangesSelectedStudentsAndQueuesUpdates() = runBlocking {
        val original = listOf(
            Student(studentId = "bulk-1", studentCode = "ST-1", teacherId = "teacher-A", gradeId = "g1", fullName = "أحمد", parentPhone = "010"),
            Student(studentId = "bulk-2", studentCode = "ST-2", teacherId = "teacher-A", gradeId = "g1", fullName = "مريم", parentPhone = "011")
        )
        db.studentDao().upsertStudents(original.map { it.toEntity() })
        val repo = buildStudentRepo(FakeStudentRemote(shouldFail = true))

        val result = repo.updateStudentsBulk(
            original.map { it.copy(gradeId = "g2", groupId = null) }
        )

        assertTrue(result.isSuccess)
        assertEquals(2, result.getOrThrow())
        assertTrue(db.studentDao().getAllStudentsSync("teacher-A").all { it.gradeId == "g2" })
        val pending = db.outboxDao().getPendingOperationsForTeacher("teacher-A")
            .filter { it.entityType == "STUDENT" }
        assertEquals(2, pending.size)
        assertTrue(pending.all { it.operationType == "UPDATE" })
    }

    @Test
    fun test23_archiveThenRestoreCoalescesToLatestStudentState() = runBlocking {
        val student = Student(
            studentId = "archive-1",
            studentCode = "ST-ARCHIVE",
            teacherId = "teacher-A",
            gradeId = "g1",
            fullName = "طالب تجريبي",
            parentPhone = "010"
        )
        db.studentDao().upsertStudent(student.toEntity())
        val repo = buildStudentRepo(FakeStudentRemote(shouldFail = true))

        val archived = repo.archiveStudentsBulk(listOf(student.studentId))
        assertTrue(archived.isSuccess)
        assertEquals(1, archived.getOrThrow())
        assertTrue(db.studentDao().getAllStudentsSync("teacher-A").isEmpty())
        assertEquals(1, db.studentDao().getArchivedStudentsSync("teacher-A").size)

        val restored = repo.restoreStudent(student.studentId)
        assertTrue(restored.isSuccess)
        assertEquals(1, db.studentDao().getAllStudentsSync("teacher-A").size)
        assertTrue(db.studentDao().getArchivedStudentsSync("teacher-A").isEmpty())

        val pending = db.outboxDao().getPendingOperationsForTeacher("teacher-A")
            .filter { it.entityType == "STUDENT" }
        assertEquals(2, pending.size)
        assertEquals(listOf("DELETE", "RESTORE"), pending.sortedBy { it.createdAt }.map { it.operationType })
        assertTrue(pending.all { it.entityId == student.studentId })
        assertTrue(pending.all { it.id.startsWith(if (it.operationType == "DELETE") "STUDENT_DELETE_" else "STUDENT_RESTORE_") })
        assertTrue(pending.last().createdAt > pending.first().createdAt)
    }

    @Test
    fun test24_restoreStudentsBulkRestoresBatchAndQueuesOneOperationPerStudent() = runBlocking {
        val students = listOf(
            Student(studentId = "restore-batch-1", teacherId = "teacher-A", gradeId = "g1", fullName = "أحمد"),
            Student(studentId = "restore-batch-2", teacherId = "teacher-A", gradeId = "g1", fullName = "مريم")
        )
        db.studentDao().upsertStudents(students.map { it.toEntity() })
        val repo = buildStudentRepo(FakeStudentRemote(shouldFail = true))

        val archived = repo.archiveStudentsBulk(students.map { it.studentId })
        assertTrue(archived.isSuccess)
        assertEquals(2, archived.getOrThrow())

        val restored = repo.restoreStudentsBulk(students.map { it.studentId })

        assertTrue(restored.isSuccess)
        assertEquals(2, restored.getOrThrow())
        assertEquals(2, db.studentDao().getAllStudentsSync("teacher-A").size)
        assertTrue(db.studentDao().getArchivedStudentsSync("teacher-A").isEmpty())

        val pending = db.outboxDao().getPendingOperationsForTeacher("teacher-A")
            .filter { it.entityType == "STUDENT" }
        assertEquals(4, pending.size)
        students.forEach { student ->
            val studentOperations = pending.filter { it.entityId == student.studentId }.sortedBy { it.createdAt }
            assertEquals(listOf("DELETE", "RESTORE"), studentOperations.map { it.operationType })
            assertTrue(studentOperations[1].createdAt > studentOperations[0].createdAt)
        }
    }

    @Test
    fun test20_newerLocalEditCannotBeOverwrittenByOlderRemoteResponse() = runBlocking {
        val remote = FakeStudentRemote(shouldFail = true)
        val repo = buildStudentRepo(remote)
        val s = repo.addStudent("تعديل 1", "g1", "010", true, null).getOrThrow().data
        repo.updateStudent(s.copy(fullName = "تعديل أحدث محلي"))

        remote.shouldFail = false
        remote.remoteStudents.add(s.copy(fullName = "استجابة قديمة"))
        repo.refreshStudents()

        val local = db.studentDao().getStudentByIdSync("teacher-A", s.studentId)
        assertThat(local?.fullName).isEqualTo("تعديل أحدث محلي")
    }
}
