package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.BatchAttendanceItemDto
import com.example.core.model.BatchSyncStatus
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseProvider
import com.example.data.local.entity.AttendanceEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AttendanceAtomicityTest {

    @Test
    fun testBatchItemDtoCreation() {
        val item = BatchAttendanceItemDto(studentId = "s1", status = "PRESENT", note = null)
        assertEquals("s1", item.studentId)
        assertEquals("PRESENT", item.status)
        assertEquals(BatchSyncStatus.SAVED_TO_CLOUD, BatchSyncStatus.SAVED_TO_CLOUD)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomAttendanceAtomicityTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor(Runnable::run)
            .setQueryExecutor(Runnable::run)
            .build()
        DatabaseProvider.setDatabase(db, context)
    }

    @After
    fun tearDown() {
        db.close()
        DatabaseProvider.resetForTesting()
    }

    @Test
    fun reconcileAttendanceAtomicallyReplacesLocalPlaceholderWithoutDuplicates() = runBlocking {
        val dao = db.attendanceDao()
        dao.upsertAttendance(
            AttendanceEntity(
                attendanceId = "s1_2026-09-18",
                studentId = "s1",
                teacherId = "teacher_A",
                groupId = "grp_1",
                date = "2026-09-18",
                status = "PRESENT",
                note = "offline",
                createdAt = 1000L,
                updatedAt = 1000L
            )
        )

        dao.reconcileAttendance(
            teacherId = "teacher_A",
            entity = AttendanceEntity(
                attendanceId = "server_uuid_999",
                studentId = "s1",
                teacherId = "teacher_A",
                groupId = "grp_1",
                date = "2026-09-18",
                status = "LATE",
                note = "synced",
                createdAt = 1000L,
                updatedAt = 2000L
            )
        )

        val rows = dao.getAttendanceByStudentSync("teacher_A", "s1")
        assertEquals(1, rows.size)
        assertEquals("server_uuid_999", rows[0].attendanceId)
        assertEquals("LATE", rows[0].status)
        assertEquals("grp_1", rows[0].groupId)
    }

    @Test
    fun reconcileAttendanceIsolatesByTeacherId() = runBlocking {
        val dao = db.attendanceDao()
        dao.upsertAttendance(
            AttendanceEntity(
                attendanceId = "att_b",
                studentId = "s1",
                teacherId = "teacher_B",
                groupId = "grp_B",
                date = "2026-09-18",
                status = "ABSENT",
                note = null,
                createdAt = 1000L,
                updatedAt = 1000L
            )
        )

        dao.reconcileAttendance(
            teacherId = "teacher_A",
            entity = AttendanceEntity(
                attendanceId = "att_a",
                studentId = "s1",
                teacherId = "teacher_A",
                groupId = "grp_A",
                date = "2026-09-18",
                status = "PRESENT",
                note = null,
                createdAt = 1000L,
                updatedAt = 2000L
            )
        )

        val teacherARows = dao.getAttendanceByStudentSync("teacher_A", "s1")
        val teacherBRows = dao.getAttendanceByStudentSync("teacher_B", "s1")
        assertEquals(1, teacherARows.size)
        assertEquals("PRESENT", teacherARows[0].status)
        assertEquals(1, teacherBRows.size)
        assertEquals("ABSENT", teacherBRows[0].status)
    }
}
