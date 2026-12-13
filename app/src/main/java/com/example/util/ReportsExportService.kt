package com.example.util

import android.content.Context
import com.example.core.model.*
import com.example.data.repository.AttendanceRepository
import com.example.data.repository.ExamRepository
import com.example.data.repository.HomeworkRepository
import com.example.data.repository.MonthlyReportRepository
import com.example.data.repository.PaymentRepository
import com.example.data.repository.RecitationRepository
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.TeacherRepository
import com.example.data.security.FinancialAuthorizationGrant
import com.example.data.security.FinancialAuthorizationScope
import com.example.data.security.FinancialPrivacyPinManager
import com.example.ui.reports.ReportsAnalyticsCalculator
import com.example.ui.reports.ReportsUiState
import com.example.ui.reports.TopStudentsMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class ReportExportKind {
    ALL_STUDENTS_MONTHLY_PDF,
    SELECTED_STUDENT_MONTHLY_PDF,
    GROUP_WORKBOOK,
    GRADE_WORKBOOK,
    MONTH_COMPARISON,
    PERFORMANCE_AND_ABSENCE,
    FEE_COLLECTION,
    TEACHER_SUMMARY
}

data class ReportExportArtifact(
    val file: File,
    val mimeType: String,
    val title: String
)

class FinancialExportUnauthorizedException(
    message: String = "يتطلب تصدير التقارير المالية التحقق من رمز الخصوصية أولًا."
) : SecurityException(message)

object ReportsExportService {
    const val PDF_MIME = "application/pdf"
    const val XLSX_MIME = ExcelWorkbookExporter.MIME_TYPE
    const val ZIP_MIME = "application/zip"

    fun isFinancialExport(kind: ReportExportKind): Boolean =
        kind != ReportExportKind.PERFORMANCE_AND_ABSENCE

    private data class Snapshot(
        val students: List<Student>,
        val grades: List<Grade>,
        val groups: List<Group>,
        val attendance: List<Attendance>,
        val recitations: List<Recitation>,
        val exams: List<Exam>,
        val homework: List<Homework>,
        val teacher: Teacher?,
        val payments: List<LessonPayment>
    )

    private data class StudentMonthMetrics(
        val student: Student,
        val sessions: Int,
        val present: Int,
        val absent: Int,
        val late: Int,
        val excused: Int,
        val attendancePercent: Double?,
        val recitationCount: Int,
        val recitationPercent: Double?,
        val examCount: Int,
        val examPercent: Double?,
        val homeworkCompleted: Int,
        val homeworkCount: Int,
        val homeworkPercent: Double?,
        val dueAmount: Double,
        val paidAmount: Double,
        val remainingAmount: Double
    ) {
        val overallPercent: Double?
            get() = listOfNotNull(attendancePercent, recitationPercent, examPercent, homeworkPercent)
                .takeIf { it.isNotEmpty() }?.average()
    }

    internal data class ExportDataSource(
        val attendanceRepository: AttendanceRepository? = null,
        val recitationRepository: RecitationRepository? = null,
        val examRepository: ExamRepository? = null,
        val homeworkRepository: HomeworkRepository? = null,
        val teacherRepository: TeacherRepository? = null,
        val paymentRepository: PaymentRepository? = null,
        val monthlyReportRepository: MonthlyReportRepository? = null
    ) {
        fun attendance(): AttendanceRepository = attendanceRepository ?: RepositoryProvider.attendanceRepository
        fun recitations(): RecitationRepository = recitationRepository ?: RepositoryProvider.recitationRepository
        fun exams(): ExamRepository = examRepository ?: RepositoryProvider.examRepository
        fun homework(): HomeworkRepository = homeworkRepository ?: RepositoryProvider.homeworkRepository
        fun teacher(): TeacherRepository = teacherRepository ?: RepositoryProvider.teacherRepository
        fun payments(): PaymentRepository = paymentRepository ?: RepositoryProvider.paymentRepository
        fun monthlyReports(): MonthlyReportRepository = monthlyReportRepository ?: RepositoryProvider.monthlyReportRepository
    }

    suspend fun generate(
        context: Context,
        kind: ReportExportKind,
        state: ReportsUiState,
        authorization: FinancialAuthorizationGrant? = null,
        pinManager: FinancialPrivacyPinManager? = RepositoryProvider.financialPrivacyPinManager
    ): ReportExportArtifact = generateWithDataSource(
        context = context,
        kind = kind,
        state = state,
        authorization = authorization,
        pinManager = pinManager,
        dataSource = ExportDataSource()
    )

