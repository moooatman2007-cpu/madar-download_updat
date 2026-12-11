package com.example.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.example.core.model.BatchSyncStatus
import com.example.core.model.Recitation
import com.example.core.model.RecitationSummary
import com.example.core.model.SupabaseRecitationDto
import com.example.core.model.SyncResult
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.local.DatabaseProvider
import com.example.data.local.dao.OutboxDao
import com.example.data.local.dao.RecitationDao
import com.example.data.local.entity.OutboxEntity
import com.example.data.local.mapper.toDomain
import com.example.data.local.mapper.toEntity
import com.example.data.sync.OutboxSyncScheduler
import com.example.util.DateUtils
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Count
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
import java.util.UUID

interface RecitationRemoteDataSource {
    suspend fun fetchRecitationsForStudent(teacherId: String, studentId: String): List<Recitation>
    suspend fun fetchRecitationsForStudentByMonth(
        teacherId: String,
        studentId: String,
        startDate: String,
        endDate: String
    ): List<Recitation>
    suspend fun fetchRecitationsCountThisMonth(teacherId: String, startDate: String, endDate: String): Int
    suspend fun fetchAllRecitationsForTeacher(teacherId: String): List<Recitation>
    suspend fun insertRecitation(dto: SupabaseRecitationDto): Recitation
    suspend fun updateRecitation(teacherId: String, dto: SupabaseRecitationDto): Recitation
    suspend fun deleteRecitation(teacherId: String, recitationId: String)
    suspend fun fetchRecitationById(teacherId: String, recitationId: String): Recitation?
}

class SupabaseRecitationRemoteDataSource(
    private val client: SupabaseClient = SupabaseClientProvider.client
) : RecitationRemoteDataSource {

    override suspend fun fetchRecitationsForStudent(teacherId: String, studentId: String): List<Recitation> {
        return client.postgrest["recitations"]
            .select {
                filter {
                    eq("student_id", studentId)
                    eq("teacher_id", teacherId)
                }
                order("date", order = Order.DESCENDING)
            }
            .decodeList<SupabaseRecitationDto>()
            .map { it.toRecitation(teacherId = teacherId) }
    }

    override suspend fun fetchRecitationsForStudentByMonth(
        teacherId: String,
        studentId: String,
        startDate: String,
        endDate: String
    ): List<Recitation> {
        return client.postgrest["recitations"]
            .select {
                filter {
                    eq("student_id", studentId)
                    eq("teacher_id", teacherId)
                    gte("date", startDate)
                    lte("date", endDate)
                }
                order("date", order = Order.DESCENDING)
            }
            .decodeList<SupabaseRecitationDto>()
            .map { it.toRecitation(teacherId = teacherId) }
    }

    override suspend fun fetchRecitationsCountThisMonth(
        teacherId: String,
        startDate: String,
        endDate: String
    ): Int {
        val result = client.postgrest["recitations"].select {
            head = true
            count(Count.EXACT)
            filter {
                eq("teacher_id", teacherId)
                gte("date", startDate)
                lte("date", endDate)
            }
        }
        return result.countOrNull()?.toInt() ?: 0
    }

    override suspend fun fetchAllRecitationsForTeacher(teacherId: String): List<Recitation> {
        return client.postgrest["recitations"]
            .select {
                filter { eq("teacher_id", teacherId) }
                order("date", order = Order.DESCENDING)
            }
            .decodeList<SupabaseRecitationDto>()
            .map { it.toRecitation(teacherId = teacherId) }
    }

    override suspend fun insertRecitation(dto: SupabaseRecitationDto): Recitation {
        val inserted = client.postgrest["recitations"]
            .insert(dto) { select() }
            .decodeSingle<SupabaseRecitationDto>()
        return inserted.toRecitation(teacherId = dto.teacherId ?: "")
    }

    override suspend fun updateRecitation(teacherId: String, dto: SupabaseRecitationDto): Recitation {
        val updated = client.postgrest["recitations"]
            .update(dto) {
                filter {
                    eq("id", dto.id ?: "")
                    eq("teacher_id", teacherId)
                }
                select()
            }
            .decodeSingle<SupabaseRecitationDto>()
        return updated.toRecitation(teacherId = teacherId)
    }

    override suspend fun deleteRecitation(teacherId: String, recitationId: String) {
        client.postgrest["recitations"].delete {
            filter {
                eq("id", recitationId)
                eq("teacher_id", teacherId)
            }
        }
    }

    override suspend fun fetchRecitationById(teacherId: String, recitationId: String): Recitation? {
        return client.postgrest["recitations"]
            .select {
                filter {
                    eq("id", recitationId)
                    eq("teacher_id", teacherId)
                }
            }
            .decodeSingleOrNull<SupabaseRecitationDto>()
            ?.toRecitation(teacherId = teacherId)
    }
}

