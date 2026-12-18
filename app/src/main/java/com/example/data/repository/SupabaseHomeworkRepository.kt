package com.example.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.example.core.model.BatchSyncStatus
import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.core.model.HomeworkSubmission
import com.example.core.model.HomeworkSubmissionDto
import com.example.core.model.HomeworkSubmissionReviewRequest
import com.example.core.model.CreateTeacherLearningMaterialRequest
import com.example.core.model.SupabaseHomeworkDto
import com.example.core.model.SyncResult
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.local.DatabaseProvider
import com.example.data.local.dao.HomeworkDao
import com.example.data.local.dao.HomeworkSubmissionDao
import com.example.data.local.dao.OutboxDao
import com.example.data.local.entity.OutboxEntity
import com.example.data.local.entity.HomeworkSubmissionEntity
import com.example.data.local.mapper.toDomain
import com.example.data.local.mapper.toEntity
import com.example.data.sync.OutboxSyncScheduler
import com.example.util.DateUtils
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.storage.storage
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
import java.io.File
import java.security.MessageDigest
import android.util.Base64
import java.net.URL
import kotlin.time.Duration.Companion.minutes

interface HomeworkRemoteDataSource {
    suspend fun fetchHomeworkForStudent(teacherId: String, studentId: String): List<Homework>
    suspend fun fetchHomeworkForStudentByMonth(
        teacherId: String,
        studentId: String,
        startDate: String,
        endDate: String
    ): List<Homework>
    suspend fun fetchHomeworkForTeacher(teacherId: String): List<Homework>
    suspend fun insertHomework(dto: SupabaseHomeworkDto): Homework
    suspend fun updateHomework(teacherId: String, dto: SupabaseHomeworkDto): Homework
    suspend fun deleteHomework(teacherId: String, homeworkId: String)
    suspend fun fetchHomeworkById(teacherId: String, homeworkId: String): Homework?
    suspend fun fetchHomeworkSubmissionsForStudent(teacherId: String, studentId: String): List<HomeworkSubmission>
    suspend fun fetchHomeworkSubmissionsForTeacher(teacherId: String): List<HomeworkSubmission> = emptyList()
    suspend fun reviewHomeworkSubmission(submissionId: String, score: Double?, maxScore: Double?, feedback: String?, returnToStudent: Boolean)
    suspend fun createLearningMaterial(request: CreateTeacherLearningMaterialRequest): String = throw UnsupportedOperationException("Learning material publishing is unavailable")
}

