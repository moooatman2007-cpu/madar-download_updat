package com.example.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.example.core.model.ApplyGradeFeeResult
import com.example.core.model.ApplyGradeMonthlyFeeToPeriodRpcRequest
import com.example.core.model.EnsureDuesResult
import com.example.core.model.EnsureTeacherMonthlyDuesRpcRequest
import com.example.core.model.GradeMonthlyFee
import com.example.core.model.GradeMonthlyFeeSyncStatus
import com.example.core.model.LessonPayment
import com.example.core.model.PaymentRecordResult
import com.example.core.model.PaymentTransaction
import com.example.core.model.RecordLessonPaymentRequest
import com.example.core.model.RecordLessonPaymentRpcResponse
import com.example.core.model.SetGradeMonthlyFeeRpcRequest
import com.example.core.model.SupabaseGradeMonthlyFeeDto
import com.example.core.model.SupabasePaymentTransactionDto
import com.example.core.model.SupabaseLessonPaymentDto
import com.example.core.model.UpsertLessonPaymentRequest
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.local.DatabaseProvider
import com.example.data.local.dao.GradeMonthlyFeeDao
import com.example.data.local.dao.OutboxDao
import com.example.data.local.dao.PaymentDao
import com.example.data.local.dao.StudentDao
import com.example.data.local.entity.OutboxEntity
import com.example.data.local.mapper.toDomain
import com.example.data.local.mapper.toEntity
import com.example.data.sync.OutboxSyncScheduler
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.OffsetDateTime

interface PaymentRemoteDataSource {
    suspend fun fetchTransactionsByMonth(teacherId: String, year: Int, month: Int): List<PaymentTransaction> = emptyList()
    suspend fun recordPayment(request: RecordLessonPaymentRequest): PaymentRecordResult = throw UnsupportedOperationException("تسجيل الدفعات غير مدعوم في مصدر البيانات الحالي.")
    suspend fun fetchMonthlyPayments(teacherId: String, year: Int, month: Int): List<LessonPayment>
    suspend fun fetchAllPaymentsForTeacher(teacherId: String): List<LessonPayment> = emptyList()
    suspend fun fetchPaymentsForStudent(teacherId: String, studentId: String): List<LessonPayment>
    suspend fun fetchPaymentForStudent(teacherId: String, studentId: String, year: Int, month: Int): LessonPayment?
    suspend fun upsertPayment(request: UpsertLessonPaymentRequest): LessonPayment
    suspend fun fetchGradeMonthlyFees(teacherId: String): List<GradeMonthlyFee> = emptyList()
    suspend fun setGradeMonthlyFee(teacherId: String, gradeId: String, monthlyFee: Double): GradeMonthlyFee? = null
    suspend fun applyGradeMonthlyFeeToPeriod(
        teacherId: String,
        gradeId: String,
        year: Int,
        month: Int,
        monthlyFee: Double
    ): ApplyGradeFeeResult = ApplyGradeFeeResult(year, month, 0, 0, 0, false)
    suspend fun ensureTeacherMonthlyPaymentDues(teacherId: String, year: Int, month: Int): Int = 0
}

