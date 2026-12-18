package com.example.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseProvider
import com.example.data.local.entity.OutboxEntity
import com.example.data.sync.OutboxSyncScheduler
import com.example.data.sync.NetworkMonitor
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.example.core.model.GradeMonthlyReportOverview
import com.example.core.model.MonthlyReport
import com.example.core.model.StudentMonthlyPerformance
import com.example.core.model.StudentMonthlyPerformanceViewDto
import com.example.core.model.SupabaseMonthlyReportDto
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

interface MonthlyReportRemoteDataSource {
    suspend fun fetchReportsForStudent(teacherId: String, studentId: String): List<MonthlyReport> = emptyList()
    suspend fun fetchMonthlyReport(teacherId: String, studentId: String, year: Int, month: Int): SupabaseMonthlyReportDto?
    suspend fun updateMonthlyReport(teacherId: String, reportId: String, dto: SupabaseMonthlyReportDto): MonthlyReport
    suspend fun insertMonthlyReport(dto: SupabaseMonthlyReportDto): MonthlyReport
    suspend fun fetchStudentMonthlyPerformance(studentId: String, year: Int, month: Int): StudentMonthlyPerformance?
    suspend fun fetchGradeMonthlyPerformanceList(gradeId: String?, year: Int, month: Int): List<StudentMonthlyPerformance>
}

class SupabaseMonthlyReportRemoteDataSource(
    private val client: SupabaseClient = SupabaseClientProvider.client
) : MonthlyReportRemoteDataSource {

    override suspend fun fetchMonthlyReport(
        teacherId: String,
        studentId: String,
        year: Int,
        month: Int
    ): SupabaseMonthlyReportDto? {
        return client.postgrest["monthly_reports"]
            .select {
                filter {
                    eq("student_id", studentId)
                    eq("teacher_id", teacherId)
                    eq("year", year)
                    eq("month", month)
                }
            }
            .decodeSingleOrNull<SupabaseMonthlyReportDto>()
    }

    override suspend fun fetchReportsForStudent(teacherId: String, studentId: String): List<MonthlyReport> {
        return client.postgrest["monthly_reports"]
            .select {
                filter {
                    eq("student_id", studentId)
                    eq("teacher_id", teacherId)
                }
            }
            .decodeList<SupabaseMonthlyReportDto>()
            .map { it.toMonthlyReport() }
    }

    override suspend fun updateMonthlyReport(
        teacherId: String,
        reportId: String,
        dto: SupabaseMonthlyReportDto
    ): MonthlyReport {
        return client.postgrest["monthly_reports"]
            .update(dto) {
                filter {
                    eq("id", reportId)
                    eq("teacher_id", teacherId)
                }
                select()
            }
            .decodeSingle<SupabaseMonthlyReportDto>()
            .toMonthlyReport()
    }

    override suspend fun insertMonthlyReport(dto: SupabaseMonthlyReportDto): MonthlyReport {
        return client.postgrest["monthly_reports"]
            .insert(dto) {
                select()
            }
            .decodeSingle<SupabaseMonthlyReportDto>()
            .toMonthlyReport()
    }

    override suspend fun fetchStudentMonthlyPerformance(
        studentId: String,
        year: Int,
        month: Int
    ): StudentMonthlyPerformance? {
        val params = buildJsonObject {
            put("p_year", year)
            put("p_month", month)
            put("p_student_id", studentId)
        }
        return client.postgrest.rpc(
            function = "get_student_monthly_performance",
            parameters = params
        ).decodeList<StudentMonthlyPerformanceViewDto>()
            .firstOrNull()
            ?.toStudentMonthlyPerformance()
    }

    override suspend fun fetchGradeMonthlyPerformanceList(
        gradeId: String?,
        year: Int,
        month: Int
    ): List<StudentMonthlyPerformance> {
        val params = buildJsonObject {
            put("p_year", year)
            put("p_month", month)
            if (gradeId != null) {
                put("p_grade_id", gradeId)
            }
        }
        return client.postgrest.rpc(
            function = "get_student_monthly_performance",
            parameters = params
        ).decodeList<StudentMonthlyPerformanceViewDto>()
            .map { it.toStudentMonthlyPerformance() }
    }
}

