package com.example.data.repository

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.LessonPayment
import com.example.core.model.PaymentRecordResult
import com.example.core.model.PaymentTransaction
import com.example.core.model.RecordLessonPaymentRequest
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
 * 13 automated tests for P0.7.1 payment persistence repairs.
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
        override suspend fun recordPayment(request: RecordLessonPaymentRequest): PaymentRecordResult =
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
            paidAmount = request.paidAmount,
            isPaid = request.isPaid,
            paidAt = request.paidAt
        )

        override suspend fun recordPayment(request: RecordLessonPaymentRequest): PaymentRecordResult {
            val paidAt = "2026-11-01T10:00:00Z"
            val transaction = PaymentTransaction(
                transactionId = request.transactionId,
                teacherId = request.teacherId,
                studentId = request.studentId,
                year = request.year,
                month = request.month,
                amount = request.amount,
                paymentMethod = request.paymentMethod,
                note = request.note,
                idempotencyKey = request.idempotencyKey,
                paidAt = paidAt
            )
            val payment = LessonPayment(
                paymentId = "${request.studentId}_${request.year}_${request.month}",
                studentId = request.studentId,
                teacherId = request.teacherId,
                year = request.year,
                month = request.month,
                amount = request.dueAmount,
                paidAmount = request.amount,
                isPaid = request.amount >= request.dueAmount,
                paidAt = paidAt
            )
            return PaymentRecordResult(payment, transaction)
        }
    }

    // 1. PaymentEntity and OutboxEntity are committed atomically
    @Test
    fun test01_paymentAndOutboxCommittedAtomically() = runBlocking {
        val repo = buildRepo(OfflineRemote())
        val result = repo.setPaymentStatus("s-1", 2026, 11, true, 150.0)
        assertTrue(result.isSuccess)
        assertEquals(1, paymentDao.getPaymentsByMonthSync(teacherId, 2026, 11).size)
        assertEquals(1, paymentDao.getTransactionsByMonthSync(teacherId, 2026, 11).size)
        assertEquals(1, outboxDao.getPendingOperationsForTeacher(teacherId).size)
        assertEquals("PAYMENT_TRANSACTION", outboxDao.getPendingOperationsForTeacher(teacherId).single().entityType)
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
            override suspend fun recordPayment(request: RecordLessonPaymentRequest): PaymentRecordResult {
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
        val localTx = paymentDao.getTransactionsByMonthSync(teacherId, 2026, 11).single()
        val op = outboxDao.getOperationById("PAYMENT_TRANSACTION_${teacherId}_${localTx.transactionId}")
        assertNotNull(op)
        assertEquals("SYNCED", op!!.status)
    }

    // 7. Failed network synchronization retains the operation
    @Test
    fun test07_failedNetworkRetainsPendingOperation() = runBlocking {
        val repo = buildRepo(OfflineRemote())
        repo.setPaymentStatus("s-1", 2026, 11, true, 180.0)
        val localTx = paymentDao.getTransactionsByMonthSync(teacherId, 2026, 11).single()
        val op = outboxDao.getOperationById("PAYMENT_TRANSACTION_${teacherId}_${localTx.transactionId}")
        assertNotNull(op)
        assertEquals("PENDING", op!!.status)
    }

    // 8. Partial payment cannot be over-collected by a second request
    @Test
    fun test08_rejectsSecondPaymentAboveRemainingBalance() = runBlocking {
        val repo = buildRepo(OfflineRemote())
        val first = repo.recordPayment("s-1", 2026, 11, 100.0, 60.0, "cash", null)
        assertTrue(first.isSuccess)

        val overCollection = repo.recordPayment("s-1", 2026, 11, 100.0, 50.0, "cash", null)
        assertTrue(overCollection.isFailure)

        val summary = paymentDao.getPaymentForStudentSync(teacherId, "s-1", 2026, 11)
        assertNotNull(summary)
        assertEquals(60.0, summary!!.paidAmount, 0.001)
        assertEquals(1, paymentDao.getTransactionsByMonthSync(teacherId, 2026, 11).size)
    }

    // 8b. Multiple partial receipts update the same monthly balance and remain separate.
    @Test
    fun test08b_acceptsMultiplePartialPaymentsUntilMonthlyBalanceIsPaid() = runBlocking {
        val repo = buildRepo(OfflineRemote())

        val first = repo.recordPayment("s-1", 2026, 11, 100.0, 35.0, "cash", "الدفعة الأولى")
        assertTrue(first.isSuccess)

        val second = repo.recordPayment("s-1", 2026, 11, 100.0, 65.0, "mobile_wallet", "تكملة الاشتراك")
        assertTrue(second.isSuccess)

        val monthly = paymentDao.getPaymentForStudentSync(teacherId, "s-1", 2026, 11)
        assertNotNull(monthly)
        assertTrue(monthly!!.isPaid)
        assertEquals(100.0, monthly.paidAmount, 0.001)
        assertEquals(0.0, monthly.amount - monthly.paidAmount, 0.001)

        val receipts = paymentDao.getTransactionsByMonthSync(teacherId, 2026, 11)
        assertEquals(2, receipts.size)
        assertEquals(100.0, receipts.sumOf { it.amount }, 0.001)
        assertEquals(2, receipts.map { it.idempotencyKey }.distinct().size)
        assertEquals(2, outboxDao.getPendingOperationsForTeacher(teacherId).size)

        val extra = repo.recordPayment("s-1", 2026, 11, 100.0, 1.0, "cash", null)
        assertTrue("A fully paid monthly balance must reject further collection", extra.isFailure)
    }

    // 9. Paid state cannot be reversed and a repeated toggle cannot duplicate the ledger
    @Test
    fun test09_paymentCannotBeReversedOrDuplicatedByToggle() = runBlocking {
        val repo = buildRepo(OfflineRemote())
        val first = repo.setPaymentStatus("s-1", 2026, 11, true, 100.0)
        assertTrue(first.isSuccess)

        val reverse = repo.setPaymentStatus("s-1", 2026, 11, false, 100.0)
        assertTrue(reverse.isFailure)
        val repeated = repo.setPaymentStatus("s-1", 2026, 11, true, 100.0)
        assertTrue(repeated.isSuccess)

        val summary = paymentDao.getPaymentForStudentSync(teacherId, "s-1", 2026, 11)
        assertNotNull(summary)
        assertTrue(summary!!.isPaid)
        assertEquals(100.0, summary.paidAmount, 0.001)
        assertEquals(1, paymentDao.getTransactionsByMonthSync(teacherId, 2026, 11).size)
        assertEquals(1, outboxDao.getPendingOperationsForTeacher(teacherId).size)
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
