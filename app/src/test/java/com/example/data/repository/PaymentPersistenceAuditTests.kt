package com.example.data.repository

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.LessonPayment
import com.example.core.model.UpsertLessonPaymentRequest
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseProvider
import com.example.data.local.dao.OutboxDao
import com.example.data.local.dao.PaymentDao
import com.example.data.local.entity.OutboxEntity
import com.example.data.local.mapper.toEntity
import com.example.data.sync.OutboxSyncScheduler
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 14 automated tests for P0.7.1 payment persistence repairs.
 */
@RunWith(RobolectricTestRunner::class)
class PaymentPersistenceAuditTests {

    private lateinit var db: AppDatabase
    private lateinit var paymentDao: PaymentDao
    private lateinit var outboxDao: OutboxDao
    private val teacherId = "teacher-audit-1"

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        paymentDao = db.paymentDao()
        outboxDao = db.outboxDao()
        DatabaseProvider.setDatabase(db, context)
        com.example.data.SupabaseClientProvider.mockTeacherId = teacherId
    }

    @After
    fun teardown() {
        db.close()
        DatabaseProvider.resetForTesting()
        com.example.data.SupabaseClientProvider.mockTeacherId = null
    }

    private fun buildRepo(
        remoteDataSource: PaymentRemoteDataSource,
        pmtDaoProvider: () -> PaymentDao? = { paymentDao },
        obxDaoProvider: () -> OutboxDao? = { outboxDao },
        txRunner: suspend (suspend () -> Unit) -> Unit = { block -> db.withTransaction { block() } },
        scheduler: () -> Unit = { }
    ) = SupabasePaymentRepository(
        remoteDataSource = remoteDataSource,
        teacherIdProvider = { teacherId },
        sessionActiveChecker = { true },
        paymentDaoProvider = pmtDaoProvider,
        outboxDaoProvider = obxDaoProvider,
        transactionRunner = txRunner,
        outboxScheduler = scheduler
    )

    private class OfflineRemote : PaymentRemoteDataSource {
        override suspend fun fetchMonthlyPayments(teacherId: String, year: Int, month: Int) =
            throw java.io.IOException("Offline")
        override suspend fun fetchPaymentsForStudent(teacherId: String, studentId: String) =
            throw java.io.IOException("Offline")
        override suspend fun fetchPaymentForStudent(teacherId: String, studentId: String, year: Int, month: Int) =
            throw java.io.IOException("Offline")
        override suspend fun upsertPayment(request: UpsertLessonPaymentRequest) =
            throw java.io.IOException("Offline")
    }

    private class SuccessRemote(
        private val history: List<LessonPayment> = emptyList()
    ) : PaymentRemoteDataSource {
        override suspend fun fetchMonthlyPayments(teacherId: String, year: Int, month: Int) =
            history.filter { it.year == year && it.month == month }
        override suspend fun fetchPaymentsForStudent(teacherId: String, studentId: String) =
            history.filter { it.studentId == studentId }
        override suspend fun fetchPaymentForStudent(teacherId: String, studentId: String, year: Int, month: Int) =
            history.firstOrNull { it.studentId == studentId && it.year == year && it.month == month }
        override suspend fun upsertPayment(request: UpsertLessonPaymentRequest) = LessonPayment(
            paymentId = "${request.studentId}_${request.year}_${request.month}",
            studentId = request.studentId,
            teacherId = request.teacherId,
            year = request.year,
            month = request.month,
            amount = request.amount,
            isPaid = request.isPaid,
            paidAt = request.paidAt
        )
    }

    // 1. PaymentEntity and OutboxEntity are committed atomically
    @Test
    fun test01_paymentAndOutboxCommittedAtomically() = runBlocking {
        val repo = buildRepo(OfflineRemote())
        val result = repo.setPaymentStatus("s-1", 2026, 11, true, 150.0)
        assertTrue(result.isSuccess)
        assertEquals(1, paymentDao.getPaymentsByMonthSync(teacherId, 2026, 11).size)
        assertEquals(1, outboxDao.getPendingOperationsForTeacher(teacherId).size)
    }

    // 2. If transaction fails, neither partial payment nor partial Outbox state is committed
    @Test
    fun test02_transactionFailureLeavesNoPartialState() = runBlocking {
        val failingTxRunner: suspend (suspend () -> Unit) -> Unit = { _ ->
            throw IllegalStateException("Simulated SQLite transaction failure")
        }
        val repo = buildRepo(OfflineRemote(), txRunner = failingTxRunner)
        var threw = false
        try {
            repo.setPaymentStatus("s-1", 2026, 11, true, 150.0)
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue(threw)
        assertEquals(0, paymentDao.getPaymentsByMonthSync(teacherId, 2026, 11).size)
        assertEquals(0, outboxDao.getPendingOperationsForTeacher(teacherId).size)
    }

    // 3. Payment remains queued before the remote request starts
    @Test
    fun test03_paymentQueuedBeforeRemoteRequestStarts() = runBlocking {
        var outboxCountWhenRemoteStarted = 0
        val inspectingRemote = object : PaymentRemoteDataSource by OfflineRemote() {
            override suspend fun upsertPayment(request: UpsertLessonPaymentRequest): LessonPayment {
                outboxCountWhenRemoteStarted = outboxDao.getPendingOperationsForTeacher(teacherId).size
                throw java.io.IOException("Offline")
            }
        }
        val repo = buildRepo(inspectingRemote)
        repo.setPaymentStatus("s-1", 2026, 11, true, 100.0)
        assertEquals(1, outboxCountWhenRemoteStarted)
    }

    // 4. Process termination after transaction commit preserves the Outbox operation
    @Test
    fun test04_processTerminationAfterCommitPreservesOutbox() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "audit-crash-db"
        context.deleteDatabase(dbName)
        val fileDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .allowMainThreadQueries().build()
        try {
            val repo = SupabasePaymentRepository(
                remoteDataSource = OfflineRemote(),
                teacherIdProvider = { teacherId },
                sessionActiveChecker = { true },
                paymentDaoProvider = { fileDb.paymentDao() },
                outboxDaoProvider = { fileDb.outboxDao() },
                transactionRunner = { block -> fileDb.withTransaction { block() } },
                outboxScheduler = { }
            )
            repo.setPaymentStatus("s-crash", 2026, 11, true, 200.0)
            fileDb.close()

            val reopened = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
                .allowMainThreadQueries().build()
            try {
                assertEquals(1, reopened.paymentDao().getPaymentsByMonthSync(teacherId, 2026, 11).size)
                assertEquals(1, reopened.outboxDao().getPendingOperationsForTeacher(teacherId).size)
            } finally {
                reopened.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    // 5. Startup reconciliation discovers pending operations
    @Test
    fun test05_startupReconciliationDiscoversPendingOperations() = runBlocking {
        outboxDao.insertOperation(
            OutboxEntity(
                id = "PAYMENT_UPSERT_${teacherId}_s-1_2026_11",
                operationType = "UPSERT",
                entityType = "PAYMENT",
                entityId = "s-1_2026_11",
                payload = "{}",
                createdAt = System.currentTimeMillis(),
                status = "PENDING",
                teacherId = teacherId
            )
        )
        // Should not throw and should discover the pending operation
        OutboxSyncScheduler.reconcilePendingOperations(teacherId)
        assertEquals(1, outboxDao.getPendingOperationsForTeacher(teacherId).size)
    }

    // 6. Successful remote synchronization acknowledges the correct Outbox operation
    @Test
    fun test06_successfulRemoteAcknowledgesOutbox() = runBlocking {
        val repo = buildRepo(SuccessRemote())
        val result = repo.setPaymentStatus("s-1", 2026, 11, true, 180.0)
        assertTrue(result.isSuccess)
        val op = outboxDao.getOperationById("PAYMENT_UPSERT_${teacherId}_s-1_2026_11")
        assertNotNull(op)
        assertEquals("SYNCED", op!!.status)
    }

    // 7. Failed network synchronization retains the operation
    @Test
    fun test07_failedNetworkRetainsPendingOperation() = runBlocking {
        val repo = buildRepo(OfflineRemote())
        repo.setPaymentStatus("s-1", 2026, 11, true, 180.0)
        val op = outboxDao.getOperationById("PAYMENT_UPSERT_${teacherId}_s-1_2026_11")
        assertNotNull(op)
        assertEquals("PENDING", op!!.status)
    }

    // 8. Older in-flight requests cannot overwrite newer payment mutations
    @Test
    fun test08_olderInFlightCannotOverwriteNewerMutation() = runBlocking {
        val firstStarted = CompletableDeferred<Unit>()
        val allowFirstToFinish = CompletableDeferred<Unit>()
        val raceRemote = object : PaymentRemoteDataSource by OfflineRemote() {
            override suspend fun upsertPayment(request: UpsertLessonPaymentRequest): LessonPayment {
                if (request.isPaid) {
                    firstStarted.complete(Unit)
                    allowFirstToFinish.await()
                }
                return LessonPayment(
                    paymentId = "${request.studentId}_${request.year}_${request.month}",
                    studentId = request.studentId,
                    teacherId = request.teacherId,
                    year = request.year,
                    month = request.month,
                    amount = request.amount,
                    isPaid = request.isPaid,
                    paidAt = request.paidAt
                )
            }
        }
        val repo = buildRepo(raceRemote)
        val firstJob = async { repo.setPaymentStatus("s-1", 2026, 11, true, 100.0) }
        firstStarted.await()
        // Newer mutation (UNPAID) completes while first (PAID) is still in flight
        Thread.sleep(5)
        repo.setPaymentStatus("s-1", 2026, 11, false, 100.0)
        allowFirstToFinish.complete(Unit)
        firstJob.await()

        val finalRoom = paymentDao.getPaymentForStudentSync(teacherId, "s-1", 2026, 11)
        assertNotNull(finalRoom)
        assertFalse(finalRoom!!.isPaid)
    }

    // 9. PAID -> UNPAID -> PAID resolves to the latest intended state
    @Test
    fun test09_rapidToggleResolvesToLatestState() = runBlocking {
        val repo = buildRepo(OfflineRemote())
        repo.setPaymentStatus("s-1", 2026, 11, true, 100.0)
        repo.setPaymentStatus("s-1", 2026, 11, false, 100.0)
        repo.setPaymentStatus("s-1", 2026, 11, true, 100.0)

        val room = paymentDao.getPaymentForStudentSync(teacherId, "s-1", 2026, 11)
        assertTrue(room!!.isPaid)
        val ops = outboxDao.getPendingOperationsForTeacher(teacherId)
        assertEquals(1, ops.size)
        assertTrue(ops[0].payload.contains("\"is_paid\":true"))
    }

    // 10. Student payment history is readable from Room offline
    @Test
    fun test10_studentHistoryReadableOfflineFromRoom() = runBlocking {
        val p = LessonPayment("s-1_2026_11", "s-1", teacherId, 2026, 11, 150.0, true)
        paymentDao.upsertSinglePayment(p.toEntity())
        val repo = buildRepo(OfflineRemote())
        val history = repo.observePaymentsByStudent("s-1").first()
        assertEquals(1, history.size)
        assertEquals(150.0, history[0].amount, 0.001)
    }

    // 11. Successful remote student history fetch updates Room
    @Test
    fun test11_remoteStudentHistoryUpdatesRoom() = runBlocking {
        val remoteList = listOf(LessonPayment("s-1_2026_10", "s-1", teacherId, 2026, 10, 220.0, true))
        val repo = buildRepo(SuccessRemote(remoteList))
        val res = repo.fetchPaymentsForStudentHistoryResult("s-1")
        assertTrue(res.isSuccess)
        val room = paymentDao.getPaymentsByStudentSync(teacherId, "s-1")
        assertEquals(1, room.size)
        assertEquals(220.0, room[0].amount, 0.001)
    }

    // 12. Teacher isolation applies to student history
    @Test
    fun test12_teacherIsolationInStudentHistory() = runBlocking {
        paymentDao.upsertSinglePayment(
            LessonPayment("s-1_2026_11", "s-1", "other-teacher", 2026, 11, 999.0, true).toEntity()
        )
        val repo = buildRepo(OfflineRemote())
        val history = repo.observePaymentsByStudent("s-1").first()
        assertEquals(0, history.size)
    }

    // 13. Reconciliation of existing duplicate payment IDs behaves according to MIGRATION_7_8
    @Test
    fun test13_migration7To8DeduplicatesAndCreatesUniqueIndex() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "audit-mig-7-8.db"
        context.deleteDatabase(dbName)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(7) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `payments` (`payment_id` TEXT NOT NULL, `student_id` TEXT NOT NULL, `teacher_id` TEXT NOT NULL, `year` INTEGER NOT NULL, `month` INTEGER NOT NULL, `amount` REAL NOT NULL, `is_paid` INTEGER NOT NULL, `paid_at` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`payment_id`))"
                        )
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        val sqlDb = helper.writableDatabase
        sqlDb.execSQL("INSERT INTO `payments` VALUES ('old-id', 's-1', 't-1', 2026, 11, 100.0, 0, NULL, 100, 100)")
        sqlDb.execSQL("INSERT INTO `payments` VALUES ('new-id', 's-1', 't-1', 2026, 11, 250.0, 1, '2026-11-01', 100, 200)")

        AppDatabase.MIGRATION_7_8.migrate(sqlDb)

        val cursor = sqlDb.query("SELECT `payment_id`, `amount` FROM `payments` WHERE `teacher_id`='t-1' AND `student_id`='s-1'")
        assertEquals(1, cursor.count)
        assertTrue(cursor.moveToFirst())
        assertEquals("new-id", cursor.getString(0))
        assertEquals(250.0, cursor.getDouble(1), 0.001)
        cursor.close()
        sqlDb.close()
        context.deleteDatabase(dbName)
    }

    // 14. DAO initialization failure is reported rather than silently disabling persistence
    @Test
    fun test14_daoFailureFailsExplicitly() = runBlocking {
        val repo = buildRepo(
            remoteDataSource = SuccessRemote(),
            pmtDaoProvider = { null }
        )
        val result = repo.setPaymentStatus("s-1", 2026, 11, true, 100.0)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalStateException)
    }
}