class SupabaseRecitationRepository(
    private val remoteDataSource: RecitationRemoteDataSource = SupabaseRecitationRemoteDataSource(),
    private val teacherIdProvider: () -> String? = {
        SupabaseClientProvider.mockTeacherId
            ?: try { SupabaseClientProvider.client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }
    },
    private val sessionActiveChecker: (String) -> Boolean = { teacherId ->
        AccountSessionManager.isSessionActive(teacherId)
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val recitationDaoProvider: () -> RecitationDao? = {
        try {
            DatabaseProvider.getDatabase().recitationDao()
        } catch (e: Exception) {
            Log.e("SupabaseRecitationRepo", "Failed to obtain RecitationDao: ${e.javaClass.simpleName}", e)
            null
        }
    },
    private val outboxDaoProvider: () -> OutboxDao? = {
        try {
            DatabaseProvider.getDatabase().outboxDao()
        } catch (e: Exception) {
            Log.e("SupabaseRecitationRepo", "Failed to obtain OutboxDao: ${e.javaClass.simpleName}", e)
            null
        }
    },
    private val transactionRunner: suspend (suspend () -> Unit) -> Unit = { block ->
        DatabaseProvider.getDatabase().withTransaction { block() }
    },
    private val outboxScheduler: () -> Unit = {
        try { OutboxSyncScheduler.scheduleSync() } catch (e: Exception) {
            Log.w("SupabaseRecitationRepo", "OutboxSyncScheduler.scheduleSync failed: ${e.javaClass.simpleName}")
        }
    }
) : RecitationRepository {

    private val _sessionRecitations = MutableStateFlow<Pair<String?, List<Recitation>>>(null to emptyList())

    private fun resolveActiveTeacherId(): String? {
        val teacherId = teacherIdProvider()?.takeIf { it.isNotBlank() } ?: return null
        return if (sessionActiveChecker(teacherId)) teacherId else null
    }

    private fun isStillAuthorized(teacherId: String): Boolean =
        sessionActiveChecker(teacherId) && teacherIdProvider() == teacherId

    fun clearCache() {
        _sessionRecitations.value = null to emptyList()
    }

    private suspend fun pendingRecitationIds(teacherId: String): Set<String> {
        return outboxDaoProvider()
            ?.getUnsyncedOperationsForTeacher(teacherId)
            ?.filter { it.entityType.equals("RECITATION", ignoreCase = true) }
            ?.map { it.entityId }
            ?.toSet()
            ?: emptySet()
    }

    private fun replaceScopedRecitationsInMemory(
        teacherId: String,
        fetched: List<Recitation>,
        predicateToReplace: (Recitation) -> Boolean
    ) {
        val (owner, current) = _sessionRecitations.value
        val base = if (owner == teacherId) current.filterNot(predicateToReplace) else emptyList()
        val combined = (fetched + base).distinctBy { it.recitationId }.sortedByDescending { it.date }
        _sessionRecitations.value = teacherId to combined
    }

    private fun upsertRecitationInMemory(teacherId: String, recitation: Recitation) {
        val (owner, current) = _sessionRecitations.value
        val base = if (owner == teacherId) current else emptyList()
        _sessionRecitations.value = teacherId to (listOf(recitation) + base.filterNot { it.recitationId == recitation.recitationId })
            .sortedByDescending { it.date }
    }

    override fun getRecitationsForStudent(studentId: String): Flow<List<Recitation>> = channelFlow {
        val teacherId = resolveActiveTeacherId()
        if (teacherId == null) {
            clearCache()
            send(emptyList())
            return@channelFlow
        }

        val dao = recitationDaoProvider()
        if (dao != null) {
            dao.getRecitationsByStudent(teacherId, studentId)
                .map { entities ->
                    val current = resolveActiveTeacherId()
                    if (current == null || current != teacherId) emptyList()
                    else entities.map { it.toDomain() }
                }
                .collect { send(it) }
        } else {
            _sessionRecitations
                .map { (owner, list) ->
                    val current = resolveActiveTeacherId()
                    if (current == null || owner != current) emptyList()
                    else list.filter { it.studentId == studentId }.sortedByDescending { it.date }
                }
                .collect { send(it) }
        }
    }.flowOn(ioDispatcher)

    override fun getRecitationsForStudentByMonth(
        studentId: String,
        year: Int,
        month: Int
    ): Flow<List<Recitation>> = channelFlow {
        val teacherId = resolveActiveTeacherId()
        if (teacherId == null) {
            clearCache()
            send(emptyList())
            return@channelFlow
        }

        val dateRange = DateUtils.getMonthDateRange(year, month)
        val startDate = dateRange.startDate
        val endDate = dateRange.endDate

        val dao = recitationDaoProvider()
        if (dao != null) {
            dao.getRecitationsByStudentAndRange(teacherId, studentId, startDate, endDate)
                .map { entities ->
                    val current = resolveActiveTeacherId()
                    if (current == null || current != teacherId) emptyList()
                    else entities.map { it.toDomain() }
                }
                .collect { send(it) }
        } else {
            _sessionRecitations
                .map { (owner, list) ->
                    val current = resolveActiveTeacherId()
                    if (current == null || owner != current) emptyList()
                    else list.filter { it.studentId == studentId && it.date in startDate..endDate }
                        .sortedByDescending { it.date }
                }
                .collect { send(it) }
        }
    }.flowOn(ioDispatcher)

    override suspend fun refreshRecitationsForStudent(studentId: String): Result<Unit> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))
        try {
            val list = remoteDataSource.fetchRecitationsForStudent(teacherId, studentId)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة."))
            }
            val pendingIds = pendingRecitationIds(teacherId)
            val safeRemote = list.filterNot { it.recitationId in pendingIds }
            if (safeRemote.isNotEmpty()) {
                recitationDaoProvider()?.upsertRecitations(safeRemote.map { it.toEntity() })
            }
            replaceScopedRecitationsInMemory(teacherId, safeRemote) {
                it.studentId == studentId && it.recitationId !in pendingIds
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabaseRecitationRepository", "refreshRecitationsForStudent failed: ${e.javaClass.simpleName}")
            Result.failure(e)
        }
    }

    override suspend fun fetchRecitationsForStudentByMonthResult(
        studentId: String,
        year: Int,
        month: Int
    ): Result<List<Recitation>> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        val dateRange = DateUtils.getMonthDateRange(year, month)
        val startDate = dateRange.startDate
        val endDate = dateRange.endDate

        try {
            val list = remoteDataSource.fetchRecitationsForStudentByMonth(teacherId, studentId, startDate, endDate)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب التسميعات."))
            }
            val pendingIds = pendingRecitationIds(teacherId)
            val safeRemote = list.filterNot { it.recitationId in pendingIds }
            if (safeRemote.isNotEmpty()) {
                recitationDaoProvider()?.upsertRecitations(safeRemote.map { it.toEntity() })
            }
            replaceScopedRecitationsInMemory(teacherId, safeRemote) {
                it.studentId == studentId && it.date in startDate..endDate && it.recitationId !in pendingIds
            }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val cached = recitationDaoProvider()
                ?.getRecitationsByStudentAndRangeSync(teacherId, studentId, startDate, endDate)
                ?.map { it.toDomain() }
                ?: emptyList()
            if (cached.isNotEmpty()) {
                Result.success(cached)
            } else {
                Log.e("SupabaseRecitationRepo", "fetchRecitationsForStudentByMonthResult failed: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    override suspend fun getRecitationSummaryForStudent(
        studentId: String,
        year: Int,
        month: Int
    ): RecitationSummary {
        val list = fetchRecitationsForStudentByMonthResult(studentId, year, month).getOrNull() ?: emptyList()
        if (list.isEmpty()) return RecitationSummary()

        val totalCount = list.size
        val avgScore = list.map { it.score }.average()
        val avgMaxScore = list.map { it.maxScore }.average()
        val avgPct = list.map { if (it.maxScore > 0) (it.score / it.maxScore) * 100.0 else 0.0 }
            .average().toFloat()

        return RecitationSummary(
            totalCount = totalCount,
            averageScore = avgScore,
            averageMaxScore = avgMaxScore,
            averagePercentage = avgPct
        )
    }

    override suspend fun fetchRecitationsCountThisMonthResult(year: Int, month: Int): Result<Int> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        try {
            val dateRange = DateUtils.getMonthDateRange(year, month)
            val count = remoteDataSource.fetchRecitationsCountThisMonth(teacherId, dateRange.startDate, dateRange.endDate)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة."))
            }
            Result.success(count)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseRecitationRepo", "fetchRecitationsCountThisMonthResult failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    override suspend fun getRecitationsCountThisMonth(year: Int, month: Int): Int {
        return fetchRecitationsCountThisMonthResult(year, month).getOrDefault(0)
    }

    override suspend fun refreshAllRecitationsForTeacher(): Result<List<Recitation>> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        try {
            val list = remoteDataSource.fetchAllRecitationsForTeacher(teacherId)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب التسميعات."))
            }
            val pendingIds = pendingRecitationIds(teacherId)
            val safeRemote = list.filterNot { it.recitationId in pendingIds }
            if (safeRemote.isNotEmpty()) {
                recitationDaoProvider()?.upsertRecitations(safeRemote.map { it.toEntity() })
            }
            _sessionRecitations.value = teacherId to list.sortedByDescending { it.date }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseRecitationRepo", "refreshAllRecitationsForTeacher failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    override fun getAllRecitationsForTeacher(): Flow<List<Recitation>> = channelFlow {
        val teacherId = resolveActiveTeacherId()
        if (teacherId == null) {
            clearCache()
            send(emptyList())
            return@channelFlow
        }

        val dao = recitationDaoProvider()
        if (dao != null) {
            dao.getAllRecitationsByTeacher(teacherId)
                .map { entities ->
                    val current = resolveActiveTeacherId()
                    if (current == null || current != teacherId) emptyList()
                    else entities.map { it.toDomain() }
                }
                .collect { send(it) }
        } else {
            _sessionRecitations
                .map { (owner, list) ->
                    val current = resolveActiveTeacherId()
                    if (current == null || owner != current) emptyList() else list
                }
                .collect { send(it) }
        }
    }.flowOn(ioDispatcher)

    override suspend fun addRecitation(
        studentId: String,
        date: String,
        title: String,
        content: String,
        score: Double,
        maxScore: Double,
        note: String?
    ): Result<SyncResult<Recitation>> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        if (title.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("عنوان التسميع مطلوب"))
        }
        if (maxScore <= 0.0) {
            return@withContext Result.failure(IllegalArgumentException("الدرجة الكاملة يجب أن تكون أكبر من صفر"))
        }
        if (score < 0.0) {
            return@withContext Result.failure(IllegalArgumentException("الدرجة لا يمكن أن تكون سالبة"))
        }
        if (score > maxScore) {
            return@withContext Result.failure(IllegalArgumentException("الدرجة لا يمكن أن تكون أكبر من الدرجة الكاملة"))
        }

        val recitationId = UUID.randomUUID().toString()
        val dto = SupabaseRecitationDto(
            id = recitationId,
            teacherId = teacherId,
            studentId = studentId,
            date = date.trim(),
            title = title.trim(),
            content = content.trim(),
            score = score,
            maxScore = maxScore,
            note = note?.trim()?.ifBlank { null }
        )
        val localRecitation = dto.toRecitation(teacherId = teacherId)
        val recitationDao = recitationDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية لحفظ التسميع."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val nowMillis = System.currentTimeMillis()
        val outboxId = "RECITATION_INSERT_${teacherId}_${recitationId}"
        val outboxOp = OutboxEntity(
            id = outboxId,
            operationType = "INSERT",
            entityType = "RECITATION",
            entityId = recitationId,
            payload = Json.encodeToString(dto),
            createdAt = nowMillis,
            status = "PENDING",
            teacherId = teacherId
        )

        transactionRunner {
            recitationDao.upsertSingleRecitation(localRecitation.toEntity())
            outboxDao.insertOperation(outboxOp)
        }
        upsertRecitationInMemory(teacherId, localRecitation)
        outboxScheduler()

        try {
            val recitation = remoteDataSource.insertRecitation(dto)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء حفظ التسميع."))
            }
            val latestOutbox = outboxDao.getOperationById(outboxId)
            if (latestOutbox == null || latestOutbox.createdAt == nowMillis) {
                transactionRunner {
                    recitationDao.upsertSingleRecitation(recitation.toEntity())
                    if (latestOutbox != null) {
                        outboxDao.updateOperation(latestOutbox.copy(status = "SYNCED", lastError = null))
                    }
                }
                upsertRecitationInMemory(teacherId, recitation)
                Result.success(SyncResult(recitation, BatchSyncStatus.SAVED_TO_CLOUD))
            } else {
                Result.success(SyncResult(localRecitation, BatchSyncStatus.QUEUED_OFFLINE))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabaseRecitationRepo", "addRecitation remote failed, Outbox remains PENDING: ${e.message}")
            Result.success(SyncResult(localRecitation, BatchSyncStatus.QUEUED_OFFLINE))
        }
    }

    override suspend fun updateRecitation(recitation: Recitation): Result<Recitation> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        if (recitation.teacherId.isNotBlank() && recitation.teacherId != teacherId) {
            return@withContext Result.failure(SecurityException("غير مصرح بتعديل تسميع تابع لحساب آخر."))
        }
        if (recitation.title.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("عنوان التسميع مطلوب"))
        }
        if (recitation.maxScore <= 0.0) {
            return@withContext Result.failure(IllegalArgumentException("الدرجة الكاملة يجب أن تكون أكبر من صفر"))
        }
        if (recitation.score < 0.0) {
            return@withContext Result.failure(IllegalArgumentException("الدرجة لا يمكن أن تكون سالبة"))
        }
        if (recitation.score > recitation.maxScore) {
            return@withContext Result.failure(IllegalArgumentException("الدرجة لا يمكن أن تكون أكبر من الدرجة الكاملة"))
        }

        val dto = SupabaseRecitationDto(
            id = recitation.recitationId,
            teacherId = teacherId,
            studentId = recitation.studentId,
            date = recitation.date.trim(),
            title = recitation.title.trim(),
            content = recitation.content.trim(),
            score = recitation.score,
            maxScore = recitation.maxScore,
            note = recitation.note?.trim()?.ifBlank { null }
        )

        val localRecitation = dto.toRecitation(teacherId = teacherId)
        val recitationDao = recitationDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية لتعديل التسميع."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val nowMillis = System.currentTimeMillis()
        val outboxId = "RECITATION_UPDATE_${teacherId}_${recitation.recitationId}"
        val outboxOp = OutboxEntity(
            id = outboxId,
            operationType = "UPDATE",
            entityType = "RECITATION",
            entityId = recitation.recitationId,
            payload = Json.encodeToString(dto),
            createdAt = nowMillis,
            status = "PENDING",
            teacherId = teacherId
        )

        transactionRunner {
            recitationDao.upsertSingleRecitation(localRecitation.toEntity())
            outboxDao.insertOperation(outboxOp)
        }
        upsertRecitationInMemory(teacherId, localRecitation)
        outboxScheduler()

        try {
            val updated = remoteDataSource.updateRecitation(teacherId, dto)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء تعديل التسميع."))
            }
            val latestOutbox = outboxDao.getOperationById(outboxId)
            if (latestOutbox == null || latestOutbox.createdAt == nowMillis) {
                transactionRunner {
                    recitationDao.upsertSingleRecitation(updated.toEntity())
                    if (latestOutbox != null) {
                        outboxDao.updateOperation(latestOutbox.copy(status = "SYNCED", lastError = null))
                    }
                }
                upsertRecitationInMemory(teacherId, updated)
                Result.success(updated)
            } else {
                Result.success(localRecitation)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabaseRecitationRepo", "updateRecitation remote failed, Outbox remains PENDING: ${e.message}")
            Result.success(localRecitation)
        }
    }

    override suspend fun deleteRecitation(recitationId: String): Result<Unit> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        val recitationDao = recitationDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية لحذف التسميع."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val nowMillis = System.currentTimeMillis()
        val outboxId = "RECITATION_DELETE_${teacherId}_${recitationId}"
        val outboxOp = OutboxEntity(
            id = outboxId,
            operationType = "DELETE",
            entityType = "RECITATION",
            entityId = recitationId,
            payload = "{}",
            createdAt = nowMillis,
            status = "PENDING",
            teacherId = teacherId
        )

        transactionRunner {
            recitationDao.deleteById(teacherId, recitationId)
            outboxDao.insertOperation(outboxOp)
        }
        val (owner, current) = _sessionRecitations.value
        if (owner == teacherId) {
            _sessionRecitations.value = teacherId to current.filterNot { it.recitationId == recitationId }
        }
        outboxScheduler()

        try {
            remoteDataSource.deleteRecitation(teacherId, recitationId)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء حذف التسميع."))
            }
            val latestOutbox = outboxDao.getOperationById(outboxId)
            if (latestOutbox != null && latestOutbox.createdAt == nowMillis) {
                outboxDao.updateOperation(latestOutbox.copy(status = "SYNCED", lastError = null))
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabaseRecitationRepo", "deleteRecitation remote failed, Outbox remains PENDING: ${e.message}")
            Result.success(Unit)
        }
    }

    override suspend fun getRecitationById(recitationId: String): Recitation? = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId() ?: return@withContext null
        try {
            val recitation = remoteDataSource.fetchRecitationById(teacherId, recitationId)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext null
            }
            if (recitation != null) {
                val isPending = recitationId in pendingRecitationIds(teacherId)
                if (!isPending) {
                    recitationDaoProvider()?.upsertSingleRecitation(recitation.toEntity())
                }
                upsertRecitationInMemory(teacherId, recitation)
            }
            recitation ?: recitationDaoProvider()?.getRecitationByIdSync(teacherId, recitationId)?.toDomain()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseRecitationRepo", "getRecitationById failed: ${e.message}", e)
            recitationDaoProvider()?.getRecitationByIdSync(teacherId, recitationId)?.toDomain()
        }
    }
}
