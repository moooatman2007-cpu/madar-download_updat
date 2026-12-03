package com.example.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.example.core.model.BatchSyncStatus
import com.example.core.model.InsertStudentRequest
import com.example.core.model.SoftDeleteStudentRequest
import com.example.core.model.Student
import com.example.core.model.SupabaseStudentInsertDto
import com.example.core.model.SyncResult
import com.example.core.model.TeacherStats
import com.example.core.model.UpdateStudentOnlineDto
import com.example.core.model.UpdateStudentRequest
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.local.DatabaseProvider
import com.example.data.local.dao.OutboxDao
import com.example.data.local.dao.StudentDao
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
import java.util.UUID

interface StudentRemoteDataSource {
    suspend fun fetchStudents(teacherId: String): List<Student>
    suspend fun fetchStudentById(teacherId: String, studentId: String): Student?
    suspend fun fetchStudentByCode(teacherId: String, studentCode: String): Student?
    suspend fun insertStudent(dto: SupabaseStudentInsertDto): Student
    suspend fun updateStudent(teacherId: String, studentId: String, request: UpdateStudentOnlineDto): Student
    suspend fun softDeleteStudent(teacherId: String, studentId: String, deletedAtIso: String)
}

class SupabaseStudentRemoteDataSource(
    private val client: SupabaseClient = SupabaseClientProvider.client
) : StudentRemoteDataSource {
    override suspend fun fetchStudents(teacherId: String): List<Student> {
        return client.postgrest["students"]
            .select {
                filter {
                    eq("teacher_id", teacherId)
                    exact("deleted_at", null)
                }
                order("created_at", order = Order.DESCENDING)
            }
            .decodeList<Student>()
    }

    override suspend fun fetchStudentById(teacherId: String, studentId: String): Student? {
        return client.postgrest["students"]
            .select {
                filter {
                    eq("id", studentId)
                    eq("teacher_id", teacherId)
                    exact("deleted_at", null)
                }
            }
            .decodeSingleOrNull<Student>()
    }

    override suspend fun fetchStudentByCode(teacherId: String, studentCode: String): Student? {
        return client.postgrest["students"]
            .select {
                filter {
                    eq("teacher_id", teacherId)
                    eq("student_code", studentCode)
                    exact("deleted_at", null)
                }
            }
            .decodeSingleOrNull<Student>()
    }

    override suspend fun insertStudent(dto: SupabaseStudentInsertDto): Student {
        return client.postgrest["students"]
            .insert(dto) {
                select()
            }
            .decodeSingle<Student>()
    }

    override suspend fun updateStudent(
        teacherId: String,
        studentId: String,
        request: UpdateStudentOnlineDto
    ): Student {
        return client.postgrest["students"]
            .update(request) {
                filter {
                    eq("id", studentId)
                    eq("teacher_id", teacherId)
                    exact("deleted_at", null)
                }
                select()
            }
            .decodeSingle<Student>()
    }

    override suspend fun softDeleteStudent(teacherId: String, studentId: String, deletedAtIso: String) {
        client.postgrest["students"]
            .update(SoftDeleteStudentRequest(deletedAt = deletedAtIso)) {
                filter {
                    eq("id", studentId)
                    eq("teacher_id", teacherId)
                }
            }
    }
}

