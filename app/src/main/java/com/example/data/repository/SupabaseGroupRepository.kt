package com.example.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.GroupDayMapper
import com.example.core.model.LessonCalendarEngine
import com.example.core.model.RecurringScheduleIssueType
import com.example.core.model.Student
import com.example.core.model.SupabaseGroupDayDto
import com.example.core.model.SupabaseGroupDto
import com.example.core.model.UpdateGroupActiveDto
import com.example.core.model.UpdateStudentGroupDto
import com.example.core.model.UpdateStudentRequest
import com.example.core.model.toDomain
import com.example.core.model.toSupabaseDto
import com.example.core.model.toUpdateOnlineDto
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.local.DatabaseProvider
import com.example.data.local.dao.GroupDao
import com.example.data.local.dao.GroupDayDao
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
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonPrimitive

class GroupDeletionBlockedException(message: String) : IllegalStateException(message)

interface GroupRemoteDataSource {
    suspend fun fetchGroups(teacherId: String): List<Group>
    suspend fun fetchGroupDays(teacherId: String): List<GroupDay>
    suspend fun fetchGroupById(teacherId: String, groupId: String): Group?
    suspend fun fetchGroupDaysForGroup(teacherId: String, groupId: String): List<GroupDay>
    suspend fun createGroup(group: Group): Group
    suspend fun updateGroup(group: Group): Group
    suspend fun setGroupActive(teacherId: String, groupId: String, active: Boolean): Group?
    suspend fun hasStudentsInGroup(teacherId: String, groupId: String): Boolean
    suspend fun hasAttendanceInGroup(teacherId: String, groupId: String): Boolean
    suspend fun deleteGroupDays(teacherId: String, groupId: String)
    suspend fun insertGroupDays(days: List<GroupDay>)
    suspend fun replaceGroupDaysAtomically(teacherId: String, groupId: String, days: List<GroupDay>) {
        deleteGroupDays(teacherId, groupId)
        insertGroupDays(days)
    }
    suspend fun deleteGroupRow(teacherId: String, groupId: String)
    suspend fun fetchStudentById(teacherId: String, studentId: String): Student?
    suspend fun updateStudentGroup(teacherId: String, studentId: String, groupId: String?): Student
}

@Serializable
private data class RemoteIdRow(val id: String)

class SupabaseGroupRemoteDataSource(
    private val client: SupabaseClient = SupabaseClientProvider.client
) : GroupRemoteDataSource {

    override suspend fun fetchGroups(teacherId: String): List<Group> {
        return client.postgrest["groups"].select {
            filter {
                eq("teacher_id", teacherId)
            }
        }.decodeList<SupabaseGroupDto>().map { it.toDomain() }
    }

    override suspend fun fetchGroupDays(teacherId: String): List<GroupDay> {
        return client.postgrest["group_days"].select {
            filter {
                eq("teacher_id", teacherId)
            }
        }.decodeList<SupabaseGroupDayDto>().map { it.toDomain() }
    }

    override suspend fun fetchGroupById(teacherId: String, groupId: String): Group? {
        return client.postgrest["groups"].select {
            filter {
                eq("id", groupId)
                eq("teacher_id", teacherId)
            }
        }.decodeSingleOrNull<SupabaseGroupDto>()?.toDomain()
    }

    override suspend fun fetchGroupDaysForGroup(teacherId: String, groupId: String): List<GroupDay> {
        return client.postgrest["group_days"].select {
            filter {
                eq("teacher_id", teacherId)
                eq("group_id", groupId)
            }
        }.decodeList<SupabaseGroupDayDto>().map { it.toDomain() }
    }

    override suspend fun createGroup(group: Group): Group {
        return client.postgrest["groups"].insert(group.toSupabaseDto()) {
            select()
        }.decodeSingle<SupabaseGroupDto>().toDomain()
    }

    override suspend fun updateGroup(group: Group): Group {
        return client.postgrest["groups"].update(group.toUpdateOnlineDto()) {
            filter {
                eq("id", group.id)
                eq("teacher_id", group.teacherId)
            }
            select()
        }.decodeSingle<SupabaseGroupDto>().toDomain()
    }

    override suspend fun setGroupActive(teacherId: String, groupId: String, active: Boolean): Group? {
        return client.postgrest["groups"].update(UpdateGroupActiveDto(active = active)) {
            filter {
                eq("id", groupId)
                eq("teacher_id", teacherId)
            }
            select()
        }.decodeSingleOrNull<SupabaseGroupDto>()?.toDomain()
    }

    override suspend fun hasStudentsInGroup(teacherId: String, groupId: String): Boolean {
        return client.postgrest["students"].select(columns = Columns.list("id")) {
            filter {
                eq("teacher_id", teacherId)
                eq("group_id", groupId)
            }
            limit(1)
        }.decodeList<RemoteIdRow>().isNotEmpty()
    }

    override suspend fun hasAttendanceInGroup(teacherId: String, groupId: String): Boolean {
        return client.postgrest["attendance"].select(columns = Columns.list("id")) {
            filter {
                eq("teacher_id", teacherId)
                eq("group_id", groupId)
            }
            limit(1)
        }.decodeList<RemoteIdRow>().isNotEmpty()
    }

    override suspend fun deleteGroupDays(teacherId: String, groupId: String) {
        client.postgrest["group_days"].delete {
            filter {
                eq("group_id", groupId)
                eq("teacher_id", teacherId)
            }
        }
    }

    override suspend fun insertGroupDays(days: List<GroupDay>) {
        if (days.isEmpty()) return
        val dtos = days
            .map { it.toSupabaseDto() }
            .distinctBy { Triple(it.teacherId, it.groupId, it.dayOfWeek) }
        client.postgrest["group_days"].insert(dtos)
    }

    override suspend fun replaceGroupDaysAtomically(teacherId: String, groupId: String, days: List<GroupDay>) {
        val canonicalDays = days
            .filter { it.teacherId == teacherId && it.groupId == groupId }
            .map { it.dayOfWeek }
            .distinct()
        client.postgrest.rpc(
            "replace_group_days_atomic",
            parameters = buildJsonObject {
                put("p_teacher_id", teacherId)
                put("p_group_id", groupId)
                put("p_days", buildJsonArray {
                    canonicalDays.forEach { add(JsonPrimitive(it)) }
                })
            }
        )
    }

    override suspend fun deleteGroupRow(teacherId: String, groupId: String) {
        client.postgrest["groups"].delete {
            filter {
                eq("id", groupId)
                eq("teacher_id", teacherId)
            }
        }
    }

    override suspend fun fetchStudentById(teacherId: String, studentId: String): Student? {
        return client.postgrest["students"].select {
            filter {
                eq("id", studentId)
                eq("teacher_id", teacherId)
                exact("deleted_at", null)
            }
        }.decodeSingleOrNull<Student>()
    }

    override suspend fun updateStudentGroup(teacherId: String, studentId: String, groupId: String?): Student {
        return client.postgrest["students"].update(UpdateStudentGroupDto(groupId = groupId)) {
            filter {
                eq("id", studentId)
                eq("teacher_id", teacherId)
                exact("deleted_at", null)
            }
            select()
        }.decodeSingle<Student>()
    }
}