    internal suspend fun generateWithDataSource(
        context: Context,
        kind: ReportExportKind,
        state: ReportsUiState,
        authorization: FinancialAuthorizationGrant? = null,
        pinManager: FinancialPrivacyPinManager? = RepositoryProvider.financialPrivacyPinManager,
        dataSource: ExportDataSource = ExportDataSource()
    ): ReportExportArtifact {
        val requiresFinancialAuth = isFinancialExport(kind)
        if (requiresFinancialAuth) {
            val authorized = pinManager != null &&
                pinManager.validateAuthorization(
                    grant = authorization,
                    requiredScope = FinancialAuthorizationScope.FINANCIAL_EXPORT
                )
            if (!authorized) {
                throw FinancialExportUnauthorizedException()
            }
        }

        val usesMonthlySelection = state.isMonthlyReportMode ||
            state.activeQuickAction == com.example.ui.reports.QuickActionType.MONTHLY_REPORTS
        val month = if (usesMonthlySelection) {
            YearMonth.of(state.selectedYear, state.selectedMonth.coerceIn(1, 12))
        } else {
            YearMonth.of(state.selectedDate.year, state.selectedDate.monthValue)
        }
        val snapshot = loadSnapshot(state, month, includePayments = requiresFinancialAuth, dataSource = dataSource)
        return when (kind) {
            ReportExportKind.ALL_STUDENTS_MONTHLY_PDF -> createAllStudentsPdfZip(
                context = context,
                snapshot = snapshot,
                month = month,
                dataSource = dataSource,
                authorization = authorization,
                pinManager = pinManager
            )
            ReportExportKind.SELECTED_STUDENT_MONTHLY_PDF -> {
                val student = snapshot.students.firstOrNull { it.studentId == state.selectedStudentId }
                    ?: throw IllegalStateException("اختر طالبًا من تبويب الطلاب أولًا.")
                ReportExportArtifact(
                    createStudentPdf(
                        context = context,
                        snapshot = snapshot,
                        student = student,
                        month = month,
                        dataSource = dataSource,
                        authorization = authorization,
                        pinManager = pinManager
                    ),
                    PDF_MIME,
                    "التقرير الشهري - ${student.fullName}"
                )
            }
            ReportExportKind.GROUP_WORKBOOK -> {
                val groupId = state.selectedGroupId ?: state.monthlyGroupFilterId
                val group = snapshot.groups.firstOrNull { it.id == groupId }
                    ?: throw IllegalStateException("اختر مجموعة أولًا.")
                val scoped = snapshot.students.filter { it.groupId == group.id }
                val sheets = studentWorkbookSheets(snapshot, scoped, month, includeGroupColumn = false) +
                    attendanceDetailSheet(snapshot, scoped, month) +
                    assessmentDetailsSheet(snapshot, scoped, month) +
                    paymentTransactionsSheet(snapshot, scoped.map { it.studentId }.toSet(), month, dataSource)
                workbook(
                    context,
                    "group_report_${month}_${safeName(group.name)}",
                    "تقرير مجموعة ${group.name}",
                    sheets
                )
            }
            ReportExportKind.GRADE_WORKBOOK -> {
                val gradeId = state.selectedGradeId ?: state.monthlyGradeFilterId
                val grade = snapshot.grades.firstOrNull { it.id == gradeId }
                    ?: throw IllegalStateException("اختر صفًا أولًا.")
                val scoped = snapshot.students.filter { it.gradeId == grade.id }
                val sheets = studentWorkbookSheets(snapshot, scoped, month, includeGroupColumn = true) +
                    attendanceDetailSheet(snapshot, scoped, month) +
                    assessmentDetailsSheet(snapshot, scoped, month) +
                    paymentTransactionsSheet(snapshot, scoped.map { it.studentId }.toSet(), month, dataSource)
                workbook(
                    context,
                    "grade_report_${month}_${safeName(grade.name)}",
                    "التقرير الشامل - ${grade.name}",
                    sheets
                )
            }
            ReportExportKind.MONTH_COMPARISON -> createMonthComparison(context, snapshot, month, dataSource)
            ReportExportKind.PERFORMANCE_AND_ABSENCE -> createPerformanceWorkbook(context, snapshot, state)
            ReportExportKind.FEE_COLLECTION -> createFeesWorkbook(context, snapshot, month)
            ReportExportKind.TEACHER_SUMMARY -> createTeacherWorkbook(context, snapshot, month)
        }
    }

