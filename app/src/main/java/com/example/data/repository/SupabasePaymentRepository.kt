package com.example.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.example.core.model.LessonPayment
import com.example.core.model.PaymentRecordResult
import com.example.core.model.PaymentTransaction
import com.example.core.model.RecordLessonPaymentRequest
import com.example.core.model.RecordLessonPaymentRpcResponse
import com.example.core.model.SupabasePaymentTransactionDto
import com.example.core.model.SupabaseLessonPaymentDto
import com.example.core.model.UpsertLessonPaymentRequest
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.local.DatabaseProvider
import com.example.data.local.dao.OutboxDao
import com.example.data.local.dao.PaymentDao
import com.example.data.local.entity.OutboxEntity
import com.example.data.local.mapper.toDomain
import com.example.data.local.mapper.toEntity
import com.example.data.sync.OutboxSyncScheduler
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.OffsetDateTime

interface PaymentRemoteDataSource {
    suspend fun fetchTransactionsByMonth(teacherId: String, year: Int, month: Int): List<PaymentTransaction> = emptyList()
    suspend fun recordPayment(request: RecordLessonPaymentRequest): PaymentRecordResult = throw UnsupportedOperationException("تسجيل الدفعات غير مدعوم في مصدر البيانات الحالي.")
    suspend fun fetchMonthlyPayments(teacherId: String, year: Int, month: Int): List<LessonPayment>
    suspend fun fetchPaymentsForStudent(teacherId: String, studentId: String): List<LessonPayment>
    suspend fun fetchPaymentForStudent(teacherId: String, studentId: String, year: Int, month: Int): LessonPayment?
    suspend fun upsertPayment(request: UpsertLessonPaymentRequest): LessonPayment
}

class SupabasePaymentRemoteDataSource(
    private val client: SupabaseClient = SupabaseClientProvider.client
) : PaymentRemoteDataSource {


    override suspend fun fetchTransactionsByMonth(teacherId: String, year: Int, month: Int): List<PaymentTransaction> {
        return client.postgrest["lesson_payment_transactions"]
            .select {
                filter {
                    eq("teacher_id", teacherId)
                    eq("year", year)
                    eq("month", month)
                }
                order("paid_at", order = Order.DESCENDING)
            }
            .decodeList<SupabasePaymentTransactionDto>()
            .map { it.toDomain() }
    }

    override suspend fun recordPayment(request: RecordLessonPaymentRequest): PaymentRecordResult {
        val response = client.postgrest.rpc("record_lesson_payment", request)
            .decodeSingle<RecordLessonPaymentRpcResponse>()
        return PaymentRecordResult(response.payment.toLessonPayment(), response.transaction.toDomain())
    }

    override suspend fun fetchMonthlyPayments(teacherId: String, year: Int, month: Int): List<LessonPayment> {
        return client.postgrest["lesson_payments"]
            .select {
                filter {
                    eq("teacher_id", teacherId)
                    eq("year", year)
                    eq("month", month)
                }
            }
            .decodeList<SupabaseLessonPaymentDto>()
            .map { it.toLessonPayment() }
    }

    override suspend fun fetchPaymentsForStudent(teacherId: String, studentId: String): List<LessonPayment> {
        return client.postgrest["lesson_payments"]
            .select {
                filter {
                    eq("teacher_id", teacherId)
                    eq("student_id", studentId)
                }
                order("year", order = Order.DESCENDING)
                order("month", order = Order.DESCENDING)
            }
            .decodeList<SupabaseLessonPaymentDto>()
            .map { it.toLessonPayment() }
    }

    override suspend fun fetchPaymentForStudent(
        teacherId: String,
        studentId: String,
        year: Int,
        month: Int
    ): LessonPayment? {
        return client.postgrest["lesson_payments"]
            .select {
                filter {
                    eq("teacher_id", teacherId)
                    eq("student_id", studentId)
                    eq("year", year)
                    eq("month", month)
                }
            }
            .decodeSingleOrNull<SupabaseLessonPaymentDto>()
            ?.toLessonPayment()
    }

    override suspend fun upsertPayment(request: UpsertLessonPaymentRequest): LessonPayment {
        return client.postgrest["lesson_payments"].upsert(request) {
            onConflict = "student_id,year,month"
            select()
        }.decodeSingle<SupabaseLessonPaymentDto>().toLessonPayment()
    }
}

