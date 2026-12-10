package com.example.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.LessonPayment
import com.example.core.model.UpsertLessonPaymentRequest
import com.example.core.model.RecordLessonPaymentRequest
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseProvider
import com.example.data.local.dao.OutboxDao
import com.example.data.local.dao.PaymentDao
import com.example.data.local.entity.OutboxEntity
import com.example.data.local.mapper.toDomain
import com.example.data.local.mapper.toEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * PaymentPersistenceTest — 10 tests covering offline-first payment persistence:
 *
 * 1. Room returns cached payments offline
 * 2. Payments survive process restart (close DB, reopen)
 * 3. Network failure retains cached records
 * 4. Successful remote fetch updates Room and UI
 * 5. Offline payment mutation saved locally
 * 6. Offline mutation creates correct Outbox entry
 * 7. Pending local changes not overwritten by stale remote
 * 8. Repeated sync doesn't create duplicates
 * 9. Failed sync preserves pending payment for retry
 * 10. Teacher isolation in local payment cache
 */
@RunWith(RobolectricTestRunner::class)
class PaymentPersistenceTest {

    private lateinit var db: AppDatabase
    private lateinit var paymentDao: PaymentDao
    private lateinit var outboxDao: OutboxDao
    private val teacherId = "teacher-persist-1"

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        paymentDao = db.paymentDao()
        outboxDao = db.outboxDao()
        DatabaseProvider.setDatabase(db)
        com.example.data.SupabaseClientProvider.mockTeacherId = teacherId
    }

    @After
    fun teardown() {
        db.close()
        com.example.data.SupabaseClientProvider.mockTeacherId = null
    }

    // ─── Helpers ────────────────────────────────────────────────────

    private fun makePayment(
        studentId: String = "s-1",
        year: Int = 2026,
        month: Int = 11,
        amount: Double = 150.0,
        isPaid: Boolean = true,
        teacher: String = teacherId
    ) = LessonPayment(
        paymentId = "${studentId}_${year}_${month}",
        studentId = studentId,
        teacherId = teacher,
        year = year,
        month = month,
        amount = amount,
        isPaid = isPaid,
        paidAt = if (isPaid) "2026-11-01T10:00:00Z" else null
    )

    private fun buildRepo(
        remoteDataSource: PaymentRemoteDataSource = FailingRemoteDataSource(),
        teacherIdProv: () -> String? = { teacherId },
        sessionChecker: (String) -> Boolean = { true },
        pmtDaoProvider: () -> PaymentDao? = { paymentDao },
        obxDaoProvider: () -> OutboxDao? = { outboxDao },
        scheduler: () -> Unit = { }
    ) = SupabasePaymentRepository(
        remoteDataSource = remoteDataSource,
        teacherIdProvider = teacherIdProv,
        sessionActiveChecker = sessionChecker,
        paymentDaoProvider = pmtDaoProvider,
        outboxDaoProvider = obxDaoProvider,
        outboxScheduler = scheduler
    )

    /** Remote data source that always throws (simulates offline). */
    private class FailingRemoteDataSource : PaymentRemoteDataSource {
        override suspend fun fetchMonthlyPayments(teacherId: String, year: Int, month: Int) =
            throw java.io.IOException("Offline")

        override suspend fun fetchPaymentsForStudent(teacherId: String, studentId: String) =
            throw java.io.IOException("Offline")

        override suspend fun fetchPaymentForStudent(teacherId: String, studentId: String, year: Int, month: Int) =
            throw java.io.IOException("Offline")

        override suspend fun upsertPayment(request: UpsertLessonPaymentRequest) =
            throw java.io.IOException("Offline")
    }

    /** Remote data source that returns a preset list once. */
    private class PresetRemoteDataSource(
        private val monthlyPayments: List<LessonPayment> = emptyList()
    ) : PaymentRemoteDataSource {
        var upsertCalls = 0
            private set

        override suspend fun fetchMonthlyPayments(teacherId: String, year: Int, month: Int) =
            monthlyPayments.filter { it.year == year && it.month == month }

        override suspend fun fetchPaymentsForStudent(teacherId: String, studentId: String) =
            monthlyPayments.filter { it.studentId == studentId }

        override suspend fun fetchPaymentForStudent(teacherId: String, studentId: String, year: Int, month: Int) =
            monthlyPayments.firstOrNull { it.studentId == studentId && it.year == year && it.month == month }

        override suspend fun upsertPayment(request: UpsertLessonPaymentRequest): LessonPayment {
            upsertCalls++
            return LessonPayment(
                paymentId = "remote-${request.studentId}_${request.year}_${request.month}",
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

    // ─── TEST 1: Room returns cached payments offline ───────────────

    @Test
    fun test1_roomReturnsCachedPaymentsOffline() = runBlocking {
        val p = makePayment()
        paymentDao.upsertSinglePayment(p.toEntity())

        val repo = buildRepo(remoteDataSource = FailingRemoteDataSource())
        val cached = paymentDao.getPaymentsByMonth(teacherId, 2026, 11).first()

        assertEquals(1, cached.size)
        assertEquals("s-1", cached[0].studentId)
        assertEquals(150.0, cached[0].amount, 0.001)
        assertTrue(cached[0].isPaid)
    }

    // ─── TEST 2: Payments survive process restart ───────────────────

    @Test
    fun test2_paymentsSurviveProcessRestart() = runBlocking {
        // Simulate persistent DB by using file-based DB
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fileDb = Room.databaseBuilder(context, AppDatabase::class.java, "test-persist-db")
            .allowMainThreadQueries()
            .build()
        try {
            val dao = fileDb.paymentDao()
            val p = makePayment()
            dao.upsertSinglePayment(p.toEntity())

            // Close and reopen — simulates process termination
            fileDb.close()

            val reopened = Room.databaseBuilder(context, AppDatabase::class.java, "test-persist-db")
                .allowMainThreadQueries()
                .build()
            try {
                val survived = reopened.paymentDao().getPaymentsByMonthSync(teacherId, 2026, 11)
                assertEquals(1, survived.size)
                assertEquals("s-1", survived[0].studentId)
                assertEquals(150.0, survived[0].amount, 0.001)
            } finally {
                reopened.close()
            }
        } finally {
            // cleanup
            context.deleteDatabase("test-persist-db")
        }
    }

    // ─── TEST 3: Network failure retains cached records ─────────────

    @Test
    fun test3_networkFailureRetainsCachedRecords() = runBlocking {
        val p1 = makePayment(studentId = "s-1")
        val p2 = makePayment(studentId = "s-2")
        paymentDao.upsertPayments(listOf(p1.toEntity(), p2.toEntity()))

        val repo = buildRepo(remoteDataSource = FailingRemoteDataSource())
        // Trigger fetch — it will fail
        val result = repo.fetchMonthlyPaymentsResult(2026, 11)
        assertTrue(result.isFailure)

        // Local cache remains untouched
        val cached = paymentDao.getPaymentsByMonthSync(teacherId, 2026, 11)
        assertEquals(2, cached.size)
        val ids = cached.map { it.studentId }.toSet()
        assertTrue(ids.contains("s-1"))
        assertTrue(ids.contains("s-2"))
    }

    // ─── TEST 4: Successful remote fetch updates Room and UI ────────

    @Test
    fun test4_successfulRemoteFetchUpdatesRoomAndUI() = runBlocking {
        // Seed stale local data
        val stale = makePayment(studentId = "s-1", amount = 100.0)
        paymentDao.upsertSinglePayment(stale.toEntity())

        // Remote returns updated data
        val fresh = makePayment(studentId = "s-1", amount = 300.0)
        val remote = PresetRemoteDataSource(monthlyPayments = listOf(fresh))
        val repo = buildRepo(remoteDataSource = remote)

        val result = repo.fetchMonthlyPaymentsResult(2026, 11)
        assertTrue(result.isSuccess)
        assertEquals(300.0, result.getOrNull()!!.first().amount, 0.001)

        // Room was updated
        val roomData = paymentDao.getPaymentsByMonthSync(teacherId, 2026, 11)
        assertEquals(1, roomData.size)
        assertEquals(300.0, roomData[0].amount, 0.001)
    }

    // ─── TEST 5: Offline payment mutation saved locally ─────────────

    @Test
    fun test5_offlinePaymentMutationSavedLocally() = runBlocking {
        val repo = buildRepo(remoteDataSource = FailingRemoteDataSource())

        val result = repo.setPaymentStatus("s-1", 2026, 11, true, 200.0)
        assertTrue(result.isSuccess) // Returns success with local data

        // Verify local Room has the payment
        val room = paymentDao.getPaymentsByMonthSync(teacherId, 2026, 11)
        assertEquals(1, room.size)
        assertEquals("s-1", room[0].studentId)
        assertEquals(200.0, room[0].amount, 0.001)
        assertTrue(room[0].isPaid)
        assertEquals(200.0, room[0].paidAmount, 0.001)
        assertEquals(0.0, room[0].let { it.amount - it.paidAmount }, 0.001)
    }

    // ─── TEST 6: Offline mutation creates correct Outbox entry ──────

    @Test
    fun test6_offlineMutationCreatesCorrectOutboxEntry() = runBlocking {
        val repo = buildRepo(remoteDataSource = FailingRemoteDataSource())

        repo.setPaymentStatus("s-1", 2026, 11, true, 250.0)

        val ops = outboxDao.getUnsyncedOperationsForTeacher(teacherId)
        assertEquals(1, ops.size)
        val op = ops.single()
        assertEquals("PAYMENT_TRANSACTION", op.entityType)
        assertEquals("INSERT", op.operationType)
        assertEquals("PENDING", op.status)
        assertEquals(teacherId, op.teacherId)

        // Verify the queued RPC payload is a valid idempotent transaction request.
        val parsed = Json.decodeFromString<RecordLessonPaymentRequest>(op.payload)
        assertEquals("s-1", parsed.studentId)
        assertEquals(teacherId, parsed.teacherId)
        assertEquals(2026, parsed.year)
        assertEquals(11, parsed.month)
        assertEquals(250.0, parsed.amount, 0.001)
        assertEquals(250.0, parsed.dueAmount, 0.001)
        assertEquals(parsed.transactionId, parsed.idempotencyKey)
    }

    // ─── TEST 7: Pending local changes not overwritten by stale remote ──

    @Test
    fun test7_pendingLocalChangesNotOverwrittenByStaleRemote() = runBlocking {
        // Create a local payment mutation that is pending sync
        val localPayment = makePayment(studentId = "s-1", amount = 500.0, isPaid = true)
        paymentDao.upsertSinglePayment(localPayment.toEntity())

        // Create a pending outbox entry for this payment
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

        // Remote returns stale data for the same student (old amount)
        val staleRemote = makePayment(studentId = "s-1", amount = 100.0, isPaid = false)
        val remote = PresetRemoteDataSource(monthlyPayments = listOf(staleRemote))
        val repo = buildRepo(remoteDataSource = remote)

        repo.fetchMonthlyPaymentsResult(2026, 11)

        // Local Room should still have the pending local amount, NOT the stale remote
        val room = paymentDao.getPaymentsByMonthSync(teacherId, 2026, 11)
        assertEquals(1, room.size)
        assertEquals(500.0, room[0].amount, 0.001)
        assertTrue(room[0].isPaid)
    }

    // ─── TEST 8: Repeated sync doesn't create duplicates ────────────

    @Test
    fun test8_repeatedSyncDoesNotCreateDuplicates() = runBlocking {
        val p = makePayment(studentId = "s-1", amount = 200.0)
        val remote = PresetRemoteDataSource(monthlyPayments = listOf(p))
        val repo = buildRepo(remoteDataSource = remote)

        // Fetch twice
        repo.fetchMonthlyPaymentsResult(2026, 11)
        repo.fetchMonthlyPaymentsResult(2026, 11)

        // Room should still have exactly 1 record (upsert, not insert)
        val room = paymentDao.getPaymentsByMonthSync(teacherId, 2026, 11)
        assertEquals(1, room.size)
        assertEquals(200.0, room[0].amount, 0.001)
    }

    // ─── TEST 9: Failed sync preserves pending payment for retry ────

    @Test
    fun test9_failedSyncPreservesPendingTransactionForRetry() = runBlocking {
        val repo = buildRepo(remoteDataSource = FailingRemoteDataSource())

        val result = repo.recordPayment("s-1", 2026, 11, 350.0, 120.0, "cash", "first installment")
        assertTrue(result.isSuccess)

        val operations = outboxDao.getPendingOperationsForTeacher(teacherId)
        assertEquals(1, operations.size)
        assertEquals("PAYMENT_TRANSACTION", operations.single().entityType)
        assertEquals("PENDING", operations.single().status)

        val room = paymentDao.getPaymentsByMonthSync(teacherId, 2026, 11).single()
        assertEquals(350.0, room.amount, 0.001)
        assertEquals(120.0, room.paidAmount, 0.001)
        assertEquals(230.0, room.amount - room.paidAmount, 0.001)
        assertEquals(1, paymentDao.getTransactionsByMonthSync(teacherId, 2026, 11).size)
    }

    // ─── TEST 10: Teacher isolation in local payment cache ──────────

    @Test
    fun test10_teacherIsolationInLocalPaymentCache() = runBlocking {
        val teacher1Id = "teacher-A"
        val teacher2Id = "teacher-B"

        val p1 = makePayment(studentId = "s-A1", teacher = teacher1Id)
        val p2 = makePayment(studentId = "s-B1", teacher = teacher2Id)
        paymentDao.upsertPayments(listOf(p1.toEntity(), p2.toEntity()))

        // Teacher 1 sees only their payments
        val t1Payments = paymentDao.getPaymentsByMonthSync(teacher1Id, 2026, 11)
        assertEquals(1, t1Payments.size)
        assertEquals("s-A1", t1Payments[0].studentId)

        // Teacher 2 sees only their payments
        val t2Payments = paymentDao.getPaymentsByMonthSync(teacher2Id, 2026, 11)
        assertEquals(1, t2Payments.size)
        assertEquals("s-B1", t2Payments[0].studentId)

        // Deleting teacher 1's payments doesn't affect teacher 2
        paymentDao.deletePaymentsByTeacher(teacher1Id)
        val t1After = paymentDao.getPaymentsByMonthSync(teacher1Id, 2026, 11)
        assertEquals(0, t1After.size)
        val t2After = paymentDao.getPaymentsByMonthSync(teacher2Id, 2026, 11)
        assertEquals(1, t2After.size)
    }
}