    private suspend fun loadSnapshot(
        state: ReportsUiState,
        month: YearMonth,
        includePayments: Boolean,
        dataSource: ExportDataSource
    ): Snapshot {
        val students = state.students.filter { it.deletedAt == null }
        val grades = state.grades
        val groups = state.groups
        val attendance = dataSource.attendance().getAllAttendanceForTeacher().first()
        val recitations = dataSource.recitations().getAllRecitationsForTeacher().first()
        val exams = dataSource.exams().getAllExamsForTeacher().first()
        val homework = dataSource.homework().getHomeworkForTeacher().first()
        val teacher = runCatching { dataSource.teacher().fetchCurrentTeacher() }.getOrNull()
        val activeStudentIds = students.map { it.studentId }.toSet()
        val payments = if (includePayments) {
            dataSource.payments().getMonthlyPaymentsList(month.year, month.monthValue)
                .filter { it.studentId in activeStudentIds }
        } else {
            emptyList()
        }
        return Snapshot(students, grades, groups, attendance, recitations, exams, homework, teacher, payments)
    }

    private suspend fun loadPaymentsForMonth(month: YearMonth, dataSource: ExportDataSource): List<LessonPayment> =
        dataSource.payments().getMonthlyPaymentsList(month.year, month.monthValue)

    private fun inMonth(date: String, month: YearMonth): Boolean =
        runCatching { YearMonth.parse(date.take(7)) == month }.getOrDefault(false)

    private fun inRange(date: String, start: String, end: String): Boolean =
        date >= start && date <= end

    private fun calculateMetrics(
        snapshot: Snapshot,
        student: Student,
        month: YearMonth,
        payments: List<LessonPayment> = snapshot.payments
    ): StudentMonthMetrics {
        val attendance = snapshot.attendance.filter { it.studentId == student.studentId && inMonth(it.date, month) }
        val recitations = snapshot.recitations.filter { it.studentId == student.studentId && inMonth(it.date, month) && it.maxScore > 0.0 }
        val exams = snapshot.exams.filter { it.studentId == student.studentId && inMonth(it.date, month) && it.maxScore > 0.0 }
        val homework = snapshot.homework.filter { it.studentId == student.studentId && inMonth(it.date, month) }
        val payment = payments.lastOrNull { it.studentId == student.studentId }
        val present = attendance.count { it.status == AttendanceStatus.PRESENT || it.status == AttendanceStatus.LATE }
        val due = payment?.amount ?: 0.0
        val paid = payment?.paidAmount ?: 0.0
        return StudentMonthMetrics(
            student = student,
            sessions = attendance.size,
            present = present,
            absent = attendance.count { it.status == AttendanceStatus.ABSENT },
            late = attendance.count { it.status == AttendanceStatus.LATE },
            excused = attendance.count { it.status == AttendanceStatus.EXCUSED },
            attendancePercent = attendance.takeIf { it.isNotEmpty() }?.let { present * 100.0 / it.size },
            recitationCount = recitations.size,
            recitationPercent = recitations.takeIf { it.isNotEmpty() }?.let { list -> list.map { it.score / it.maxScore * 100.0 }.average() },
            examCount = exams.size,
            examPercent = exams.takeIf { it.isNotEmpty() }?.let { list -> list.map { it.score / it.maxScore * 100.0 }.average() },
            homeworkCompleted = homework.count { it.status == HomeworkStatus.COMPLETED },
            homeworkCount = homework.size,
            homeworkPercent = homework.takeIf { it.isNotEmpty() }?.let { it.count { item -> item.status == HomeworkStatus.COMPLETED } * 100.0 / it.size },
            dueAmount = due,
            paidAmount = paid,
            remainingAmount = payment?.remainingAmount ?: (due - paid).coerceAtLeast(0.0)
        )
    }