class SupabaseGroupRepository(
    private val remoteDataSource: GroupRemoteDataSource = SupabaseGroupRemoteDataSource(),
    private val teacherIdProvider: () -> String? = {
        SupabaseClientProvider.mockTeacherId
            ?: try { SupabaseClientProvider.client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }
    },
    private val sessionActiveChecker: (String) -> Boolean = { teacherId ->
        AccountSessionManager.isSessionActive(teacherId)
    },
    private val onStudentUpdated: ((Student) -> Unit)? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val groupDaoProvider: () -> GroupDao? = {
        try { DatabaseProvider.getDatabase().groupDao() } catch (e: Exception) {
            Log.e("SupabaseGroupRepo", "Failed to obtain GroupDao: ${e.javaClass.simpleName}", e); null
        }
    },
    private val groupDayDaoProvider: () -> GroupDayDao? = {
        try { DatabaseProvider.getDatabase().groupDayDao() } catch (e: Exception) {
            Log.e("SupabaseGroupRepo", "Failed to obtain GroupDayDao: ${e.javaClass.simpleName}", e); null
        }
    },
    private val studentDaoProvider: () -> StudentDao? = {
        try { DatabaseProvider.getDatabase().studentDao() } catch (e: Exception) {
            Log.e("SupabaseGroupRepo", "Failed to obtain StudentDao: ${e.javaClass.simpleName}", e); null
        }
    },
    private val outboxDaoProvider: () -> OutboxDao? = {
        try { DatabaseProvider.getDatabase().outboxDao() } catch (e: Exception) {
            Log.e("SupabaseGroupRepo", "Failed to obtain OutboxDao: ${e.javaClass.simpleName}", e); null
        }
    },
    private val transactionRunner: suspend (suspend () -> Unit) -> Unit = { block ->
        DatabaseProvider.getDatabase().withTransaction { block() }
    },
    private val outboxScheduler: () -> Unit = {
        try { OutboxSyncScheduler.scheduleSync() } catch (e: Exception) {
            Log.w("SupabaseGroupRepo", "OutboxSyncScheduler.scheduleSync failed: ${e.javaClass.simpleName}")
        }
    }
) : GroupRepository {

    // Session-scoped in-memory state only (never persisted to Room/SQLite).
    private val _sessionGroups = MutableStateFlow<Pair<String?, List<Group>>>(null to emptyList())
    private val _sessionGroupDays = MutableStateFlow<Pair<String?, List<GroupDay>>>(null to emptyList())

    private fun resolveAuthorizedTeacherId(requestedTeacherId: String): String? {
        if (requestedTeacherId.isBlank()) return null
        val activeId = teacherIdProvider()?.takeIf { it.isNotBlank() } ?: return null
        if (activeId != requestedTeacherId) return null
        return if (sessionActiveChecker(activeId)) activeId else null
    }

    fun clearCache() {
        _sessionGroups.value = null to emptyList()
        _sessionGroupDays.value = null to emptyList()
    }

    override fun observeGroups(teacherId: String): Flow<List<Group>> = channelFlow {
        val validId = resolveAuthorizedTeacherId(teacherId)
        if (validId == null) {
            clearCache()
            send(emptyList())
            return@channelFlow
        }
        val dao = groupDaoProvider()
        if (dao != null) {
            dao.observeGroupsByTeacher(validId)
                .map { entities ->
                    val current = resolveAuthorizedTeacherId(teacherId)
                    if (current == null || current != validId) emptyList()
                    else entities.map { it.toDomain() }
                }
                .collect { send(it) }
        } else {
            _sessionGroups
                .map { (ownerId, list) ->
                    val current = resolveAuthorizedTeacherId(teacherId)
                    if (current == null || ownerId != current) emptyList() else list.filter { it.teacherId == current }
                }
                .collect { send(it) }
        }
    }.flowOn(ioDispatcher)

    override fun observeActiveGroups(teacherId: String): Flow<List<Group>> =
        observeGroups(teacherId).map { list -> list.filter { it.active } }

    override fun observeGroupsByGrade(teacherId: String, gradeId: String): Flow<List<Group>> =
        observeGroups(teacherId).map { list -> list.filter { it.gradeId == gradeId } }

    override suspend fun fetchGroupById(teacherId: String, groupId: String): Result<Group?> = withContext(ioDispatcher) {
        val validTeacherId = resolveAuthorizedTeacherId(teacherId)
            ?: return@withContext Result.failure(IllegalStateException("غير مصرح أو انتهت الجلسة."))

        try {
            val group = remoteDataSource.fetchGroupById(validTeacherId, groupId)
            if (!sessionActiveChecker(validTeacherId) || teacherIdProvider() != validTeacherId) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب بيانات المجموعة."))
            }
            if (group != null && group.teacherId == validTeacherId) {
                val isPending = outboxDaoProvider()
                    ?.getUnsyncedOperationsForTeacher(validTeacherId)
                    ?.any { it.entityType.equals("GROUP", ignoreCase = true) && it.entityId == groupId }
                    ?: false
                if (!isPending) {
                    groupDaoProvider()?.insertGroup(group.toEntity())
                }
                upsertGroupInMemory(validTeacherId, group)
                Result.success(group)
            } else {
                val cached = groupDaoProvider()?.getGroupById(validTeacherId, groupId)?.toDomain()
                Result.success(cached)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val cached = groupDaoProvider()?.getGroupById(validTeacherId, groupId)?.toDomain()
            if (cached != null) {
                Result.success(cached)
            } else {
                Log.e("SupabaseGroupRepo", "fetchGroupById failed: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    override suspend fun getGroupById(teacherId: String, groupId: String): Group? {
        return fetchGroupById(teacherId, groupId).getOrNull()
    }

    override suspend fun refreshGroups(teacherId: String): Result<Unit> = withContext(ioDispatcher) {
        val validTeacherId = resolveAuthorizedTeacherId(teacherId)
        if (validTeacherId == null) {
            clearCache()
            return@withContext Result.failure(IllegalStateException("غير مصرح أو انتهت الجلسة."))
        }

        try {
            val remoteGroups = remoteDataSource.fetchGroups(validTeacherId)
                .filter { it.teacherId == validTeacherId }
            val remoteGroupDays = remoteDataSource.fetchGroupDays(validTeacherId)
                .filter { it.teacherId == validTeacherId }

            if (!sessionActiveChecker(validTeacherId) || teacherIdProvider() != validTeacherId) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء تحديث المجموعات."))
            }

            val pendingOps = outboxDaoProvider()?.getUnsyncedOperationsForTeacher(validTeacherId) ?: emptyList()
            val pendingGroupIds = pendingOps
                .filter { it.entityType.equals("GROUP", ignoreCase = true) }
                .map { it.entityId }.toSet()
            val pendingGroupDayGroupIds = pendingOps
                .filter { it.entityType.equals("GROUP_DAYS", ignoreCase = true) }
                .map { it.entityId }.toSet()

            val safeGroups = remoteGroups.filterNot { it.id in pendingGroupIds }
            val safeGroupDays = remoteGroupDays
                .filterNot { it.groupId in pendingGroupDayGroupIds }
                .filter { it.dayOfWeek.isNotBlank() }

            val groupDao = groupDaoProvider()
            val groupDayDao = groupDayDaoProvider()
            if (groupDao != null && groupDayDao != null) {
                transactionRunner {
                    safeGroups.forEach { groupDao.insertGroup(it.toEntity()) }
                    val groupIdsToUpdate = (safeGroups.map { it.id } + safeGroupDays.map { it.groupId })
                        .distinct()
                        .filterNot { it in pendingGroupDayGroupIds }
                    groupIdsToUpdate.forEach { groupDayDao.deleteGroupDaysForTeacher(validTeacherId, it) }
                    if (safeGroupDays.isNotEmpty()) {
                        groupDayDao.insertGroupDays(
                            safeGroupDays.distinctBy { Triple(it.teacherId, it.groupId, it.dayOfWeek) }
                                .map { it.toEntity() }
                        )
                    }
                }
            }

            _sessionGroups.value = validTeacherId to remoteGroups
            _sessionGroupDays.value = validTeacherId to remoteGroupDays
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (_sessionGroups.value.first != validTeacherId) {
                clearCache()
            }
            Log.e("SupabaseGroupRepo", "Online refreshGroups failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    override suspend fun createGroup(group: Group): Result<Group> = withContext(ioDispatcher) {
        val validTeacherId = resolveAuthorizedTeacherId(group.teacherId)
            ?: return@withContext Result.failure(SecurityException("غير مصرح بإنشاء مجموعة لهذا الحساب."))

        val groupDao = groupDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية لحفظ المجموعة."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val nowMillis = System.currentTimeMillis()
        val outboxId = "GROUP_INSERT_${validTeacherId}_${group.id}"
        val outboxOp = OutboxEntity(
            id = outboxId,
            operationType = "INSERT",
            entityType = "GROUP",
            entityId = group.id,
            payload = Json.encodeToString(group.toSupabaseDto()),
            createdAt = nowMillis,
            status = "PENDING",
            teacherId = validTeacherId
        )

        transactionRunner {
            groupDao.insertGroup(group.toEntity())
            outboxDao.insertOperation(outboxOp)
        }
        upsertGroupInMemory(validTeacherId, group)
        outboxScheduler()

        try {
            val created = remoteDataSource.createGroup(group)
            if (!sessionActiveChecker(validTeacherId) || teacherIdProvider() != validTeacherId) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء إنشاء المجموعة."))
            }
            val latestOutbox = outboxDao.getOperationById(outboxId)
            if (latestOutbox == null || latestOutbox.createdAt == nowMillis) {
                transactionRunner {
                    groupDao.insertGroup(created.toEntity())
                    if (latestOutbox != null) {
                        outboxDao.updateOperation(latestOutbox.copy(status = "SYNCED", lastError = null))
                    }
                }
                upsertGroupInMemory(validTeacherId, created)
                Result.success(created)
            } else {
                Result.success(group)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.isScheduleConflict()) {
                transactionRunner {
                    groupDao.deleteGroupById(validTeacherId, group.id)
                    outboxDao.deleteUnfinishedOperation(outboxId, validTeacherId, nowMillis)
                }
                val (ownerId, currentGroups) = _sessionGroups.value
                if (ownerId == validTeacherId) {
                    _sessionGroups.value = validTeacherId to currentGroups.filterNot { it.id == group.id }
                }
                Result.failure(e.toArabicScheduleConflictException())
            } else {
                Log.w("SupabaseGroupRepo", "createGroup remote failed, Outbox remains PENDING: ${e.message}")
                Result.success(group)
            }
        }
    }

    override suspend fun updateGroup(group: Group): Result<Group> = withContext(ioDispatcher) {
        val validTeacherId = resolveAuthorizedTeacherId(group.teacherId)
            ?: return@withContext Result.failure(SecurityException("غير مصرح بتعديل هذه المجموعة."))

        val groupDao = groupDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية لتحديث المجموعة."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val previousGroup = groupDao.getGroupById(validTeacherId, group.id)?.toDomain()
        val localScheduleConflict = recurringScheduleConflictMessage(validTeacherId, group)
        if (localScheduleConflict != null) {
            return@withContext Result.failure(IllegalArgumentException(localScheduleConflict))
        }

        val nowMillis = System.currentTimeMillis()
        val outboxId = "GROUP_UPDATE_${validTeacherId}_${group.id}"
        val outboxOp = OutboxEntity(
            id = outboxId,
            operationType = "UPDATE",
            entityType = "GROUP",
            entityId = group.id,
            payload = Json.encodeToString(group.toSupabaseDto()),
            createdAt = nowMillis,
            status = "PENDING",
            teacherId = validTeacherId
        )

        transactionRunner {
            groupDao.insertGroup(group.toEntity())
            outboxDao.insertOperation(outboxOp)
        }
        upsertGroupInMemory(validTeacherId, group)
        outboxScheduler()

        try {
            val updated = remoteDataSource.updateGroup(group)
            if (!sessionActiveChecker(validTeacherId) || teacherIdProvider() != validTeacherId) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء تحديث المجموعة."))
            }
            val latestOutbox = outboxDao.getOperationById(outboxId)
            if (latestOutbox == null || latestOutbox.createdAt == nowMillis) {
                transactionRunner {
                    groupDao.insertGroup(updated.toEntity())
                    if (latestOutbox != null) {
                        outboxDao.updateOperation(latestOutbox.copy(status = "SYNCED", lastError = null))
                    }
                }
                upsertGroupInMemory(validTeacherId, updated)
                Result.success(updated)
            } else {
                Result.success(group)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.isScheduleConflict()) {
                transactionRunner {
                    if (previousGroup != null) {
                        groupDao.insertGroup(previousGroup.toEntity())
                    } else {
                        groupDao.deleteGroupById(validTeacherId, group.id)
                    }
                    outboxDao.deleteUnfinishedOperation(outboxId, validTeacherId, nowMillis)
                }
                if (previousGroup != null) {
                    upsertGroupInMemory(validTeacherId, previousGroup)
                } else {
                    val (ownerId, currentGroups) = _sessionGroups.value
                    if (ownerId == validTeacherId) {
                        _sessionGroups.value = validTeacherId to currentGroups.filterNot { it.id == group.id }
                    }
                }
                Result.failure(e.toArabicScheduleConflictException())
            } else {
                Log.w("SupabaseGroupRepo", "updateGroup remote failed, Outbox remains PENDING: ${e.message}")
                Result.success(group)
            }
        }
    }

    override suspend fun deactivateGroup(teacherId: String, groupId: String): Result<Unit> = withContext(ioDispatcher) {
        val validTeacherId = resolveAuthorizedTeacherId(teacherId)
            ?: return@withContext Result.failure(SecurityException("غير مصرح بتعطيل هذه المجموعة."))

        val groupDao = groupDaoProvider()
        val outboxDao = outboxDaoProvider()
        val nowMillis = System.currentTimeMillis()
        val outboxId = "GROUP_SET_ACTIVE_${validTeacherId}_${groupId}"
        val localGroup = groupDao?.getGroupById(validTeacherId, groupId)?.toDomain()

        if (groupDao != null && outboxDao != null && localGroup != null) {
            val outboxOp = OutboxEntity(
                id = outboxId,
                operationType = "SET_ACTIVE",
                entityType = "GROUP",
                entityId = groupId,
                payload = Json.encodeToString(UpdateGroupActiveDto(active = false)),
                createdAt = nowMillis,
                status = "PENDING",
                teacherId = validTeacherId
            )
            transactionRunner {
                groupDao.setGroupActive(validTeacherId, groupId, false)
                outboxDao.insertOperation(outboxOp)
            }
            upsertGroupInMemory(validTeacherId, localGroup.copy(active = false))
            outboxScheduler()
        }

        try {
            val updated = remoteDataSource.setGroupActive(validTeacherId, groupId, false)
                ?: return@withContext Result.failure(NoSuchElementException("المجموعة غير موجودة."))
            if (!sessionActiveChecker(validTeacherId) || teacherIdProvider() != validTeacherId) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء تعطيل المجموعة."))
            }
            if (groupDao != null && outboxDao != null) {
                val latestOutbox = outboxDao.getOperationById(outboxId)
                if (latestOutbox == null || latestOutbox.createdAt == nowMillis) {
                    transactionRunner {
                        groupDao.insertGroup(updated.toEntity())
                        if (latestOutbox != null) {
                            outboxDao.updateOperation(latestOutbox.copy(status = "SYNCED", lastError = null))
                        }
                    }
                }
            }
            upsertGroupInMemory(validTeacherId, updated)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (groupDao != null && outboxDao != null && localGroup != null) {
                Log.w("SupabaseGroupRepo", "deactivateGroup remote failed, Outbox remains PENDING: ${e.message}")
                Result.success(Unit)
            } else {
                Log.e("SupabaseGroupRepo", "deactivateGroup failed: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    override suspend fun deleteGroup(teacherId: String, groupId: String): Result<Unit> = withContext(ioDispatcher) {
        val validTeacherId = resolveAuthorizedTeacherId(teacherId)
            ?: return@withContext Result.failure(SecurityException("غير مصرح بحذف هذه المجموعة."))

        val groupDao = groupDaoProvider()
        val groupDayDao = groupDayDaoProvider()
        val outboxDao = outboxDaoProvider()

        try {
            val group = remoteDataSource.fetchGroupById(validTeacherId, groupId)
                ?: return@withContext Result.failure(NoSuchElementException("المجموعة غير موجودة."))
            if (group.teacherId != validTeacherId) {
                return@withContext Result.failure(SecurityException("غير مصرح بحذف هذه المجموعة."))
            }

            // CRITICAL SAFETY CHECK: Never delete group_days before confirming deletion is allowed!
            val hasLinkedStudents = remoteDataSource.hasStudentsInGroup(validTeacherId, groupId)
            val hasLinkedAttendance = remoteDataSource.hasAttendanceInGroup(validTeacherId, groupId)
            if (hasLinkedStudents || hasLinkedAttendance) {
                return@withContext Result.failure(
                    GroupDeletionBlockedException(
                        "لا يمكن حذف المجموعة لأنها مرتبطة بطلاب مسجلين أو سجلات حضور سابقة. يمكنك تعطيل المجموعة بدلاً من حذفها."
                    )
                )
            }

            // Backup current group_days in case a concurrent insert causes a FK failure on deleteGroupRow
            val backupDays = remoteDataSource.fetchGroupDaysForGroup(validTeacherId, groupId)

            remoteDataSource.deleteGroupDays(validTeacherId, groupId)
            try {
                remoteDataSource.deleteGroupRow(validTeacherId, groupId)
            } catch (deleteEx: Exception) {
                if (backupDays.isNotEmpty()) {
                    try {
                        remoteDataSource.insertGroupDays(backupDays)
                    } catch (restoreEx: Exception) {
                        Log.w("SupabaseGroupRepo", "Failed to restore group_days after delete rollback: ${restoreEx.message}")
                    }
                }
                val msg = deleteEx.message?.lowercase() ?: ""
                if (msg.contains("foreign key") || msg.contains("23503") || msg.contains("violates foreign key") || msg.contains("is still referenced")) {
                    return@withContext Result.failure(
                        GroupDeletionBlockedException(
                            "لا يمكن حذف المجموعة لأنها مرتبطة بطلاب مسجلين أو سجلات حضور سابقة. يمكنك تعطيل المجموعة بدلاً من حذفها."
                        )
                    )
                }
                return@withContext Result.failure(deleteEx)
            }

            if (!sessionActiveChecker(validTeacherId) || teacherIdProvider() != validTeacherId) {
                clearCache()
                return@withContext Result.success(Unit)
            }

            if (groupDao != null && groupDayDao != null) {
                transactionRunner {
                    groupDayDao.deleteGroupDaysForTeacher(validTeacherId, groupId)
                    groupDao.deleteGroupById(validTeacherId, groupId)
                }
            }

            // Remove from in-memory state after deletion succeeds
            val (gOwner, gList) = _sessionGroups.value
            if (gOwner == validTeacherId) {
                _sessionGroups.value = validTeacherId to gList.filterNot { it.id == groupId }
            }
            val (dOwner, dList) = _sessionGroupDays.value
            if (dOwner == validTeacherId) {
                _sessionGroupDays.value = validTeacherId to dList.filterNot { it.groupId == groupId }
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is GroupDeletionBlockedException || e is NoSuchElementException || e is SecurityException) {
                return@withContext Result.failure(e)
            }
            val localGroup = groupDao?.getGroupById(validTeacherId, groupId)
            if (localGroup != null && groupDayDao != null && outboxDao != null) {
                val nowMillis = System.currentTimeMillis()
                val outboxOp = OutboxEntity(
                    id = "GROUP_DELETE_${validTeacherId}_${groupId}",
                    operationType = "DELETE",
                    entityType = "GROUP",
                    entityId = groupId,
                    payload = "{}",
                    createdAt = nowMillis,
                    status = "PENDING",
                    teacherId = validTeacherId
                )
                transactionRunner {
                    groupDayDao.deleteGroupDaysForTeacher(validTeacherId, groupId)
                    groupDao.deleteGroupById(validTeacherId, groupId)
                    outboxDao.insertOperation(outboxOp)
                }
                val (gOwner, gList) = _sessionGroups.value
                if (gOwner == validTeacherId) {
                    _sessionGroups.value = validTeacherId to gList.filterNot { it.id == groupId }
                }
                val (dOwner, dList) = _sessionGroupDays.value
                if (dOwner == validTeacherId) {
                    _sessionGroupDays.value = validTeacherId to dList.filterNot { it.groupId == groupId }
                }
                outboxScheduler()
                Result.success(Unit)
            } else {
                Log.e("SupabaseGroupRepo", "deleteGroup failed: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    override suspend fun assignStudentToGroup(teacherId: String, studentId: String, groupId: String?): Result<Unit> = withContext(ioDispatcher) {
        val validTeacherId = resolveAuthorizedTeacherId(teacherId)
            ?: return@withContext Result.failure(SecurityException("غير مصرح بتحديث مجموعة الطالب."))

        val studentDao = studentDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية لتعيين المجموعة."))
        val groupDao = groupDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة بيانات المجموعات."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val localStudent = studentDao.getStudentByIdSync(validTeacherId, studentId)?.toDomain()
            ?: try { remoteDataSource.fetchStudentById(validTeacherId, studentId) } catch (_: Exception) { null }
            ?: return@withContext Result.failure(NoSuchElementException("لم يتم العثور على الطالب."))

        if (groupId != null) {
            val localGroup = groupDao.getGroupById(validTeacherId, groupId)?.toDomain()
                ?: try { remoteDataSource.fetchGroupById(validTeacherId, groupId) } catch (_: Exception) { null }
                ?: return@withContext Result.failure(NoSuchElementException("المجموعة غير موجودة."))
            if (localGroup.teacherId != validTeacherId) {
                return@withContext Result.failure(SecurityException("غير مصرح بتعيين الطالب لهذه المجموعة."))
            }
            if (localGroup.gradeId != localStudent.gradeId) {
                return@withContext Result.failure(IllegalArgumentException("المجموعة غير متوافقة مع الصف الدراسي للطالب."))
            }
        }

        val updatedLocalStudent = localStudent.copy(groupId = groupId)
        val outboxReq = UpdateStudentRequest(
            gradeId = updatedLocalStudent.gradeId,
            fullName = updatedLocalStudent.fullName,
            parentPhone = updatedLocalStudent.parentPhone,
            hasWhatsApp = updatedLocalStudent.hasWhatsApp,
            alternativePhone = updatedLocalStudent.alternativePhone,
            groupId = groupId
        )
        val nowMillis = System.currentTimeMillis()
        val outboxId = "STUDENT_UPDATE_${validTeacherId}_${studentId}"
        val outboxOp = OutboxEntity(
            id = outboxId,
            operationType = "UPDATE",
            entityType = "STUDENT",
            entityId = studentId,
            payload = Json.encodeToString(outboxReq),
            createdAt = nowMillis,
            status = "PENDING",
            teacherId = validTeacherId
        )

        transactionRunner {
            studentDao.upsertStudent(updatedLocalStudent.toEntity())
            outboxDao.insertOperation(outboxOp)
        }
        onStudentUpdated?.invoke(updatedLocalStudent)
        outboxScheduler()

        try {
            val updatedStudent = remoteDataSource.updateStudentGroup(validTeacherId, studentId, groupId)
            if (!sessionActiveChecker(validTeacherId) || teacherIdProvider() != validTeacherId) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء تعيين المجموعة."))
            }
            val latestOutbox = outboxDao.getOperationById(outboxId)
            if (latestOutbox == null || latestOutbox.createdAt == nowMillis) {
                transactionRunner {
                    studentDao.upsertStudent(updatedStudent.toEntity())
                    if (latestOutbox != null) {
                        outboxDao.updateOperation(latestOutbox.copy(status = "SYNCED", lastError = null))
                    }
                }
                onStudentUpdated?.invoke(updatedStudent)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SupabaseGroupRepo", "assignStudentToGroup remote failed, Outbox remains PENDING: ${e.message}")
            Result.success(Unit)
        }
    }

    override fun observeGroupDays(teacherId: String, groupId: String): Flow<List<GroupDay>> =
        observeAllGroupDays(teacherId).map { list -> list.filter { it.groupId == groupId } }

    override fun observeAllGroupDays(teacherId: String): Flow<List<GroupDay>> = channelFlow {
        val validId = resolveAuthorizedTeacherId(teacherId)
        if (validId == null) {
            clearCache()
            send(emptyList())
            return@channelFlow
        }
        val dao = groupDayDaoProvider()
        if (dao != null) {
            dao.observeGroupDaysByTeacher(validId)
                .map { entities ->
                    val current = resolveAuthorizedTeacherId(teacherId)
                    if (current == null || current != validId) emptyList()
                    else GroupDayMapper.sortGroupDays(entities.map { it.toDomain() })
                }
                .collect { send(it) }
        } else {
            _sessionGroupDays
                .map { (ownerId, list) ->
                    val current = resolveAuthorizedTeacherId(teacherId)
                    if (current == null || ownerId != current) emptyList()
                    else GroupDayMapper.sortGroupDays(list.filter { it.teacherId == current })
                }
                .collect { send(it) }
        }
    }.flowOn(ioDispatcher)

    override suspend fun replaceGroupDays(teacherId: String, groupId: String, days: List<String>): Result<Unit> = withContext(ioDispatcher) {
        val validTeacherId = resolveAuthorizedTeacherId(teacherId)
            ?: return@withContext Result.failure(SecurityException("غير مصرح بتعديل أيام المجموعة."))

        if (groupId.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("معرّف المجموعة غير صالح."))
        }

        val trimmedDays = days.map { it.trim() }
        if (trimmedDays.any { it.isEmpty() }) {
            return@withContext Result.failure(IllegalArgumentException("لا يمكن حفظ يوم فارغ في جدول المجموعة."))
        }

        val resolvedCanonical = mutableListOf<String>()
        for (rawDay in trimmedDays) {
            val canonical = GroupDayMapper.toCanonicalEnglishOrNull(rawDay)
                ?: return@withContext Result.failure(
                    IllegalArgumentException("قيمة اليوم غير معتمدة: $rawDay")
                )
            resolvedCanonical.add(canonical)
        }
        val canonicalDays = GroupDayMapper.sortCanonicalEnglish(resolvedCanonical)
        if (canonicalDays.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("يرجى اختيار يوم واحد على الأقل للمجموعة"))
        }

        val groupDao = groupDaoProvider()
        val groupDayDao = groupDayDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى قاعدة البيانات المحلية لأيام المجموعة."))
        val outboxDao = outboxDaoProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى سجل المزامنة المحلي."))

        val associatedGroup = groupDao?.getGroupById(validTeacherId, groupId)?.toDomain()
            ?: try { remoteDataSource.fetchGroupById(validTeacherId, groupId) } catch (_: Exception) { null }
            ?: return@withContext Result.failure(NoSuchElementException("المجموعة غير موجودة لربط أيامها."))
        if (associatedGroup.teacherId != validTeacherId) {
            return@withContext Result.failure(SecurityException("غير مصرح بربط أيام بمجموعة معلم آخر."))
        }

        val previousGroupDays = groupDayDao.getGroupDaysForGroupSync(validTeacherId, groupId)
            .map { it.toDomain() }
        val newGroupDays = canonicalDays.map {
            GroupDay(teacherId = validTeacherId, groupId = groupId, dayOfWeek = it)
        }

        val localScheduleConflict = recurringScheduleConflictMessage(
            teacherId = validTeacherId,
            candidateGroup = associatedGroup,
            candidateDays = newGroupDays
        )
        if (localScheduleConflict != null) {
            return@withContext Result.failure(IllegalArgumentException(localScheduleConflict))
        }

        val nowMillis = System.currentTimeMillis()
        val outboxId = "GROUP_DAYS_REPLACE_${validTeacherId}_${groupId}"
        val outboxOp = OutboxEntity(
            id = outboxId,
            operationType = "REPLACE",
            entityType = "GROUP_DAYS",
            entityId = groupId,
            payload = Json.encodeToString(newGroupDays.map { it.toSupabaseDto() }),
            createdAt = nowMillis,
            status = "PENDING",
            teacherId = validTeacherId
        )

        transactionRunner {
            groupDayDao.deleteGroupDaysForTeacher(validTeacherId, groupId)
            groupDayDao.insertGroupDays(newGroupDays.map { it.toEntity() })
            outboxDao.insertOperation(outboxOp)
        }
        val (ownerId, currentDays) = _sessionGroupDays.value
        val baseDays = if (ownerId == validTeacherId) currentDays else emptyList()
        _sessionGroupDays.value = validTeacherId to (baseDays.filterNot { it.groupId == groupId } + newGroupDays)
        outboxScheduler()

        try {
            remoteDataSource.replaceGroupDaysAtomically(validTeacherId, groupId, newGroupDays)
            if (!sessionActiveChecker(validTeacherId) || teacherIdProvider() != validTeacherId) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء حفظ أيام المجموعة."))
            }
            val latestOutbox = outboxDao.getOperationById(outboxId)
            if (latestOutbox != null && latestOutbox.createdAt == nowMillis) {
                outboxDao.updateOperation(latestOutbox.copy(status = "SYNCED", lastError = null))
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.isScheduleConflict()) {
                transactionRunner {
                    groupDayDao.replaceGroupDaysForTeacher(
                        validTeacherId,
                        groupId,
                        previousGroupDays.map { it.toEntity() }
                    )
                    outboxDao.deleteUnfinishedOperation(outboxId, validTeacherId, nowMillis)
                }
                val (cachedOwner, cachedDays) = _sessionGroupDays.value
                if (cachedOwner == validTeacherId) {
                    _sessionGroupDays.value = validTeacherId to (
                        cachedDays.filterNot { it.groupId == groupId } + previousGroupDays
                    )
                }
                Result.failure(e.toArabicScheduleConflictException())
            } else {
                Log.w("SupabaseGroupRepo", "replaceGroupDays remote failed, Outbox remains PENDING: ${e.message}")
                Result.success(Unit)
            }
        }
    }

    private suspend fun recurringScheduleConflictMessage(
        teacherId: String,
        candidateGroup: Group,
        candidateDays: List<GroupDay>? = null
    ): String? {
        val localGroups = groupDaoProvider()?.observeGroupsByTeacher(teacherId)?.first()
            ?.map { it.toDomain() }
            ?: return null
        val localGroupDays = groupDayDaoProvider()?.getGroupDaysByTeacher(teacherId)
            ?.map { GroupDay(it.teacherId, it.groupId, it.dayOfWeek) }
            ?: return null

        val candidateGroups = localGroups.filterNot { it.id == candidateGroup.id } + candidateGroup
        val effectiveDays = if (candidateDays == null) {
            localGroupDays
        } else {
            localGroupDays.filterNot { it.groupId == candidateGroup.id } + candidateDays
        }
        val issue = LessonCalendarEngine.recurringScheduleIssues(
            groups = candidateGroups,
            groupDays = effectiveDays,
            teacherId = teacherId
        ).firstOrNull {
            it.type == RecurringScheduleIssueType.TIME_OVERLAP &&
                (it.groupId == candidateGroup.id || it.otherGroupId == candidateGroup.id)
        } ?: return null

        val day = GroupDayMapper.toArabicDisplayOrNull(issue.dayOfWeek)
            ?: issue.dayOfWeek.orEmpty()
        val otherGroup = if (issue.groupId == candidateGroup.id) {
            issue.otherGroupName
        } else {
            issue.groupName
        }
        return "موعد المجموعة يتعارض يوم $day مع مجموعة ${otherGroup.orEmpty()}؛ اختر وقتًا آخر."
    }

    private fun upsertGroupInMemory(teacherId: String, group: Group) {
        val (ownerId, currentList) = _sessionGroups.value
        val baseList = if (ownerId == teacherId) currentList else emptyList()
        val mutable = baseList.toMutableList()
        val idx = mutable.indexOfFirst { it.id == group.id }
        if (idx >= 0) {
            mutable[idx] = group
        } else {
            mutable.add(0, group)
        }
        _sessionGroups.value = teacherId to mutable
    }
}
