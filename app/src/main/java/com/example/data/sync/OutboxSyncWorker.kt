package com.example.data.sync

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.core.model.ApplyGradeMonthlyFeeToPeriodRpcRequest
import com.example.core.model.Grade
import com.example.core.model.GradeMonthlyFee
import com.example.core.model.GradeMonthlyFeeSyncStatus
import com.example.core.model.GroupDay
import com.example.core.model.GroupDayMapper
import com.example.core.model.InsertStudentRequest
import com.example.core.model.LessonSession
import com.example.core.model.RestoreStudentRequest
import com.example.core.model.SetGradeMonthlyFeeRpcRequest
import com.example.core.model.SupabaseMonthlyReportDto
import com.example.core.model.HomeworkSubmissionReviewRequest
import com.example.core.model.CreateTeacherLearningMaterialRequest
import com.example.core.model.Teacher
import com.example.core.model.SoftDeleteStudentRequest
import com.example.core.model.SupabaseExamDto
import com.example.core.model.SupabaseGroupDayDto
import com.example.core.model.SupabaseGroupDto
import com.example.core.model.SupabaseHomeworkDto
import com.example.core.model.SupabaseRecitationDto
import com.example.core.model.SupabaseStudentInsertDto
import com.example.core.model.UpdateGroupActiveDto
import com.example.core.model.UpdateStudentOnlineDto
import com.example.core.model.UpdateStudentRequest
import com.example.core.model.UpsertAttendanceRequest
import com.example.core.model.UpsertLessonPaymentRequest
import com.example.core.model.RecordLessonPaymentRequest
import com.example.core.model.toDomain
import com.example.data.auth.AccountSessionManager
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseProvider
import com.example.data.local.entity.OutboxEntity
import com.example.data.local.entity.MonthlyReportEntity
import com.example.data.local.mapper.toEntity
import com.example.data.repository.AttendanceRemoteDataSource
import com.example.data.repository.ExamRemoteDataSource
import com.example.data.repository.GradeRemoteDataSource
import com.example.data.repository.GroupRemoteDataSource
import com.example.data.repository.HomeworkRemoteDataSource
import com.example.data.repository.MonthlyReportRemoteDataSource
import com.example.data.repository.SupabaseMonthlyReportRemoteDataSource
import com.example.data.repository.LessonSessionRemoteDataSource
import com.example.data.repository.SupabaseLessonSessionRemoteDataSource
import com.example.data.repository.PaymentRemoteDataSource
import com.example.data.repository.RecitationRemoteDataSource
import com.example.data.repository.StudentRemoteDataSource
import com.example.data.repository.TeacherProfileOutboxRemoteDataSource
import com.example.data.repository.SupabaseTeacherProfileOutboxRemoteDataSource
import com.example.data.repository.SupabaseAttendanceRemoteDataSource
import com.example.data.repository.SupabaseExamRemoteDataSource
import com.example.data.repository.SupabaseGradeRemoteDataSource
import com.example.data.repository.SupabaseGroupRemoteDataSource
import com.example.data.repository.SupabaseHomeworkRemoteDataSource
import com.example.data.repository.SupabasePaymentRemoteDataSource
import com.example.data.repository.SupabaseRecitationRemoteDataSource
import com.example.data.repository.SupabaseStudentRemoteDataSource
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json

data class OutboxRemoteDependencies(
    val gradeRemote: GradeRemoteDataSource = SupabaseGradeRemoteDataSource(),
    val groupRemote: GroupRemoteDataSource = SupabaseGroupRemoteDataSource(),
    val studentRemote: StudentRemoteDataSource = SupabaseStudentRemoteDataSource(),
    val attendanceRemote: AttendanceRemoteDataSource = SupabaseAttendanceRemoteDataSource(),
    val recitationRemote: RecitationRemoteDataSource = SupabaseRecitationRemoteDataSource(),
    val examRemote: ExamRemoteDataSource = SupabaseExamRemoteDataSource(),
    val homeworkRemote: HomeworkRemoteDataSource = SupabaseHomeworkRemoteDataSource(),
    val paymentRemote: PaymentRemoteDataSource = SupabasePaymentRemoteDataSource(),
    val lessonSessionRemote: LessonSessionRemoteDataSource = SupabaseLessonSessionRemoteDataSource(),
    // Constructed only when a report operation is actually dispatched, so tests/offline startup
    // never instantiate a remote client merely by creating the dependency bundle.
    val monthlyReportRemote: MonthlyReportRemoteDataSource? = null,
    val teacherProfileRemote: TeacherProfileOutboxRemoteDataSource? = null
)