class SupabasePaymentRemoteDataSource(
    private val client: SupabaseClient = SupabaseClientProvider.client
) : PaymentRemoteDataSource {

    private val jsonLenient = Json { ignoreUnknownKeys = true }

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
        val parameters = paymentJson.encodeToJsonElement(RecordLessonPaymentRequest.serializer(), request).jsonObject
        val response = client.postgrest.rpc("record_lesson_payment", parameters)
        return parseRecordLessonPaymentResponse(response.data)
    }

    internal companion object {
        val paymentJson: Json = Json { ignoreUnknownKeys = true }

        fun parseRecordLessonPaymentResponse(rawJson: String): PaymentRecordResult {
            val decoded = paymentJson.decodeFromString<RecordLessonPaymentRpcResponse>(rawJson)
            return PaymentRecordResult(decoded.payment.toLessonPayment(), decoded.transaction.toDomain())
        }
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

    override suspend fun fetchAllPaymentsForTeacher(teacherId: String): List<LessonPayment> {
        return client.postgrest["lesson_payments"]
            .select {
                filter {
                    eq("teacher_id", teacherId)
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

    // grade_monthly_fees is READ-ONLY via RLS SELECT; mutations always go through set_grade_monthly_fee RPC.
    override suspend fun fetchGradeMonthlyFees(teacherId: String): List<GradeMonthlyFee> {
        return client.postgrest["grade_monthly_fees"]
            .select {
                filter {
                    eq("teacher_id", teacherId)
                }
            }
            .decodeList<SupabaseGradeMonthlyFeeDto>()
            .map { it.toDomain() }
    }

    override suspend fun setGradeMonthlyFee(teacherId: String, gradeId: String, monthlyFee: Double): GradeMonthlyFee? {
        val parameters = Json.encodeToJsonElement(
            SetGradeMonthlyFeeRpcRequest.serializer(),
            SetGradeMonthlyFeeRpcRequest(teacherId = teacherId, gradeId = gradeId, monthlyFee = monthlyFee)
        ).jsonObject
        val response = client.postgrest.rpc("set_grade_monthly_fee", parameters)
        val raw = response.data.trim()
        val decoded = runCatching {
            when {
                raw.startsWith("[") -> jsonLenient.decodeFromString<List<SupabaseGradeMonthlyFeeDto>>(raw).firstOrNull()
                raw.startsWith("{") -> jsonLenient.decodeFromString<SupabaseGradeMonthlyFeeDto>(raw)
                else -> null
            }
        }.getOrNull()
        return decoded?.toDomain()?.copy(syncStatus = GradeMonthlyFeeSyncStatus.SYNCED, lastError = null)
            ?: fetchGradeMonthlyFees(teacherId).firstOrNull { it.gradeId == gradeId }
            ?: GradeMonthlyFee(
                teacherId = teacherId,
                gradeId = gradeId,
                monthlyFee = monthlyFee,
                syncStatus = GradeMonthlyFeeSyncStatus.SYNCED
            )
    }

    override suspend fun applyGradeMonthlyFeeToPeriod(
        teacherId: String,
        gradeId: String,
        year: Int,
        month: Int,
        monthlyFee: Double
    ): ApplyGradeFeeResult {
        val request = ApplyGradeMonthlyFeeToPeriodRpcRequest(teacherId, gradeId, year, month, monthlyFee)
        val parameters = Json.encodeToJsonElement(ApplyGradeMonthlyFeeToPeriodRpcRequest.serializer(), request).jsonObject
        val response = client.postgrest.rpc("apply_grade_monthly_fee_to_period", parameters)
        val raw = response.data.trim()
        val counts = runCatching {
            val obj = jsonLenient.parseToJsonElement(raw).jsonObject
            Triple(
                (obj["created_count"] as? JsonPrimitive)?.intOrNull ?: (obj["created"] as? JsonPrimitive)?.intOrNull ?: 0,
                (obj["updated_count"] as? JsonPrimitive)?.intOrNull ?: (obj["updated"] as? JsonPrimitive)?.intOrNull ?: 0,
                (obj["retained_count"] as? JsonPrimitive)?.intOrNull ?: (obj["retained"] as? JsonPrimitive)?.intOrNull ?: 0
            )
        }.getOrDefault(Triple(0, 0, 0))
        return ApplyGradeFeeResult(year, month, counts.first, counts.second, counts.third, true)
    }

    override suspend fun ensureTeacherMonthlyPaymentDues(teacherId: String, year: Int, month: Int): Int {
        val parameters = Json.encodeToJsonElement(
            EnsureTeacherMonthlyDuesRpcRequest.serializer(),
            EnsureTeacherMonthlyDuesRpcRequest(teacherId = teacherId, year = year, month = month)
        ).jsonObject
        val response = client.postgrest.rpc("ensure_teacher_monthly_payment_dues", parameters)
        return parseEnsureDuesCount(response.data)
    }

    private fun parseEnsureDuesCount(rawData: String): Int {
        val trimmed = rawData.trim()
        if (trimmed.isEmpty() || trimmed == "null") return 0
        trimmed.toIntOrNull()?.let { return it }
        return runCatching {
            when (val element = jsonLenient.parseToJsonElement(trimmed)) {
                is JsonPrimitive -> element.intOrNull ?: 0
                is JsonObject -> listOf("created_count", "inserted_count", "count", "created")
                    .firstNotNullOfOrNull { key -> (element[key] as? JsonPrimitive)?.intOrNull } ?: 0
                is JsonArray -> element.size
                else -> 0
            }
        }.getOrDefault(0)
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
    },
    private val gradeMonthlyFeeDaoProvider: () -> GradeMonthlyFeeDao? = {
        try {
            DatabaseProvider.getDatabase().gradeMonthlyFeeDao()
        } catch (e: Exception) {
            Log.e("SupabasePaymentRepo", "Failed to obtain GradeMonthlyFeeDao: ${e.javaClass.simpleName}", e)
            null
        }
    },
    private val studentDaoProvider: () -> StudentDao? = {
        try {
            DatabaseProvider.getDatabase().studentDao()
        } catch (e: Exception) {
            Log.e("SupabasePaymentRepo", "Failed to obtain StudentDao: ${e.javaClass.simpleName}", e)
            null
        }
    }
) : PaymentRepository {

    private val _sessionPayments = MutableStateFlow<Pair<String?, List<LessonPayment>>>(null to emptyList())
    private val _sessionGradeFees = MutableStateFlow<Pair<String?, List<GradeMonthlyFee>>>(null to emptyList())
    private val paymentWriteMutex = Mutex()
    private val gradeFeeWriteMutex = Mutex()

    private fun resolveActiveTeacherId(): String? {
        val teacherId = teacherIdProvider()?.takeIf { it.isNotBlank() } ?: return null
        return if (sessionActiveChecker(teacherId)) teacherId else null
    }

    private fun isStillAuthorized(teacherId: String): Boolean =
        sessionActiveChecker(teacherId) && teacherIdProvider() == teacherId

    fun clearCache() {
        _sessionPayments.value = null to emptyList()
        _sessionGradeFees.value = null to emptyList()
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

    private fun upsertGradeFeeInMemory(teacherId: String, fee: GradeMonthlyFee) {
        val (owner, current) = _sessionGradeFees.value
        val base = if (owner == teacherId) current else emptyList()
        _sessionGradeFees.value = teacherId to (listOf(fee) + base.filterNot { it.gradeId == fee.gradeId })
    }

    private fun replaceGradeFeesInMemory(
        teacherId: String,
        fetched: List<GradeMonthlyFee>,
        pendingGradeIds: Set<String>
    ) {
        val (owner, current) = _sessionGradeFees.value
        val pendingBase = if (owner == teacherId) current.filter { it.gradeId in pendingGradeIds } else emptyList()
        val safeRemote = fetched.filterNot { it.gradeId in pendingGradeIds }
        _sessionGradeFees.value = teacherId to (pendingBase + safeRemote).distinctBy { it.gradeId }
    }


    private suspend fun pendingMonthlyPaymentKeys(teacherId: String): Set<String> {
        val operations = outboxDaoProvider()?.getUnsyncedOperationsForTeacher(teacherId).orEmpty()
        val hasGradeFeeApply = operations.any { it.entityType.equals("GRADE_FEE_APPLY", ignoreCase = true) }
        val students = if (hasGradeFeeApply) {
            runCatching { studentDaoProvider()?.getAllStudentsSync(teacherId).orEmpty() }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        return buildSet {
            operations.forEach { operation ->
                when (operation.entityType.uppercase()) {
                    "PAYMENT" -> add(operation.entityId)
                    "PAYMENT_TRANSACTION" -> runCatching {
                        SupabasePaymentRemoteDataSource.paymentJson.decodeFromString<RecordLessonPaymentRequest>(operation.payload)
                    }.getOrNull()?.let { request ->
                        add("${request.studentId}_${request.year}_${request.month}")
                    }
                    "GRADE_FEE_APPLY" -> runCatching {
                        SupabasePaymentRemoteDataSource.paymentJson.decodeFromString<ApplyGradeMonthlyFeeToPeriodRpcRequest>(operation.payload)
                    }.getOrNull()?.let { req ->
                        students.filter { it.gradeId == req.gradeId && it.deletedAt == null }
                            .forEach { st -> add("${st.studentId}_${req.year}_${req.month}") }
                    }
                }
            }
        }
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
            val pendingKeys = pendingMonthlyPaymentKeys(teacherId)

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

    override fun observeAllPaymentsForTeacher(): Flow<List<LessonPayment>> = channelFlow {
        val teacherId = resolveActiveTeacherId()
        if (teacherId == null) {
            clearCache()
            send(emptyList())
            return@channelFlow
        }

        launch(ioDispatcher) {
            fetchAllPaymentsForTeacherResult(teacherId)
        }

        val dao = paymentDaoProvider()
        if (dao != null) {
            dao.observeAllPaymentsByTeacher(teacherId)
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
                    else list
                }
                .collect { send(it) }
        }
    }.flowOn(ioDispatcher)

    private suspend fun fetchAllPaymentsForTeacherResult(teacherId: String) {
        try {
            val remote = remoteDataSource.fetchAllPaymentsForTeacher(teacherId)
            if (!isStillAuthorized(teacherId) || remote.isEmpty()) return
            val pendingKeys = pendingMonthlyPaymentKeys(teacherId)
            val safeRemote = remote.filterNot { paymentKey(it) in pendingKeys }
            if (safeRemote.isNotEmpty()) {
                paymentDaoProvider()?.upsertPayments(safeRemote.map { it.toEntity() })
            }
            replaceScopedPaymentsInMemory(teacherId, safeRemote) { paymentKey(it) !in pendingKeys }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    override fun observeGradeMonthlyFees(): Flow<List<GradeMonthlyFee>> = channelFlow {
        val teacherId = resolveActiveTeacherId()
        if (teacherId == null) {
            clearCache()
            send(emptyList())
            return@channelFlow
        }

        launch(ioDispatcher) {
            fetchGradeMonthlyFeesResult()
        }

        val dao = gradeMonthlyFeeDaoProvider()
        if (dao != null) {
            dao.observeFeesByTeacher(teacherId)
                .map { entities ->
                    val current = resolveActiveTeacherId()
                    if (current == null || current != teacherId) emptyList()
                    else entities.map { it.toDomain() }
                }
                .collect { send(it) }
        } else {
            _sessionGradeFees
                .map { (owner, list) ->
                    val current = resolveActiveTeacherId()
                    if (current == null || owner != current) emptyList()
                    else list
                }
                .collect { send(it) }
        }
    }.flowOn(ioDispatcher)

    override suspend fun fetchGradeMonthlyFeesResult(): Result<List<GradeMonthlyFee>> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        try {
            val remoteFees = remoteDataSource.fetchGradeMonthlyFees(teacherId)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب اشتراكات الصفوف."))
            }
            val pendingGradeIds = outboxDaoProvider()?.getUnsyncedOperationsForTeacher(teacherId)
                ?.filter { it.entityType.equals("GRADE_MONTHLY_FEE", ignoreCase = true) }
                ?.map { it.entityId }
                ?.toSet()
                .orEmpty()

            val safeRemote = remoteFees
                .filterNot { it.gradeId in pendingGradeIds }
                .map { it.copy(teacherId = teacherId, syncStatus = GradeMonthlyFeeSyncStatus.SYNCED, lastError = null) }

            val dao = gradeMonthlyFeeDaoProvider()
            if (dao != null) {
                if (safeRemote.isNotEmpty()) {
                    dao.upsertFees(safeRemote.map { it.toEntity() })
                }
                replaceGradeFeesInMemory(teacherId, safeRemote, pendingGradeIds)
                val merged = dao.getFeesByTeacherSync(teacherId).map { it.toDomain() }
                Result.success(merged)
            } else {
                replaceGradeFeesInMemory(teacherId, safeRemote, pendingGradeIds)
                Result.success(_sessionGradeFees.value.second)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val cached = gradeMonthlyFeeDaoProvider()?.getFeesByTeacherSync(teacherId)?.map { it.toDomain() }.orEmpty()
            if (cached.isNotEmpty()) {
                Result.success(cached)
            } else {
                Log.w("SupabasePaymentRepo", "fetchGradeMonthlyFeesResult failed: ${e.message}")
                Result.failure(e)
            }
        }
    }

    override suspend fun saveGradeMonthlyFee(gradeId: String, monthlyFee: Double): Result<GradeMonthlyFee> =
        withContext(ioDispatcher) {
            gradeFeeWriteMutex.withLock {
                if (gradeId.isBlank()) {
                    return@withLock Result.failure(IllegalArgumentException("يرجى اختيار الصف الدراسي."))
                }
                if (!monthlyFee.isFinite() || monthlyFee < 0.0 || monthlyFee > 9_999_999_999.99) {
                    return@withLock Result.failure(IllegalArgumentException("قيمة الاشتراك الشهري غير صالحة."))
                }
                val teacherId = resolveActiveTeacherId()
                    ?: return@withLock Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول مجددًا."))
                val dao = gradeMonthlyFeeDaoProvider()
                val outbox = outboxDaoProvider()
                val now = System.currentTimeMillis()
                val existing = dao?.getFeeSync(teacherId, gradeId)
                val pendingFee = GradeMonthlyFee(
                    teacherId = teacherId,
                    gradeId = gradeId,
                    organizationId = existing?.organizationId,
                    monthlyFee = monthlyFee,
                    syncStatus = GradeMonthlyFeeSyncStatus.PENDING,
                    lastError = null,
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now
                )
                val opId = "GRADE_FEE_SET_${teacherId}_${gradeId}"
                val rpcPayload = SetGradeMonthlyFeeRpcRequest(
                    teacherId = teacherId,
                    gradeId = gradeId,
                    monthlyFee = monthlyFee
                )
                val outboxOp = OutboxEntity(
                    id = opId,
                    operationType = "SET_FEE",
                    entityType = "GRADE_MONTHLY_FEE",
                    entityId = gradeId,
                    payload = Json.encodeToString(rpcPayload),
                    createdAt = now,
                    status = "PENDING",
                    teacherId = teacherId
                )

                if (dao != null && outbox != null) {
                    transactionRunner {
                        dao.upsertFee(pendingFee.toEntity())
                        outbox.insertOperation(outboxOp)
                    }
                } else {
                    dao?.upsertFee(pendingFee.toEntity())
                    outbox?.insertOperation(outboxOp)
                }
                upsertGradeFeeInMemory(teacherId, pendingFee)
                outboxScheduler()

                val hasPendingParentGrade = outbox?.getUnsyncedOperationsForTeacher(teacherId)
                    ?.any { it.entityType.equals("GRADE", ignoreCase = true) && it.entityId == gradeId }
                    ?: false
                if (hasPendingParentGrade) {
                    return@withLock Result.success(pendingFee)
                }

                try {
                    val remoteFee = (remoteDataSource.setGradeMonthlyFee(teacherId, gradeId, monthlyFee)
                        ?: pendingFee.copy(syncStatus = GradeMonthlyFeeSyncStatus.SYNCED))
                        .copy(
                            teacherId = teacherId,
                            syncStatus = GradeMonthlyFeeSyncStatus.SYNCED,
                            lastError = null
                        )
                    if (!isStillAuthorized(teacherId)) {
                        return@withLock Result.success(pendingFee)
                    }
                    val latest = outbox?.getOperationById(opId)
                    if (latest == null || latest.createdAt == now) {
                        if (dao != null && outbox != null && latest != null) {
                            transactionRunner {
                                dao.upsertFee(remoteFee.toEntity())
                                outbox.updateOperation(latest.copy(status = "SYNCED", lastError = null))
                            }
                        } else {
                            dao?.upsertFee(remoteFee.toEntity())
                        }
                        upsertGradeFeeInMemory(teacherId, remoteFee)
                        Result.success(remoteFee)
                    } else {
                        Result.success(pendingFee)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val isPermanent = e is SecurityException || e is IllegalArgumentException
                    val message = e.message?.take(500) ?: e.javaClass.simpleName
                    if (isPermanent) {
                        val failedFee = pendingFee.copy(
                            syncStatus = GradeMonthlyFeeSyncStatus.FAILED,
                            lastError = message,
                            updatedAt = System.currentTimeMillis()
                        )
                        val latest = outbox?.getOperationById(opId)
                        if (latest?.createdAt == now) {
                            outbox.updateOperation(latest.copy(status = "FAILED", lastError = message))
                        }
                        dao?.upsertFee(failedFee.toEntity())
                        upsertGradeFeeInMemory(teacherId, failedFee)
                        Result.failure(e)
                    } else {
                        Log.w("SupabasePaymentRepo", "saveGradeMonthlyFee remains queued in Outbox: ${e.message}")
                        Result.success(pendingFee)
                    }
                }
            }
        }

    override suspend fun retryGradeMonthlyFeeSync(gradeId: String): Result<GradeMonthlyFee> =
        withContext(ioDispatcher) {
            val teacherId = resolveActiveTeacherId()
                ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول مجددًا."))
            val cached = gradeMonthlyFeeDaoProvider()?.getFeeSync(teacherId, gradeId)?.toDomain()
                ?: _sessionGradeFees.value.takeIf { it.first == teacherId }?.second?.firstOrNull { it.gradeId == gradeId }
                ?: return@withContext Result.failure(IllegalStateException("لا توجد قيمة محفوظة محليًا لهذا الصف."))
            saveGradeMonthlyFee(gradeId = gradeId, monthlyFee = cached.monthlyFee)
        }

    override suspend fun applyGradeMonthlyFeeToPeriod(
        gradeId: String,
        year: Int,
        month: Int,
        monthlyFee: Double
    ): Result<ApplyGradeFeeResult> = withContext(ioDispatcher) {
        if (gradeId.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("يرجى اختيار الصف الدراسي."))
        }
        if (year < 2020 || month !in 1..12) {
            return@withContext Result.failure(IllegalArgumentException("الفترة الشهرية غير صالحة."))
        }
        if (!monthlyFee.isFinite() || monthlyFee < 0.0 || monthlyFee > 9_999_999_999.99) {
            return@withContext Result.failure(IllegalArgumentException("قيمة الاشتراك الشهري غير صالحة."))
        }
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول مجددًا."))

        val studentDao = studentDaoProvider()
        val paymentDao = paymentDaoProvider()
        val outbox = outboxDaoProvider()
        val gradeStudents = studentDao?.getAllStudentsSync(teacherId)
            ?.filter { it.gradeId == gradeId && it.deletedAt == null }
            .orEmpty()
        val existingPaymentsByStudent = paymentDao?.getPaymentsByMonthSync(teacherId, year, month)
            ?.associate { it.studentId to it.toDomain() }
            .orEmpty()

        for (st in gradeStudents) {
            val existing = existingPaymentsByStudent[st.studentId]
            val paid = existing?.paidAmount ?: if (existing?.isPaid == true) existing.amount else 0.0
            if (paid > monthlyFee + 0.0001) {
                return@withContext Result.failure(
                    IllegalArgumentException("لا يمكن جعل اشتراك الصف أقل من مبلغ تم تحصيله بالفعل من الطالب ${st.fullName}.")
                )
            }
        }

        val feeResult = saveGradeMonthlyFee(gradeId, monthlyFee)
        if (feeResult.isFailure) {
            return@withContext Result.failure(feeResult.exceptionOrNull()!!)
        }
        val savedFee = feeResult.getOrThrow()

        val now = System.currentTimeMillis()
        val applyOpId = "GRADE_FEE_APPLY_${teacherId}_${gradeId}_${year}_${month}"
        val applyPayload = ApplyGradeMonthlyFeeToPeriodRpcRequest(
            teacherId = teacherId,
            gradeId = gradeId,
            year = year,
            month = month,
            monthlyFee = monthlyFee
        )
        val applyOutboxOp = OutboxEntity(
            id = applyOpId,
            operationType = "APPLY_TO_PERIOD",
            entityType = "GRADE_FEE_APPLY",
            entityId = "${gradeId}_${year}_${month}",
            payload = Json.encodeToString(applyPayload),
            createdAt = now,
            status = "PENDING",
            teacherId = teacherId
        )
        outbox?.insertOperation(applyOutboxOp)
        outboxScheduler()

        val unsyncedOps = outbox?.getUnsyncedOperationsForTeacher(teacherId).orEmpty()
        val hasBlockingDependencies = savedFee.syncStatus != GradeMonthlyFeeSyncStatus.SYNCED ||
            unsyncedOps.any { op ->
                op.id != applyOpId && op.entityType.uppercase() in setOf(
                    "GRADE", "GRADE_MONTHLY_FEE", "GROUP", "STUDENT", "PAYMENT", "PAYMENT_TRANSACTION"
                )
            }

        if (hasBlockingDependencies) {
            val localCounts = updateLocalCachedPaymentsForPendingGradeFee(
                teacherId = teacherId,
                year = year,
                month = month,
                monthlyFee = monthlyFee,
                gradeStudents = gradeStudents,
                existingPaymentsByStudent = existingPaymentsByStudent,
                paymentDao = paymentDao,
                now = now
            )
            return@withContext Result.success(
                ApplyGradeFeeResult(
                    year = year,
                    month = month,
                    createdCount = localCounts.first,
                    updatedCount = localCounts.second,
                    retainedCount = localCounts.third,
                    isSyncedFromCloud = false
                )
            )
        }

        try {
            val result = remoteDataSource.applyGradeMonthlyFeeToPeriod(teacherId, gradeId, year, month, monthlyFee)
            if (!isStillAuthorized(teacherId)) {
                return@withContext Result.success(ApplyGradeFeeResult(year, month, 0, 0, 0, false))
            }
            val latest = outbox?.getOperationById(applyOpId)
            if (latest != null && latest.createdAt == now) {
                outbox.updateOperation(latest.copy(status = "SYNCED", lastError = null))
            }
            fetchMonthlyPaymentsResult(year, month)
            Result.success(result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = e.message?.lowercase().orEmpty()
            val isPermanent = e is SecurityException ||
                e is IllegalArgumentException ||
                msg.contains("paid_amount") ||
                msg.contains("أقل من") ||
                msg.contains("cannot reduce") ||
                msg.contains("p0001") ||
                msg.contains("42501")
            if (isPermanent) {
                val latest = outbox?.getOperationById(applyOpId)
                if (latest?.createdAt == now) {
                    outbox.updateOperation(latest.copy(status = "FAILED", lastError = e.message?.take(500)))
                }
                Result.failure(e)
            } else {
                Log.w("SupabasePaymentRepo", "applyGradeMonthlyFeeToPeriod deferred/offline: ${e.message}")
                val localCounts = updateLocalCachedPaymentsForPendingGradeFee(
                    teacherId = teacherId,
                    year = year,
                    month = month,
                    monthlyFee = monthlyFee,
                    gradeStudents = gradeStudents,
                    existingPaymentsByStudent = existingPaymentsByStudent,
                    paymentDao = paymentDao,
                    now = now
                )
                Result.success(
                    ApplyGradeFeeResult(
                        year = year,
                        month = month,
                        createdCount = localCounts.first,
                        updatedCount = localCounts.second,
                        retainedCount = localCounts.third,
                        isSyncedFromCloud = false
                    )
                )
            }
        }
    }

    private suspend fun updateLocalCachedPaymentsForPendingGradeFee(
        teacherId: String,
        year: Int,
        month: Int,
        monthlyFee: Double,
        gradeStudents: List<com.example.data.local.entity.StudentEntity>,
        existingPaymentsByStudent: Map<String, LessonPayment>,
        paymentDao: PaymentDao?,
        now: Long
    ): Triple<Int, Int, Int> {
        if (paymentDao == null || gradeStudents.isEmpty()) return Triple(0, 0, 0)
        var created = 0
        var updated = 0
        var retained = 0
        val toCache = mutableListOf<LessonPayment>()
        for (st in gradeStudents) {
            val existing = existingPaymentsByStudent[st.studentId]
            if (existing == null) {
                if (monthlyFee > 0.0) {
                    val createdPayment = LessonPayment(
                        paymentId = "local_${st.studentId}_${year}_${month}",
                        studentId = st.studentId,
                        teacherId = teacherId,
                        year = year,
                        month = month,
                        amount = monthlyFee,
                        paidAmount = 0.0,
                        isPaid = false,
                        paidAt = null,
                        createdAt = now,
                        updatedAt = now
                    )
                    toCache += createdPayment
                    upsertPaymentInMemory(teacherId, createdPayment)
                    created++
                }
            } else {
                val paid = existing.paidAmount
                val isPaid = monthlyFee > 0.0 && paid >= monthlyFee - 0.0001
                val changed = kotlin.math.abs(existing.amount - monthlyFee) > 0.0001 || existing.isPaid != isPaid
                val updatedPayment = existing.copy(
                    amount = monthlyFee,
                    isPaid = isPaid,
                    paidAt = if (isPaid) existing.paidAt else null,
                    updatedAt = now
                )
                toCache += updatedPayment
                upsertPaymentInMemory(teacherId, updatedPayment)
                if (changed) updated++ else retained++
            }
        }
        if (toCache.isNotEmpty()) {
            paymentDao.upsertPayments(toCache.map { it.toEntity() })
        }
        return Triple(created, updated, retained)
    }

    override suspend fun ensureMonthlyDues(year: Int, month: Int): Result<EnsureDuesResult> =
        withContext(ioDispatcher) {
            val teacherId = resolveActiveTeacherId()
                ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

            val unsyncedOps = outboxDaoProvider()?.getUnsyncedOperationsForTeacher(teacherId).orEmpty()
            val hasBlockingOutbox = unsyncedOps.any { op ->
                val type = op.entityType.uppercase()
                type == "GRADE" || type == "GRADE_MONTHLY_FEE" || type == "STUDENT"
            }
            if (hasBlockingOutbox) {
                return@withContext Result.success(
                    EnsureDuesResult(year = year, month = month, createdCount = 0, isSyncedFromCloud = false)
                )
            }

            try {
                val created = remoteDataSource.ensureTeacherMonthlyPaymentDues(teacherId, year, month)
                if (!isStillAuthorized(teacherId)) {
                    clearCache()
                    return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء تجهيز المستحقات."))
                }
                fetchMonthlyPaymentsResult(year, month)
                Result.success(
                    EnsureDuesResult(year = year, month = month, createdCount = created, isSyncedFromCloud = true)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("SupabasePaymentRepo", "ensureMonthlyDues deferred (offline/retryable): ${e.message}")
                Result.success(
                    EnsureDuesResult(year = year, month = month, createdCount = 0, isSyncedFromCloud = false)
                )
            }
        }

    override suspend fun getMonthlyPaymentsList(year: Int, month: Int): List<LessonPayment> =
        withContext(ioDispatcher) {
            val teacherId = resolveActiveTeacherId() ?: return@withContext emptyList()
            val local = paymentDaoProvider()
                ?.getPaymentsByMonthSync(teacherId, year, month)
                ?.map { it.toDomain() }
                .orEmpty()
            val pendingKeys = pendingMonthlyPaymentKeys(teacherId)
            fetchMonthlyPaymentsResult(year, month).fold(
                onSuccess = { remote ->
                    // A successful server read must not hide local dues or partial payments still
                    // waiting in the Outbox. Prefer remote values for synced rows and local values
                    // for pending rows.
                    (remote.filterNot { paymentKey(it) in pendingKeys } +
                        local.filter { paymentKey(it) in pendingKeys })
                        .distinctBy(::paymentKey)
                        .sortedWith(compareByDescending<LessonPayment> { it.year }.thenByDescending { it.month })
                },
                onFailure = { local }
            )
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
            val pendingKeys = pendingMonthlyPaymentKeys(teacherId)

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
                val isPending = key in pendingMonthlyPaymentKeys(teacherId)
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
        val dao = paymentDaoProvider()
        try {
            val remote = remoteDataSource.fetchTransactionsByMonth(teacherId, year, month)
            if (!isStillAuthorized(teacherId)) return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب سجل التحصيل."))
            val pendingIds = outboxDaoProvider()?.getUnsyncedOperationsForTeacher(teacherId)
                ?.filter { it.entityType.equals("PAYMENT_TRANSACTION", true) }
                ?.map { it.entityId }?.toSet().orEmpty()
            val safeRemote = remote.filterNot { it.transactionId in pendingIds }
            safeRemote.forEach { dao?.upsertTransaction(it.toEntity()) }

            // Keep local immutable transactions visible while their Outbox operations are pending,
            // even when an unrelated server read succeeds.
            val cached = dao?.getTransactionsByMonthSync(teacherId, year, month)?.map { it.toDomain() }.orEmpty()
            val merged = (safeRemote + cached)
                .distinctBy { it.transactionId }
                .map { it.copy(isPendingSync = it.transactionId in pendingIds) }
                .sortedWith(compareByDescending<PaymentTransaction> { it.paidAt }.thenByDescending { it.createdAt })
            Result.success(merged)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val cached = dao?.getTransactionsByMonthSync(teacherId, year, month)?.map { it.toDomain() }.orEmpty()
            if (cached.isNotEmpty()) Result.success(cached) else Result.failure(e)
        }
    }

    override suspend fun updateMonthlyDue(studentId: String, year: Int, month: Int, dueAmount: Double): Result<LessonPayment> = withContext(ioDispatcher) {
        if (!dueAmount.isFinite() || dueAmount < 0.0 || dueAmount > 9_999_999_999.99) return@withContext Result.failure(IllegalArgumentException("قيمة الاشتراك غير صحيحة."))
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول مجددًا."))
        val dao = paymentDaoProvider() ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية."))
        val outbox = outboxDaoProvider() ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))
        if (dao.getPaymentSync(teacherId, studentId, year, month) == null) {
            fetchPaymentForStudentResult(studentId, year, month)
        }
        val old = dao.getPaymentSync(teacherId, studentId, year, month)?.toDomain()
        val oldPaid = old?.paidAmount ?: if (old?.isPaid == true) old.amount else 0.0
        if (oldPaid > dueAmount + 0.0001) return@withContext Result.failure(IllegalArgumentException("لا يمكن جعل قيمة الاشتراك أقل من المبلغ الذي تم تحصيله بالفعل."))
        val now = System.currentTimeMillis()
        val payment = (old ?: LessonPayment(studentId = studentId, teacherId = teacherId, year = year, month = month))
            .copy(amount = dueAmount, paidAmount = oldPaid, isPaid = dueAmount > 0 && oldPaid >= dueAmount - 0.0001, paidAt = if (dueAmount > 0 && oldPaid >= dueAmount - 0.0001) old?.paidAt else null, updatedAt = now)
        val request = UpsertLessonPaymentRequest(teacherId, studentId, year, month, dueAmount, payment.isPaid, payment.paidAt, payment.paidAmount)
        val entityId = "${studentId}_${year}_${month}"
        val opId = "PAYMENT_UPSERT_${teacherId}_${entityId}_${java.util.UUID.randomUUID()}"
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
    ): Result<PaymentRecordResult> = withContext(ioDispatcher) { paymentWriteMutex.withLock {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول مجددًا."))
        if (year < 2020 || month !in 1..12 || !dueAmount.isFinite() || !amount.isFinite() ||
            dueAmount <= 0.0 || dueAmount > 9_999_999_999.99 || amount <= 0.0 ||
            amount > 9_999_999_999.99 || (note?.length ?: 0) > 500 ||
            paymentMethod !in setOf("cash", "bank_transfer", "mobile_wallet", "other")) {
            return@withContext Result.failure(IllegalArgumentException("راجع قيمة الاشتراك والدفعة وطريقة الدفع."))
        }
        val dao = paymentDaoProvider() ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية."))
        val outbox = outboxDaoProvider() ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))
        val cached = dao.getPaymentSync(teacherId, studentId, year, month)?.toDomain()
        val current = cached ?: fetchPaymentForStudentResult(studentId, year, month).getOrNull()
        val due = dueAmount
        val paidBefore = current?.paidAmount ?: if (current?.isPaid == true) current.amount else 0.0
        val remaining = (due - paidBefore).coerceAtLeast(0.0)
        if (paidBefore > due + 0.0001) return@withContext Result.failure(IllegalArgumentException("قيمة الاشتراك أقل من المبلغ المحصل بالفعل."))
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
            if (!isStillAuthorized(teacherId)) return@withContext Result.success(PaymentRecordResult(updatedPayment, localTransaction, isPendingSync = true))
            val latest = outbox.getOperationById(outboxId)
            if (latest?.createdAt == now) transactionRunner {
                dao.upsertSinglePayment(remote.payment.toEntity())
                dao.upsertTransaction(remote.transaction.toEntity())
                outbox.updateOperation(latest.copy(status = "SYNCED", lastError = null))
            }
            Result.success(if (latest?.createdAt == now) remote else PaymentRecordResult(updatedPayment, localTransaction, isPendingSync = true))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabasePaymentRepo", "recordPayment remains in Outbox for retry: ${e.message}")
            Result.success(PaymentRecordResult(updatedPayment, localTransaction, isPendingSync = true))
        }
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
    ): Result<LessonPayment> {
        val current = fetchPaymentForStudentResult(studentId, year, month).getOrNull()
        val due = amount.takeIf { it > 0.0 } ?: (current?.amount ?: 0.0)
        if (!due.isFinite() || due <= 0.0) {
            return Result.failure(IllegalArgumentException("حدد قيمة الاشتراك أولاً."))
        }
        val currentPaid = current?.paidAmount ?: if (current?.isPaid == true) current.amount else 0.0
        if (currentPaid > due + 0.0001) {
            return Result.failure(IllegalArgumentException("قيمة الاشتراك أقل من المبلغ المحصل بالفعل."))
        }
        if (!isPaid) {
            if (current?.isPaid == true || currentPaid > 0.0001) {
                return Result.failure(IllegalStateException("لا يمكن إلغاء تحصيل مسجل. راجع سجل الدفعات."))
            }
            return updateMonthlyDue(studentId, year, month, due)
        }
        val remaining = (due - currentPaid).coerceAtLeast(0.0)
        if (remaining <= 0.0001) {
            return Result.success(current ?: return Result.failure(IllegalStateException("تعذر قراءة سجل التحصيل.")))
        }
        // The RPC applies the due amount and receipt together; only one ledger Outbox event is queued.
        return recordPayment(
            studentId = studentId,
            year = year,
            month = month,
            dueAmount = due,
            amount = remaining,
            paymentMethod = "cash",
            note = "تحصيل من شاشة بيانات الطالب"
        ).map { it.payment }
    }

    override suspend fun togglePaymentStatus(
        studentId: String,
        year: Int,
        month: Int,
        amount: Double
    ): Result<LessonPayment> {
        val current = fetchPaymentForStudentResult(studentId, year, month).getOrNull()
        if (current?.isPaid == true) {
            return Result.failure(IllegalStateException("لا يمكن إلغاء دفعة مسجلة. راجع سجل حركة التحصيل."))
        }
        val due = amount.takeIf { it > 0.0 } ?: (current?.amount ?: 0.0)
        return setPaymentStatus(studentId, year, month, true, due)
    }

}