    private suspend fun createStudentPdf(
        context: Context,
        snapshot: Snapshot,
        student: Student,
        month: YearMonth,
        dataSource: ExportDataSource,
        authorization: FinancialAuthorizationGrant?,
        pinManager: FinancialPrivacyPinManager?
    ): File {
        val metrics = calculateMetrics(snapshot, student, month)
        val attendance = snapshot.attendance.filter { it.studentId == student.studentId && inMonth(it.date, month) }
            .sortedByDescending { it.date }
        val recitations = snapshot.recitations.filter { it.studentId == student.studentId && inMonth(it.date, month) }
            .sortedByDescending { it.date }
        val exams = snapshot.exams.filter { it.studentId == student.studentId && inMonth(it.date, month) }
            .sortedByDescending { it.date }
        val homework = snapshot.homework.filter { it.studentId == student.studentId && inMonth(it.date, month) }
            .sortedByDescending { it.date }
        val note = runCatching {
            dataSource.monthlyReports().getMonthlyReport(student.studentId, month.year, month.monthValue)?.teacherNote
        }.getOrNull()
        val monthName = month.atDay(1).format(DateTimeFormatter.ofPattern("MMMM", Locale("ar")))
        val data = MonthlyReportPdfData(
            student = student,
            month = month.monthValue,
            year = month.year,
            monthNameAr = monthName,
            attendanceRate = (metrics.attendancePercent ?: 0.0).toFloat(),
            attendancePresent = metrics.present,
            attendanceAbsent = metrics.absent,
            attendanceTotal = metrics.sessions,
            absenceList = attendance.filter { it.status == AttendanceStatus.ABSENT },
            recitationAverage = metrics.recitationPercent?.toFloat(),
            recitationCount = recitations.size,
            recitationList = recitations,
            examAverage = metrics.examPercent?.toFloat(),
            examCount = exams.size,
            examList = exams,
            teacherNote = note,
            homeworkCompletedCount = metrics.homeworkCompleted,
            homeworkTotalCount = metrics.homeworkCount,
            homeworkList = homework,
            monthlyDueAmount = metrics.dueAmount,
            monthlyPaidAmount = metrics.paidAmount,
            monthlyRemainingAmount = metrics.remainingAmount,
            includeFinancialSummary = true
        )
        return MonthlyReportPdfExporter.generateMonthlyReportPdf(
            context = context,
            reportData = data,
            authorization = authorization,
            pinManager = pinManager
        ) ?: throw IllegalStateException("تعذر إنشاء PDF للطالب ${student.fullName}.")
    }