class SupabaseMonthlyReportRepository(
    private val remoteDataSource: MonthlyReportRemoteDataSource = SupabaseMonthlyReportRemoteDataSource(),
    private val teacherIdProvider: () -> String? = {
        SupabaseClientProvider.mockTeacherId
            ?: AccountSessionManager.getRestorableLocalSession()?.teacherId
            ?: try { SupabaseClientProvider.client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }
    },
    private val sessionActiveChecker: (String) -> Boolean = { teacherId ->
        AccountSessionManager.isSessionActive(teacherId)
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val localDaoProvider: () -> com.example.data.local.dao.MonthlyReportDao? = {
        runCatching { com.example.data.local.DatabaseProvider.getDatabase().monthlyReportDao() }.getOrNull()
    },
    private val databaseProvider: () -> AppDatabase? = {
        runCatching { DatabaseProvider.getDatabase() }.getOrNull()
    },
    private val networkMonitor: NetworkMonitor? = null
) : MonthlyReportRepository {

    private fun resolveActiveTeacherId(): String? {
        val teacherId = teacherIdProvider()?.takeIf { it.isNotBlank() } ?: return null
        return if (sessionActiveChecker(teacherId)) teacherId else null
    }

    private fun isStillAuthorized(teacherId: String): Boolean =
        sessionActiveChecker(teacherId) && teacherIdProvider() == teacherId

    private fun reportOutboxEntityId(studentId: String, year: Int, month: Int): String =
        "$studentId::$year::$month"

    private suspend fun pendingMonthlyReportKeys(teacherId: String): Set<String> {
        val db = databaseProvider() ?: return emptySet()
        return db.outboxDao()
            .getUnsyncedOperationsForTeacher(teacherId)
            .asSequence()
            .filter { it.entityType.equals("MONTHLY_REPORT", ignoreCase = true) }
            .map { it.entityId }
            .toSet()
    }

    fun clearCache() {
        // Tenant-scoped Room cache is preserved for offline startup across sessions of the same teacher.
    }

    override suspend fun fetchReportsForStudentResult(studentId: String): Result<List<MonthlyReport>> =
        withContext(ioDispatcher) {
            val teacherId = resolveActiveTeacherId()
                ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))
            val dao = localDaoProvider()
            if (networkMonitor?.currentSnapshot()?.isInternetValidated == false) {
                val cached = dao?.getReportsForStudent(teacherId, studentId)
                    ?.map { it.toMonthlyReport() }
                    .orEmpty()
                    .sortedWith(compareByDescending<MonthlyReport> { it.year }.thenByDescending { it.month })
                return@withContext if (cached.isNotEmpty()) {
                    Result.success(cached)
                } else {
                    Result.failure(IllegalStateException("لا توجد تقارير محفوظة على هذا الجهاز لهذا الطالب بعد."))
                }
            }
            try {
                val reports = remoteDataSource.fetchReportsForStudent(teacherId, studentId)
                if (!isStillAuthorized(teacherId)) {
                    return@withContext Result.failure(IllegalStateException("انتهت الجلسة."))
                }

                // Keep locally edited reports visible until their exact outbox operation has synced.
                val pendingKeys = pendingMonthlyReportKeys(teacherId)
                val pendingLocal = dao?.getReportsForStudent(teacherId, studentId)
                    .orEmpty()
                    .filter { reportOutboxEntityId(it.studentId, it.year, it.month) in pendingKeys }
                    .map { it.toMonthlyReport() }
                val merged = (reports.associateBy { it.year to it.month } +
                    pendingLocal.associateBy { it.year to it.month })
                    .values
                    .sortedWith(compareByDescending<MonthlyReport> { it.year }.thenByDescending { it.month })

                if (dao != null && merged.isNotEmpty()) {
                    dao.upsertReports(
                        merged.map { com.example.data.local.entity.MonthlyReportEntity.fromModel(teacherId, it) }
                    )
                }
                Result.success(merged)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("SupabaseMonthlyReportRepo", "fetchReportsForStudent failed: ${e.javaClass.simpleName}")
                val cached = dao?.getReportsForStudent(teacherId, studentId)?.map { it.toMonthlyReport() }.orEmpty()
                if (cached.isNotEmpty()) {
                    Result.success(cached.sortedWith(compareByDescending<MonthlyReport> { it.year }.thenByDescending { it.month }))
                } else {
                    Result.failure(e)
                }
            }
        }

    override suspend fun fetchMonthlyReportResult(
        studentId: String,
        year: Int,
        month: Int
    ): Result<MonthlyReport?> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى إعادة تسجيل الدخول."))
        val dao = localDaoProvider()
        val cachedExact = dao?.getReport(teacherId, studentId, year, month)

        if (networkMonitor?.currentSnapshot()?.isInternetValidated == false) {
            return@withContext if (cachedExact != null) {
                Result.success(cachedExact.toMonthlyReport())
            } else {
                Result.failure(IllegalStateException("هذا التقرير غير محفوظ على الجهاز، وسيظهر بعد الاتصال بالإنترنت."))
            }
        }

        // An unsynced local edit is newer than the server copy and must not be overwritten by refresh.
        if (cachedExact != null &&
            reportOutboxEntityId(studentId, year, month) in pendingMonthlyReportKeys(teacherId)
        ) {
            return@withContext Result.success(cachedExact.toMonthlyReport())
        }

        try {
            val dto = remoteDataSource.fetchMonthlyReport(teacherId, studentId, year, month)
            if (!isStillAuthorized(teacherId)) {
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب التقرير."))
            }
            val model = dto?.toMonthlyReport()
            if (dao != null && model != null) {
                dao.upsertReport(
                    com.example.data.local.entity.MonthlyReportEntity.fromModel(teacherId, model)
                )
            }
            Result.success(model)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseMonthlyReport", "fetchMonthlyReportResult failed: ${e.message}", e)
            if (!isStillAuthorized(teacherId)) {
                return@withContext Result.failure(
                    IllegalStateException("انتهت الجلسة أثناء استرجاع التقرير الشهري.", e)
                )
            }
            // A cached report is a valid offline fallback only for the exact requested month.
            if (cachedExact != null) {
                Result.success(cachedExact.toMonthlyReport())
            } else {
                Result.failure(e)
            }
        }
    }

    override suspend fun getMonthlyReport(
        studentId: String,
        year: Int,
        month: Int
    ): MonthlyReport? = fetchMonthlyReportResult(studentId, year, month).getOrNull()

    override suspend fun saveOrUpdateMonthlyReport(
        studentId: String,
        year: Int,
        month: Int,
        teacherNote: String
    ): Result<MonthlyReport> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى إعادة تسجيل الدخول."))
        val db = databaseProvider()
            ?: return@withContext Result.failure(IllegalStateException("تعذر فتح قاعدة البيانات المحلية لحفظ التقرير."))

        try {
            if (!isStillAuthorized(teacherId)) {
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء حفظ التقرير."))
            }

            val existing = db.monthlyReportDao().getReport(teacherId, studentId, year, month)
            val now = System.currentTimeMillis()
            val report = MonthlyReport(
                reportId = existing?.reportId?.takeIf { it.isNotBlank() }
                    ?: java.util.UUID.randomUUID().toString(),
                studentId = studentId,
                year = year,
                month = month,
                teacherNote = teacherNote,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now
            )
            val dto = SupabaseMonthlyReportDto(
                id = report.reportId,
                teacherId = teacherId,
                studentId = studentId,
                year = year,
                month = month,
                teacherNote = teacherNote
            )
            val operation = OutboxEntity(
                id = java.util.UUID.randomUUID().toString(),
                operationType = "UPSERT",
                entityType = "MONTHLY_REPORT",
                entityId = reportOutboxEntityId(studentId, year, month),
                payload = Json.encodeToString(dto),
                createdAt = now,
                status = "PENDING",
                teacherId = teacherId
            )

            // Local report + outbox intent are committed atomically. No network call is needed here.
            db.withTransaction {
                if (!isStillAuthorized(teacherId)) {
                    throw IllegalStateException("انتهت الجلسة أثناء حفظ التقرير.")
                }
                db.monthlyReportDao().upsertReport(
                    com.example.data.local.entity.MonthlyReportEntity.fromModel(teacherId, report)
                )
                db.outboxDao().insertOperation(operation)
            }

            // WorkManager has a CONNECTED constraint; scheduling while offline is safe and waits for connectivity.
            runCatching { OutboxSyncScheduler.scheduleSync() }
            Result.success(report)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseMonthlyReport", "saveOrUpdateMonthlyReport failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    override suspend fun fetchStudentMonthlyPerformanceResult(
        studentId: String,
        year: Int,
        month: Int
    ): Result<StudentMonthlyPerformance?> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى إعادة تسجيل الدخول."))

        try {
            val perf = remoteDataSource.fetchStudentMonthlyPerformance(studentId, year, month)
            if (!isStillAuthorized(teacherId)) {
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب الأداء الشهري."))
            }
            Result.success(perf)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseMonthlyReport", "fetchStudentMonthlyPerformanceResult failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    override suspend fun getStudentMonthlyPerformance(
        studentId: String,
        year: Int,
        month: Int
    ): StudentMonthlyPerformance? = fetchStudentMonthlyPerformanceResult(studentId, year, month).getOrNull()

    override suspend fun fetchGradeMonthlyReportOverviewResult(
        gradeId: String?,
        year: Int,
        month: Int
    ): Result<GradeMonthlyReportOverview> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى إعادة تسجيل الدخول."))

        try {
            val list = remoteDataSource.fetchGradeMonthlyPerformanceList(gradeId, year, month)
            if (!isStillAuthorized(teacherId)) {
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب التقرير الشهري."))
            }

            val total = list.size
            val avgAttendance = if (total > 0) list.map { it.attendanceSummary.attendanceRate }.average().toFloat() else 0f
            val avgRecitation = if (total > 0) list.map { it.recitationSummary.averagePercentage }.average().toFloat() else 0f
            val avgExam = if (total > 0) list.map { it.examSummary.averagePercentage }.average().toFloat() else 0f

            val gradeName = if (gradeId != null && list.isNotEmpty()) {
                list.first().grade?.name ?: "الصف المحدد"
            } else if (gradeId != null) {
                "الصف المحدد"
            } else {
                "جميع الصفوف"
            }

            Result.success(
                GradeMonthlyReportOverview(
                    month = month,
                    year = year,
                    gradeId = gradeId,
                    gradeName = gradeName,
                    totalStudents = total,
                    averageAttendanceRate = avgAttendance,
                    averageRecitationRate = avgRecitation,
                    averageExamRate = avgExam,
                    studentPerformances = list
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseMonthlyReport", "fetchGradeMonthlyReportOverviewResult failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    override suspend fun getGradeMonthlyReportOverview(
        gradeId: String?,
        year: Int,
        month: Int
    ): GradeMonthlyReportOverview {
        return fetchGradeMonthlyReportOverviewResult(gradeId, year, month).getOrElse {
            GradeMonthlyReportOverview(
                month = month,
                year = year,
                gradeId = gradeId,
                gradeName = if (gradeId == null) "جميع الصفوف" else "",
                totalStudents = 0,
                averageAttendanceRate = 0f,
                averageRecitationRate = 0f,
                averageExamRate = 0f,
                studentPerformances = emptyList()
            )
        }
    }
}