class SupabaseStudentRepository(
    private val remoteDataSource: StudentRemoteDataSource = SupabaseStudentRemoteDataSource(),
    private val teacherIdProvider: () -> String? = {
        SupabaseClientProvider.mockTeacherId
            ?: try { SupabaseClientProvider.client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }
    },
    private val sessionActiveChecker: (String) -> Boolean = { teacherId ->
        AccountSessionManager.isSessionActive(teacherId)
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val studentDaoProvider: () -> StudentDao? = {
        try {
            DatabaseProvider.getDatabase().studentDao()
        } catch (e: Exception) {
            Log.e("SupabaseStudentRepo", "Failed to obtain StudentDao: ${e.javaClass.simpleName}", e)
            null
        }
    },
    private val outboxDaoProvider: () -> OutboxDao? = {
        try {
            DatabaseProvider.getDatabase().outboxDao()
        } catch (e: Exception) {
            Log.e("SupabaseStudentRepo", "Failed to obtain OutboxDao: ${e.javaClass.simpleName}", e)
            null
        }
    },
    private val transactionRunner: suspend (suspend () -> Unit) -> Unit = { block ->
        DatabaseProvider.getDatabase().withTransaction { block() }
    },
    private val outboxScheduler: () -> Unit = {
        try { OutboxSyncScheduler.scheduleSync() } catch (e: Exception) {
            Log.w("SupabaseStudentRepo", "OutboxSyncScheduler.scheduleSync failed: ${e.javaClass.simpleName}")
        }
    }
) : StudentRepository {

    // In-memory session-only state scoped strictly to the active teacherId (never persisted to Room/SQLite).
    private val _sessionStudents = MutableStateFlow<Pair<String?, List<Student>>>(null to emptyList())

    private fun resolveActiveTeacherId(): String? {
        val teacherId = teacherIdProvider()?.takeIf { it.isNotBlank() } ?: return null
        return if (sessionActiveChecker(teacherId)) teacherId else null
    }

    fun clearCache() {
        _sessionStudents.value = null to emptyList()
    }

    internal fun updateStudentInMemory(student: Student) {
        val teacherId = resolveActiveTeacherId() ?: return
        if (!student.teacherId.isNullOrBlank() && student.teacherId != teacherId) return

        val (currentOwner, currentList) = _sessionStudents.value
        if (currentOwner != teacherId) {
            _sessionStudents.value = teacherId to listOf(student)
            return
        }
        val mutable = currentList.toMutableList()
        val idx = mutable.indexOfFirst { it.studentId == student.studentId }
        if (idx >= 0) {
            mutable[idx] = student
        } else {
            mutable.add(0, student)
        }
        _sessionStudents.value = teacherId to mutable
    }

    override suspend fun refreshStudents(): Result<List<Student>> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
        if (teacherId == null) {
            clearCache()
            return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))
        }

        try {
            val fetched = remoteDataSource.fetchStudents(teacherId)

            // Reject late response if session changed or ended during flight
            if (!sessionActiveChecker(teacherId) || teacherIdProvider() != teacherId) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب بيانات الطلاب."))
            }

            val activeStudents = fetched.filter {
                it.deletedAt == null && (it.teacherId.isNullOrBlank() || it.teacherId == teacherId)
            }
            val pendingIds = outboxDaoProvider()
                ?.getUnsyncedOperationsForTeacher(teacherId)
                ?.filter { it.entityType.equals("STUDENT", ignoreCase = true) }
                ?.map { it.entityId }
                ?.toSet()
                ?: emptySet()

            val safeRemoteList = activeStudents.filterNot { it.studentId in pendingIds }
            if (safeRemoteList.isNotEmpty()) {
                studentDaoProvider()?.upsertStudents(safeRemoteList.map { it.toEntity() })
            }

            val (currentOwner, currentList) = _sessionStudents.value
            val pendingLocal = if (currentOwner == teacherId) {
                currentList.filter { it.studentId in pendingIds }
            } else {
                emptyList()
            }
            val combined = (pendingLocal + safeRemoteList).distinctBy { it.studentId }
            _sessionStudents.value = teacherId to combined
            Result.success(combined)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (_sessionStudents.value.first != teacherId) {
                clearCache()
            }
            Log.e("SupabaseStudentRepo", "Online fetchStudents failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun fetchStudents(forceRefresh: Boolean = true): List<Student> {
        return refreshStudents().getOrDefault(emptyList())
    }

    override fun getStudents(): Flow<List<Student>> = channelFlow {
        val activeTeacherId = resolveActiveTeacherId()
        if (activeTeacherId == null) {
            clearCache()
            send(emptyList())
            return@channelFlow
        }

        val dao = studentDaoProvider()
        if (dao != null) {
            dao.getAllStudents(activeTeacherId)
                .map { entities ->
                    val current = resolveActiveTeacherId()
                    if (current == null || current != activeTeacherId) emptyList()
                    else entities.map { it.toDomain() }
                }
                .collect { send(it) }
        } else {
            _sessionStudents
                .map { (ownerId, list) ->
                    val current = resolveActiveTeacherId()
                    if (current == null || ownerId != current) emptyList()
                    else list
                }
                .collect { send(it) }
        }
    }.flowOn(ioDispatcher)

    override fun getStudentsByGrade(gradeId: String): Flow<List<Student>> {
        return getStudents().map { list ->
            list.filter { it.gradeId == gradeId }
        }
    }

    override suspend fun fetchStudentById(studentId: String): Result<Student?> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        try {
            val student = remoteDataSource.fetchStudentById(teacherId, studentId)
            if (!sessionActiveChecker(teacherId) || teacherIdProvider() != teacherId) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب بيانات الطالب."))
            }
            if (student != null && student.deletedAt == null && (student.teacherId.isNullOrBlank() || student.teacherId == teacherId)) {
                val isPending = outboxDaoProvider()
                    ?.getUnsyncedOperationsForTeacher(teacherId)
                    ?.any { it.entityType.equals("STUDENT", ignoreCase = true) && it.entityId == studentId }
                    ?: false
                if (!isPending) {
                    studentDaoProvider()?.upsertStudent(student.toEntity())
                    updateStudentInMemory(student)
                    Result.success(student)
                } else {
                    val local = studentDaoProvider()?.getStudentByIdSync(teacherId, studentId)?.toDomain()
                    Result.success(local ?: student)
                }
            } else {
                val local = studentDaoProvider()?.getStudentByIdSync(teacherId, studentId)?.toDomain()
                Result.success(local)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val local = studentDaoProvider()?.getStudentByIdSync(teacherId, studentId)?.toDomain()
            if (local != null) {
                Result.success(local)
            } else {
                Log.e("SupabaseStudentRepo", "fetchStudentById failed: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    override suspend fun getStudentById(studentId: String): Student? {
        return fetchStudentById(studentId).getOrNull()
    }

    override suspend fun getStudentByCode(studentCode: String): Student? = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId() ?: return@withContext null
        val normalized = studentCode.trim()
        if (normalized.isEmpty()) return@withContext null

        try {
            val student = remoteDataSource.fetchStudentByCode(teacherId, normalized)
            if (!sessionActiveChecker(teacherId) || teacherIdProvider() != teacherId) {
                clearCache()
                return@withContext null
            }
            if (student != null && student.deletedAt == null && (student.teacherId.isNullOrBlank() || student.teacherId == teacherId)) {
                val isPending = outboxDaoProvider()
                    ?.getUnsyncedOperationsForTeacher(teacherId)
                    ?.any { it.entityType.equals("STUDENT", ignoreCase = true) && it.entityId == student.studentId }
                    ?: false
                if (!isPending) {
                    studentDaoProvider()?.upsertStudent(student.toEntity())
                }
                updateStudentInMemory(student)
                student
            } else {
                studentDaoProvider()?.getStudentByCodeSync(teacherId, normalized)?.toDomain()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseStudentRepo", "getStudentByCode failed: ${e.message}", e)
            studentDaoProvider()?.getStudentByCodeSync(teacherId, normalized)?.toDomain()
        }
    }

    override suspend fun addStudent(
        fullName: String,
        gradeId: String,
        parentPhone: String,
        hasWhatsApp: Boolean,
        alternativePhone: String?
    ): Result<SyncResult<Student>> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        val generatedId = UUID.randomUUID().toString()
        val trimmedName = fullName.trim()
        val trimmedPhone = parentPhone.trim()
        val trimmedAltPhone = alternativePhone?.trim()?.ifBlank { null }
        val dto = SupabaseStudentInsertDto(
            id = generatedId,
            teacherId = teacherId,
            gradeId = gradeId,
            fullName = trimmedName,
            parentPhone = trimmedPhone,
            hasWhatsApp = hasWhatsApp,
            alternativePhone = trimmedAltPhone
        )
        val localStudent = Student(
            studentId = generatedId,
            teacherId = teacherId,
            gradeId = gradeId,
            fullName = trimmedName,
            parentPhone = trimmedPhone,
            hasWhatsApp = hasWhatsApp,
            alternativePhone = trimmedAltPhone
        )
        val studentDao = studentDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية لحفظ الطالب."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val nowMillis = System.currentTimeMillis()
        val outboxId = "STUDENT_INSERT_${teacherId}_${generatedId}"
        val insertReq = InsertStudentRequest(
            id = generatedId,
            teacherId = teacherId,
            gradeId = gradeId,
            fullName = trimmedName,
            parentPhone = trimmedPhone,
            hasWhatsApp = hasWhatsApp,
            alternativePhone = trimmedAltPhone
        )
        val outboxOp = OutboxEntity(
            id = outboxId,
            operationType = "INSERT",
            entityType = "STUDENT",
            entityId = generatedId,
            payload = Json.encodeToString(insertReq),
            createdAt = nowMillis,
            status = "PENDING",
            teacherId = teacherId
        )

        transactionRunner {
            studentDao.upsertStudent(localStudent.toEntity())
            outboxDao.insertOperation(outboxOp)
        }
        val (currentOwner, currentList) = _sessionStudents.value
        val baseList = if (currentOwner == teacherId) currentList else emptyList()
        _sessionStudents.value = teacherId to (listOf(localStudent) + baseList.filterNot { it.studentId == generatedId })
        outboxScheduler()

        try {
            val insertedStudent = remoteDataSource.insertStudent(dto)

            if (!sessionActiveChecker(teacherId) || teacherIdProvider() != teacherId) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء حفظ الطالب."))
            }

            if (insertedStudent.studentCode.isBlank()) {
                return@withContext Result.success(SyncResult(localStudent, BatchSyncStatus.QUEUED_OFFLINE))
            }

            val latestOutbox = outboxDao.getOperationById(outboxId)
            if (latestOutbox == null || latestOutbox.createdAt == nowMillis) {
                transactionRunner {
                    studentDao.upsertStudent(insertedStudent.toEntity())
                    if (latestOutbox != null) {
                        outboxDao.updateOperation(latestOutbox.copy(status = "SYNCED", lastError = null))
                    }
                }
                updateStudentInMemory(insertedStudent)
                Result.success(SyncResult(insertedStudent, BatchSyncStatus.SAVED_TO_CLOUD))
            } else {
                Result.success(SyncResult(localStudent, BatchSyncStatus.QUEUED_OFFLINE))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabaseStudentRepo", "addStudent remote failed, Outbox remains PENDING: ${e.message}")
            Result.success(SyncResult(localStudent, BatchSyncStatus.QUEUED_OFFLINE))
        }
    }

    override suspend fun updateStudent(student: Student): Result<Student> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        if (!student.teacherId.isNullOrBlank() && student.teacherId != teacherId) {
            return@withContext Result.failure(SecurityException("غير مصرح بتعديل بيانات طالب تابع لحساب آخر."))
        }

        val trimmedStudent = student.copy(
            teacherId = teacherId,
            fullName = student.fullName.trim(),
            parentPhone = student.parentPhone.trim(),
            alternativePhone = student.alternativePhone?.trim()?.ifBlank { null }
        )
        val request = UpdateStudentOnlineDto(
            gradeId = trimmedStudent.gradeId,
            fullName = trimmedStudent.fullName,
            parentPhone = trimmedStudent.parentPhone,
            hasWhatsApp = trimmedStudent.hasWhatsApp,
            alternativePhone = trimmedStudent.alternativePhone,
            groupId = trimmedStudent.groupId
        )
        val outboxReq = UpdateStudentRequest(
            gradeId = trimmedStudent.gradeId,
            fullName = trimmedStudent.fullName,
            parentPhone = trimmedStudent.parentPhone,
            hasWhatsApp = trimmedStudent.hasWhatsApp,
            alternativePhone = trimmedStudent.alternativePhone,
            groupId = trimmedStudent.groupId
        )

        val studentDao = studentDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية لتحديث الطالب."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val nowMillis = System.currentTimeMillis()
        val outboxId = "STUDENT_UPDATE_${teacherId}_${trimmedStudent.studentId}"
        val outboxOp = OutboxEntity(
            id = outboxId,
            operationType = "UPDATE",
            entityType = "STUDENT",
            entityId = trimmedStudent.studentId,
            payload = Json.encodeToString(outboxReq),
            createdAt = nowMillis,
            status = "PENDING",
            teacherId = teacherId
        )

        transactionRunner {
            studentDao.upsertStudent(trimmedStudent.toEntity())
            outboxDao.insertOperation(outboxOp)
        }
        updateStudentInMemory(trimmedStudent)
        outboxScheduler()

        try {
            val updatedFromServer = remoteDataSource.updateStudent(teacherId, trimmedStudent.studentId, request)

            if (!sessionActiveChecker(teacherId) || teacherIdProvider() != teacherId) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء تحديث بيانات الطالب."))
            }

            val reconciled = if (updatedFromServer.studentCode.isBlank() && trimmedStudent.studentCode.isNotBlank()) {
                updatedFromServer.copy(studentCode = trimmedStudent.studentCode)
            } else {
                updatedFromServer
            }

            val latestOutbox = outboxDao.getOperationById(outboxId)
            if (latestOutbox == null || latestOutbox.createdAt == nowMillis) {
                transactionRunner {
                    studentDao.upsertStudent(reconciled.toEntity())
                    if (latestOutbox != null) {
                        outboxDao.updateOperation(latestOutbox.copy(status = "SYNCED", lastError = null))
                    }
                }
                updateStudentInMemory(reconciled)
                Result.success(reconciled)
            } else {
                Result.success(trimmedStudent)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabaseStudentRepo", "updateStudent remote failed, Outbox remains PENDING: ${e.message}")
            Result.success(trimmedStudent)
        }
    }

    override suspend fun deleteStudent(studentId: String): Result<SyncResult<Unit>> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        val studentDao = studentDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية لحذف الطالب."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val nowIso = OffsetDateTime.now().toString()
        val nowMillis = System.currentTimeMillis()
        val outboxId = "STUDENT_DELETE_${teacherId}_${studentId}"
        val outboxOp = OutboxEntity(
            id = outboxId,
            operationType = "DELETE",
            entityType = "STUDENT",
            entityId = studentId,
            payload = Json.encodeToString(SoftDeleteStudentRequest(deletedAt = nowIso)),
            createdAt = nowMillis,
            status = "PENDING",
            teacherId = teacherId
        )

        transactionRunner {
            studentDao.deleteStudentById(teacherId, studentId)
            outboxDao.insertOperation(outboxOp)
        }
        val (currentOwner, currentList) = _sessionStudents.value
        if (currentOwner == teacherId) {
            _sessionStudents.value = teacherId to currentList.filterNot { it.studentId == studentId }
        }
        outboxScheduler()

        try {
            remoteDataSource.softDeleteStudent(teacherId, studentId, nowIso)

            if (!sessionActiveChecker(teacherId) || teacherIdProvider() != teacherId) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء حذف الطالب."))
            }

            val latestOutbox = outboxDao.getOperationById(outboxId)
            if (latestOutbox != null && latestOutbox.createdAt == nowMillis) {
                outboxDao.updateOperation(latestOutbox.copy(status = "SYNCED", lastError = null))
            }

            Result.success(SyncResult(Unit, BatchSyncStatus.SAVED_TO_CLOUD))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabaseStudentRepo", "deleteStudent remote failed, Outbox remains PENDING: ${e.message}")
            Result.success(SyncResult(Unit, BatchSyncStatus.QUEUED_OFFLINE))
        }
    }

    override fun searchStudents(query: String, gradeId: String?): Flow<List<Student>> {
        return getStudents().map { list ->
            list.filter { student ->
                val matchesGrade = gradeId == null || student.gradeId == gradeId
                val q = query.trim().lowercase()
                val matchesQuery = q.isEmpty() ||
                    student.fullName.lowercase().contains(q) ||
                    student.studentCode.lowercase().contains(q) ||
                    student.parentPhone.contains(q)
                matchesGrade && matchesQuery
            }
        }
    }

    override fun getStats(): Flow<TeacherStats> {
        return getStudents().map { list ->
            val activeList = list.filter { it.deletedAt == null }
            val gradeCounts = activeList.groupBy { it.gradeId }.mapValues { it.value.size }
            TeacherStats(
                totalStudents = activeList.size,
                gradeCounts = gradeCounts,
                whatsappEnabledCount = activeList.count { it.hasWhatsApp },
                hasAlternativePhoneCount = activeList.count { !it.alternativePhone.isNullOrBlank() }
            )
        }
    }
}