    private suspend fun createAllStudentsPdfZip(
        context: Context,
        snapshot: Snapshot,
        month: YearMonth,
        dataSource: ExportDataSource,
        authorization: FinancialAuthorizationGrant?,
        pinManager: FinancialPrivacyPinManager?
    ): ReportExportArtifact {
        if (snapshot.students.isEmpty()) throw IllegalStateException("لا يوجد طلاب نشطون لإنشاء التقارير.")
        val target = File(exportDirectory(context), "monthly_student_reports_${month}_${System.currentTimeMillis()}.zip")
        try {
            withContext(Dispatchers.IO) {
                ZipOutputStream(FileOutputStream(target)).use { zip ->
                    snapshot.students.sortedBy { it.fullName }.forEach { student ->
                        val pdf = createStudentPdf(
                            context = context,
                            snapshot = snapshot,
                            student = student,
                            month = month,
                            dataSource = dataSource,
                            authorization = authorization,
                            pinManager = pinManager
                        )
                        val entryName = "${safeName(student.studentCode.ifBlank { student.studentId })}_${safeName(student.fullName)}.pdf"
                        zip.putNextEntry(ZipEntry(entryName))
                        FileInputStream(pdf).use { input -> input.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            }
        } catch (t: Throwable) {
            runCatching { if (target.exists()) target.delete() }
            throw t
        }
        return ReportExportArtifact(target, ZIP_MIME, "التقارير الشهرية لجميع الطلاب")
    }

    private fun studentWorkbookSheets(
        snapshot: Snapshot,
        students: List<Student>,
        month: YearMonth,
        includeGroupColumn: Boolean
    ): List<SpreadsheetSheet> {
        val groupNames = snapshot.groups.associate { it.id to it.name }
        val gradeNames = snapshot.grades.associate { it.id to it.name }
        val headers = buildList {
            addAll(listOf("اسم الطالب", "كود الطالب", "الصف"))
            if (includeGroupColumn) add("المجموعة")
            addAll(
                listOf(
                    "الحصص المسجلة", "حاضر/متأخر", "غائب", "غياب بعذر", "نسبة الحضور %",
                    "عدد التسميعات", "متوسط التسميع %", "عدد الامتحانات", "متوسط الامتحان %",
                    "واجبات مكتملة", "إجمالي الواجبات", "إنجاز الواجب %", "المستحق", "المحصل", "المتبقي"
                )
            )
        }
        val rows = students.sortedBy { it.fullName }.map { student ->
            val m = calculateMetrics(snapshot, student, month)
            buildList<Any?> {
                add(student.fullName)
                add(student.studentCode)
                add(gradeNames[student.gradeId].orEmpty())
                if (includeGroupColumn) add(student.groupId?.let(groupNames::get).orEmpty())
                add(m.sessions)
                add(m.present)
                add(m.absent)
                add(m.excused)
                add(m.attendancePercent ?: "")
                add(m.recitationCount)
                add(m.recitationPercent ?: "")
                add(m.examCount)
                add(m.examPercent ?: "")
                add(m.homeworkCompleted)
                add(m.homeworkCount)
                add(m.homeworkPercent ?: "")
                add(m.dueAmount)
                add(m.paidAmount)
                add(m.remainingAmount)
            }
        }
        val payments = students.sortedBy { it.fullName }.map { student ->
            val p = snapshot.payments.lastOrNull { it.studentId == student.studentId }
            listOf(
                student.fullName, student.studentCode,
                p?.amount ?: 0.0, p?.paidAmount ?: 0.0, p?.remainingAmount ?: 0.0,
                p?.let { if (it.remainingAmount <= 0.0 && it.amount > 0.0) "مدفوع بالكامل" else if (it.paidAmount > 0.0) "مدفوع جزئيًا" else "غير مدفوع" }
                    ?: "لم يحدد اشتراك"
            )
        }
        return listOf(
            SpreadsheetSheet("ملخص الطلاب", headers, rows),
            SpreadsheetSheet(
                "التحصيل الشهري",
                listOf("اسم الطالب", "كود الطالب", "المستحق", "المحصل", "المتبقي", "الحالة"),
                payments
            )
        )
    }

    private fun attendanceDetailSheet(
        snapshot: Snapshot,
        students: List<Student>,
        month: YearMonth
    ): SpreadsheetSheet {
        val names = students.associate { it.studentId to it.fullName }
        val groupNames = snapshot.groups.associate { it.id to it.name }
        val rows = snapshot.attendance
            .filter { it.studentId in names.keys && inMonth(it.date, month) }
            .sortedWith(compareBy({ it.date }, { names[it.studentId].orEmpty() }))
            .map { record ->
                listOf(record.date, names[record.studentId].orEmpty(), record.groupId?.let(groupNames::get).orEmpty(), attendanceLabel(record.status), record.note.orEmpty())
            }
        return SpreadsheetSheet("تفاصيل الحضور", listOf("التاريخ", "الطالب", "المجموعة", "الحالة", "ملاحظة"), rows)
    }

    private fun assessmentDetailsSheet(
        snapshot: Snapshot,
        students: List<Student>,
        month: YearMonth
    ): SpreadsheetSheet {
        val names = students.associate { it.studentId to it.fullName }
        val rows = buildList<List<Any?>> {
            snapshot.recitations.filter { it.studentId in names.keys && inMonth(it.date, month) }.forEach { item ->
                add(listOf(names[item.studentId].orEmpty(), item.date, "تسميع", item.title, item.content, item.score, item.maxScore))
            }
            snapshot.exams.filter { it.studentId in names.keys && inMonth(it.date, month) }.forEach { item ->
                add(listOf(names[item.studentId].orEmpty(), item.date, "امتحان", item.examName, item.subject.orEmpty(), item.score, item.maxScore))
            }
            snapshot.homework.filter { it.studentId in names.keys && inMonth(it.date, month) }.forEach { item ->
                add(listOf(names[item.studentId].orEmpty(), item.date, "واجب", item.title, item.status.labelAr, "", ""))
            }
        }.sortedBy { it.getOrNull(1)?.toString().orEmpty() }
        return SpreadsheetSheet(
            "تفاصيل التقييمات",
            listOf("الطالب", "التاريخ", "النوع", "العنوان", "التفاصيل / الحالة", "الدرجة", "النهاية العظمى"),
            rows
        )
    }

    private suspend fun paymentTransactionsSheet(
        snapshot: Snapshot,
        studentIds: Set<String>,
        month: YearMonth,
        dataSource: ExportDataSource
    ): SpreadsheetSheet {
        val transactions = dataSource.payments()
            .fetchTransactionsByMonth(month.year, month.monthValue)
            .getOrElse { emptyList() }
            .filter { it.studentId in studentIds }
            .sortedByDescending { it.paidAt }
        val studentNames = snapshot.students.associate { it.studentId to it.fullName }
        return SpreadsheetSheet(
            "حركات التحصيل",
            listOf("معرّف الحركة", "التاريخ", "اسم الطالب", "المبلغ", "طريقة الدفع", "ملاحظة"),
            transactions.map {
                listOf(it.transactionId, it.paidAt, studentNames[it.studentId].orEmpty(), it.amount, it.paymentMethod, it.note.orEmpty())
            }
        )
    }

    private suspend fun createMonthComparison(
        context: Context,
        snapshot: Snapshot,
        month: YearMonth,
        dataSource: ExportDataSource
    ): ReportExportArtifact {
        val previousMonth = month.minusMonths(1)
        val previousPayments = loadPaymentsForMonth(previousMonth, dataSource)
        val rows = snapshot.students.sortedBy { it.fullName }.map { student ->
            val previous = calculateMetrics(snapshot, student, previousMonth, previousPayments)
            val current = calculateMetrics(snapshot, student, month, snapshot.payments)
            listOf(
                student.fullName, student.studentCode,
                previous.attendancePercent ?: "", current.attendancePercent ?: "",
                numericDifference(current.attendancePercent, previous.attendancePercent),
                previous.absent, current.absent,
                previous.recitationPercent ?: "", current.recitationPercent ?: "",
                previous.examPercent ?: "", current.examPercent ?: "",
                previous.homeworkPercent ?: "", current.homeworkPercent ?: "",
                previous.dueAmount, current.dueAmount,
                previous.paidAmount, current.paidAmount, current.paidAmount - previous.paidAmount
            )
        }
        return workbook(
            context,
            "month_comparison_${previousMonth}_${month}",
            "مقارنة ${previousMonth} و${month}",
            listOf(
                SpreadsheetSheet(
                    "مقارنة الطلاب",
                    listOf(
                        "اسم الطالب", "الكود",
                        "حضور السابق %", "حضور الحالي %", "فرق الحضور نقطة",
                        "غياب السابق", "غياب الحالي",
                        "تسميع السابق %", "تسميع الحالي %",
                        "امتحان السابق %", "امتحان الحالي %",
                        "واجب السابق %", "واجب الحالي %",
                        "المستحق السابق", "المستحق الحالي",
                        "المحصل السابق", "المحصل الحالي", "فرق التحصيل"
                    ),
                    rows
                )
            )
        )
    }

    private suspend fun createPerformanceWorkbook(
        context: Context,
        snapshot: Snapshot,
        state: ReportsUiState
    ): ReportExportArtifact {
        val report = ReportsAnalyticsCalculator.calculateTopStudents(
            allStudents = snapshot.students,
            allRecitations = snapshot.recitations,
            allExams = snapshot.exams,
            allHomework = snapshot.homework,
            allAttendance = snapshot.attendance,
            gradeId = state.selectedGradeId,
            groupId = state.selectedGroupId,
            mode = state.topStudentsMode,
            allGrades = snapshot.grades,
            allGroups = snapshot.groups,
            startDateStr = state.startDate.toString(),
            endDateStr = state.endDate.toString()
        )
        val best = report.students.map {
            listOf(
                it.rank, it.student.fullName, it.overallScore ?: "",
                it.attendancePercent ?: "", it.recitationAvg ?: "", it.examAvg ?: "",
                it.homeworkPercent ?: "", it.absentCount,
                if (it.isTied) "مركز مشترك" else ""
            )
        }
        val unqualified = report.unqualifiedStudents.map {
            listOf(
                it.student.fullName, it.student.studentCode, it.unqualifiedReason.orEmpty(),
                it.recitationCount, it.examCount, it.homeworkCount, it.attendanceCount
            )
        }
        val scopeStudents = when (state.topStudentsMode) {
            TopStudentsMode.CLASS -> state.selectedGradeId?.let { id -> snapshot.students.filter { it.gradeId == id } } ?: snapshot.students
            TopStudentsMode.GROUP -> state.selectedGroupId?.let { id -> snapshot.students.filter { it.groupId == id } } ?: snapshot.students
        }
        val rangeAttendance = snapshot.attendance.filter {
            inRange(it.date, state.startDate.toString(), state.endDate.toString()) &&
                it.studentId in scopeStudents.map { student -> student.studentId }.toSet()
        }
        val mostAbsent = scopeStudents.map { student ->
            val records = rangeAttendance.filter { it.studentId == student.studentId }
            listOf(
                student.fullName, student.studentCode,
                records.count { it.status == AttendanceStatus.ABSENT },
                records.size,
                records.count { it.status == AttendanceStatus.EXCUSED },
                if (records.isEmpty()) "" else {
                    records.count { it.status == AttendanceStatus.PRESENT || it.status == AttendanceStatus.LATE } * 100.0 / records.size
                }
            )
        }.sortedWith(compareByDescending<List<Any?>> { (it[2] as Number).toInt() }.thenBy { it[0].toString() })

        return workbook(
            context,
            "student_performance_${state.startDate}_${state.endDate}",
            "الأفضل والأكثر غيابًا",
            listOf(
                SpreadsheetSheet(
                    "أفضل الطلاب",
                    listOf("الترتيب", "اسم الطالب", "متوسط المؤشرات %", "الحضور %", "التسميع %", "الامتحان %", "الواجب %", "الغياب", "ملاحظة"),
                    best
                ),
                SpreadsheetSheet(
                    "لم يستكملوا التقييم",
                    listOf("اسم الطالب", "الكود", "المطلوب لاستكمال التقييم", "التسميعات", "الامتحانات", "الواجبات", "سجلات الحضور"),
                    unqualified
                ),
                SpreadsheetSheet(
                    "الأكثر غيابًا",
                    listOf("اسم الطالب", "الكود", "عدد الغياب", "الحصص المسجلة", "غياب بعذر", "نسبة الحضور %"),
                    mostAbsent
                )
            )
        )
    }

    private suspend fun createFeesWorkbook(
        context: Context,
        snapshot: Snapshot,
        month: YearMonth
    ): ReportExportArtifact {
        val gradeNames = snapshot.grades.associate { it.id to it.name }
        val groupNames = snapshot.groups.associate { it.id to it.name }
        val rows = snapshot.students.sortedBy { it.fullName }.map { student ->
            val p = snapshot.payments.lastOrNull { it.studentId == student.studentId }
            listOf(
                student.fullName, student.studentCode,
                gradeNames[student.gradeId].orEmpty(),
                student.groupId?.let(groupNames::get).orEmpty(),
                p?.amount ?: 0.0, p?.paidAmount ?: 0.0,
                p?.remainingAmount ?: 0.0,
                p?.let { paymentLabel(it) } ?: "لم يحدد اشتراك"
            )
        }
        val totalDue = rows.sumOf { (it[4] as Number).toDouble() }
        val totalPaid = rows.sumOf { (it[5] as Number).toDouble() }
        val totalRemaining = rows.sumOf { (it[6] as Number).toDouble() }
        return workbook(
            context,
            "fee_collection_${month}",
            "كشف تحصيل الرسوم - ${month}",
            listOf(
                SpreadsheetSheet(
                    "ملخص التحصيل",
                    listOf("المؤشر", "القيمة"),
                    listOf(
                        listOf("عدد الطلاب", snapshot.students.size),
                        listOf("إجمالي المستحق", totalDue),
                        listOf("إجمالي المحصل", totalPaid),
                        listOf("إجمالي المتبقي", totalRemaining),
                        listOf("نسبة التحصيل %", if (totalDue <= 0.0) 0.0 else totalPaid * 100.0 / totalDue)
                    )
                ),
                SpreadsheetSheet(
                    "كشف الطلاب",
                    listOf("اسم الطالب", "الكود", "الصف", "المجموعة", "المستحق", "المحصل", "المتبقي", "الحالة"),
                    rows
                )
            )
        )
    }

    private suspend fun createTeacherWorkbook(
        context: Context,
        snapshot: Snapshot,
        month: YearMonth
    ): ReportExportArtifact {
        val records = snapshot.attendance.filter { inMonth(it.date, month) }
        val present = records.count { it.status == AttendanceStatus.PRESENT || it.status == AttendanceStatus.LATE }
        val absent = records.count { it.status == AttendanceStatus.ABSENT }
        val excused = records.count { it.status == AttendanceStatus.EXCUSED }
        val lessonCount = records.map { "${it.date}|${it.groupId.orEmpty()}" }.distinct().size
        val due = snapshot.payments.sumOf { it.amount }
        val paid = snapshot.payments.sumOf { it.paidAmount }
        val remaining = snapshot.payments.sumOf { it.remainingAmount }
        val summary = listOf(
            listOf("اسم المدرس", snapshot.teacher?.fullName.orEmpty()),
            listOf("الفترة", month.toString()),
            listOf("عدد الطلاب النشطين", snapshot.students.size),
            listOf("عدد الصفوف", snapshot.grades.size),
            listOf("عدد المجموعات", snapshot.groups.size),
            listOf("عدد الحصص المسجلة", lessonCount),
            listOf("إجمالي سجلات الحضور", records.size),
            listOf("حاضر أو متأخر", present),
            listOf("غياب بدون عذر", absent),
            listOf("غياب بعذر", excused),
            listOf("نسبة الحضور %", if (records.isEmpty()) 0.0 else present * 100.0 / records.size),
            listOf("إجمالي المستحق", due),
            listOf("إجمالي التحصيل", paid),
            listOf("إجمالي المتبقي", remaining),
            listOf("نسبة التحصيل %", if (due <= 0.0) 0.0 else paid * 100.0 / due)
        )
        val gradeRows = snapshot.grades.sortedBy { it.displayOrder }.map { grade ->
            val students = snapshot.students.filter { it.gradeId == grade.id }
            val ids = students.map { it.studentId }.toSet()
            val gradeAttendance = records.filter { it.studentId in ids }
            val gradePresent = gradeAttendance.count { it.status == AttendanceStatus.PRESENT || it.status == AttendanceStatus.LATE }
            listOf(
                grade.name,
                students.size,
                gradeAttendance.map { "${it.date}|${it.groupId.orEmpty()}" }.distinct().size,
                gradeAttendance.size,
                gradePresent,
                gradeAttendance.count { it.status == AttendanceStatus.ABSENT },
                if (gradeAttendance.isEmpty()) 0.0 else gradePresent * 100.0 / gradeAttendance.size
            )
        }
        return workbook(
            context,
            "teacher_monthly_report_${month}",
            "تقرير المدرس - ${month}",
            listOf(
                SpreadsheetSheet("ملخص المدرس", listOf("المؤشر", "القيمة"), summary),
                SpreadsheetSheet(
                    "تفاصيل الصفوف",
                    listOf("الصف", "الطلاب", "الحصص المسجلة", "سجلات الحضور", "الحضور", "الغياب", "نسبة الحضور %"),
                    gradeRows
                )
            )
        )
    }

    private fun paymentLabel(payment: LessonPayment): String = when {
        payment.amount > 0.0 && payment.remainingAmount <= 0.0 -> "مدفوع بالكامل"
        payment.paidAmount > 0.0 -> "مدفوع جزئيًا"
        payment.amount > 0.0 -> "غير مدفوع"
        else -> "لم يحدد اشتراك"
    }

    private fun attendanceLabel(status: AttendanceStatus): String = when (status) {
        AttendanceStatus.PRESENT -> "حاضر"
        AttendanceStatus.ABSENT -> "غائب"
        AttendanceStatus.LATE -> "متأخر"
        AttendanceStatus.EXCUSED -> "غياب بعذر"
    }

    private fun numericDifference(current: Double?, previous: Double?): Any =
        if (current == null || previous == null) "" else current - previous

    private fun safeName(value: String): String =
        value.replace(Regex("[^a-zA-Z0-9\\u0600-\\u06FF_-]"), "_").take(48).ifBlank { "report" }

    private fun exportDirectory(context: Context): File {
        val directory = File(context.cacheDir, "report_exports")
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("تعذر إنشاء مجلد التقارير.")
        }
        return directory
    }

    private suspend fun workbook(
        context: Context,
        fileName: String,
        title: String,
        sheets: List<SpreadsheetSheet>
    ): ReportExportArtifact = withContext(Dispatchers.IO) {
        val file = ExcelWorkbookExporter.createFile(
            context,
            "${fileName}_${System.currentTimeMillis()}.xlsx",
            sheets
        )
        ReportExportArtifact(file, XLSX_MIME, title)
    }
}