class SupabasePaymentRepository(
    private val remoteDataSource: PaymentRemoteDataSource = SupabasePaymentRemoteDataSource(),
    private val teacherIdProvider: () -> String? = {
        SupabaseClientProvider.mockTeacherId
            ?: try { SupabaseClientProvider.client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }
    },
    private val sessionActiveChecker: (String) -> Boolean = { teacherId ->
        AccountSessionManager.isSessionActive(teacherId)
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val paymentDaoProvider: () -> PaymentDao? = {
        try {
            DatabaseProvider.getDatabase().paymentDao()
        } catch (e: Exception) {
            Log.e("SupabasePaymentRepo", "Failed to obtain PaymentDao: ${e.javaClass.simpleName}", e)
            null
        }
    },
    private val outboxDaoProvider: () -> OutboxDao? = {
        try {
            DatabaseProvider.getDatabase().outboxDao()
        } catch (e: Exception) {
            Log.e("SupabasePaymentRepo", "Failed to obtain OutboxDao: ${e.javaClass.simpleName}", e)
            null
        }
    },
    private val transactionRunner: suspend (suspend () -> Unit) -> Unit = { block ->
        DatabaseProvider.getDatabase().withTransaction { block() }
    },
    private val outboxScheduler: () -> Unit = {
        try { OutboxSyncScheduler.scheduleSync() } catch (e: Exception) {
            Log.w("SupabasePaymentRepo", "OutboxSyncScheduler.scheduleSync failed: ${e.javaClass.simpleName}")
        }
    }
) : PaymentRepository {

    private val _sessionPayments = MutableStateFlow<Pair<String?, List<LessonPayment>>>(null to emptyList())

    private fun resolveActiveTeacherId(): String? {
        val teacherId = teacherIdProvider()?.takeIf { it.isNotBlank() } ?: return null
        return if (sessionActiveChecker(teacherId)) teacherId else null
    }

    private fun isStillAuthorized(teacherId: String): Boolean =
        sessionActiveChecker(teacherId) && teacherIdProvider() == teacherId

    fun clearCache() {
        _sessionPayments.value = null to emptyList()
    }

    private fun paymentKey(p: LessonPayment): String = "${p.studentId}_${p.year}_${p.month}"

    private fun replaceScopedPaymentsInMemory(
        teacherId: String,
        fetched: List<LessonPayment>,
        predicateToReplace: (LessonPayment) -> Boolean
    ) {
        val (owner, current) = _sessionPayments.value
        val base = if (owner == teacherId) current.filterNot(predicateToReplace) else emptyList()
        val combined = (fetched + base).distinctBy(::paymentKey)
            .sortedWith(compareByDescending<LessonPayment> { it.year }.thenByDescending { it.month })
        _sessionPayments.value = teacherId to combined
    }

    private fun upsertPaymentInMemory(teacherId: String, payment: LessonPayment) {
        val (owner, current) = _sessionPayments.value
        val base = if (owner == teacherId) current else emptyList()
        val key = paymentKey(payment)
        _sessionPayments.value = teacherId to (listOf(payment) + base.filterNot { paymentKey(it) == key })
            .sortedWith(compareByDescending<LessonPayment> { it.year }.thenByDescending { it.month })
    }

    override fun getMonthlyPayments(year: Int, month: Int): Flow<List<LessonPayment>> = channelFlow {
        val teacherId = resolveActiveTeacherId()
        if (teacherId == null) {
            clearCache()
            send(emptyList())
            return@channelFlow
        }

        launch(ioDispatcher) {
            fetchMonthlyPaymentsResult(year, month)
        }

        val dao = paymentDaoProvider()
        if (dao != null) {
            dao.getPaymentsByMonth(teacherId, year, month)
                .map { entities ->
                    val current = resolveActiveTeacherId()
                    if (current == null || current != teacherId) emptyList()
                    else entities.map { it.toDomain() }
                }
                .collect { send(it) }
        } else {
            _sessionPayments
                .map { (owner, list) ->
                    val current = resolveActiveTeacherId()
                    if (current == null || owner != current) emptyList()
                    else list.filter { it.year == year && it.month == month }
                }
                .collect { send(it) }
        }
    }.flowOn(ioDispatcher)

    override suspend fun fetchMonthlyPaymentsResult(year: Int, month: Int): Result<List<LessonPayment>> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        try {
            val list = remoteDataSource.fetchMonthlyPayments(teacherId, year, month)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب المدفوعات."))
            }
            val pendingKeys = outboxDaoProvider()
                ?.getUnsyncedOperationsForTeacher(teacherId)
                ?.filter { it.entityType.equals("PAYMENT", ignoreCase = true) }
                ?.map { it.entityId }
                ?.toSet()
                ?: emptySet()

            val safeRemoteList = list.filterNot { paymentKey(it) in pendingKeys }
            if (safeRemoteList.isNotEmpty()) {
                paymentDaoProvider()?.upsertPayments(safeRemoteList.map { it.toEntity() })
            }
            replaceScopedPaymentsInMemory(teacherId, safeRemoteList) {
                it.year == year && it.month == month && paymentKey(it) !in pendingKeys
            }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (_sessionPayments.value.first != teacherId) {
                clearCache()
            }
            Log.e("SupabasePaymentRepo", "fetchMonthlyPaymentsResult failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    override suspend fun getMonthlyPaymentsList(year: Int, month: Int): List<LessonPayment> {
        return fetchMonthlyPaymentsResult(year, month).getOrElse {
            val teacherId = resolveActiveTeacherId() ?: return emptyList()
            withContext(ioDispatcher) {
                paymentDaoProvider()
                    ?.getPaymentsByMonthSync(teacherId, year, month)
                    ?.map { it.toDomain() }
                    ?: emptyList()
            }
        }
    }

    override fun observePaymentsByStudent(studentId: String): Flow<List<LessonPayment>> = channelFlow {
        val teacherId = resolveActiveTeacherId()
        if (teacherId == null) {
            clearCache()
            send(emptyList())
            return@channelFlow
        }

        launch(ioDispatcher) {
            fetchPaymentsForStudentHistoryResult(studentId)
        }

        val dao = paymentDaoProvider()
        if (dao != null) {
            dao.getPaymentsByStudent(teacherId, studentId)
                .map { entities ->
                    val current = resolveActiveTeacherId()
                    if (current == null || current != teacherId) emptyList()
                    else entities.map { it.toDomain() }
                }
                .collect { send(it) }
        } else {
            _sessionPayments
                .map { (owner, list) ->
                    val current = resolveActiveTeacherId()
                    if (current == null || owner != current) emptyList()
                    else list.filter { it.studentId == studentId }
                        .sortedWith(compareByDescending<LessonPayment> { it.year }.thenByDescending { it.month })
                }
                .collect { send(it) }
        }
    }.flowOn(ioDispatcher)

    override suspend fun fetchPaymentsForStudentHistoryResult(studentId: String): Result<List<LessonPayment>> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        try {
            val remoteList = remoteDataSource.fetchPaymentsForStudent(teacherId, studentId)
                .sortedWith(compareByDescending<LessonPayment> { it.year }.thenByDescending { it.month })
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب سجل المدفوعات."))
            }
            val pendingKeys = outboxDaoProvider()
                ?.getUnsyncedOperationsForTeacher(teacherId)
                ?.filter { it.entityType.equals("PAYMENT", ignoreCase = true) }
                ?.map { it.entityId }
                ?.toSet()
                ?: emptySet()

            val safeRemoteList = remoteList.filterNot { paymentKey(it) in pendingKeys }
            if (safeRemoteList.isNotEmpty()) {
                paymentDaoProvider()?.upsertPayments(safeRemoteList.map { it.toEntity() })
            }
            replaceScopedPaymentsInMemory(teacherId, safeRemoteList) {
                it.studentId == studentId && paymentKey(it) !in pendingKeys
            }
            Result.success(remoteList)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val cached = paymentDaoProvider()
                ?.getPaymentsByStudentSync(teacherId, studentId)
                ?.map { it.toDomain() }
                ?: emptyList()
            if (cached.isNotEmpty()) {
                Result.success(cached)
            } else {
                Log.e("SupabasePaymentRepo", "fetchPaymentsForStudentHistoryResult failed: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    override suspend fun getPaymentsForStudentHistory(studentId: String): List<LessonPayment> {
        return fetchPaymentsForStudentHistoryResult(studentId).getOrDefault(emptyList())
    }

    override suspend fun fetchPaymentForStudentResult(
        studentId: String,
        year: Int,
        month: Int
    ): Result<LessonPayment?> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        try {
            val payment = remoteDataSource.fetchPaymentForStudent(teacherId, studentId, year, month)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب حالة الدفع."))
            }
            if (payment != null) {
                val key = paymentKey(payment)
                val isPending = outboxDaoProvider()
                    ?.getUnsyncedOperationsForTeacher(teacherId)
                    ?.any { it.entityType.equals("PAYMENT", ignoreCase = true) && it.entityId == key }
                    ?: false
                if (!isPending) {
                    paymentDaoProvider()?.upsertSinglePayment(payment.toEntity())
                    upsertPaymentInMemory(teacherId, payment)
                }
            }
            Result.success(payment)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val cached = paymentDaoProvider()?.getPaymentSync(teacherId, studentId, year, month)?.toDomain()
            if (cached != null) {
                Result.success(cached)
            } else {
                Log.e("SupabasePaymentRepo", "fetchPaymentForStudentResult failed: ${e.message}", e)
                Result.failure(e)
            }
        }
    }


    override fun observeTransactionsByMonth(year: Int, month: Int): Flow<List<PaymentTransaction>> = channelFlow {
        val teacherId = resolveActiveTeacherId()
        if (teacherId == null) { send(emptyList()); return@channelFlow }
        launch(ioDispatcher) { fetchTransactionsByMonth(year, month) }
        val dao = paymentDaoProvider()
        if (dao != null) {
            dao.getTransactionsByMonth(teacherId, year, month)
                .map { list -> if (resolveActiveTeacherId() == teacherId) list.map { it.toDomain() } else emptyList() }
                .collect { send(it) }
        } else send(emptyList())
    }.flowOn(ioDispatcher)

    override fun observeTransactionsByStudent(studentId: String): Flow<List<PaymentTransaction>> = channelFlow {
        val teacherId = resolveActiveTeacherId()
        if (teacherId == null) { send(emptyList()); return@channelFlow }
        val dao = paymentDaoProvider()
        if (dao != null) {
            dao.getTransactionsByStudent(teacherId, studentId)
                .map { list -> if (resolveActiveTeacherId() == teacherId) list.map { it.toDomain() } else emptyList() }
                .collect { send(it) }
        } else send(emptyList())
    }.flowOn(ioDispatcher)

    override suspend fun fetchTransactionsByMonth(year: Int, month: Int): Result<List<PaymentTransaction>> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))
        try {
            val remote = remoteDataSource.fetchTransactionsByMonth(teacherId, year, month)
            if (!isStillAuthorized(teacherId)) return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب سجل التحصيل."))
            val pendingIds = outboxDaoProvider()?.getUnsyncedOperationsForTeacher(teacherId)
                ?.filter { it.entityType.equals("PAYMENT_TRANSACTION", true) }
                ?.map { it.entityId }?.toSet().orEmpty()
            val safeRemote = remote.filterNot { it.transactionId in pendingIds }
            paymentDaoProvider()?.let { dao -> safeRemote.forEach { dao.upsertTransaction(it.toEntity()) } }
            Result.success(remote)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val cached = paymentDaoProvider()?.getTransactionsByMonthSync(teacherId, year, month)?.map { it.toDomain() }.orEmpty()
            if (cached.isNotEmpty()) Result.success(cached) else Result.failure(e)
        }
    }

    override suspend fun updateMonthlyDue(studentId: String, year: Int, month: Int, dueAmount: Double): Result<LessonPayment> = withContext(ioDispatcher) {
        if (dueAmount < 0.0) return@withContext Result.failure(IllegalArgumentException("قيمة الاشتراك لا يمكن أن تكون سالبة."))
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول مجددًا."))
        val dao = paymentDaoProvider() ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية."))
        val outbox = outboxDaoProvider() ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))
        val old = dao.getPaymentSync(teacherId, studentId, year, month)?.toDomain()
        val oldPaid = old?.paidAmount ?: if (old?.isPaid == true) old.amount else 0.0
        if (oldPaid > dueAmount + 0.0001) return@withContext Result.failure(IllegalArgumentException("لا يمكن جعل قيمة الاشتراك أقل من المبلغ الذي تم تحصيله بالفعل."))
        val now = System.currentTimeMillis()
        val payment = (old ?: LessonPayment(studentId = studentId, teacherId = teacherId, year = year, month = month))
            .copy(amount = dueAmount, paidAmount = oldPaid, isPaid = dueAmount > 0 && oldPaid >= dueAmount - 0.0001, paidAt = if (dueAmount > 0 && oldPaid >= dueAmount - 0.0001) old?.paidAt else null, updatedAt = now)
        val request = UpsertLessonPaymentRequest(teacherId, studentId, year, month, dueAmount, payment.isPaid, payment.paidAt, payment.paidAmount)
        val entityId = "${studentId}_${year}_${month}"
        val opId = "PAYMENT_UPSERT_${teacherId}_${entityId}"
        val op = OutboxEntity(opId, "UPSERT", "PAYMENT", entityId, Json.encodeToString(request), now, "PENDING", teacherId = teacherId)
        transactionRunner { dao.upsertSinglePayment(payment.toEntity()); outbox.insertOperation(op) }
        upsertPaymentInMemory(teacherId, payment)
        outboxScheduler()
        try {
            val remote = remoteDataSource.upsertPayment(request)
            if (isStillAuthorized(teacherId)) {
                val latest = outbox.getOperationById(opId)
                if (latest?.createdAt == now) transactionRunner {
                    dao.upsertSinglePayment(remote.toEntity())
                    outbox.updateOperation(latest.copy(status = "SYNCED", lastError = null))
                }
                Result.success(if (latest?.createdAt == now) remote else payment)
            } else Result.success(payment)
        } catch (_: Exception) {
            Result.success(payment)
        }
    }

    override suspend fun recordPayment(
        studentId: String, year: Int, month: Int, dueAmount: Double, amount: Double,
        paymentMethod: String, note: String?
    ): Result<PaymentRecordResult> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول مجددًا."))
        if (year < 2020 || month !in 1..12 || dueAmount <= 0.0 || amount <= 0.0 ||
            paymentMethod !in setOf("cash", "bank_transfer", "mobile_wallet", "other")) {
            return@withContext Result.failure(IllegalArgumentException("راجع قيمة الاشتراك والدفعة وطريقة الدفع."))
        }
        val dao = paymentDaoProvider() ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية."))
        val outbox = outboxDaoProvider() ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))
        val cached = dao.getPaymentSync(teacherId, studentId, year, month)?.toDomain()
        val current = cached ?: fetchPaymentForStudentResult(studentId, year, month).getOrNull()
        val due = current?.amount?.takeIf { it > 0.0 } ?: dueAmount
        val paidBefore = current?.paidAmount ?: if (current?.isPaid == true) current.amount else 0.0
        val remaining = (due - paidBefore).coerceAtLeast(0.0)
        if (amount > remaining + 0.0001) return@withContext Result.failure(IllegalArgumentException("المبلغ أكبر من المتبقي المسجل."))
        val now = System.currentTimeMillis()
        val paidAt = OffsetDateTime.now().toString()
        val transactionId = java.util.UUID.randomUUID().toString()
        val request = RecordLessonPaymentRequest(transactionId, transactionId, teacherId, studentId, year, month, due, amount, paymentMethod, note?.trim()?.takeIf { it.isNotEmpty() })
        val updatedPaid = paidBefore + amount
        val updatedPayment = (current ?: LessonPayment(studentId = studentId, teacherId = teacherId, year = year, month = month, amount = due))
            .copy(amount = due, paidAmount = updatedPaid, isPaid = updatedPaid >= due - 0.0001, paidAt = if (updatedPaid >= due - 0.0001) paidAt else null, updatedAt = now)
        val localTransaction = PaymentTransaction(transactionId, teacherId, studentId, current?.paymentId, year, month, amount, paymentMethod, request.note, transactionId, paidAt, now)
        val outboxId = "PAYMENT_TRANSACTION_${teacherId}_${transactionId}"
        val outboxOp = OutboxEntity(outboxId, "INSERT", "PAYMENT_TRANSACTION", transactionId, Json.encodeToString(request), now, "PENDING", teacherId = teacherId)
        transactionRunner {
            dao.upsertSinglePayment(updatedPayment.toEntity())
            dao.insertTransaction(localTransaction.toEntity())
            outbox.insertOperation(outboxOp)
        }
        upsertPaymentInMemory(teacherId, updatedPayment)
        outboxScheduler()
        try {
            val remote = remoteDataSource.recordPayment(request)
            if (!isStillAuthorized(teacherId)) return@withContext Result.success(PaymentRecordResult(updatedPayment, localTransaction))
            val latest = outbox.getOperationById(outboxId)
            if (latest?.createdAt == now) transactionRunner {
                dao.upsertSinglePayment(remote.payment.toEntity())
                dao.upsertTransaction(remote.transaction.toEntity())
                outbox.updateOperation(latest.copy(status = "SYNCED", lastError = null))
            }
            Result.success(if (latest?.createdAt == now) remote else PaymentRecordResult(updatedPayment, localTransaction))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabasePaymentRepo", "recordPayment remains in Outbox for retry: ${e.message}")
            Result.success(PaymentRecordResult(updatedPayment, localTransaction))
        }
    }

    override suspend fun getPaymentForStudent(studentId: String, year: Int, month: Int): LessonPayment? {
        return fetchPaymentForStudentResult(studentId, year, month).getOrNull()
    }

    override suspend fun setPaymentStatus(
        studentId: String,
        year: Int,
        month: Int,
        isPaid: Boolean,
        amount: Double
    ): Result<LessonPayment> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول مجددًا."))

        val paidAtIso = if (isPaid) OffsetDateTime.now().toString() else null
        val upsertDto = UpsertLessonPaymentRequest(
            teacherId = teacherId,
            studentId = studentId,
            year = year,
            month = month,
            amount = amount,
            isPaid = isPaid,
            paidAt = paidAtIso
        )
        val localPayment = LessonPayment(
            paymentId = "${studentId}_${year}_${month}",
            studentId = studentId,
            teacherId = teacherId,
            year = year,
            month = month,
            amount = amount,
            isPaid = isPaid,
            paidAt = paidAtIso
        )

        val paymentDao = paymentDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية لحفظ الدفعة."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val nowMillis = System.currentTimeMillis()
        val entityId = "${studentId}_${year}_${month}"
        val outboxId = "PAYMENT_UPSERT_${teacherId}_${entityId}"
        val outboxOp = OutboxEntity(
            id = outboxId,
            operationType = "UPSERT",
            entityType = "PAYMENT",
            entityId = entityId,
            payload = Json.encodeToString(upsertDto),
            createdAt = nowMillis,
            status = "PENDING",
            teacherId = teacherId
        )

        // Atomic local commit: PaymentEntity + OutboxEntity BEFORE any network call
        transactionRunner {
            paymentDao.upsertSinglePayment(localPayment.toEntity())
            outboxDao.insertOperation(outboxOp)
        }
        upsertPaymentInMemory(teacherId, localPayment)
        outboxScheduler()

        try {
            val payment = remoteDataSource.upsertPayment(upsertDto)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء حفظ حالة الدفع."))
            }
            // Guard against older in-flight request overwriting a newer mutation
            val latestOutbox = outboxDao.getOperationById(outboxId)
            if (latestOutbox == null || latestOutbox.createdAt == nowMillis) {
                transactionRunner {
                    paymentDao.upsertSinglePayment(payment.toEntity())
                    if (latestOutbox != null) {
                        outboxDao.updateOperation(latestOutbox.copy(status = "SYNCED", lastError = null))
                    }
                }
                upsertPaymentInMemory(teacherId, payment)
                Result.success(payment)
            } else {
                // A newer mutation was committed while this request was in flight; keep newer local state
                Result.success(localPayment)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabasePaymentRepo", "setPaymentStatus remote failed, Outbox remains PENDING: ${e.message}")
            Result.success(localPayment)
        }
    }

    override suspend fun togglePaymentStatus(
        studentId: String,
        year: Int,
        month: Int,
        amount: Double
    ): Result<LessonPayment> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول مجددًا."))
        val currentResult = fetchPaymentForStudentResult(studentId, year, month)
        val currentPayment = if (currentResult.isSuccess) {
            currentResult.getOrNull()
        } else {
            val dao = paymentDaoProvider()
                ?: return@withContext Result.failure(currentResult.exceptionOrNull() ?: Exception("تعذر التحقق من حالة الدفع."))
            dao.getPaymentSync(teacherId, studentId, year, month)?.toDomain()
        }
        val newStatus = !(currentPayment?.isPaid ?: false)
        val currentAmount = if (amount > 0) amount else (currentPayment?.amount ?: 0.0)
        setPaymentStatus(studentId, year, month, newStatus, currentAmount)
    }
}
