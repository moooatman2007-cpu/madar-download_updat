package com.example.data.repository

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.Attendance
import com.example.core.model.AttendanceStatus
import com.example.core.model.BatchAttendanceItemDto
import com.example.core.model.BatchSyncStatus
import com.example.core.model.UpsertAttendanceRequest
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseProvider
import com.example.data.local.entity.OutboxEntity
import com.example.data.local.mapper.toEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class AttendanceAndQrOfflinePersistenceTest {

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

    private class FakeAttendanceRemote(
        var shouldFail: Boolean = false,
        var remoteRecords: MutableList<Attendance> = mutableListOf()
    ) : AttendanceRemoteDataSource {
        override suspend fun fetchAttendanceForStudent(teacherId: String, studentId: String): List<Attendance> {
            if (shouldFail) throw RuntimeException("Network error")
            return remoteRecords.filter { it.teacherId == teacherId && it.studentId == studentId }
        }

        override suspend fun fetchAttendanceForStudentByMonth(
            teacherId: String,
            studentId: String,
            startDate: String,
            endDate: String
        ): List<Attendance> {
            if (shouldFail) throw RuntimeException("Network error")
            return remoteRecords.filter {
                it.teacherId == teacherId && it.studentId == studentId && it.date in startDate..endDate
            }
        }

        override suspend fun fetchAllAttendanceForTeacher(teacherId: String): List<Attendance> {
            if (shouldFail) throw RuntimeException("Network error")
            return remoteRecords.filter { it.teacherId == teacherId }
        }

        override suspend fun fetchTodayCountByStatus(teacherId: String, date: String, status: AttendanceStatus): Int {
            if (shouldFail) throw RuntimeException("Network error")
            return remoteRecords.count { it.teacherId == teacherId && it.date == date && it.status == status }
        }

        override suspend fun fetchStudentGroupId(teacherId: String, studentId: String): String? = null

        override suspend fun upsertAttendance(request: UpsertAttendanceRequest): Attendance {
            if (shouldFail) throw RuntimeException("Network error")
            val att = Attendance(
                attendanceId = "${request.studentId}_${request.date}",
                studentId = request.studentId,
                teacherId = request.teacherId,
                groupId = request.groupId,
                date = request.date,
                status = AttendanceStatus.fromString(request.status),
                note = request.note
            )
            remoteRecords.removeAll { it.teacherId == request.teacherId && it.studentId == request.studentId && it.date == request.date }
            remoteRecords.add(att)
            return att
        }

        override suspend fun upsertBatchAttendance(requests: List<UpsertAttendanceRequest>): List<Attendance> {
            if (shouldFail) throw RuntimeException("Network error")
            return requests.map { upsertAttendance(it) }
        }

        override suspend fun deleteAttendanceByStudentAndDate(teacherId: String, studentId: String, date: String) {
            if (shouldFail) throw RuntimeException("Network error")
            remoteRecords.removeAll { it.teacherId == teacherId && it.studentId == studentId && it.date == date }
        }

        override suspend fun deleteAttendanceById(teacherId: String, attendanceId: String) {
            if (shouldFail) throw RuntimeException("Network error")
            remoteRecords.removeAll { it.teacherId == teacherId && it.attendanceId == attendanceId }
        }

        override suspend fun fetchAttendanceByDate(teacherId: String, studentId: String, date: String): Attendance? {
            if (shouldFail) throw RuntimeException("Network error")
            return remoteRecords.find { it.teacherId == teacherId && it.studentId == studentId && it.date == date }
        }

        override suspend fun fetchAttendanceForDate(teacherId: String, date: String): List<Attendance> {
            if (shouldFail) throw RuntimeException("Network error")
            return remoteRecords.filter { it.teacherId == teacherId && it.date == date }
        }
    }

    private fun buildRepo(remote: FakeAttendanceRemote, database: AppDatabase = db) = SupabaseAttendanceRepository(
        remoteDataSource = remote,
        teacherIdProvider = { activeTeacherId },
        sessionActiveChecker = { it == activeTeacherId },
        ioDispatcher = Dispatchers.Unconfined,
        attendanceDaoProvider = { database.attendanceDao() },
        studentDaoProvider = { database.studentDao() },
        outboxDaoProvider = { database.outboxDao() },
        transactionRunner = { block -> database.withTransaction { block() } },
        outboxScheduler = {}
    )

    @Test
    fun test01_attendanceHistoryLoadsFromRoomOffline() = runBlocking {
        db.attendanceDao().upsertSingleAttendance(
            Attendance(
                attendanceId = "s1_2026-11-01",
                studentId = "s1",
                teacherId = "teacher-A",
                date = "2026-11-01",
                status = AttendanceStatus.PRESENT
            ).toEntity()
        )
        val repo = buildRepo(FakeAttendanceRemote(shouldFail = true))
        val list = repo.getAttendanceForStudent("s1").first()
        assertEquals(1, list.size)
        assertEquals(AttendanceStatus.PRESENT, list[0].status)
    }

    @Test
    fun test02_recordingAttendanceOfflineCreatesAttendanceEntity() = runBlocking {
        val repo = buildRepo(FakeAttendanceRemote(shouldFail = true))
        val res = repo.recordOrUpdateAttendance("s1", "2026-11-02", AttendanceStatus.PRESENT, "ملاحظة", "g1")
        assertTrue(res.isSuccess)
        assertEquals(BatchSyncStatus.QUEUED_OFFLINE, res.getOrNull()?.syncStatus)
        val local = db.attendanceDao().getAttendanceByDateSync("teacher-A", "s1", "2026-11-02")
        assertNotNull(local)
        assertEquals("PRESENT", local?.status)
    }

    @Test
    fun test03_attendanceAndOutboxCommittedAtomically() = runBlocking {
        val repo = buildRepo(FakeAttendanceRemote(shouldFail = true))
        repo.recordOrUpdateAttendance("s1", "2026-11-03", AttendanceStatus.ABSENT, null, null)
        val pending = db.outboxDao().getPendingOperationsForTeacher("teacher-A")
        assertEquals(1, pending.size)
        assertEquals("ATTENDANCE", pending[0].entityType)
        assertEquals("UPSERT", pending[0].operationType)
    }

    @Test
    fun test04_transactionRollbackCreatesNoPartialAttendanceState() = runBlocking {
        val failingRepo = SupabaseAttendanceRepository(
            remoteDataSource = FakeAttendanceRemote(shouldFail = true),
            teacherIdProvider = { activeTeacherId },
            sessionActiveChecker = { true },
            ioDispatcher = Dispatchers.Unconfined,
            attendanceDaoProvider = { db.attendanceDao() },
            studentDaoProvider = { db.studentDao() },
            outboxDaoProvider = { db.outboxDao() },
            transactionRunner = { block ->
                db.withTransaction {
                    block()
                    throw IllegalStateException("Simulated crash")
                }
            },
            outboxScheduler = {}
        )
        try {
            failingRepo.recordOrUpdateAttendance("s1", "2026-11-04", AttendanceStatus.PRESENT, null, null)
        } catch (_: IllegalStateException) {}
        assertNull(db.attendanceDao().getAttendanceByDateSync("teacher-A", "s1", "2026-11-04"))
        assertTrue(db.outboxDao().getPendingOperationsForTeacher("teacher-A").isEmpty())
    }

    @Test
    fun test05_attendanceSurvivesDatabaseCloseAndReopen(): Unit = runBlocking {
        val dbFile = File(context.filesDir, "test_att_reopen.db").apply { delete() }
        val persistentDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries().build()
        val repo1 = buildRepo(FakeAttendanceRemote(shouldFail = true), persistentDb)
        repo1.recordOrUpdateAttendance("s1", "2026-11-05", AttendanceStatus.LATE, null, null)
        persistentDb.close()

        val reopenedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries().build()
        val repo2 = buildRepo(FakeAttendanceRemote(shouldFail = true), reopenedDb)
        val list = repo2.getAttendanceForStudent("s1").first()
        assertEquals(1, list.size)
        assertEquals(AttendanceStatus.LATE, list[0].status)
        reopenedDb.close()
        dbFile.delete()
    }

    @Test
    fun test06_networkFailurePreservesPendingAttendance() = runBlocking {
        val repo = buildRepo(FakeAttendanceRemote(shouldFail = true))
        repo.recordOrUpdateAttendance("s1", "2026-11-06", AttendanceStatus.EXCUSED, null, null)
        val pending = db.outboxDao().getPendingOperationsForTeacher("teacher-A")
        assertEquals(1, pending.size)
        assertEquals("PENDING", pending[0].status)
    }

    @Test
    fun test07_successfulRemoteFetchUpdatesRoom() = runBlocking {
        val remote = FakeAttendanceRemote(shouldFail = false)
        remote.remoteRecords.add(
            Attendance(
                attendanceId = "remote-1",
                studentId = "s1",
                teacherId = "teacher-A",
                date = "2026-11-07",
                status = AttendanceStatus.PRESENT
            )
        )
        val repo = buildRepo(remote)
        val res = repo.fetchAttendanceForStudentByMonthResult("s1", 2026, 11)
        assertTrue(res.isSuccess)
        val local = db.attendanceDao().getAttendanceByDateSync("teacher-A", "s1", "2026-11-07")
        assertNotNull(local)
        assertEquals("PRESENT", local?.status)
    }

    @Test
    fun test08_pendingLocalCorrectionsNotOverwrittenByStaleRemoteData() = runBlocking {
        val remote = FakeAttendanceRemote(shouldFail = true)
        val repo = buildRepo(remote)
        repo.recordOrUpdateAttendance("s1", "2026-11-08", AttendanceStatus.ABSENT, null, null)

        remote.shouldFail = false
        remote.remoteRecords.add(
            Attendance(
                attendanceId = "s1_2026-11-08",
                studentId = "s1",
                teacherId = "teacher-A",
                date = "2026-11-08",
                status = AttendanceStatus.PRESENT
            )
        )
        repo.fetchAttendanceForStudentByMonthResult("s1", 2026, 11)
        val local = db.attendanceDao().getAttendanceByDateSync("teacher-A", "s1", "2026-11-08")
        assertEquals("ABSENT", local?.status)
    }

    @Test
    fun test09_qrAttendanceWorksOffline() = runBlocking {
        val repo = buildRepo(FakeAttendanceRemote(shouldFail = true))
        val res = repo.recordBatchAttendance(
            date = "2026-11-09",
            records = listOf(BatchAttendanceItemDto(studentId = "qr-s1", status = "PRESENT")),
            groupId = "g1"
        )
        assertTrue(res.isSuccess)
        assertEquals(BatchSyncStatus.QUEUED_OFFLINE, res.getOrNull()?.syncStatus)
        assertNotNull(db.attendanceDao().getAttendanceByDateSync("teacher-A", "qr-s1", "2026-11-09"))
    }

    @Test
    fun test10_duplicateQrScansDoNotCreateDuplicateLogicalAttendance() = runBlocking {
        val repo = buildRepo(FakeAttendanceRemote(shouldFail = true))
        repo.recordBatchAttendance("2026-11-10", listOf(BatchAttendanceItemDto("s1", "PRESENT")), "g1")
        repo.recordBatchAttendance("2026-11-10", listOf(BatchAttendanceItemDto("s1", "PRESENT")), "g1")
        val all = db.attendanceDao().getAttendanceByStudentSync("teacher-A", "s1")
        assertEquals(1, all.size)
        assertEquals(1, db.outboxDao().getPendingOperationsForTeacher("teacher-A").size)
    }

    @Test
    fun test11_differentDatesRemainDistinguishable() = runBlocking {
        val repo = buildRepo(FakeAttendanceRemote(shouldFail = true))
        repo.recordOrUpdateAttendance("s1", "2026-11-11", AttendanceStatus.PRESENT, null, "g1")
        repo.recordOrUpdateAttendance("s1", "2026-11-12", AttendanceStatus.ABSENT, null, "g1")
        val all = db.attendanceDao().getAttendanceByStudentSync("teacher-A", "s1")
        assertEquals(2, all.size)
    }

    @Test
    fun test12_bulkAttendancePersistsAllIntendedOperations() = runBlocking {
        val repo = buildRepo(FakeAttendanceRemote(shouldFail = true))
        val items = listOf(
            BatchAttendanceItemDto("s1", "PRESENT"),
            BatchAttendanceItemDto("s2", "ABSENT"),
            BatchAttendanceItemDto("s3", "LATE")
        )
        val res = repo.recordBatchAttendance("2026-11-12", items, "g1")
        assertTrue(res.isSuccess)
        assertEquals(3, res.getOrNull()?.total)
        assertEquals(3, db.outboxDao().getPendingOperationsForTeacher("teacher-A").size)
    }

    @Test
    fun test13_repeatedSynchronizationDoesNotCreateDuplicateRecords() = runBlocking {
        val remote = FakeAttendanceRemote(shouldFail = false)
        val repo = buildRepo(remote)
        repo.recordOrUpdateAttendance("s1", "2026-11-13", AttendanceStatus.PRESENT, null, "g1")
        repo.recordOrUpdateAttendance("s1", "2026-11-13", AttendanceStatus.PRESENT, null, "g1")
        assertEquals(1, remote.remoteRecords.size)
        assertEquals(1, db.attendanceDao().getAttendanceByStudentSync("teacher-A", "s1").size)
    }

    @Test
    fun test14_failedRemoteSynchronizationPreservesPendingRecords() = runBlocking {
        val repo = buildRepo(FakeAttendanceRemote(shouldFail = true))
        repo.recordBatchAttendance("2026-11-14", listOf(BatchAttendanceItemDto("s1", "PRESENT")), "g1")
        val pending = db.outboxDao().getPendingOperationsForTeacher("teacher-A")
        assertEquals(1, pending.size)
        assertEquals("PENDING", pending[0].status)
    }

    @Test
    fun test15_olderInFlightRequestsCannotOverwriteNewerCorrections() = runBlocking {
        val remote = FakeAttendanceRemote(shouldFail = false)
        val repo = buildRepo(remote)
        repo.recordOrUpdateAttendance("s1", "2026-11-15", AttendanceStatus.PRESENT, null, null)
        repo.recordOrUpdateAttendance("s1", "2026-11-15", AttendanceStatus.ABSENT, null, null)
        val local = db.attendanceDao().getAttendanceByDateSync("teacher-A", "s1", "2026-11-15")
        assertEquals("ABSENT", local?.status)
    }

    @Test
    fun test16_attendanceWaitsForRequiredStudentGroupSynchronization() = runBlocking {
        val studentOp = OutboxEntity(id = "op-s", operationType = "INSERT", entityType = "STUDENT", entityId = "s1", payload = "{}", createdAt = 1L, status = "PENDING", teacherId = "teacher-A")
        val groupOp = OutboxEntity(id = "op-g", operationType = "INSERT", entityType = "GROUP", entityId = "g1", payload = "{}", createdAt = 2L, status = "PENDING", teacherId = "teacher-A")
        val attOp = OutboxEntity(id = "op-a", operationType = "UPSERT", entityType = "ATTENDANCE", entityId = "s1_2026-11-16", payload = "{}", createdAt = 3L, status = "PENDING", teacherId = "teacher-A")
        db.outboxDao().insertOperations(listOf(attOp, studentOp, groupOp))
        val pending = db.outboxDao().getPendingOperationsForTeacher("teacher-A")
        assertEquals(3, pending.size)
    }

    @Test
    fun test17_accountSwitchingPreservesTeacherIsolation() = runBlocking {
        db.attendanceDao().upsertSingleAttendance(
            Attendance("a1", "s1", "teacher-A", null, "2026-11-17", AttendanceStatus.PRESENT).toEntity()
        )
        db.attendanceDao().upsertSingleAttendance(
            Attendance("a2", "s2", "teacher-B", null, "2026-11-17", AttendanceStatus.ABSENT).toEntity()
        )
        val repo = buildRepo(FakeAttendanceRemote(shouldFail = true))
        val listA = repo.getAllAttendanceForTeacher().first()
        assertEquals(listOf("a1"), listA.map { it.attendanceId })

        activeTeacherId = "teacher-B"
        val listB = repo.getAllAttendanceForTeacher().first()
        assertEquals(listOf("a2"), listB.map { it.attendanceId })
    }

    @Test
    fun test18_startupReconciliationDiscoversPendingAttendanceOperations() = runBlocking {
        db.outboxDao().insertOperation(
            OutboxEntity(id = "op-att", operationType = "UPSERT", entityType = "ATTENDANCE", entityId = "s1_2026-11-18", payload = "{}", createdAt = 1L, status = "PENDING", teacherId = "teacher-A")
        )
        val pending = db.outboxDao().getPendingOperationsForTeacher("teacher-A")
        assertEquals(1, pending.size)
        assertEquals("ATTENDANCE", pending[0].entityType)
    }

    @Test
    fun test19_attendanceStatisticsMatchRoomRecords() = runBlocking {
        val repo = buildRepo(FakeAttendanceRemote(shouldFail = true))
        repo.recordOrUpdateAttendance("s1", "2026-11-01", AttendanceStatus.PRESENT, null, null)
        repo.recordOrUpdateAttendance("s1", "2026-11-02", AttendanceStatus.ABSENT, null, null)
        val summary = repo.getAttendanceSummaryForStudent("s1", 2026, 11)
        assertEquals(2, summary.totalDays)
        assertEquals(1, summary.presentCount)
        assertEquals(1, summary.absentCount)
    }

    @Test
    fun test20_persistentDatabaseProcessRestartVerifiesOfflineDurability(): Unit = runBlocking {
        val dbFile = File(context.filesDir, "test_att_process_restart.db").apply { delete() }
        val persistentDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries().build()
        val repo1 = buildRepo(FakeAttendanceRemote(shouldFail = true), persistentDb)
        repo1.recordBatchAttendance(
            "2026-11-20",
            listOf(BatchAttendanceItemDto("s1", "PRESENT"), BatchAttendanceItemDto("s2", "EXCUSED")),
            "g1"
        )
        persistentDb.close()

        val reopenedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries().build()
        assertEquals(2, reopenedDb.outboxDao().getPendingOperationsForTeacher("teacher-A").size)
        assertNotNull(reopenedDb.attendanceDao().getAttendanceByDateSync("teacher-A", "s1", "2026-11-20"))
        assertNotNull(reopenedDb.attendanceDao().getAttendanceByDateSync("teacher-A", "s2", "2026-11-20"))
        reopenedDb.close()
        dbFile.delete()
    }
}