class SupabaseHomeworkRemoteDataSource(
    private val client: SupabaseClient = SupabaseClientProvider.client
) : HomeworkRemoteDataSource {

    override suspend fun fetchHomeworkForStudent(teacherId: String, studentId: String): List<Homework> {
        return client.postgrest["homework"]
            .select {
                filter {
                    eq("student_id", studentId)
                    eq("teacher_id", teacherId)
                }
                order("homework_date", order = Order.DESCENDING)
            }
            .decodeList<SupabaseHomeworkDto>()
            .map { it.toHomework(teacherId) }
    }

    override suspend fun fetchHomeworkForStudentByMonth(
        teacherId: String,
        studentId: String,
        startDate: String,
        endDate: String
    ): List<Homework> {
        return client.postgrest["homework"]
            .select {
                filter {
                    eq("student_id", studentId)
                    eq("teacher_id", teacherId)
                    gte("homework_date", startDate)
                    lte("homework_date", endDate)
                }
                order("homework_date", order = Order.DESCENDING)
            }
            .decodeList<SupabaseHomeworkDto>()
            .map { it.toHomework(teacherId) }
    }

    override suspend fun fetchHomeworkForTeacher(teacherId: String): List<Homework> {
        return client.postgrest["homework"]
            .select {
                filter { eq("teacher_id", teacherId) }
                order("homework_date", order = Order.DESCENDING)
            }
            .decodeList<SupabaseHomeworkDto>()
            .map { it.toHomework(teacherId) }
    }

    override suspend fun insertHomework(dto: SupabaseHomeworkDto): Homework {
        val inserted = client.postgrest["homework"]
            .insert(dto) { select() }
            .decodeSingle<SupabaseHomeworkDto>()
        return inserted.toHomework(dto.teacherId ?: "")
    }

    override suspend fun updateHomework(teacherId: String, dto: SupabaseHomeworkDto): Homework {
        val updated = client.postgrest["homework"]
            .update(dto) {
                filter {
                    eq("id", dto.id ?: "")
                    eq("teacher_id", teacherId)
                }
                select()
            }
            .decodeSingle<SupabaseHomeworkDto>()
        return updated.toHomework(teacherId)
    }

    override suspend fun deleteHomework(teacherId: String, homeworkId: String) {
        client.postgrest["homework"].delete {
            filter {
                eq("id", homeworkId)
                eq("teacher_id", teacherId)
            }
        }
    }

    override suspend fun fetchHomeworkById(teacherId: String, homeworkId: String): Homework? {
        return client.postgrest["homework"]
            .select {
                filter {
                    eq("id", homeworkId)
                    eq("teacher_id", teacherId)
                }
            }
            .decodeSingleOrNull<SupabaseHomeworkDto>()
            ?.toHomework(teacherId)
    }

    override suspend fun fetchHomeworkSubmissionsForStudent(teacherId: String, studentId: String): List<HomeworkSubmission> {
        return client.postgrest["homework_submissions"]
            .select {
                filter {
                    eq("teacher_id", teacherId)
                    eq("teacher_student_id", studentId)
                }
                order("submitted_at", order = Order.DESCENDING)
            }
            .decodeList<HomeworkSubmissionDto>()
            .map { it.toDomain() }
    }

    override suspend fun fetchHomeworkSubmissionsForTeacher(teacherId: String): List<HomeworkSubmission> {
        return client.postgrest["homework_submissions"]
            .select {
                filter { eq("teacher_id", teacherId) }
                order("submitted_at", order = Order.DESCENDING)
            }
            .decodeList<HomeworkSubmissionDto>()
            .map { it.toDomain() }
    }

    override suspend fun reviewHomeworkSubmission(
        submissionId: String,
        score: Double?,
        maxScore: Double?,
        feedback: String?,
        returnToStudent: Boolean,
    ) {
        client.postgrest.rpc(
            function = "review_student_homework_submission",
            parameters = buildJsonObject {
                put("p_submission_id", submissionId)
                put("p_score", score?.let(::JsonPrimitive) ?: JsonNull)
                put("p_max_score", maxScore?.let(::JsonPrimitive) ?: JsonNull)
                put("p_feedback", feedback?.takeIf { it.isNotBlank() }?.let(::JsonPrimitive) ?: JsonNull)
                put("p_status", if (returnToStudent) "RETURNED" else "REVIEWED")
            },
        ).decodeAs<String>()
    }

    override suspend fun createLearningMaterial(request: CreateTeacherLearningMaterialRequest): String {
        return client.postgrest.rpc(
            function = "create_teacher_learning_material",
            parameters = buildJsonObject {
                put("p_teacher_student_id", request.studentId)
                put("p_title", request.title)
                put("p_subject_name", JsonNull)
                put("p_content", request.content?.let(::JsonPrimitive) ?: JsonNull)
                put("p_resource_url", request.resourceUrl?.let(::JsonPrimitive) ?: JsonNull)
                put("p_target_type", if (request.shareWithGroup) "GROUP" else "STUDENT")
                put("p_client_request_id", request.clientRequestId)
            },
        ).decodeAs<String>()
    }

}