data class OutboxSyncReport(
    val syncedCount: Int = 0,
    val retryableFailureCount: Int = 0,
    val permanentFailureCount: Int = 0
)

class OutboxSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        DatabaseProvider.init(applicationContext)
        val activeTeacherId = AccountSessionManager.getActiveTeacherId()?.takeIf { it.isNotBlank() }
            ?: return Result.success()

        if (!AccountSessionManager.isSessionActive(activeTeacherId)) {
            return Result.success()
        }

        val db = try {
            DatabaseProvider.getDatabase()
        } catch (e: Exception) {
            Log.e(TAG, "Cannot access AppDatabase in OutboxSyncWorker", e)
            return Result.retry()
        }

        val report = syncPendingOperations(
            teacherId = activeTeacherId,
            db = db,
            remotes = OutboxRemoteDependencies(),
            sessionChecker = { id -> AccountSessionManager.isSessionActive(id) }
        )

        return if (report.retryableFailureCount > 0) Result.retry() else Result.success()
    }

    companion object {
        private const val TAG = "OutboxSyncWorker"
        const val MAX_RETRIES = OutboxSyncErrorClassifier.DEFAULT_MAX_RETRIES
        private val json = Json { ignoreUnknownKeys = true }

        fun dependencyPriority(op: OutboxEntity): Int {
            val isDelete = op.operationType.equals("DELETE", ignoreCase = true)
            val isRestore = op.operationType.equals("RESTORE", ignoreCase = true)
            val entity = op.entityType.uppercase()
            // Keep archive and restore events at one priority so createdAt preserves
            // the teacher's actual sequence of state changes for each student.
            if (entity == "STUDENT" && (isDelete || isRestore)) return 16
            return if (!isDelete) {
                when (entity) {
                    "TEACHER_PROFILE" -> 0
                    "GRADE" -> 1
                    "GRADE_MONTHLY_FEE" -> 2
                    "GROUP" -> 3
                    "GROUP_DAYS" -> 4
                    "LESSON_SESSION" -> 5
                    "STUDENT" -> 5
                    "ATTENDANCE" -> 6
                    "RECITATION" -> 7
                    "EXAM" -> 8
                    "HOMEWORK" -> 9
                    "HOMEWORK_SUBMISSION" -> 10
                    "LEARNING_MATERIAL" -> 11
                    "PAYMENT" -> 10
                    "PAYMENT_TRANSACTION" -> 10
                    "MONTHLY_REPORT" -> 11
                    "GRADE_FEE_APPLY" -> 11
                    else -> 12
                }
            } else {
                when (entity) {
                    "PAYMENT" -> 12
                    "HOMEWORK" -> 13
                    "EXAM" -> 14
                    "RECITATION" -> 15
                    "ATTENDANCE" -> 16
                    "LESSON_SESSION" -> 17
                    "STUDENT" -> 18
                    "GROUP_DAYS" -> 19
                    "GROUP" -> 20
                    "GRADE_MONTHLY_FEE" -> 21
                    "GRADE" -> 22
                    else -> 22
                }
            }
        }

        suspend fun syncPendingOperations(
            teacherId: String,
            db: AppDatabase,
            remotes: OutboxRemoteDependencies = OutboxRemoteDependencies(),
            sessionChecker: (String) -> Boolean = { AccountSessionManager.isSessionActive(it) }
        ): OutboxSyncReport {
            if (teacherId.isBlank() || !sessionChecker(teacherId)) {
                return OutboxSyncReport()
            }

            val outboxDao = db.outboxDao()
            // WorkManager uses a unique chain for this worker. Recover claims left by a
            // process death before selecting the next batch.
            outboxDao.recoverInterruptedOperationsForTeacher(teacherId)
            val pendingOps = outboxDao.getUnsyncedOperationsForTeacher(teacherId)
                .filter { it.status == "PENDING" || (it.status == "FAILED" && it.retryCount < MAX_RETRIES) }
                .sortedWith(compareBy<OutboxEntity> { dependencyPriority(it) }.thenBy { it.createdAt })

            var synced = 0
            var retryable = 0
            var permanent = 0
            var syncedGradeFeeOrStudent = false
            val appliedFeePeriods = mutableSetOf<Pair<Int, Int>>()

            for (op in pendingOps) {
                if (!sessionChecker(teacherId)) {
                    break
                }
                if (op.teacherId != teacherId) {
                    continue
                }
                if (op.entityType.equals("GRADE_FEE_APPLY", ignoreCase = true)) {
                    val hasUnsyncedPrerequisites = outboxDao.getUnsyncedOperationsForTeacher(teacherId).any { other ->
                        other.id != op.id && other.entityType.uppercase() in setOf(
                            "GRADE", "GRADE_MONTHLY_FEE", "GROUP", "STUDENT", "PAYMENT", "PAYMENT_TRANSACTION"
                        )
                    }
                    if (hasUnsyncedPrerequisites) {
                        continue
                    }
                }
                // Atomic compare-and-set prevents two workers from sending the same op.
                if (outboxDao.claimOperation(op.id, teacherId) != 1) continue
                val latest = outboxDao.getOperationById(op.id) ?: continue
                if (latest.status != "SYNCING" || latest.teacherId != teacherId) continue

                try {
                    dispatchOperation(latest, db, remotes)
                    if (outboxDao.markOperationSynced(latest.id, teacherId, latest.createdAt) == 1) {
                        synced++
                        val type = latest.entityType.uppercase()
                        if (type == "GRADE_MONTHLY_FEE" || (type == "STUDENT" && latest.operationType.equals("INSERT", true))) {
                            syncedGradeFeeOrStudent = true
                        }
                        if (type == "GRADE_FEE_APPLY") {
                            runCatching {
                                json.decodeFromString<ApplyGradeMonthlyFeeToPeriodRpcRequest>(latest.payload)
                            }.getOrNull()?.let { appliedFeePeriods.add(it.year to it.month) }
                        }
                    } else {
                        Log.w(TAG, "Outbox op ${latest.id} changed during sync; preserving the newer local operation.")
                    }
                } catch (ce: CancellationException) {
                    // Leave the claim for the next unique WorkManager run to recover.
                    throw ce
                } catch (e: Exception) {
                    val nextRetry = latest.retryCount + 1
                    val isPermanent = isNonRetryableError(e) || nextRetry >= MAX_RETRIES
                    val nextStatus = if (isPermanent) "FAILED" else "PENDING"
                    val errorMessage = sanitizeErrorMessage(e)
                    val updated = outboxDao.markOperationFailed(
                        id = latest.id,
                        teacherId = teacherId,
                        createdAt = latest.createdAt,
                        status = nextStatus,
                        retryCount = nextRetry,
                        lastError = errorMessage
                    )
                    if (latest.entityType.equals("GRADE_MONTHLY_FEE", ignoreCase = true)) {
                        db.gradeMonthlyFeeDao().updateSyncState(
                            teacherId = teacherId,
                            gradeId = latest.entityId,
                            syncStatus = if (isPermanent) GradeMonthlyFeeSyncStatus.FAILED.name else GradeMonthlyFeeSyncStatus.PENDING.name,
                            lastError = errorMessage,
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                    if (updated == 1) {
                        if (isPermanent) permanent++ else retryable++
                    }
                    Log.w(TAG, "Failed syncing outbox op ${latest.id} (${latest.entityType}/${latest.operationType}): $errorMessage")
                }
            }

            if (syncedGradeFeeOrStudent && sessionChecker(teacherId)) {
                val remainingDependencies = outboxDao.getUnsyncedOperationsForTeacher(teacherId).any { op ->
                    val type = op.entityType.uppercase()
                    type == "GRADE" || type == "GRADE_MONTHLY_FEE" || type == "STUDENT" || type == "GRADE_FEE_APPLY"
                }
                val period = java.time.YearMonth.now()
                if (!remainingDependencies && (period.year to period.monthValue) !in appliedFeePeriods) {
                    runCatching {
                        remotes.paymentRemote.ensureTeacherMonthlyPaymentDues(
                            teacherId = teacherId,
                            year = period.year,
                            month = period.monthValue
                        )
                    }.onFailure { err ->
                        Log.w(TAG, "Post-outbox ensureTeacherMonthlyPaymentDues deferred: ${err.message}")
                    }
                }
            }

            return OutboxSyncReport(
                syncedCount = synced,
                retryableFailureCount = retryable,
                permanentFailureCount = permanent
            )
        }

        private fun isNonRetryableError(e: Exception): Boolean {
            if (e is SecurityException || e is IllegalArgumentException) return true
            val msg = e.message.orEmpty()
            return OutboxSyncErrorClassifier.isPermissionMessage(msg) ||
                OutboxSyncErrorClassifier.isValidationMessage(msg)
        }

        internal fun sanitizeErrorMessage(e: Exception): String {
            val raw = e.message?.trim().orEmpty()
            if (raw.isBlank()) return e.javaClass.simpleName
            val stripped = raw
                .replace(Regex("""\{[^}]*\}"""), "[redacted]")
                .replace(Regex("""\[[^\]]*\]"""), "[redacted]")
                .replace(Regex("""(?i)key\s*\([^)]*\)\s*=\s*\([^)]*\)"""), "[redacted]")
                .replace(Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}"""), "[email]")
                .replace(Regex("""\b\d{8,}\b"""), "[number]")
                .replace(Regex("""\b\d+\.\d{1,2}\b"""), "[amount]")
                .take(300)
                .trim()
            return stripped.ifBlank { e.javaClass.simpleName }
        }

        private fun isDuplicateKeyError(e: Exception): Boolean {
            val message = e.message?.lowercase().orEmpty()
            return message.contains("23505") ||
                message.contains("duplicate key") ||
                message.contains("already exists") ||
                message.contains("409")
        }

        private suspend fun dispatchOperation(
            op: OutboxEntity,
            db: AppDatabase,
            remotes: OutboxRemoteDependencies
        ) {
            val teacherId = op.teacherId
            val entityType = op.entityType.uppercase()
            val opType = op.operationType.uppercase()

            when (entityType) {
                "TEACHER_PROFILE" -> if (opType == "UPSERT") {
                    val teacher = json.decodeFromString<Teacher>(op.payload)
                    require(teacher.id == teacherId) { "Teacher profile outbox tenant mismatch." }
                    (remotes.teacherProfileRemote ?: SupabaseTeacherProfileOutboxRemoteDataSource()).upsertProfile(teacher)
                }

                "HOMEWORK_SUBMISSION" -> if (opType == "REVIEW") {
                    val request = json.decodeFromString<HomeworkSubmissionReviewRequest>(op.payload)
                    require(request.submissionId == op.entityId) { "Homework review outbox id mismatch." }
                    remotes.homeworkRemote.reviewHomeworkSubmission(
                        submissionId = request.submissionId,
                        score = request.score,
                        maxScore = request.maxScore,
                        feedback = request.feedback,
                        returnToStudent = request.returnToStudent,
                    )
                }

                "LEARNING_MATERIAL" -> if (opType == "CREATE") {
                    val request = json.decodeFromString<CreateTeacherLearningMaterialRequest>(op.payload)
                    require(request.clientRequestId == op.entityId) { "Learning material outbox id mismatch." }
                    remotes.homeworkRemote.createLearningMaterial(request)
                }

                "GRADE" -> when (opType) {
                    "INSERT" -> {
                        val grade = json.decodeFromString<Grade>(op.payload)
                        val saved = remotes.gradeRemote.insertGrade(
                            teacherId = teacherId,
                            id = grade.id,
                            name = grade.name,
                            displayOrder = grade.displayOrder
                        ).copy(teacherId = teacherId)
                        db.gradeDao().upsertGrade(saved.toEntity())
                    }
                    "UPDATE" -> {
                        val grade = json.decodeFromString<Grade>(op.payload)
                        val saved = remotes.gradeRemote.updateGrade(
                            teacherId = teacherId,
                            id = grade.id,
                            name = grade.name,
                            displayOrder = grade.displayOrder
                        ).copy(teacherId = teacherId)
                        db.gradeDao().upsertGrade(saved.toEntity())
                    }
                    "DELETE" -> remotes.gradeRemote.deleteGrade(teacherId, op.entityId)
                }

                "GRADE_MONTHLY_FEE" -> if (opType == "SET_FEE") {
                    val req = json.decodeFromString<SetGradeMonthlyFeeRpcRequest>(op.payload)
                        .copy(teacherId = teacherId)
                    val saved = (remotes.paymentRemote.setGradeMonthlyFee(
                        teacherId = teacherId,
                        gradeId = req.gradeId,
                        monthlyFee = req.monthlyFee
                    ) ?: GradeMonthlyFee(
                        teacherId = teacherId,
                        gradeId = req.gradeId,
                        monthlyFee = req.monthlyFee,
                        syncStatus = GradeMonthlyFeeSyncStatus.SYNCED
                    )).copy(
                        teacherId = teacherId,
                        syncStatus = GradeMonthlyFeeSyncStatus.SYNCED,
                        lastError = null
                    )
                    db.gradeMonthlyFeeDao().upsertFee(saved.toEntity())
                }

                "GRADE_FEE_APPLY" -> if (opType == "APPLY_TO_PERIOD") {
                    val req = json.decodeFromString<ApplyGradeMonthlyFeeToPeriodRpcRequest>(op.payload)
                        .copy(teacherId = teacherId)
                    remotes.paymentRemote.applyGradeMonthlyFeeToPeriod(
                        teacherId = teacherId,
                        gradeId = req.gradeId,
                        year = req.year,
                        month = req.month,
                        monthlyFee = req.monthlyFee
                    )
                    val refreshed = remotes.paymentRemote.fetchMonthlyPayments(teacherId, req.year, req.month)
                    if (refreshed.isNotEmpty()) {
                        db.paymentDao().upsertPayments(refreshed.map { it.toEntity() })
                    }
                }

                "GROUP" -> when (opType) {
                    "INSERT" -> {
                        val dto = json.decodeFromString<SupabaseGroupDto>(op.payload)
                        val created = remotes.groupRemote.createGroup(dto.toDomain().copy(teacherId = teacherId))
                        db.groupDao().insertGroup(created.toEntity())
                    }
                    "UPDATE" -> {
                        val dto = json.decodeFromString<SupabaseGroupDto>(op.payload)
                        val updated = remotes.groupRemote.updateGroup(dto.toDomain().copy(teacherId = teacherId))
                        db.groupDao().insertGroup(updated.toEntity())
                    }
                    "SET_ACTIVE" -> {
                        val dto = json.decodeFromString<UpdateGroupActiveDto>(op.payload)
                        val updated = remotes.groupRemote.setGroupActive(teacherId, op.entityId, dto.active)
                        if (updated != null) {
                            db.groupDao().insertGroup(updated.toEntity())
                        }
                    }
                    "DELETE" -> {
                        remotes.groupRemote.deleteGroupDays(teacherId, op.entityId)
                        remotes.groupRemote.deleteGroupRow(teacherId, op.entityId)
                    }
                }

                "GROUP_DAYS" -> if (opType == "REPLACE") {
                    val dtos = json.decodeFromString<List<SupabaseGroupDayDto>>(op.payload)
                    val canonicalDays = dtos.map { dto ->
                        val canonical = GroupDayMapper.toCanonicalEnglishOrNull(dto.dayOfWeek)
                            ?: throw IllegalArgumentException("Invalid day_of_week in outbox payload: '${dto.dayOfWeek}'")
                        GroupDay(
                            teacherId = teacherId,
                            groupId = op.entityId,
                            dayOfWeek = canonical
                        )
                    }.distinctBy { Triple(it.teacherId, it.groupId, it.dayOfWeek) }
                    remotes.groupRemote.deleteGroupDays(teacherId, op.entityId)
                    if (canonicalDays.isNotEmpty()) {
                        remotes.groupRemote.insertGroupDays(canonicalDays)
                    }
                }

                "LESSON_SESSION" -> when (opType) {
                    "UPSERT" -> {
                        val session = json.decodeFromString<LessonSession>(op.payload).copy(teacherId = teacherId)
                        val saved = remotes.lessonSessionRemote.upsertSession(session)
                        db.lessonSessionDao().upsert(saved.toEntity())
                    }
                    "DELETE" -> {
                        remotes.lessonSessionRemote.deleteSession(teacherId, op.entityId)
                        db.lessonSessionDao().delete(teacherId, op.entityId)
                    }
                }

                "STUDENT" -> when (opType) {
                    "INSERT" -> {
                        val req = json.decodeFromString<InsertStudentRequest>(op.payload)
                        val insertDto = SupabaseStudentInsertDto(
                            id = req.id.ifBlank { op.entityId },
                            teacherId = teacherId,
                            gradeId = req.gradeId,
                            fullName = req.fullName,
                            parentPhone = req.parentPhone,
                            hasWhatsApp = req.hasWhatsApp,
                            alternativePhone = req.alternativePhone,
                            groupId = req.groupId
                        )
                        val created = try {
                            remotes.studentRemote.insertStudent(insertDto)
                        } catch (e: Exception) {
                            if (isDuplicateKeyError(e)) {
                                remotes.studentRemote.fetchStudentById(teacherId, insertDto.id) ?: throw e
                            } else {
                                throw e
                            }
                        }
                        val existingLocal = db.studentDao().getStudentByIdSync(teacherId, created.studentId)
                        val merged = if (created.groupId == null && existingLocal?.groupId != null) {
                            created.copy(groupId = existingLocal.groupId)
                        } else {
                            created
                        }
                        db.studentDao().upsertStudent(merged.toEntity())
                    }
                    "UPDATE" -> {
                        val req = json.decodeFromString<UpdateStudentRequest>(op.payload)
                        val onlineDto = UpdateStudentOnlineDto(
                            gradeId = req.gradeId,
                            fullName = req.fullName,
                            parentPhone = req.parentPhone,
                            hasWhatsApp = req.hasWhatsApp,
                            alternativePhone = req.alternativePhone,
                            groupId = req.groupId
                        )
                        val updated = remotes.studentRemote.updateStudent(teacherId, op.entityId, onlineDto)
                        db.studentDao().upsertStudent(updated.toEntity())
                    }
                    "DELETE" -> {
                        val req = json.decodeFromString<SoftDeleteStudentRequest>(op.payload)
                        remotes.studentRemote.softDeleteStudent(teacherId, op.entityId, req.deletedAt)
                    }
                    "RESTORE" -> {
                        json.decodeFromString<RestoreStudentRequest>(op.payload)
                        remotes.studentRemote.restoreStudent(teacherId, op.entityId)
                    }
                }

                "ATTENDANCE" -> when (opType) {
                    "UPSERT" -> {
                        val req = json.decodeFromString<UpsertAttendanceRequest>(op.payload)
                            .copy(teacherId = teacherId)
                        val saved = remotes.attendanceRemote.upsertAttendance(req)
                        db.withTransaction {
                            db.attendanceDao().reconcileAttendance(teacherId, saved.toEntity())
                        }
                    }
                    "DELETE" -> {
                        val parts = op.entityId.split("_")
                        if (parts.size >= 2 && parts[1].matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) {
                            remotes.attendanceRemote.deleteAttendanceByStudentAndDate(teacherId, parts[0], parts[1])
                        } else {
                            remotes.attendanceRemote.deleteAttendanceById(teacherId, op.entityId)
                        }
                    }
                }

                "RECITATION" -> when (opType) {
                    "INSERT" -> {
                        val dto = json.decodeFromString<SupabaseRecitationDto>(op.payload).copy(teacherId = teacherId)
                        val saved = remotes.recitationRemote.insertRecitation(dto)
                        db.recitationDao().upsertSingleRecitation(saved.toEntity())
                    }
                    "UPDATE" -> {
                        val dto = json.decodeFromString<SupabaseRecitationDto>(op.payload).copy(teacherId = teacherId)
                        val updated = remotes.recitationRemote.updateRecitation(teacherId, dto)
                        db.recitationDao().upsertSingleRecitation(updated.toEntity())
                    }
                    "DELETE" -> remotes.recitationRemote.deleteRecitation(teacherId, op.entityId)
                }

                "EXAM" -> when (opType) {
                    "INSERT" -> {
                        val dto = json.decodeFromString<SupabaseExamDto>(op.payload).copy(teacherId = teacherId)
                        val saved = remotes.examRemote.insertExam(dto)
                        db.examDao().upsertSingleExam(saved.toEntity())
                    }
                    "UPDATE" -> {
                        val dto = json.decodeFromString<SupabaseExamDto>(op.payload).copy(teacherId = teacherId)
                        val updated = remotes.examRemote.updateExam(teacherId, dto)
                        db.examDao().upsertSingleExam(updated.toEntity())
                    }
                    "DELETE" -> remotes.examRemote.deleteExam(teacherId, op.entityId)
                }

                "HOMEWORK" -> when (opType) {
                    "INSERT" -> {
                        val dto = json.decodeFromString<SupabaseHomeworkDto>(op.payload).copy(teacherId = teacherId)
                        val saved = remotes.homeworkRemote.insertHomework(dto)
                        db.homeworkDao().upsertSingleHomework(saved.toEntity())
                    }
                    "UPDATE" -> {
                        val dto = json.decodeFromString<SupabaseHomeworkDto>(op.payload).copy(teacherId = teacherId)
                        val updated = remotes.homeworkRemote.updateHomework(teacherId, dto)
                        db.homeworkDao().upsertSingleHomework(updated.toEntity())
                    }
                    "DELETE" -> remotes.homeworkRemote.deleteHomework(teacherId, op.entityId)
                }

                "MONTHLY_REPORT" -> if (opType == "UPSERT") {
                    val dto = json.decodeFromString<SupabaseMonthlyReportDto>(op.payload)
                        .copy(teacherId = teacherId)
                    val remote = remotes.monthlyReportRemote ?: SupabaseMonthlyReportRemoteDataSource()
                    // Fetch-before-write makes a retried operation idempotent if the server committed
                    // an insert but the client lost the response before marking the outbox row synced.
                    val existing = remote.fetchMonthlyReport(
                        teacherId = teacherId,
                        studentId = dto.studentId,
                        year = dto.year,
                        month = dto.month
                    )
                    val existingId = existing?.id?.takeIf { it.isNotBlank() }
                    val saved = if (existingId != null) {
                        remote.updateMonthlyReport(
                            teacherId = teacherId,
                            reportId = existingId,
                            dto = dto.copy(id = existingId)
                        )
                    } else {
                        remote.insertMonthlyReport(dto)
                    }
                    db.monthlyReportDao().upsertReport(
                        MonthlyReportEntity.fromModel(teacherId, saved)
                    )
                }

                "PAYMENT_TRANSACTION" -> if (opType == "INSERT") {
                    val request = json.decodeFromString<RecordLessonPaymentRequest>(op.payload).copy(teacherId = teacherId)
                    val saved = remotes.paymentRemote.recordPayment(request)
                    db.withTransaction {
                        db.paymentDao().upsertSinglePayment(saved.payment.toEntity())
                        db.paymentDao().upsertTransaction(saved.transaction.toEntity())
                    }
                }

                "PAYMENT" -> if (opType == "UPSERT") {
                    val req = json.decodeFromString<UpsertLessonPaymentRequest>(op.payload)
                        .copy(teacherId = teacherId)
                    val saved = remotes.paymentRemote.upsertPayment(req)
                    db.paymentDao().upsertSinglePayment(saved.toEntity())
                }
            }
        }
    }
}
