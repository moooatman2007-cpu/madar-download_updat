package com.example.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.example.core.model.BatchSyncStatus
import com.example.core.model.InsertStudentRequest
import com.example.core.model.SoftDeleteStudentRequest
import com.example.core.model.RestoreStudentRequest
import com.example.core.model.Student
import com.example.core.model.StudentLinkInvitation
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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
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
    suspend fun restoreStudent(teacherId: String, studentId: String) {
        throw UnsupportedOperationException("Restore is not supported by this remote data source.")
    }
}

class SupabaseStudentRemoteDataSource(
    private val client: SupabaseClient = SupabaseClientProvider.client
) : StudentRemoteDataSource {
    override suspend fun fetchStudents(teacherId: String): List<Student> {
        return client.postgrest["students"]
            .select {
                filter {
                    eq("teacher_id", teacherId)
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

    override suspend fun restoreStudent(teacherId: String, studentId: String) {
        client.postgrest["students"]
            .update(RestoreStudentRequest()) {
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

    override suspend fun createStudentLinkInvitation(
        studentId: String,
        ttlHours: Int,
    ): Result<StudentLinkInvitation> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))
        if (SupabaseClientProvider.mockTeacherId != null) {
            return@withContext Result.failure(IllegalStateException("أكمل تسجيل الدخول بحساب المدرس الحقيقي لإصدار كود ربط الأسرة."))
        }
        if (studentId.isBlank() || ttlHours !in 1..720) {
            return@withContext Result.failure(IllegalArgumentException("بيانات كود الربط غير صالحة."))
        }

        try {
            val response = SupabaseClientProvider.client.postgrest.rpc(
                "create_student_link_invitation",
                parameters = buildJsonObject {
                    put("p_teacher_student_id", studentId)
                    put("p_ttl_hours", ttlHours)
                },
            ).decodeList<StudentLinkInvitation>().singleOrNull()
                ?: throw IllegalStateException("لم يرجع الخادم كود دعوة صالحًا.")

            if (!sessionActiveChecker(teacherId) || teacherIdProvider() != teacherId) {
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء إصدار كود الربط."))
            }
            if (response.inviteCode.isBlank() || response.invitationId.isBlank()) {
                return@withContext Result.failure(IllegalStateException("استجابة كود الربط غير مكتملة."))
            }
            Result.success(response)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseStudentRepo", "createStudentLinkInvitation failed: ${e.javaClass.simpleName}", e)
            Result.failure(e)
        }
    }

    override suspend fun createStudentRegistrationInvitation(
        studentId: String,
        ttlHours: Int,
    ): Result<StudentLinkInvitation> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))
        if (SupabaseClientProvider.mockTeacherId != null) {
            return@withContext Result.failure(IllegalStateException("أكمل تسجيل الدخول بحساب المدرس الحقيقي لإصدار كود تسجيل الطالب."))
        }
        if (studentId.isBlank() || ttlHours !in 1..720) {
            return@withContext Result.failure(IllegalArgumentException("بيانات كود تسجيل الطالب غير صالحة."))
        }

        try {
            val response = SupabaseClientProvider.client.postgrest.rpc(
                "create_student_teacher_signup_invitation",
                parameters = buildJsonObject {
                    put("p_teacher_student_id", studentId)
                    put("p_ttl_hours", ttlHours)
                },
            ).decodeList<StudentLinkInvitation>().singleOrNull()
                ?: throw IllegalStateException("لم يرجع الخادم كود تسجيل صالحًا.")

            if (!sessionActiveChecker(teacherId) || teacherIdProvider() != teacherId) {
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء إصدار كود تسجيل الطالب."))
            }
            if (response.inviteCode.isBlank() || response.invitationId.isBlank()) {
                return@withContext Result.failure(IllegalStateException("استجابة كود تسجيل الطالب غير مكتملة."))
            }
            Result.success(response)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseStudentRepo", "createStudentRegistrationInvitation failed: ${e.javaClass.simpleName}", e)
            Result.failure(e)
        }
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

            val teacherStudents = fetched.filter {
                it.teacherId.isNullOrBlank() || it.teacherId == teacherId
            }
            val pendingIds = outboxDaoProvider()
                ?.getUnsyncedOperationsForTeacher(teacherId)
                ?.filter { it.entityType.equals("STUDENT", ignoreCase = true) }
                ?.map { it.entityId }
                ?.toSet()
                ?: emptySet()

            // Cache both active and archived remote rows locally. Pending local operations always win.
            val safeRemoteAll = teacherStudents.filterNot { it.studentId in pendingIds }
            if (safeRemoteAll.isNotEmpty()) {
                studentDaoProvider()?.upsertStudents(safeRemoteAll.map { it.toEntity() })
            }
            val safeRemoteList = safeRemoteAll.filter { it.deletedAt == null }

            val (currentOwner, currentList) = _sessionStudents.value
            val pendingLocal = if (currentOwner == teacherId) {
                currentList.filter { it.studentId in pendingIds && it.deletedAt == null }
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

    override fun getArchivedStudents(): Flow<List<Student>> = channelFlow {
        val teacherId = resolveActiveTeacherId()
        if (teacherId == null) {
            send(emptyList())
            return@channelFlow
        }
        val dao = studentDaoProvider()
        if (dao == null) {
            send(emptyList())
            return@channelFlow
        }
        dao.getArchivedStudents(teacherId)
            .map { entities ->
                val activeTeacher = resolveActiveTeacherId()
                if (activeTeacher == null || activeTeacher != teacherId) emptyList()
                else entities.map { it.toDomain() }
            }
            .collect { send(it) }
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
        val archived = archiveStudentsBulk(listOf(studentId)).getOrElse {
            return@withContext Result.failure(it)
        }
        if (archived != 1) {
            return@withContext Result.failure(NoSuchElementException("لم يتم العثور على الطالب المطلوب أرشفته."))
        }

        val outboxDao = outboxDaoProvider()
        val operation = outboxDao?.getUnsyncedOperationsForTeacher(teacherId)
            ?.filter {
                it.entityType.equals("STUDENT", ignoreCase = true) &&
                    it.entityId == studentId &&
                    it.operationType.equals("DELETE", ignoreCase = true)
            }
            ?.maxByOrNull { it.createdAt }

        // Keep the existing immediate path when the queued operation is still pending.
        // If WorkManager already claimed or completed it, let that worker own delivery.
        if (operation == null || operation.status == "SYNCED") {
            return@withContext Result.success(SyncResult(Unit, BatchSyncStatus.SAVED_TO_CLOUD))
        }
        if (operation.status != "PENDING") {
            return@withContext Result.success(SyncResult(Unit, BatchSyncStatus.QUEUED_OFFLINE))
        }

        try {
            val student = studentDaoProvider()?.getArchivedStudentsSync(teacherId)
                ?.firstOrNull { it.studentId == studentId }
            val deletedAt = student?.deletedAt ?: OffsetDateTime.now().toString()
            remoteDataSource.softDeleteStudent(teacherId, studentId, deletedAt)
            val latest = outboxDao.getOperationById(operation.id)
            if (latest != null && latest.status == "PENDING") {
                outboxDao.updateOperation(latest.copy(status = "SYNCED", lastError = null))
            }
            Result.success(SyncResult(Unit, BatchSyncStatus.SAVED_TO_CLOUD))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabaseStudentRepo", "deleteStudent remote failed, Outbox remains pending: ${e.message}")
            Result.success(SyncResult(Unit, BatchSyncStatus.QUEUED_OFFLINE))
        }
    }

    override suspend fun addStudentsBulk(students: List<Student>): Result<Int> = withContext(ioDispatcher) {
        if (students.isEmpty()) return@withContext Result.success(0)
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))
        if (students.any { !it.teacherId.isNullOrBlank() && it.teacherId != teacherId }) {
            return@withContext Result.failure(SecurityException("تتضمن العملية طالبًا لا يتبع حسابك."))
        }
        if (students.any { it.fullName.isBlank() || it.gradeId.isBlank() }) {
            return@withContext Result.failure(IllegalArgumentException("اسم الطالب والصف الدراسي مطلوبان لكل صف في ملف الاستيراد."))
        }

        val studentDao = studentDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val now = OffsetDateTime.now().toString()
        val nowMillis = System.currentTimeMillis()
        val prepared = students.map { draft ->
            draft.copy(
                studentId = draft.studentId.trim().ifBlank { UUID.randomUUID().toString() },
                studentCode = "",
                teacherId = teacherId,
                fullName = draft.fullName.trim(),
                gradeId = draft.gradeId.trim(),
                parentPhone = draft.parentPhone.trim(),
                alternativePhone = draft.alternativePhone?.trim()?.ifBlank { null },
                createdAtRaw = now,
                updatedAtRaw = now,
                deletedAt = null
            )
        }
        val operations = prepared.mapIndexed { index, student ->
            val request = InsertStudentRequest(
                id = student.studentId,
                teacherId = teacherId,
                gradeId = student.gradeId,
                fullName = student.fullName,
                parentPhone = student.parentPhone,
                hasWhatsApp = student.hasWhatsApp,
                alternativePhone = student.alternativePhone,
                groupId = student.groupId
            )
            OutboxEntity(
                id = "STUDENT_INSERT_${teacherId}_${student.studentId}",
                operationType = "INSERT",
                entityType = "STUDENT",
                entityId = student.studentId,
                payload = Json.encodeToString(request),
                createdAt = nowMillis + index,
                status = "PENDING",
                teacherId = teacherId
            )
        }

        try {
            transactionRunner {
                studentDao.upsertStudents(prepared.map { it.toEntity() })
                outboxDao.insertOperations(operations)
            }
            val (owner, current) = _sessionStudents.value
            val base = if (owner == teacherId) current else emptyList()
            _sessionStudents.value = teacherId to (prepared + base.filterNot { old -> prepared.any { it.studentId == old.studentId } })
            outboxScheduler()
            Result.success(prepared.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseStudentRepo", "Bulk student import failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    override suspend fun updateStudentsBulk(students: List<Student>): Result<Int> = withContext(ioDispatcher) {
        if (students.isEmpty()) return@withContext Result.success(0)
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))
        if (students.any { !it.teacherId.isNullOrBlank() && it.teacherId != teacherId }) {
            return@withContext Result.failure(SecurityException("تتضمن العملية طالبًا لا يتبع حسابك."))
        }

        val studentDao = studentDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))
        val currentById = studentDao.getAllStudentsSync(teacherId).associateBy { it.studentId }
        val missing = students.filter { it.studentId !in currentById }
        if (missing.isNotEmpty()) {
            return@withContext Result.failure(NoSuchElementException("بعض الطلاب لم يعودوا ضمن القائمة النشطة. حدّث القائمة وحاول مرة أخرى."))
        }

        val now = OffsetDateTime.now().toString()
        val nowMillis = System.currentTimeMillis()
        val prepared = students.distinctBy { it.studentId }.map { draft ->
            val current = currentById.getValue(draft.studentId)
            draft.copy(
                teacherId = teacherId,
                studentCode = current.studentCode,
                createdAtRaw = current.createdAtRaw,
                updatedAtRaw = now
            )
        }
        val operations = prepared.mapIndexed { index, student ->
            val request = UpdateStudentRequest(
                gradeId = student.gradeId,
                fullName = student.fullName.trim(),
                parentPhone = student.parentPhone.trim(),
                hasWhatsApp = student.hasWhatsApp,
                alternativePhone = student.alternativePhone?.trim()?.ifBlank { null },
                groupId = student.groupId
            )
            OutboxEntity(
                id = "STUDENT_UPDATE_${teacherId}_${student.studentId}",
                operationType = "UPDATE",
                entityType = "STUDENT",
                entityId = student.studentId,
                payload = Json.encodeToString(request),
                createdAt = nowMillis + index,
                status = "PENDING",
                teacherId = teacherId
            )
        }

        try {
            transactionRunner {
                studentDao.upsertStudents(prepared.map { it.toEntity() })
                outboxDao.insertOperations(operations)
            }
            val (owner, current) = _sessionStudents.value
            if (owner == teacherId) {
                val byId = prepared.associateBy { it.studentId }
                _sessionStudents.value = teacherId to current.map { byId[it.studentId] ?: it }
            }
            outboxScheduler()
            Result.success(prepared.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseStudentRepo", "Bulk student update failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    override suspend fun archiveStudentsBulk(studentIds: List<String>): Result<Int> = withContext(ioDispatcher) {
        val uniqueIds = studentIds.distinct().filter { it.isNotBlank() }
        if (uniqueIds.isEmpty()) return@withContext Result.success(0)
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))
        val studentDao = studentDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val activeById = studentDao.getAllStudentsSync(teacherId).associateBy { it.studentId }
        val toArchive = uniqueIds.mapNotNull { activeById[it] }.map { it.toDomain() }
        if (toArchive.isEmpty()) return@withContext Result.success(0)

        val deletedAt = OffsetDateTime.now().toString()
        val nowMillis = System.currentTimeMillis()
        val pendingStateOperations = outboxDao.getUnsyncedOperationsForTeacher(teacherId)
            .filter {
                it.entityType.equals("STUDENT", ignoreCase = true) &&
                    it.entityId in toArchive.map { student -> student.studentId } &&
                    (it.operationType.equals("DELETE", ignoreCase = true) ||
                        it.operationType.equals("RESTORE", ignoreCase = true))
            }
            .groupBy { it.entityId }
            .mapValues { (_, operations) -> operations.maxOf { it.createdAt } }
        val archived = toArchive.map { it.copy(deletedAt = deletedAt, updatedAtRaw = deletedAt) }
        val operations = archived.mapIndexed { index, student ->
            val createdAt = maxOf(
                nowMillis + index,
                (pendingStateOperations[student.studentId] ?: 0L) + 1L
            )
            OutboxEntity(
                id = "STUDENT_DELETE_${teacherId}_${student.studentId}_${UUID.randomUUID()}",
                operationType = "DELETE",
                entityType = "STUDENT",
                entityId = student.studentId,
                payload = Json.encodeToString(SoftDeleteStudentRequest(deletedAt)),
                createdAt = createdAt,
                status = "PENDING",
                teacherId = teacherId
            )
        }

        try {
            transactionRunner {
                studentDao.upsertStudents(archived.map { it.toEntity() })
                outboxDao.insertOperations(operations)
            }
            val (owner, current) = _sessionStudents.value
            if (owner == teacherId) {
                val archivedIds = archived.map { it.studentId }.toSet()
                _sessionStudents.value = teacherId to current.filterNot { it.studentId in archivedIds }
            }
            outboxScheduler()
            Result.success(archived.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseStudentRepo", "Bulk student archive failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    override suspend fun restoreStudentsBulk(studentIds: List<String>): Result<Int> = withContext(ioDispatcher) {
        val uniqueIds = studentIds.distinct().filter { it.isNotBlank() }
        if (uniqueIds.isEmpty()) return@withContext Result.success(0)
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))
        val studentDao = studentDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val archivedById = studentDao.getArchivedStudentsSync(teacherId).associateBy { it.studentId }
        val missingIds = uniqueIds.filterNot { archivedById.containsKey(it) }
        if (missingIds.isNotEmpty()) {
            return@withContext Result.failure(
                NoSuchElementException("لم يتم العثور على بعض الطلاب في الأرشيف. حدّث القائمة وحاول مرة أخرى.")
            )
        }

        val previousStateAt = outboxDao.getUnsyncedOperationsForTeacher(teacherId)
            .filter {
                it.entityType.equals("STUDENT", ignoreCase = true) &&
                    it.entityId in uniqueIds &&
                    (it.operationType.equals("DELETE", ignoreCase = true) ||
                        it.operationType.equals("RESTORE", ignoreCase = true))
            }
            .groupBy { it.entityId }
            .mapValues { (_, operations) -> operations.maxOf { it.createdAt } }

        val now = OffsetDateTime.now().toString()
        val nowMillis = System.currentTimeMillis()
        val restored = uniqueIds.map { id ->
            archivedById.getValue(id).toDomain().copy(deletedAt = null, updatedAtRaw = now)
        }
        val operations = restored.mapIndexed { index, student ->
            OutboxEntity(
                id = "STUDENT_RESTORE_${teacherId}_${student.studentId}_${UUID.randomUUID()}",
                operationType = "RESTORE",
                entityType = "STUDENT",
                entityId = student.studentId,
                payload = Json.encodeToString(RestoreStudentRequest()),
                createdAt = maxOf(nowMillis + index, (previousStateAt[student.studentId] ?: 0L) + 1L),
                status = "PENDING",
                teacherId = teacherId
            )
        }

        try {
            transactionRunner {
                studentDao.upsertStudents(restored.map { it.toEntity() })
                outboxDao.insertOperations(operations)
            }
            restored.forEach(::updateStudentInMemory)
            outboxScheduler()
            Result.success(restored.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseStudentRepo", "Bulk student restore failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    override suspend fun restoreStudent(studentId: String): Result<SyncResult<Student>> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))
        val studentDao = studentDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))
        val archived = studentDao.getArchivedStudentsSync(teacherId).firstOrNull { it.studentId == studentId }
            ?: return@withContext Result.failure(NoSuchElementException("لم يتم العثور على الطالب في الأرشيف."))

        val now = OffsetDateTime.now().toString()
        val restored = archived.toDomain().copy(deletedAt = null, updatedAtRaw = now)
        val previousStateAt = outboxDao.getUnsyncedOperationsForTeacher(teacherId)
            .filter {
                it.entityType.equals("STUDENT", ignoreCase = true) &&
                    it.entityId == studentId &&
                    (it.operationType.equals("DELETE", ignoreCase = true) ||
                        it.operationType.equals("RESTORE", ignoreCase = true))
            }
            .maxOfOrNull { it.createdAt } ?: 0L
        val operation = OutboxEntity(
            id = "STUDENT_RESTORE_${teacherId}_${studentId}_${UUID.randomUUID()}",
            operationType = "RESTORE",
            entityType = "STUDENT",
            entityId = studentId,
            payload = Json.encodeToString(RestoreStudentRequest()),
            createdAt = maxOf(System.currentTimeMillis(), previousStateAt + 1L),
            status = "PENDING",
            teacherId = teacherId
        )

        try {
            transactionRunner {
                studentDao.upsertStudent(restored.toEntity())
                outboxDao.insertOperation(operation)
            }
            updateStudentInMemory(restored)
            outboxScheduler()
            Result.success(SyncResult(restored, BatchSyncStatus.QUEUED_OFFLINE))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseStudentRepo", "Student restore failed: ${e.message}", e)
            Result.failure(e)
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