class SupabaseHomeworkRepository(
    private val remoteDataSource: HomeworkRemoteDataSource = SupabaseHomeworkRemoteDataSource(),
    private val teacherIdProvider: () -> String? = {
        SupabaseClientProvider.mockTeacherId
            ?: try { SupabaseClientProvider.client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }
    },
    private val sessionActiveChecker: (String) -> Boolean = { teacherId ->
        AccountSessionManager.isSessionActive(teacherId)
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val homeworkDaoProvider: () -> HomeworkDao? = {
        try {
            DatabaseProvider.getDatabase().homeworkDao()
        } catch (e: Exception) {
            Log.e("SupabaseHomeworkRepo", "Failed to obtain HomeworkDao: ${e.javaClass.simpleName}", e)
            null
        }
    },
    private val submissionDaoProvider: () -> HomeworkSubmissionDao? = {
        try { DatabaseProvider.getDatabase().homeworkSubmissionDao() }
        catch (e: Exception) {
            Log.e("SupabaseHomeworkRepo", "Failed to obtain HomeworkSubmissionDao: ${e.javaClass.simpleName}", e)
            null
        }
    },
    private val outboxDaoProvider: () -> OutboxDao? = {
        try {
            DatabaseProvider.getDatabase().outboxDao()
        } catch (e: Exception) {
            Log.e("SupabaseHomeworkRepo", "Failed to obtain OutboxDao: ${e.javaClass.simpleName}", e)
            null
        }
    },
    private val transactionRunner: suspend (suspend () -> Unit) -> Unit = { block ->
        DatabaseProvider.getDatabase().withTransaction { block() }
    },
    private val outboxScheduler: () -> Unit = {
        try { OutboxSyncScheduler.scheduleSync() } catch (e: Exception) {
            Log.w("SupabaseHomeworkRepo", "OutboxSyncScheduler.scheduleSync failed: ${e.javaClass.simpleName}")
        }
    }
) : HomeworkRepository {

    private val _sessionHomework = MutableStateFlow<Pair<String?, List<Homework>>>(null to emptyList())

    private fun resolveActiveTeacherId(): String? {
        val teacherId = teacherIdProvider()?.takeIf { it.isNotBlank() } ?: return null
        return if (sessionActiveChecker(teacherId)) teacherId else null
    }

    private fun isStillAuthorized(teacherId: String): Boolean =
        sessionActiveChecker(teacherId) && teacherIdProvider() == teacherId

    fun clearCache() {
        _sessionHomework.value = null to emptyList()
    }

    private fun replaceScopedHomeworkInMemory(
        teacherId: String,
        fetched: List<Homework>,
        predicateToReplace: (Homework) -> Boolean
    ) {
        val (owner, current) = _sessionHomework.value
        val base = if (owner == teacherId) current.filterNot(predicateToReplace) else emptyList()
        val combined = (fetched + base).distinctBy { it.homeworkId }.sortedByDescending { it.date }
        _sessionHomework.value = teacherId to combined
    }

    private fun upsertHomeworkInMemory(teacherId: String, homework: Homework) {
        val (owner, current) = _sessionHomework.value
        val base = if (owner == teacherId) current else emptyList()
        _sessionHomework.value = teacherId to (listOf(homework) + base.filterNot { it.homeworkId == homework.homeworkId })
            .sortedByDescending { it.date }
    }

    override fun getHomeworkForStudent(studentId: String): Flow<List<Homework>> = channelFlow {
        val teacherId = resolveActiveTeacherId()
        if (teacherId == null) {
            clearCache()
            send(emptyList())
            return@channelFlow
        }

        val dao = homeworkDaoProvider()
        if (dao != null) {
            dao.getHomeworkByStudent(teacherId, studentId)
                .map { entities ->
                    val current = resolveActiveTeacherId()
                    if (current == null || current != teacherId) emptyList()
                    else entities.map { it.toDomain() }
                }
                .collect { send(it) }
        } else {
            _sessionHomework
                .map { (owner, list) ->
                    val current = resolveActiveTeacherId()
                    if (current == null || owner != current) emptyList()
                    else list.filter { it.studentId == studentId }.sortedByDescending { it.date }
                }
                .collect { send(it) }
        }
    }.flowOn(ioDispatcher)

    override fun getHomeworkForStudentByMonth(
        studentId: String,
        year: Int,
        month: Int
    ): Flow<List<Homework>> = channelFlow {
        val teacherId = resolveActiveTeacherId()
        if (teacherId == null) {
            clearCache()
            send(emptyList())
            return@channelFlow
        }

        val dateRange = DateUtils.getMonthDateRange(year, month)
        val startDate = dateRange.startDate
        val endDate = dateRange.endDate

        launch(ioDispatcher) {
            fetchHomeworkForStudentByMonthResult(studentId, year, month)
        }

        val dao = homeworkDaoProvider()
        if (dao != null) {
            dao.getHomeworkByStudentAndRange(teacherId, studentId, startDate, endDate)
                .map { entities ->
                    val current = resolveActiveTeacherId()
                    if (current == null || current != teacherId) emptyList()
                    else entities.map { it.toDomain() }
                }
                .collect { send(it) }
        } else {
            _sessionHomework
                .map { (owner, list) ->
                    val current = resolveActiveTeacherId()
                    if (current == null || owner != current) emptyList()
                    else list.filter { it.studentId == studentId && it.date in startDate..endDate }
                        .sortedByDescending { it.date }
                }
                .collect { send(it) }
        }
    }.flowOn(ioDispatcher)

    override suspend fun refreshHomeworkForStudent(studentId: String): Result<Unit> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))
        try {
            val list = remoteDataSource.fetchHomeworkForStudent(teacherId, studentId)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة."))
            }
            val pendingIds = outboxDaoProvider()
                ?.getUnsyncedOperationsForTeacher(teacherId)
                ?.filter { it.entityType.equals("HOMEWORK", ignoreCase = true) }
                ?.map { it.entityId }
                ?.toSet()
                ?: emptySet()
            val safeRemote = list.filterNot { it.homeworkId in pendingIds }
            if (safeRemote.isNotEmpty()) {
                homeworkDaoProvider()?.upsertHomeworkList(safeRemote.map { it.toEntity() })
            }
            replaceScopedHomeworkInMemory(teacherId, safeRemote) {
                it.studentId == studentId && it.homeworkId !in pendingIds
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabaseHomeworkRepository", "refreshHomeworkForStudent failed: ${e.javaClass.simpleName}")
            Result.failure(e)
        }
    }

    override suspend fun fetchHomeworkForStudentByMonthResult(
        studentId: String,
        year: Int,
        month: Int
    ): Result<List<Homework>> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        val dateRange = DateUtils.getMonthDateRange(year, month)
        val startDate = dateRange.startDate
        val endDate = dateRange.endDate

        try {
            val list = remoteDataSource.fetchHomeworkForStudentByMonth(teacherId, studentId, startDate, endDate)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب الواجبات."))
            }
            val pendingIds = outboxDaoProvider()
                ?.getUnsyncedOperationsForTeacher(teacherId)
                ?.filter { it.entityType.equals("HOMEWORK", ignoreCase = true) }
                ?.map { it.entityId }
                ?.toSet()
                ?: emptySet()
            val safeRemote = list.filterNot { it.homeworkId in pendingIds }
            if (safeRemote.isNotEmpty()) {
                homeworkDaoProvider()?.upsertHomeworkList(safeRemote.map { it.toEntity() })
            }
            replaceScopedHomeworkInMemory(teacherId, safeRemote) {
                it.studentId == studentId && it.date in startDate..endDate && it.homeworkId !in pendingIds
            }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val cached = homeworkDaoProvider()
                ?.getHomeworkByStudentAndRangeSync(teacherId, studentId, startDate, endDate)
                ?.map { it.toDomain() }
                ?: emptyList()
            if (cached.isNotEmpty()) {
                Result.success(cached)
            } else {
                Log.e("SupabaseHomeworkRepo", "fetchHomeworkForStudentByMonthResult failed: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    override suspend fun refreshHomeworkForTeacher(): Result<List<Homework>> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        try {
            val list = remoteDataSource.fetchHomeworkForTeacher(teacherId)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب الواجبات."))
            }
            val pendingIds = outboxDaoProvider()
                ?.getUnsyncedOperationsForTeacher(teacherId)
                ?.filter { it.entityType.equals("HOMEWORK", ignoreCase = true) }
                ?.map { it.entityId }
                ?.toSet()
                ?: emptySet()
            val safeRemote = list.filterNot { it.homeworkId in pendingIds }
            if (safeRemote.isNotEmpty()) {
                homeworkDaoProvider()?.upsertHomeworkList(safeRemote.map { it.toEntity() })
            }
            _sessionHomework.value = teacherId to list.sortedByDescending { it.date }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseHomeworkRepo", "refreshHomeworkForTeacher failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    override fun getHomeworkForTeacher(): Flow<List<Homework>> = channelFlow {
        val teacherId = resolveActiveTeacherId()
        if (teacherId == null) {
            clearCache()
            send(emptyList())
            return@channelFlow
        }

        launch(ioDispatcher) {
            refreshHomeworkForTeacher()
        }

        val dao = homeworkDaoProvider()
        if (dao != null) {
            dao.getHomeworkByTeacher(teacherId)
                .map { entities ->
                    val current = resolveActiveTeacherId()
                    if (current == null || current != teacherId) emptyList()
                    else entities.map { it.toDomain() }
                }
                .collect { send(it) }
        } else {
            _sessionHomework
                .map { (owner, list) ->
                    val current = resolveActiveTeacherId()
                    if (current == null || owner != current) emptyList() else list
                }
                .collect { send(it) }
        }
    }.flowOn(ioDispatcher)

    override suspend fun addHomework(
        studentId: String,
        date: String,
        title: String,
        status: HomeworkStatus,
        note: String?
    ): Result<SyncResult<Homework>> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى إعادة تسجيل الدخول."))

        if (title.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("عنوان الواجب مطلوب"))
        }

        val homeworkId = UUID.randomUUID().toString()
        val dto = SupabaseHomeworkDto(
            id = homeworkId,
            teacherId = teacherId,
            studentId = studentId,
            homeworkDate = date.trim(),
            title = title.trim(),
            status = status.toSupabaseStatus(),
            description = note?.trim() ?: ""
        )
        val localHomework = dto.toHomework(teacherId = teacherId)
        val homeworkDao = homeworkDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية لحفظ الواجب."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val nowMillis = System.currentTimeMillis()
        val outboxId = "HOMEWORK_INSERT_${teacherId}_${homeworkId}"
        val outboxOp = OutboxEntity(
            id = outboxId,
            operationType = "INSERT",
            entityType = "HOMEWORK",
            entityId = homeworkId,
            payload = Json.encodeToString(dto),
            createdAt = nowMillis,
            status = "PENDING",
            teacherId = teacherId
        )

        transactionRunner {
            homeworkDao.upsertSingleHomework(localHomework.toEntity())
            outboxDao.insertOperation(outboxOp)
        }
        upsertHomeworkInMemory(teacherId, localHomework)
        outboxScheduler()

        try {
            val homework = remoteDataSource.insertHomework(dto)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء حفظ الواجب."))
            }
            val latestOutbox = outboxDao.getOperationById(outboxId)
            if (latestOutbox == null || latestOutbox.createdAt == nowMillis) {
                transactionRunner {
                    homeworkDao.upsertSingleHomework(homework.toEntity())
                    if (latestOutbox != null) {
                        outboxDao.updateOperation(latestOutbox.copy(status = "SYNCED", lastError = null))
                    }
                }
                upsertHomeworkInMemory(teacherId, homework)
                Result.success(SyncResult(homework, BatchSyncStatus.SAVED_TO_CLOUD))
            } else {
                Result.success(SyncResult(localHomework, BatchSyncStatus.QUEUED_OFFLINE))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabaseHomeworkRepo", "addHomework remote failed, Outbox remains PENDING: ${e.message}")
            Result.success(SyncResult(localHomework, BatchSyncStatus.QUEUED_OFFLINE))
        }
    }

    override suspend fun updateHomework(homework: Homework): Result<Homework> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى إعادة تسجيل الدخول."))

        if (homework.teacherId.isNotBlank() && homework.teacherId != teacherId) {
            return@withContext Result.failure(SecurityException("غير مصرح بتعديل واجب تابع لحساب آخر."))
        }
        if (homework.title.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("عنوان الواجب مطلوب"))
        }

        val dto = SupabaseHomeworkDto(
            id = homework.homeworkId,
            teacherId = teacherId,
            studentId = homework.studentId,
            homeworkDate = homework.date.trim(),
            title = homework.title.trim(),
            status = homework.status.toSupabaseStatus(),
            description = homework.note?.trim() ?: ""
        )

        val localHomework = dto.toHomework(teacherId = teacherId)
        val homeworkDao = homeworkDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية لتعديل الواجب."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val nowMillis = System.currentTimeMillis()
        val outboxId = "HOMEWORK_UPDATE_${teacherId}_${homework.homeworkId}"
        val outboxOp = OutboxEntity(
            id = outboxId,
            operationType = "UPDATE",
            entityType = "HOMEWORK",
            entityId = homework.homeworkId,
            payload = Json.encodeToString(dto),
            createdAt = nowMillis,
            status = "PENDING",
            teacherId = teacherId
        )

        transactionRunner {
            homeworkDao.upsertSingleHomework(localHomework.toEntity())
            outboxDao.insertOperation(outboxOp)
        }
        upsertHomeworkInMemory(teacherId, localHomework)
        outboxScheduler()

        try {
            val result = remoteDataSource.updateHomework(teacherId, dto)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء تعديل الواجب."))
            }
            val latestOutbox = outboxDao.getOperationById(outboxId)
            if (latestOutbox == null || latestOutbox.createdAt == nowMillis) {
                transactionRunner {
                    homeworkDao.upsertSingleHomework(result.toEntity())
                    if (latestOutbox != null) {
                        outboxDao.updateOperation(latestOutbox.copy(status = "SYNCED", lastError = null))
                    }
                }
                upsertHomeworkInMemory(teacherId, result)
                Result.success(result)
            } else {
                Result.success(localHomework)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabaseHomeworkRepo", "updateHomework remote failed, Outbox remains PENDING: ${e.message}")
            Result.success(localHomework)
        }
    }

    override suspend fun deleteHomework(homeworkId: String): Result<Unit> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى إعادة تسجيل الدخول."))

        val homeworkDao = homeworkDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية لحذف الواجب."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val nowMillis = System.currentTimeMillis()
        val outboxId = "HOMEWORK_DELETE_${teacherId}_${homeworkId}"
        val outboxOp = OutboxEntity(
            id = outboxId,
            operationType = "DELETE",
            entityType = "HOMEWORK",
            entityId = homeworkId,
            payload = "{}",
            createdAt = nowMillis,
            status = "PENDING",
            teacherId = teacherId
        )

        transactionRunner {
            homeworkDao.deleteById(teacherId, homeworkId)
            outboxDao.insertOperation(outboxOp)
        }
        val (owner, current) = _sessionHomework.value
        if (owner == teacherId) {
            _sessionHomework.value = teacherId to current.filterNot { it.homeworkId == homeworkId }
        }
        outboxScheduler()

        try {
            remoteDataSource.deleteHomework(teacherId, homeworkId)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء حذف الواجب."))
            }
            val latestOutbox = outboxDao.getOperationById(outboxId)
            if (latestOutbox != null && latestOutbox.createdAt == nowMillis) {
                outboxDao.updateOperation(latestOutbox.copy(status = "SYNCED", lastError = null))
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabaseHomeworkRepo", "deleteHomework remote failed, Outbox remains PENDING: ${e.message}")
            Result.success(Unit)
        }
    }

    override suspend fun getHomeworkById(homeworkId: String): Homework? = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId() ?: return@withContext null
        try {
            val homework = remoteDataSource.fetchHomeworkById(teacherId, homeworkId)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext null
            }
            if (homework != null) {
                val isPending = outboxDaoProvider()
                    ?.getUnsyncedOperationsForTeacher(teacherId)
                    ?.any { it.entityType.equals("HOMEWORK", ignoreCase = true) && it.entityId == homeworkId }
                    ?: false
                if (!isPending) {
                    homeworkDaoProvider()?.upsertSingleHomework(homework.toEntity())
                }
                upsertHomeworkInMemory(teacherId, homework)
            }
            homework ?: homeworkDaoProvider()?.getHomeworkByIdSync(teacherId, homeworkId)?.toDomain()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseHomeworkRepo", "getHomeworkById failed: ${e.message}", e)
            homeworkDaoProvider()?.getHomeworkByIdSync(teacherId, homeworkId)?.toDomain()
        }
    }

    private fun HomeworkSubmission.toLocalEntity(
        cachedAt: Long = System.currentTimeMillis(),
        attachmentBytesBase64: String? = null,
    ): HomeworkSubmissionEntity =
        HomeworkSubmissionEntity(
            submissionId = id,
            teacherId = teacherId,
            studentId = teacherStudentId,
            payload = Json.encodeToString(this),
            cachedAt = cachedAt,
            attachmentBytesBase64 = attachmentBytesBase64,
        )

    private fun HomeworkSubmissionEntity.toLocalDomain(): HomeworkSubmission =
        Json.decodeFromString<HomeworkSubmission>(payload)

    private suspend fun cacheSubmissionRows(
        dao: HomeworkSubmissionDao,
        rows: List<HomeworkSubmission>,
    ) {
        rows.forEach { submission ->
            val existingAttachment = dao.getById(submission.teacherId, submission.id)?.attachmentBytesBase64
            dao.upsert(submission.toLocalEntity(attachmentBytesBase64 = existingAttachment))
        }
    }

    private suspend fun cachedSubmissionFileUri(entity: HomeworkSubmissionEntity): String? {
        val encoded = entity.attachmentBytesBase64 ?: return null
        val bytes = runCatching { Base64.decode(encoded, Base64.NO_WRAP) }.getOrNull() ?: return null
        if (bytes.isEmpty() || bytes.size > 25 * 1024 * 1024) return null
        val context = DatabaseProvider.getApplicationContext()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(entity.submissionId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(32)
        val extension = entity.toLocalDomain().fileName.substringAfterLast('.', "")
            .lowercase().takeIf { it.matches(Regex("[a-z0-9]{1,8}")) } ?: "bin"
        val directory = File(context.cacheDir, "homework_submission_attachments").apply { mkdirs() }
        val file = File(directory, "$digest.$extension")
        if (!file.exists() || file.length() != bytes.size.toLong()) file.writeBytes(bytes)
        return android.net.Uri.fromFile(file).toString()
    }

    private suspend fun cacheSubmissionAttachment(
        dao: HomeworkSubmissionDao,
        entity: HomeworkSubmissionEntity,
        signedUrl: String,
    ) {
        runCatching {
            val connection = URL(signedUrl).openConnection().apply {
                connectTimeout = 15_000
                readTimeout = 30_000
            }
            connection.getInputStream().use { input ->
                val maxBytes = 25 * 1024 * 1024
                val declared = connection.contentLengthLong
                require(declared < 0 || declared <= maxBytes) { "Attachment exceeds offline cache limit." }
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= maxBytes) { "Attachment exceeds offline cache limit." }
                    output.write(buffer, 0, count)
                }
                dao.upsert(
                    entity.copy(
                        attachmentBytesBase64 = Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP),
                        cachedAt = System.currentTimeMillis(),
                    )
                )
            }
        }
    }

    override suspend fun refreshHomeworkSubmissionsForTeacher(): Result<List<HomeworkSubmission>> =
        withContext(ioDispatcher) {
            val teacherId = resolveActiveTeacherId()
                ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى إعادة تسجيل الدخول."))
            val dao = submissionDaoProvider()
                ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى ذاكرة تسليمات الواجب المحلية."))
            try {
                val rows = remoteDataSource.fetchHomeworkSubmissionsForTeacher(teacherId)
                    .filter { it.teacherId == teacherId && it.id.isNotBlank() }
                if (!isStillAuthorized(teacherId)) {
                    return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء تحميل تسليمات الواجب."))
                }
                val pendingIds = outboxDaoProvider()?.getUnsyncedOperationsForTeacher(teacherId)
                    ?.filter { it.entityType.equals("HOMEWORK_SUBMISSION", true) }
                    ?.map { it.entityId }?.toSet().orEmpty()
                val safeRows = rows.filterNot { it.id in pendingIds }
                if (safeRows.isNotEmpty()) cacheSubmissionRows(dao, safeRows)
                val localPending = dao.getForTeacher(teacherId)
                    .filter { it.submissionId in pendingIds }
                    .map { it.toLocalDomain() }
                Result.success((safeRows + localPending).distinctBy { it.id }.sortedByDescending { it.submittedAt })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val cached = runCatching { dao.getForTeacher(teacherId).map { it.toLocalDomain() } }
                    .getOrDefault(emptyList())
                if (cached.isNotEmpty()) Result.success(cached) else Result.failure(e)
            }
        }

    override suspend fun fetchHomeworkSubmissionsForStudent(studentId: String): Result<List<HomeworkSubmission>> =
        withContext(ioDispatcher) {
            val teacherId = resolveActiveTeacherId()
                ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى إعادة تسجيل الدخول."))
            if (studentId.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("معرف الطالب غير صالح."))
            }
            val dao = submissionDaoProvider()
            try {
                val rows = remoteDataSource.fetchHomeworkSubmissionsForStudent(teacherId, studentId)
                    .filter { it.teacherId == teacherId && it.teacherStudentId == studentId }
                if (!isStillAuthorized(teacherId)) {
                    return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء تحميل تسليمات الواجب."))
                }
                val pendingIds = outboxDaoProvider()?.getUnsyncedOperationsForTeacher(teacherId)
                    ?.filter { it.entityType.equals("HOMEWORK_SUBMISSION", true) }
                    ?.map { it.entityId }?.toSet().orEmpty()
                val safeRows = rows.filterNot { it.id in pendingIds }
                if (safeRows.isNotEmpty() && dao != null) cacheSubmissionRows(dao, safeRows)
                val localPending = dao?.getForStudent(teacherId, studentId).orEmpty()
                    .filter { it.submissionId in pendingIds }
                    .map { it.toLocalDomain() }
                Result.success((safeRows + localPending).distinctBy { it.id }.sortedByDescending { it.submittedAt })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val cached = runCatching { dao?.getForStudent(teacherId, studentId).orEmpty().map { it.toLocalDomain() } }
                    .getOrDefault(emptyList())
                if (cached.isNotEmpty()) Result.success(cached) else Result.failure(e)
            }
        }

    override suspend fun reviewHomeworkSubmission(
        submissionId: String,
        score: Double?,
        maxScore: Double?,
        feedback: String?,
        returnToStudent: Boolean,
    ): Result<Unit> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى إعادة تسجيل الدخول."))
        if (submissionId.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("معرف التسليم غير صالح."))
        }
        if ((score == null) != (maxScore == null) ||
            (score != null && (score < 0.0 || maxScore == null || maxScore <= 0.0 || score > maxScore))
        ) {
            return@withContext Result.failure(IllegalArgumentException("تحقق من الدرجة والدرجة النهائية."))
        }
        val cleanFeedback = feedback?.trim()?.takeIf { it.isNotBlank() }
        if ((cleanFeedback?.length ?: 0) > 2000) {
            return@withContext Result.failure(IllegalArgumentException("ملاحظة التصحيح أطول من الحد المسموح."))
        }
        val dao = submissionDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى ذاكرة تسليمات الواجب المحلية."))
        val outbox = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))
        try {
            val existingEntity = dao.getById(teacherId, submissionId)
                ?: return@withContext Result.failure(IllegalStateException("نزّل بيانات التسليم مرة واحدة والإنترنت متاح قبل مراجعته دون إنترنت."))
            val existing = existingEntity.toLocalDomain()
            if (existing.teacherStudentId.isBlank() || existing.teacherId != teacherId) {
                return@withContext Result.failure(SecurityException("التسليم لا يتبع حساب المدرس الحالي."))
            }
            val reviewed = existing.copy(
                status = if (returnToStudent) "RETURNED" else "REVIEWED",
                score = score,
                maxScore = maxScore,
                feedback = cleanFeedback,
                reviewedAt = java.time.Instant.now().toString(),
            )
            val now = System.currentTimeMillis()
            val request = HomeworkSubmissionReviewRequest(
                submissionId = submissionId,
                score = score,
                maxScore = maxScore,
                feedback = cleanFeedback,
                returnToStudent = returnToStudent,
            )
            transactionRunner {
                dao.upsert(reviewed.toLocalEntity(now, existingEntity.attachmentBytesBase64))
                outbox.insertOperation(
                    OutboxEntity(
                        id = "HOMEWORK_SUBMISSION_REVIEW_${teacherId}_$submissionId",
                        operationType = "REVIEW",
                        entityType = "HOMEWORK_SUBMISSION",
                        entityId = submissionId,
                        payload = Json.encodeToString(request),
                        createdAt = now,
                        status = "PENDING",
                        teacherId = teacherId,
                    )
                )
            }
            outboxScheduler()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseHomeworkRepo", "reviewHomeworkSubmission local save failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    override suspend fun publishLearningMaterial(
        studentId: String,
        title: String,
        content: String?,
        resourceUrl: String?,
        shareWithGroup: Boolean,
    ): Result<Unit> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى إعادة تسجيل الدخول."))
        if (studentId.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("معرف الطالب غير صالح."))
        }
        val cleanTitle = title.trim()
        val cleanContent = content?.trim()?.takeIf { it.isNotBlank() }
        val cleanUrl = resourceUrl?.trim()?.takeIf { it.isNotBlank() }
        if (cleanTitle.isEmpty() || cleanTitle.length > 160) {
            return@withContext Result.failure(IllegalArgumentException("عنوان المادة مطلوب وبحد أقصى 160 حرفًا."))
        }
        if (cleanContent == null && cleanUrl == null) {
            return@withContext Result.failure(IllegalArgumentException("أضف شرحًا أو رابطًا للمادة."))
        }
        if ((cleanContent?.length ?: 0) > 5000 ||
            (cleanUrl != null && (!cleanUrl.startsWith("https://", true) || cleanUrl.length > 2000))
        ) {
            return@withContext Result.failure(IllegalArgumentException("تحقق من طول المحتوى أو صحة رابط HTTPS."))
        }
        val outbox = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))
        try {
            val request = CreateTeacherLearningMaterialRequest(
                clientRequestId = UUID.randomUUID().toString(),
                studentId = studentId,
                title = cleanTitle,
                content = cleanContent,
                resourceUrl = cleanUrl,
                shareWithGroup = shareWithGroup,
            )
            val now = System.currentTimeMillis()
            outbox.insertOperation(
                OutboxEntity(
                    id = "LEARNING_MATERIAL_CREATE_${teacherId}_${request.clientRequestId}",
                    operationType = "CREATE",
                    entityType = "LEARNING_MATERIAL",
                    entityId = request.clientRequestId,
                    payload = Json.encodeToString(request),
                    createdAt = now,
                    status = "PENDING",
                    teacherId = teacherId,
                )
            )
            outboxScheduler()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseHomeworkRepo", "publishLearningMaterial local queue failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    override suspend fun createSignedHomeworkSubmissionUrl(
        studentId: String,
        submissionId: String,
    ): Result<String> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى إعادة تسجيل الدخول."))
        try {
            val dao = submissionDaoProvider()
                ?: return@withContext Result.failure(IllegalStateException("ذاكرة تسليمات الواجب غير متاحة."))
            val cachedEntity = dao.getById(teacherId, submissionId)
            val row = cachedEntity?.toLocalDomain()
                ?: remoteDataSource.fetchHomeworkSubmissionsForStudent(teacherId, studentId)
                    .firstOrNull { it.id == submissionId && it.teacherId == teacherId && it.teacherStudentId == studentId }
                    ?: return@withContext Result.failure(SecurityException("التسليم غير موجود ضمن سجلات هذا الطالب."))
            if (row.teacherId != teacherId || row.teacherStudentId != studentId ||
                row.storageBucket != "family-homework-submissions" ||
                !row.storagePath.startsWith(row.familyStudentId + "/") ||
                row.storagePath.contains("..")
            ) {
                return@withContext Result.failure(SecurityException("مسار مرفق التسليم غير صالح."))
            }
            val entity = cachedEntity ?: row.toLocalEntity().also { dao.upsert(it) }
            cachedSubmissionFileUri(entity)?.let { return@withContext Result.success(it) }
            val url = SupabaseClientProvider.client.storage
                .from(row.storageBucket)
                .createSignedUrl(row.storagePath, expiresIn = 5.minutes)
            if (!isStillAuthorized(teacherId)) {
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء تجهيز المرفق."))
            }
            cacheSubmissionAttachment(dao, entity, url)
            Result.success(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
