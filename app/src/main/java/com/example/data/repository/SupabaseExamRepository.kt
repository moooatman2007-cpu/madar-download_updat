package com.example.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.example.core.model.BatchSyncStatus
import com.example.core.model.Exam
import com.example.core.model.ExamSummary
import com.example.core.model.SupabaseExamDto
import com.example.core.model.SyncResult
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.local.DatabaseProvider
import com.example.data.local.dao.ExamDao
import com.example.data.local.dao.OutboxDao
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

interface ExamRemoteDataSource {
    suspend fun fetchExamsForStudent(teacherId: String, studentId: String): List<Exam>
    suspend fun fetchExamsForStudentByMonth(
        teacherId: String,
        studentId: String,
        startDate: String,
        endDate: String
    ): List<Exam>
    suspend fun fetchExamsCountThisMonth(teacherId: String, startDate: String, endDate: String): Int
    suspend fun fetchAllExamsForTeacher(teacherId: String): List<Exam>
    suspend fun insertExam(dto: SupabaseExamDto): Exam
    suspend fun updateExam(teacherId: String, dto: SupabaseExamDto): Exam
    suspend fun deleteExam(teacherId: String, examId: String)
    suspend fun fetchExamById(teacherId: String, examId: String): Exam?
}

class SupabaseExamRemoteDataSource(
    private val client: SupabaseClient = SupabaseClientProvider.client
) : ExamRemoteDataSource {

    override suspend fun fetchExamsForStudent(teacherId: String, studentId: String): List<Exam> {
        return client.postgrest["exams"]
            .select {
                filter {
                    eq("student_id", studentId)
                    eq("teacher_id", teacherId)
                }
                order("date", order = Order.DESCENDING)
            }
            .decodeList<SupabaseExamDto>()
            .map { it.toExam(teacherId = teacherId) }
    }

    override suspend fun fetchExamsForStudentByMonth(
        teacherId: String,
        studentId: String,
        startDate: String,
        endDate: String
    ): List<Exam> {
        return client.postgrest["exams"]
            .select {
                filter {
                    eq("student_id", studentId)
                    eq("teacher_id", teacherId)
                    gte("date", startDate)
                    lte("date", endDate)
                }
                order("date", order = Order.DESCENDING)
            }
            .decodeList<SupabaseExamDto>()
            .map { it.toExam(teacherId = teacherId) }
    }

    override suspend fun fetchExamsCountThisMonth(
        teacherId: String,
        startDate: String,
        endDate: String
    ): Int {
        val result = client.postgrest["exams"].select {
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

    override suspend fun fetchAllExamsForTeacher(teacherId: String): List<Exam> {
        return client.postgrest["exams"]
            .select {
                filter { eq("teacher_id", teacherId) }
                order("date", order = Order.DESCENDING)
            }
            .decodeList<SupabaseExamDto>()
            .map { it.toExam(teacherId = teacherId) }
    }

    override suspend fun insertExam(dto: SupabaseExamDto): Exam {
        val inserted = client.postgrest["exams"]
            .insert(dto) { select() }
            .decodeSingle<SupabaseExamDto>()
        return inserted.toExam(teacherId = dto.teacherId ?: "")
    }

    override suspend fun updateExam(teacherId: String, dto: SupabaseExamDto): Exam {
        val updated = client.postgrest["exams"]
            .update(dto) {
                filter {
                    eq("id", dto.id ?: "")
                    eq("teacher_id", teacherId)
                }
                select()
            }
            .decodeSingle<SupabaseExamDto>()
        return updated.toExam(teacherId = teacherId)
    }

    override suspend fun deleteExam(teacherId: String, examId: String) {
        client.postgrest["exams"].delete {
            filter {
                eq("id", examId)
                eq("teacher_id", teacherId)
            }
        }
    }

    override suspend fun fetchExamById(teacherId: String, examId: String): Exam? {
        return client.postgrest["exams"]
            .select {
                filter {
                    eq("id", examId)
                    eq("teacher_id", teacherId)
                }
            }
            .decodeSingleOrNull<SupabaseExamDto>()
            ?.toExam(teacherId = teacherId)
    }
}

class SupabaseExamRepository(
    private val remoteDataSource: ExamRemoteDataSource = SupabaseExamRemoteDataSource(),
    private val teacherIdProvider: () -> String? = {
        SupabaseClientProvider.mockTeacherId
            ?: try { SupabaseClientProvider.client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }
    },
    private val sessionActiveChecker: (String) -> Boolean = { teacherId ->
        AccountSessionManager.isSessionActive(teacherId)
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val examDaoProvider: () -> ExamDao? = {
        try {
            DatabaseProvider.getDatabase().examDao()
        } catch (e: Exception) {
            Log.e("SupabaseExamRepo", "Failed to obtain ExamDao: ${e.javaClass.simpleName}", e)
            null
        }
    },
    private val outboxDaoProvider: () -> OutboxDao? = {
        try {
            DatabaseProvider.getDatabase().outboxDao()
        } catch (e: Exception) {
            Log.e("SupabaseExamRepo", "Failed to obtain OutboxDao: ${e.javaClass.simpleName}", e)
            null
        }
    },
    private val transactionRunner: suspend (suspend () -> Unit) -> Unit = { block ->
        DatabaseProvider.getDatabase().withTransaction { block() }
    },
    private val outboxScheduler: () -> Unit = {
        try { OutboxSyncScheduler.scheduleSync() } catch (e: Exception) {
            Log.w("SupabaseExamRepo", "OutboxSyncScheduler.scheduleSync failed: ${e.javaClass.simpleName}")
        }
    }
) : ExamRepository {

    private val _sessionExams = MutableStateFlow<Pair<String?, List<Exam>>>(null to emptyList())

    private fun resolveActiveTeacherId(): String? {
        val teacherId = teacherIdProvider()?.takeIf { it.isNotBlank() } ?: return null
        return if (sessionActiveChecker(teacherId)) teacherId else null
    }

    private fun isStillAuthorized(teacherId: String): Boolean =
        sessionActiveChecker(teacherId) && teacherIdProvider() == teacherId

    fun clearCache() {
        _sessionExams.value = null to emptyList()
    }

    private fun replaceScopedExamsInMemory(
        teacherId: String,
        fetched: List<Exam>,
        predicateToReplace: (Exam) -> Boolean
    ) {
        val (owner, current) = _sessionExams.value
        val base = if (owner == teacherId) current.filterNot(predicateToReplace) else emptyList()
        val combined = (fetched + base).distinctBy { it.examId }.sortedByDescending { it.date }
        _sessionExams.value = teacherId to combined
    }

    private fun upsertExamInMemory(teacherId: String, exam: Exam) {
        val (owner, current) = _sessionExams.value
        val base = if (owner == teacherId) current else emptyList()
        _sessionExams.value = teacherId to (listOf(exam) + base.filterNot { it.examId == exam.examId })
            .sortedByDescending { it.date }
    }

    override fun getExamsForStudent(studentId: String): Flow<List<Exam>> = channelFlow {
        val teacherId = resolveActiveTeacherId()
        if (teacherId == null) {
            clearCache()
            send(emptyList())
            return@channelFlow
        }

        val dao = examDaoProvider()
        if (dao != null) {
            dao.getExamsByStudent(teacherId, studentId)
                .map { entities ->
                    val current = resolveActiveTeacherId()
                    if (current == null || current != teacherId) emptyList()
                    else entities.map { it.toDomain() }
                }
                .collect { send(it) }
        } else {
            _sessionExams
                .map { (owner, list) ->
                    val current = resolveActiveTeacherId()
                    if (current == null || owner != current) emptyList()
                    else list.filter { it.studentId == studentId }.sortedByDescending { it.date }
                }
                .collect { send(it) }
        }
    }.flowOn(ioDispatcher)

    override fun getExamsForStudentByMonth(
        studentId: String,
        year: Int,
        month: Int
    ): Flow<List<Exam>> = channelFlow {
        val teacherId = resolveActiveTeacherId()
        if (teacherId == null) {
            clearCache()
            send(emptyList())
            return@channelFlow
        }

        val dateRange = DateUtils.getMonthDateRange(year, month)
        val startDate = dateRange.startDate
        val endDate = dateRange.endDate

        val dao = examDaoProvider()
        if (dao != null) {
            dao.getExamsByStudentAndRange(teacherId, studentId, startDate, endDate)
                .map { entities ->
                    val current = resolveActiveTeacherId()
                    if (current == null || current != teacherId) emptyList()
                    else entities.map { it.toDomain() }
                }
                .collect { send(it) }
        } else {
            _sessionExams
                .map { (owner, list) ->
                    val current = resolveActiveTeacherId()
                    if (current == null || owner != current) emptyList()
                    else list.filter { it.studentId == studentId && it.date in startDate..endDate }
                        .sortedByDescending { it.date }
                }
                .collect { send(it) }
        }
    }.flowOn(ioDispatcher)

    override suspend fun refreshExamsForStudent(studentId: String): Result<Unit> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))
        try {
            val list = remoteDataSource.fetchExamsForStudent(teacherId, studentId)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة."))
            }
            val pendingIds = outboxDaoProvider()
                ?.getUnsyncedOperationsForTeacher(teacherId)
                ?.filter { it.entityType.equals("EXAM", ignoreCase = true) }
                ?.map { it.entityId }
                ?.toSet()
                ?: emptySet()
            val safeRemote = list.filterNot { it.examId in pendingIds }
            if (safeRemote.isNotEmpty()) {
                examDaoProvider()?.upsertExams(safeRemote.map { it.toEntity() })
            }
            replaceScopedExamsInMemory(teacherId, safeRemote) {
                it.studentId == studentId && it.examId !in pendingIds
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabaseExamRepository", "refreshExamsForStudent failed: ${e.javaClass.simpleName}")
            Result.failure(e)
        }
    }

    override suspend fun fetchExamsForStudentByMonthResult(
        studentId: String,
        year: Int,
        month: Int
    ): Result<List<Exam>> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        val dateRange = DateUtils.getMonthDateRange(year, month)
        val startDate = dateRange.startDate
        val endDate = dateRange.endDate

        try {
            val list = remoteDataSource.fetchExamsForStudentByMonth(teacherId, studentId, startDate, endDate)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب الامتحانات."))
            }
            val pendingIds = outboxDaoProvider()
                ?.getUnsyncedOperationsForTeacher(teacherId)
                ?.filter { it.entityType.equals("EXAM", ignoreCase = true) }
                ?.map { it.entityId }
                ?.toSet()
                ?: emptySet()
            val safeRemote = list.filterNot { it.examId in pendingIds }
            if (safeRemote.isNotEmpty()) {
                examDaoProvider()?.upsertExams(safeRemote.map { it.toEntity() })
            }
            replaceScopedExamsInMemory(teacherId, safeRemote) {
                it.studentId == studentId && it.date in startDate..endDate && it.examId !in pendingIds
            }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val cached = examDaoProvider()
                ?.getExamsByStudentAndRangeSync(teacherId, studentId, startDate, endDate)
                ?.map { it.toDomain() }
                ?: emptyList()
            if (cached.isNotEmpty()) {
                Result.success(cached)
            } else {
                Log.e("SupabaseExamRepo", "fetchExamsForStudentByMonthResult failed: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    override suspend fun getExamSummaryForStudent(
        studentId: String,
        year: Int,
        month: Int
    ): ExamSummary {
        val list = fetchExamsForStudentByMonthResult(studentId, year, month).getOrNull() ?: emptyList()
        if (list.isEmpty()) return ExamSummary()

        val totalCount = list.size
        val avgScore = list.map { it.score }.average()
        val percentages = list.map { if (it.maxScore > 0) (it.score / it.maxScore) * 100.0 else 0.0 }
        val avgPct = percentages.average().toFloat()
        val highestPct = percentages.maxOrNull()?.toFloat() ?: 0f
        val lowestPct = percentages.minOrNull()?.toFloat() ?: 0f

        return ExamSummary(
            totalCount = totalCount,
            averageScore = avgScore,
            averagePercentage = avgPct,
            highestPercentage = highestPct,
            lowestPercentage = lowestPct
        )
    }

    override suspend fun fetchExamsCountThisMonthResult(year: Int, month: Int): Result<Int> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        try {
            val dateRange = DateUtils.getMonthDateRange(year, month)
            val count = remoteDataSource.fetchExamsCountThisMonth(teacherId, dateRange.startDate, dateRange.endDate)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة."))
            }
            Result.success(count)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseExamRepo", "fetchExamsCountThisMonthResult failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    override suspend fun getExamsCountThisMonth(year: Int, month: Int): Int {
        return fetchExamsCountThisMonthResult(year, month).getOrDefault(0)
    }

    override suspend fun refreshAllExamsForTeacher(): Result<List<Exam>> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        try {
            val list = remoteDataSource.fetchAllExamsForTeacher(teacherId)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب الامتحانات."))
            }
            val pendingIds = outboxDaoProvider()
                ?.getUnsyncedOperationsForTeacher(teacherId)
                ?.filter { it.entityType.equals("EXAM", ignoreCase = true) }
                ?.map { it.entityId }
                ?.toSet()
                ?: emptySet()
            val safeRemote = list.filterNot { it.examId in pendingIds }
            if (safeRemote.isNotEmpty()) {
                examDaoProvider()?.upsertExams(safeRemote.map { it.toEntity() })
            }
            _sessionExams.value = teacherId to list.sortedByDescending { it.date }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseExamRepo", "refreshAllExamsForTeacher failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    override fun getAllExamsForTeacher(): Flow<List<Exam>> = channelFlow {
        val teacherId = resolveActiveTeacherId()
        if (teacherId == null) {
            clearCache()
            send(emptyList())
            return@channelFlow
        }

        val dao = examDaoProvider()
        if (dao != null) {
            dao.getAllExamsByTeacher(teacherId)
                .map { entities ->
                    val current = resolveActiveTeacherId()
                    if (current == null || current != teacherId) emptyList()
                    else entities.map { it.toDomain() }
                }
                .collect { send(it) }
        } else {
            _sessionExams
                .map { (owner, list) ->
                    val current = resolveActiveTeacherId()
                    if (current == null || owner != current) emptyList() else list
                }
                .collect { send(it) }
        }
    }.flowOn(ioDispatcher)

    override suspend fun addExam(
        studentId: String,
        date: String,
        examName: String,
        subject: String?,
        score: Double,
        maxScore: Double,
        note: String?
    ): Result<SyncResult<Exam>> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى إعادة تسجيل الدخول."))

        if (examName.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("اسم الامتحان مطلوب"))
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

        val examId = UUID.randomUUID().toString()
        val dto = SupabaseExamDto(
            id = examId,
            teacherId = teacherId,
            studentId = studentId,
            date = date.trim(),
            examName = examName.trim(),
            subject = subject?.trim()?.ifBlank { null },
            score = score,
            maxScore = maxScore,
            note = note?.trim()?.ifBlank { null }
        )
        val localExam = dto.toExam(teacherId = teacherId)
        val examDao = examDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية لحفظ الامتحان."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val nowMillis = System.currentTimeMillis()
        val outboxId = "EXAM_INSERT_${teacherId}_${examId}"
        val outboxOp = OutboxEntity(
            id = outboxId,
            operationType = "INSERT",
            entityType = "EXAM",
            entityId = examId,
            payload = Json.encodeToString(dto),
            createdAt = nowMillis,
            status = "PENDING",
            teacherId = teacherId
        )

        transactionRunner {
            examDao.upsertSingleExam(localExam.toEntity())
            outboxDao.insertOperation(outboxOp)
        }
        upsertExamInMemory(teacherId, localExam)
        outboxScheduler()

        try {
            val exam = remoteDataSource.insertExam(dto)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء حفظ الامتحان."))
            }
            val latestOutbox = outboxDao.getOperationById(outboxId)
            if (latestOutbox == null || latestOutbox.createdAt == nowMillis) {
                transactionRunner {
                    examDao.upsertSingleExam(exam.toEntity())
                    if (latestOutbox != null) {
                        outboxDao.updateOperation(latestOutbox.copy(status = "SYNCED", lastError = null))
                    }
                }
                upsertExamInMemory(teacherId, exam)
                Result.success(SyncResult(exam, BatchSyncStatus.SAVED_TO_CLOUD))
            } else {
                Result.success(SyncResult(localExam, BatchSyncStatus.QUEUED_OFFLINE))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabaseExamRepo", "addExam remote failed, Outbox remains PENDING: ${e.message}")
            Result.success(SyncResult(localExam, BatchSyncStatus.QUEUED_OFFLINE))
        }
    }

    override suspend fun updateExam(exam: Exam): Result<Exam> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى إعادة تسجيل الدخول."))

        if (exam.teacherId.isNotBlank() && exam.teacherId != teacherId) {
            return@withContext Result.failure(SecurityException("غير مصرح بتعديل امتحان تابع لحساب آخر."))
        }
        if (exam.examName.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("اسم الامتحان مطلوب"))
        }
        if (exam.maxScore <= 0.0) {
            return@withContext Result.failure(IllegalArgumentException("الدرجة الكاملة يجب أن تكون أكبر من صفر"))
        }
        if (exam.score < 0.0) {
            return@withContext Result.failure(IllegalArgumentException("الدرجة لا يمكن أن تكون سالبة"))
        }
        if (exam.score > exam.maxScore) {
            return@withContext Result.failure(IllegalArgumentException("الدرجة لا يمكن أن تكون أكبر من الدرجة الكاملة"))
        }

        val dto = SupabaseExamDto(
            id = exam.examId,
            teacherId = teacherId,
            studentId = exam.studentId,
            date = exam.date.trim(),
            examName = exam.examName.trim(),
            subject = exam.subject?.trim()?.ifBlank { null },
            score = exam.score,
            maxScore = exam.maxScore,
            note = exam.note?.trim()?.ifBlank { null }
        )

        val localExam = dto.toExam(teacherId = teacherId)
        val examDao = examDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية لتعديل الامتحان."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val nowMillis = System.currentTimeMillis()
        val outboxId = "EXAM_UPDATE_${teacherId}_${exam.examId}"
        val outboxOp = OutboxEntity(
            id = outboxId,
            operationType = "UPDATE",
            entityType = "EXAM",
            entityId = exam.examId,
            payload = Json.encodeToString(dto),
            createdAt = nowMillis,
            status = "PENDING",
            teacherId = teacherId
        )

        transactionRunner {
            examDao.upsertSingleExam(localExam.toEntity())
            outboxDao.insertOperation(outboxOp)
        }
        upsertExamInMemory(teacherId, localExam)
        outboxScheduler()

        try {
            val updated = remoteDataSource.updateExam(teacherId, dto)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء تعديل الامتحان."))
            }
            val latestOutbox = outboxDao.getOperationById(outboxId)
            if (latestOutbox == null || latestOutbox.createdAt == nowMillis) {
                transactionRunner {
                    examDao.upsertSingleExam(updated.toEntity())
                    if (latestOutbox != null) {
                        outboxDao.updateOperation(latestOutbox.copy(status = "SYNCED", lastError = null))
                    }
                }
                upsertExamInMemory(teacherId, updated)
                Result.success(updated)
            } else {
                Result.success(localExam)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabaseExamRepo", "updateExam remote failed, Outbox remains PENDING: ${e.message}")
            Result.success(localExam)
        }
    }

    override suspend fun deleteExam(examId: String): Result<Unit> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى إعادة تسجيل الدخول."))

        val examDao = examDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية لحذف الامتحان."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val nowMillis = System.currentTimeMillis()
        val outboxId = "EXAM_DELETE_${teacherId}_${examId}"
        val outboxOp = OutboxEntity(
            id = outboxId,
            operationType = "DELETE",
            entityType = "EXAM",
            entityId = examId,
            payload = "{}",
            createdAt = nowMillis,
            status = "PENDING",
            teacherId = teacherId
        )

        transactionRunner {
            examDao.deleteById(teacherId, examId)
            outboxDao.insertOperation(outboxOp)
        }
        val (owner, current) = _sessionExams.value
        if (owner == teacherId) {
            _sessionExams.value = teacherId to current.filterNot { it.examId == examId }
        }
        outboxScheduler()

        try {
            remoteDataSource.deleteExam(teacherId, examId)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء حذف الامتحان."))
            }
            val latestOutbox = outboxDao.getOperationById(outboxId)
            if (latestOutbox != null && latestOutbox.createdAt == nowMillis) {
                outboxDao.updateOperation(latestOutbox.copy(status = "SYNCED", lastError = null))
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabaseExamRepo", "deleteExam remote failed, Outbox remains PENDING: ${e.message}")
            Result.success(Unit)
        }
    }

    override suspend fun getExamById(examId: String): Exam? = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId() ?: return@withContext null
        try {
            val exam = remoteDataSource.fetchExamById(teacherId, examId)
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext null
            }
            if (exam != null) {
                val isPending = outboxDaoProvider()
                    ?.getUnsyncedOperationsForTeacher(teacherId)
                    ?.any { it.entityType.equals("EXAM", ignoreCase = true) && it.entityId == examId }
                    ?: false
                if (!isPending) {
                    examDaoProvider()?.upsertSingleExam(exam.toEntity())
                }
                upsertExamInMemory(teacherId, exam)
            }
            exam ?: examDaoProvider()?.getExamByIdSync(teacherId, examId)?.toDomain()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseExamRepo", "getExamById failed: ${e.message}", e)
            examDaoProvider()?.getExamByIdSync(teacherId, examId)?.toDomain()
        }
    }
}
