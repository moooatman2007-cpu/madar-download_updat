package com.example.ui.student_detail

import com.example.core.model.Attendance
import com.example.core.model.AttendanceStatus
import com.example.core.model.Exam
import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.core.model.LessonPayment
import com.example.core.model.MonthlyReport
import com.example.core.model.PaymentTransaction
import com.example.core.model.Recitation
import com.example.core.model.StudentMonthlyPerformance
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

enum class FollowUpSeverity { HIGH, MEDIUM }

data class FollowUpItem(
    val severity: FollowUpSeverity,
    val title: String,
    val detail: String,
    val tab: StudentDetailTab
)

data class FollowUpSummary(
    val items: List<FollowUpItem>,
    /** False when there is nothing recorded, so "no problems" must not be claimed. */
    val hasData: Boolean
)

data class MonthProgress(
    val month: YearMonth,
    val attendanceRate: Int?,
    val examAverage: Int?,
    val recitationAverage: Int?,
    val homeworkCompleted: Int,
    val homeworkTotal: Int
)

data class TeacherNoteEntry(
    /** "yyyy-MM-dd" for a dated record, "yyyy-MM" for a monthly report note. */
    val date: String,
    val source: String,
    val text: String
)

enum class StatusLevel {
    EXCELLENT,
    GOOD,
    NEEDS_ATTENTION,
    INSUFFICIENT_DATA
}

data class DomainStatusBadge(
    val label: String,
    val valueText: String,
    val level: StatusLevel,
    val tab: StudentDetailTab
)

data class StudentStatusSummary(
    val overallLevel: StatusLevel,
    val overallLabel: String,
    val overallDetail: String,
    val domainBadges: List<DomainStatusBadge>
)

enum class ActivityType {
    ATTENDANCE,
    RECITATION,
    EXAM,
    HOMEWORK,
    PAYMENT
}

data class RecentActivityItem(
    val id: String,
    val type: ActivityType,
    val title: String,
    val subtitle: String,
    val badgeText: String,
    val isPositive: Boolean?,
    val date: String,
    val sortMillis: Long,
    val targetTab: StudentDetailTab
)

enum class MonthlyReportTier {
    EXCELLENT,
    VERY_GOOD,
    GOOD,
    NEEDS_FOLLOW_UP,
    INSUFFICIENT_DATA
}

data class MonthlyReportEvaluation(
    val attendanceRate: Float?,
    val attendancePresent: Int,
    val attendanceAbsent: Int,
    val attendanceLate: Int,
    val attendanceExcused: Int,
    val attendanceTotal: Int,
    val recitationAverage: Float?,
    val recitationCount: Int,
    val recitationAverageScore: Double,
    val recitationAverageMaxScore: Double,
    val examAverage: Float?,
    val examCount: Int,
    val examHighest: Float?,
    val examLowest: Float?,
    val overallScore: Float?,
    val tier: MonthlyReportTier,
    val ratingText: String,
    val activePillarsCount: Int,
    val isComplete: Boolean,
    val statusNote: String?
)

/** Pure rules behind the student record. Thresholds live here so they are easy to change. */
object StudentRecordAnalyzer {
    const val ATTENDANCE_WINDOW_DAYS = 30L
    const val HOMEWORK_WINDOW_DAYS = 60L
    const val ABSENCES_MEDIUM = 2
    const val ABSENCES_HIGH = 3
    const val LATES_MEDIUM = 3
    const val MISSED_HOMEWORK_MEDIUM = 2
    const val MISSED_HOMEWORK_HIGH = 3
    const val LOW_SCORE_HIGH = 50.0
    const val LOW_SCORE_MEDIUM = 60.0
    const val SCORE_DROP = 15.0

    fun normalizeDatePrefix(value: String?): String = value?.trim()?.take(10).orEmpty()

    private fun parseDate(value: String): LocalDate? =
        runCatching { LocalDate.parse(normalizeDatePrefix(value)) }.getOrNull()

    private fun within(date: String, today: LocalDate, days: Long): Boolean {
        val parsed = parseDate(date) ?: return false
        return !parsed.isAfter(today) && parsed.isAfter(today.minusDays(days))
    }

    private fun percent(score: Double, max: Double): Double? =
        if (score.isFinite() && max.isFinite() && max > 0.0) (score / max) * 100.0 else null

    fun deduplicateAttendance(list: List<Attendance>): List<Attendance> =
        list.sortedByDescending { it.updatedAt }
            .distinctBy {
                val dateKey = normalizeDatePrefix(it.date)
                when {
                    dateKey.isNotBlank() -> "date:$dateKey"
                    it.attendanceId.isNotBlank() -> "id:${it.attendanceId}"
                    else -> it.hashCode().toString()
                }
            }

    fun deduplicateExams(list: List<Exam>): List<Exam> =
        list.sortedByDescending { it.updatedAt }
            .distinctBy {
                if (it.examId.isNotBlank()) "id:${it.examId}"
                else "k:${normalizeDatePrefix(it.date)}:${it.examName}:${it.score}"
            }

    fun deduplicateRecitations(list: List<Recitation>): List<Recitation> =
        list.sortedByDescending { it.updatedAt }
            .distinctBy {
                if (it.recitationId.isNotBlank()) "id:${it.recitationId}"
                else "k:${normalizeDatePrefix(it.date)}:${it.title}:${it.score}"
            }

    fun deduplicateHomework(list: List<Homework>): List<Homework> =
        list.sortedByDescending { it.updatedAt }
            .distinctBy {
                if (it.homeworkId.isNotBlank()) "id:${it.homeworkId}"
                else "k:${normalizeDatePrefix(it.date)}:${it.title}"
            }

    fun deduplicatePayments(list: List<LessonPayment>): List<LessonPayment> =
        list.sortedByDescending { it.updatedAt }
            .filter { it.month in 1..12 && it.year > 1900 }
            .distinctBy { "${it.year}-${it.month}" }

    fun followUp(
        today: LocalDate,
        attendance: List<Attendance>,
        exams: List<Exam>,
        recitations: List<Recitation>,
        homework: List<Homework>,
        payments: List<LessonPayment>
    ): FollowUpSummary {
        val cleanAttendance = deduplicateAttendance(attendance)
        val cleanExams = deduplicateExams(exams)
        val cleanRecitations = deduplicateRecitations(recitations)
        val cleanHomework = deduplicateHomework(homework)
        val cleanPayments = deduplicatePayments(payments)

        val items = mutableListOf<FollowUpItem>()

        val recent = cleanAttendance.filter { within(it.date, today, ATTENDANCE_WINDOW_DAYS) }
        val absences = recent.count { it.status == AttendanceStatus.ABSENT }
        if (absences >= ABSENCES_MEDIUM) {
            items += FollowUpItem(
                if (absences >= ABSENCES_HIGH) FollowUpSeverity.HIGH else FollowUpSeverity.MEDIUM,
                "غياب متكرر",
                "عدد مرات الغياب بدون عذر في آخر $ATTENDANCE_WINDOW_DAYS يوم: $absences",
                StudentDetailTab.ATTENDANCE
            )
        }
        val lates = recent.count { it.status == AttendanceStatus.LATE }
        if (lates >= LATES_MEDIUM) {
            items += FollowUpItem(
                FollowUpSeverity.MEDIUM,
                "تأخير متكرر",
                "عدد مرات التأخير في آخر $ATTENDANCE_WINDOW_DAYS يوم: $lates",
                StudentDetailTab.ATTENDANCE
            )
        }

        scoreItem(
            "الامتحانات",
            cleanExams.sortedByDescending { normalizeDatePrefix(it.date) }
                .mapNotNull { percent(it.score, it.maxScore) },
            StudentDetailTab.EXAMS
        )?.let { items += it }

        scoreItem(
            "التسميع",
            cleanRecitations.sortedByDescending { normalizeDatePrefix(it.date) }
                .mapNotNull { percent(it.score, it.maxScore) },
            StudentDetailTab.RECITATIONS
        )?.let { items += it }

        val missed = cleanHomework.count {
            it.status == HomeworkStatus.NOT_COMPLETED && within(it.date, today, HOMEWORK_WINDOW_DAYS)
        }
        if (missed >= MISSED_HOMEWORK_MEDIUM) {
            items += FollowUpItem(
                if (missed >= MISSED_HOMEWORK_HIGH) FollowUpSeverity.HIGH else FollowUpSeverity.MEDIUM,
                "واجبات غير مكتملة",
                "عدد الواجبات غير المكتملة في آخر $HOMEWORK_WINDOW_DAYS يوم: $missed",
                StudentDetailTab.HOMEWORK
            )
        }

        // Only past months with genuine remaining balance > 0 and due amount > 0 count as overdue.
        val currentMonth = YearMonth.from(today)
        val overdue = cleanPayments.filter {
            it.month in 1..12 &&
                !it.isPaid &&
                it.amount > 0.0 &&
                it.remainingAmount > 0.0001 &&
                YearMonth.of(it.year, it.month).isBefore(currentMonth)
        }
        if (overdue.isNotEmpty()) {
            val total = overdue.sumOf { it.remainingAmount }
            val totalText = if (total % 1.0 == 0.0) {
                total.toLong().toString()
            } else {
                "%.2f".format(Locale.US, total)
            }
            items += FollowUpItem(
                if (overdue.size >= 2) FollowUpSeverity.HIGH else FollowUpSeverity.MEDIUM,
                "مدفوعات متأخرة",
                "الشهور المتأخرة: ${overdue.size}، والمتبقي: $totalText جنيه",
                StudentDetailTab.PAYMENTS
            )
        }

        return FollowUpSummary(
            items = items.sortedBy { it.severity },
            hasData = cleanAttendance.isNotEmpty() ||
                cleanExams.isNotEmpty() ||
                cleanRecitations.isNotEmpty() ||
                cleanHomework.isNotEmpty() ||
                cleanPayments.isNotEmpty()
        )
    }

    /** [scores] are percentages, newest first. */
    private fun scoreItem(label: String, scores: List<Double>, tab: StudentDetailTab): FollowUpItem? {
        if (scores.isEmpty()) return null
        val recentCount = (scores.size / 2).coerceIn(1, 3)
        val recent = scores.take(recentCount).average()
        val previous = scores.drop(recentCount).take(3)
        val drop = if (previous.isEmpty()) 0.0 else previous.average() - recent
        return when {
            recent < LOW_SCORE_MEDIUM -> FollowUpItem(
                if (recent < LOW_SCORE_HIGH) FollowUpSeverity.HIGH else FollowUpSeverity.MEDIUM,
                "درجات ضعيفة في $label",
                "متوسط آخر الدرجات ${recent.toInt()}%",
                tab
            )
            drop >= SCORE_DROP -> FollowUpItem(
                FollowUpSeverity.MEDIUM,
                "انخفاض في درجات $label",
                "المتوسط نزل من ${previous.average().toInt()}% إلى ${recent.toInt()}%",
                tab
            )
            else -> null
        }
    }

    data class StudentOverviewMetrics(
        val attendanceRate: Int?,
        val attendancePresent: Int,
        val attendanceAbsent: Int,
        val examAverage: Int?,
        val examCount: Int,
        val recitationAverage: Int?,
        val recitationCount: Int,
        val homeworkCompleted: Int,
        val homeworkTotal: Int,
        val homeworkRate: Int?,
        val paymentRemaining: Double,
        val overduePaymentMonths: Int,
        val followUpRecordCount: Int,
        val attendanceLate: Int = 0,
        val examHighest: Int? = null,
        val homeworkIncomplete: Int = 0,
        val homeworkPending: Int = 0,
        val totalPaymentPaid: Double = 0.0
    )

    fun overviewMetrics(
        today: LocalDate,
        attendance: List<Attendance>,
        exams: List<Exam>,
        recitations: List<Recitation>,
        homework: List<Homework>,
        payments: List<LessonPayment>
    ): StudentOverviewMetrics {
        val cleanAttendance = deduplicateAttendance(attendance)
        val cleanExams = deduplicateExams(exams)
        val cleanRecitations = deduplicateRecitations(recitations)
        val cleanHomework = deduplicateHomework(homework)
        val cleanPayments = deduplicatePayments(payments)

        val recentAttendance = cleanAttendance.filter { within(it.date, today, ATTENDANCE_WINDOW_DAYS) }
        val present = recentAttendance.count {
            it.status == AttendanceStatus.PRESENT || it.status == AttendanceStatus.LATE
        }
        val late = recentAttendance.count { it.status == AttendanceStatus.LATE }
        val absent = recentAttendance.count { it.status == AttendanceStatus.ABSENT }

        val examPercentages = cleanExams.mapNotNull { percent(it.score, it.maxScore) }
        val recitationPercentages = cleanRecitations.mapNotNull { percent(it.score, it.maxScore) }

        val homeworkCompleted = cleanHomework.count { it.status == HomeworkStatus.COMPLETED }
        val homeworkIncomplete = cleanHomework.count { it.status == HomeworkStatus.NOT_COMPLETED }
        val homeworkPending = cleanHomework.count { it.status == HomeworkStatus.PENDING }

        val currentMonth = YearMonth.from(today)
        val overdue = cleanPayments.filter {
            it.month in 1..12 &&
                !it.isPaid &&
                it.amount > 0.0 &&
                it.remainingAmount > 0.0001 &&
                YearMonth.of(it.year, it.month).isBefore(currentMonth)
        }
        val remaining = cleanPayments
            .filter { !it.isPaid && it.amount > 0.0 }
            .sumOf { it.remainingAmount }
        val totalPaid = cleanPayments.sumOf {
            when {
                it.paidAmount > 0.0 -> it.paidAmount
                it.isPaid -> it.amount
                else -> 0.0
            }
        }

        return StudentOverviewMetrics(
            attendanceRate = recentAttendance.takeIf { it.isNotEmpty() }?.let { present * 100 / it.size },
            attendancePresent = present,
            attendanceAbsent = absent,
            examAverage = examPercentages.takeIf { it.isNotEmpty() }?.average()?.toInt(),
            examCount = cleanExams.size,
            recitationAverage = recitationPercentages.takeIf { it.isNotEmpty() }?.average()?.toInt(),
            recitationCount = cleanRecitations.size,
            homeworkCompleted = homeworkCompleted,
            homeworkTotal = cleanHomework.size,
            homeworkRate = cleanHomework.takeIf { it.isNotEmpty() }?.let { homeworkCompleted * 100 / it.size },
            paymentRemaining = remaining,
            overduePaymentMonths = overdue.size,
            followUpRecordCount = cleanAttendance.size + cleanExams.size + cleanRecitations.size + cleanHomework.size,
            attendanceLate = late,
            examHighest = examPercentages.maxOrNull()?.toInt(),
            homeworkIncomplete = homeworkIncomplete,
            homeworkPending = homeworkPending,
            totalPaymentPaid = totalPaid
        )
    }

    fun studentStatusSummary(
        metrics: StudentOverviewMetrics,
        followUp: FollowUpSummary
    ): StudentStatusSummary {
        val highCount = followUp.items.count { it.severity == FollowUpSeverity.HIGH }
        val mediumCount = followUp.items.count { it.severity == FollowUpSeverity.MEDIUM }

        val (overallLevel, overallLabel, overallDetail) = when {
            !followUp.hasData -> Triple(
                StatusLevel.INSUFFICIENT_DATA,
                "بيانات غير كافية للتقييم",
                "لم يتم تسجيل أنشطة أو مدفوعات لهذا الطالب بعد"
            )
            highCount > 0 -> Triple(
                StatusLevel.NEEDS_ATTENTION,
                "يحتاج متابعة عاجلة",
                "يوجد $highCount مؤشر مهم يستدعي التدخل والمتابعة"
            )
            mediumCount > 0 -> Triple(
                StatusLevel.NEEDS_ATTENTION,
                "يحتاج متابعة",
                "توجد $mediumCount ملاحظة يُنصح بمتابعتها"
            )
            (metrics.attendanceRate != null || metrics.examAverage != null || metrics.recitationAverage != null) &&
                (metrics.attendanceRate ?: 100) >= 90 &&
                (metrics.examAverage ?: 100) >= 85 &&
                (metrics.recitationAverage ?: 100) >= 85 &&
                metrics.overduePaymentMonths == 0 -> Triple(
                StatusLevel.EXCELLENT,
                "أداء متميز ومنتظم",
                "السجل منتظم في الحضور والتقييمات والسداد"
            )
            else -> Triple(
                StatusLevel.GOOD,
                "مستقر ومنتظم",
                "المؤشرات ضمن النطاق الجيد ولا توجد تنبيهات حرجة"
            )
        }

        val badges = listOf(
            DomainStatusBadge(
                label = "الحضور",
                valueText = metrics.attendanceRate?.let { "$it%" } ?: "غير مسجل",
                level = when (val rate = metrics.attendanceRate) {
                    null -> StatusLevel.INSUFFICIENT_DATA
                    in 90..100 -> StatusLevel.EXCELLENT
                    in 75..89 -> StatusLevel.GOOD
                    else -> StatusLevel.NEEDS_ATTENTION
                },
                tab = StudentDetailTab.ATTENDANCE
            ),
            DomainStatusBadge(
                label = "التسميع",
                valueText = metrics.recitationAverage?.let { "$it%" } ?: "غير مسجل",
                level = when (val avg = metrics.recitationAverage) {
                    null -> StatusLevel.INSUFFICIENT_DATA
                    in 85..100 -> StatusLevel.EXCELLENT
                    in 70..84 -> StatusLevel.GOOD
                    else -> StatusLevel.NEEDS_ATTENTION
                },
                tab = StudentDetailTab.RECITATIONS
            ),
            DomainStatusBadge(
                label = "الامتحانات",
                valueText = metrics.examAverage?.let { "$it%" } ?: "غير مسجل",
                level = when (val avg = metrics.examAverage) {
                    null -> StatusLevel.INSUFFICIENT_DATA
                    in 85..100 -> StatusLevel.EXCELLENT
                    in 70..84 -> StatusLevel.GOOD
                    else -> StatusLevel.NEEDS_ATTENTION
                },
                tab = StudentDetailTab.EXAMS
            ),
            DomainStatusBadge(
                label = "الواجبات",
                valueText = metrics.homeworkRate?.let { "$it%" } ?: "غير مسجل",
                level = when (val rate = metrics.homeworkRate) {
                    null -> StatusLevel.INSUFFICIENT_DATA
                    in 85..100 -> StatusLevel.EXCELLENT
                    in 70..84 -> StatusLevel.GOOD
                    else -> StatusLevel.NEEDS_ATTENTION
                },
                tab = StudentDetailTab.HOMEWORK
            ),
            DomainStatusBadge(
                label = "المالية",
                valueText = when {
                    metrics.overduePaymentMonths > 0 -> "${metrics.overduePaymentMonths} شهر متأخر"
                    metrics.paymentRemaining > 0.0 -> "متبقي مستحق"
                    metrics.totalPaymentPaid > 0.0 -> "منتظم"
                    else -> "غير مسجل"
                },
                level = when {
                    metrics.overduePaymentMonths > 0 -> StatusLevel.NEEDS_ATTENTION
                    metrics.paymentRemaining > 0.0 -> StatusLevel.GOOD
                    metrics.totalPaymentPaid > 0.0 -> StatusLevel.EXCELLENT
                    else -> StatusLevel.INSUFFICIENT_DATA
                },
                tab = StudentDetailTab.PAYMENTS
            )
        )

        return StudentStatusSummary(
            overallLevel = overallLevel,
            overallLabel = overallLabel,
            overallDetail = overallDetail,
            domainBadges = badges
        )
    }

    fun recentActivityTimeline(
        attendance: List<Attendance>,
        exams: List<Exam>,
        recitations: List<Recitation>,
        homework: List<Homework>,
        payments: List<LessonPayment>,
        transactions: List<PaymentTransaction> = emptyList(),
        limit: Int = 10
    ): List<RecentActivityItem> {
        val items = mutableListOf<RecentActivityItem>()

        deduplicateAttendance(attendance).forEach { att ->
            val positive = when (att.status) {
                AttendanceStatus.PRESENT, AttendanceStatus.EXCUSED -> true
                AttendanceStatus.LATE -> null
                AttendanceStatus.ABSENT -> false
            }
            items += RecentActivityItem(
                id = "att_${att.attendanceId}_${att.date}",
                type = ActivityType.ATTENDANCE,
                title = "سجل حضور",
                subtitle = att.note?.takeIf { it.isNotBlank() } ?: "متابعة الحضور اليومي",
                badgeText = att.status.labelAr,
                isPositive = positive,
                date = normalizeDatePrefix(att.date),
                sortMillis = att.updatedAt,
                targetTab = StudentDetailTab.ATTENDANCE
            )
        }

        deduplicateRecitations(recitations).forEach { rec ->
            val pct = percent(rec.score, rec.maxScore)
            items += RecentActivityItem(
                id = "rec_${rec.recitationId}_${rec.date}",
                type = ActivityType.RECITATION,
                title = rec.title.ifBlank { "تسميع" },
                subtitle = rec.content.takeIf { it.isNotBlank() } ?: "درجة التسميع",
                badgeText = "${formatScore(rec.score)} / ${formatScore(rec.maxScore)}",
                isPositive = pct?.let { it >= LOW_SCORE_MEDIUM },
                date = normalizeDatePrefix(rec.date),
                sortMillis = rec.updatedAt,
                targetTab = StudentDetailTab.RECITATIONS
            )
        }

        deduplicateExams(exams).forEach { exam ->
            val pct = percent(exam.score, exam.maxScore)
            items += RecentActivityItem(
                id = "ex_${exam.examId}_${exam.date}",
                type = ActivityType.EXAM,
                title = exam.examName.ifBlank { "امتحان" },
                subtitle = exam.subject?.takeIf { it.isNotBlank() } ?: "تقييم امتحان",
                badgeText = "${formatScore(exam.score)} / ${formatScore(exam.maxScore)}",
                isPositive = pct?.let { it >= LOW_SCORE_MEDIUM },
                date = normalizeDatePrefix(exam.date),
                sortMillis = exam.updatedAt,
                targetTab = StudentDetailTab.EXAMS
            )
        }

        deduplicateHomework(homework).forEach { hw ->
            val positive = when (hw.status) {
                HomeworkStatus.COMPLETED -> true
                HomeworkStatus.PENDING -> null
                HomeworkStatus.NOT_COMPLETED -> false
            }
            items += RecentActivityItem(
                id = "hw_${hw.homeworkId}_${hw.date}",
                type = ActivityType.HOMEWORK,
                title = hw.title.ifBlank { "واجب" },
                subtitle = hw.note?.takeIf { it.isNotBlank() } ?: "متابعة الواجب المنزلي",
                badgeText = hw.status.labelAr,
                isPositive = positive,
                date = normalizeDatePrefix(hw.date),
                sortMillis = hw.updatedAt,
                targetTab = StudentDetailTab.HOMEWORK
            )
        }

        val cleanTx = transactions.sortedByDescending { it.createdAt }.distinctBy { it.transactionId }
        if (cleanTx.isNotEmpty()) {
            cleanTx.forEach { tx ->
                items += RecentActivityItem(
                    id = "tx_${tx.transactionId}",
                    type = ActivityType.PAYMENT,
                    title = "دفعة اشتراك ${arabicMonthLabel(tx.month)} ${tx.year}",
                    subtitle = tx.note?.takeIf { it.isNotBlank() } ?: paymentMethodAr(tx.paymentMethod),
                    badgeText = "${formatScore(tx.amount)} ج.م",
                    isPositive = true,
                    date = normalizeDatePrefix(tx.paidAt).ifBlank {
                        String.format(Locale.US, "%04d-%02d-01", tx.year, tx.month.coerceIn(1, 12))
                    },
                    sortMillis = tx.createdAt,
                    targetTab = StudentDetailTab.PAYMENTS
                )
            }
        } else {
            deduplicatePayments(payments)
                .filter { it.isPaid || it.paidAmount > 0.0 }
                .forEach { pay ->
                    val paidValue = if (pay.paidAmount > 0.0) pay.paidAmount else pay.amount
                    items += RecentActivityItem(
                        id = "pay_${pay.year}_${pay.month}",
                        type = ActivityType.PAYMENT,
                        title = "سداد اشتراك ${arabicMonthLabel(pay.month)} ${pay.year}",
                        subtitle = if (pay.isPaid) "مسدد بالكامل" else "سداد جزئي",
                        badgeText = "${formatScore(paidValue)} ج.م",
                        isPositive = pay.isPaid,
                        date = normalizeDatePrefix(pay.paidAt).ifBlank {
                            String.format(Locale.US, "%04d-%02d-01", pay.year, pay.month.coerceIn(1, 12))
                        },
                        sortMillis = pay.updatedAt,
                        targetTab = StudentDetailTab.PAYMENTS
                    )
                }
        }

        return items
            .sortedWith(compareByDescending<RecentActivityItem> { it.date }.thenByDescending { it.sortMillis })
            .take(limit)
    }

    fun monthlyReportEvaluation(
        performance: StudentMonthlyPerformance?,
        attendances: List<Attendance>,
        recitations: List<Recitation>,
        exams: List<Exam>
    ): MonthlyReportEvaluation {
        val cleanAtt = deduplicateAttendance(attendances)
        val cleanRec = deduplicateRecitations(recitations)
        val cleanEx = deduplicateExams(exams)

        val localAttTotal = cleanAtt.size
        val localAttPresent = cleanAtt.count { it.status == AttendanceStatus.PRESENT }
        val localAttAbsent = cleanAtt.count { it.status == AttendanceStatus.ABSENT }
        val localAttLate = cleanAtt.count { it.status == AttendanceStatus.LATE }
        val localAttExcused = cleanAtt.count { it.status == AttendanceStatus.EXCUSED }
        val localAttRate = if (localAttTotal > 0) {
            ((localAttPresent + localAttLate).toFloat() / localAttTotal) * 100f
        } else null

        val localRecPcts = cleanRec.mapNotNull { percent(it.score, it.maxScore) }
        val localRecAvg = localRecPcts.takeIf { it.isNotEmpty() }?.average()?.toFloat()
        val localRecAvgScore = cleanRec.takeIf { it.isNotEmpty() }?.map { it.score }?.average() ?: 0.0
        val localRecAvgMax = cleanRec.takeIf { it.isNotEmpty() }?.map { it.maxScore }?.average() ?: 10.0

        val localExPcts = cleanEx.mapNotNull { percent(it.score, it.maxScore) }
        val localExAvg = localExPcts.takeIf { it.isNotEmpty() }?.average()?.toFloat()
        val localExHigh = localExPcts.maxOrNull()?.toFloat()
        val localExLow = localExPcts.minOrNull()?.toFloat()

        val perfAtt = performance?.attendanceSummary
        val useServerAtt = perfAtt != null && perfAtt.totalDays > 0 && localAttTotal == 0
        val attTotal = if (useServerAtt) perfAtt!!.totalDays else localAttTotal
        val attPresent = if (useServerAtt) perfAtt!!.presentCount else localAttPresent
        val attAbsent = if (useServerAtt) perfAtt!!.absentCount else localAttAbsent
        val attLate = if (useServerAtt) perfAtt!!.lateCount else localAttLate
        val attExcused = if (useServerAtt) perfAtt!!.excusedCount else localAttExcused
        val attRate = if (useServerAtt) {
            if (perfAtt!!.totalDays > 0) {
                perfAtt.attendanceRate.takeIf { it > 0f || (perfAtt.presentCount + perfAtt.lateCount) == 0 }
                    ?: (((perfAtt.presentCount + perfAtt.lateCount).toFloat() / perfAtt.totalDays) * 100f)
            } else null
        } else localAttRate

        val perfRec = performance?.recitationSummary
        val useServerRec = perfRec != null && perfRec.totalCount > 0 && cleanRec.isEmpty()
        val recCount = if (useServerRec) perfRec!!.totalCount else cleanRec.size
        val recAvg = if (useServerRec) perfRec!!.averagePercentage else localRecAvg
        val recAvgScore = if (useServerRec) perfRec!!.averageScore else localRecAvgScore
        val recAvgMax = if (useServerRec) perfRec!!.averageMaxScore else localRecAvgMax

        val perfEx = performance?.examSummary
        val useServerEx = perfEx != null && perfEx.totalCount > 0 && cleanEx.isEmpty()
        val examCount = if (useServerEx) perfEx!!.totalCount else cleanEx.size
        val examAvg = if (useServerEx) perfEx!!.averagePercentage else localExAvg
        val examHigh = if (useServerEx) perfEx!!.highestPercentage else localExHigh
        val examLow = if (useServerEx) perfEx!!.lowestPercentage else localExLow

        val activePillars = mutableListOf<Pair<Float, Float>>()
        if (attTotal > 0 && attRate != null) activePillars += (attRate to 0.3f)
        if (recCount > 0 && recAvg != null) activePillars += (recAvg to 0.4f)
        if (examCount > 0 && examAvg != null) activePillars += (examAvg to 0.3f)

        val activeCount = activePillars.size
        val overallScore: Float? = if (activeCount >= 2) {
            val weightSum = activePillars.sumOf { it.second.toDouble() }.toFloat()
            if (weightSum > 0f) {
                activePillars.sumOf { (score, weight) -> (score * weight).toDouble() }.toFloat() / weightSum
            } else null
        } else {
            null
        }

        val (tier, ratingText) = when {
            overallScore == null -> MonthlyReportTier.INSUFFICIENT_DATA to "بيانات غير كافية لإصدار تقييم نهائي"
            overallScore >= 90f -> MonthlyReportTier.EXCELLENT to "ممتاز مع مرتبة الشرف"
            overallScore >= 80f -> MonthlyReportTier.VERY_GOOD to "جيد جداً مرتفع"
            overallScore >= 70f -> MonthlyReportTier.GOOD to "جيد"
            else -> MonthlyReportTier.NEEDS_FOLLOW_UP to "يحتاج تكثيف المتابعة"
        }

        val statusNote = when (activeCount) {
            0 -> "لا توجد سجلات حضور أو تسميع أو امتحانات مسجلة في هذا الشهر."
            1 -> "تم تسجيل ركن واحد فقط — يلزم توفر ركنين على الأقل لحساب التقييم العام."
            2 -> "تقييم مبدئي بناءً على ركنين متاحين فقط (يوجد ركن غير مسجل)."
            else -> null
        }

        return MonthlyReportEvaluation(
            attendanceRate = if (attTotal > 0) attRate else null,
            attendancePresent = attPresent,
            attendanceAbsent = attAbsent,
            attendanceLate = attLate,
            attendanceExcused = attExcused,
            attendanceTotal = attTotal,
            recitationAverage = if (recCount > 0) recAvg else null,
            recitationCount = recCount,
            recitationAverageScore = recAvgScore,
            recitationAverageMaxScore = recAvgMax,
            examAverage = if (examCount > 0) examAvg else null,
            examCount = examCount,
            examHighest = if (examCount > 0) examHigh else null,
            examLowest = if (examCount > 0) examLow else null,
            overallScore = overallScore,
            tier = tier,
            ratingText = ratingText,
            activePillarsCount = activeCount,
            isComplete = activeCount == 3,
            statusNote = statusNote
        )
    }

    /** The school year runs from September to August. Months without any record are skipped. */
    fun schoolYear(
        today: LocalDate,
        attendance: List<Attendance>,
        exams: List<Exam>,
        recitations: List<Recitation>,
        homework: List<Homework>
    ): List<MonthProgress> {
        val cleanAttendance = deduplicateAttendance(attendance)
        val cleanExams = deduplicateExams(exams)
        val cleanRecitations = deduplicateRecitations(recitations)
        val cleanHomework = deduplicateHomework(homework)

        val startYear = if (today.monthValue >= 9) today.year else today.year - 1
        var month = YearMonth.of(startYear, 9)
        val last = YearMonth.from(today)
        val result = mutableListOf<MonthProgress>()
        while (!month.isAfter(last)) {
            val prefix = month.toString()
            val att = cleanAttendance.filter { normalizeDatePrefix(it.date).startsWith(prefix) }
            val ex = cleanExams.filter { normalizeDatePrefix(it.date).startsWith(prefix) }
                .mapNotNull { percent(it.score, it.maxScore) }
            val rec = cleanRecitations.filter { normalizeDatePrefix(it.date).startsWith(prefix) }
                .mapNotNull { percent(it.score, it.maxScore) }
            val hw = cleanHomework.filter { normalizeDatePrefix(it.date).startsWith(prefix) }
            if (att.isNotEmpty() || ex.isNotEmpty() || rec.isNotEmpty() || hw.isNotEmpty()) {
                val attended = att.count {
                    it.status == AttendanceStatus.PRESENT || it.status == AttendanceStatus.LATE
                }
                result += MonthProgress(
                    month = month,
                    attendanceRate = if (att.isEmpty()) null else attended * 100 / att.size,
                    examAverage = if (ex.isEmpty()) null else ex.average().toInt(),
                    recitationAverage = if (rec.isEmpty()) null else rec.average().toInt(),
                    homeworkCompleted = hw.count { it.status == HomeworkStatus.COMPLETED },
                    homeworkTotal = hw.size
                )
            }
            month = month.plusMonths(1)
        }
        return result
    }

    fun teacherNotes(
        reports: List<MonthlyReport>,
        attendance: List<Attendance>,
        exams: List<Exam>,
        recitations: List<Recitation>,
        homework: List<Homework>
    ): List<TeacherNoteEntry> {
        val notes = mutableListOf<TeacherNoteEntry>()
        fun add(date: String, source: String, text: String?) {
            if (!text.isNullOrBlank()) notes += TeacherNoteEntry(normalizeDatePrefix(date), source, text.trim())
        }
        reports.forEach {
            add("%04d-%02d".format(Locale.US, it.year, it.month), "التقرير الشهري", it.teacherNote)
        }
        deduplicateAttendance(attendance).forEach { add(it.date, "الحضور", it.note) }
        deduplicateExams(exams).forEach { add(it.date, "امتحان: ${it.examName}", it.note) }
        deduplicateRecitations(recitations).forEach { add(it.date, "تسميع: ${it.title}", it.note) }
        deduplicateHomework(homework).forEach { add(it.date, "واجب: ${it.title}", it.note) }
        return notes.sortedByDescending { it.date }
    }

    private fun formatScore(value: Double): String =
        if (!value.isFinite()) "0"
        else if (value % 1.0 == 0.0) value.toLong().toString()
        else String.format(Locale.US, "%.1f", value)

    private fun arabicMonthLabel(month: Int): String = when (month) {
        1 -> "يناير"
        2 -> "فبراير"
        3 -> "مارس"
        4 -> "أبريل"
        5 -> "مايو"
        6 -> "يونيو"
        7 -> "يوليو"
        8 -> "أغسطس"
        9 -> "سبتمبر"
        10 -> "أكتوبر"
        11 -> "نوفمبر"
        12 -> "ديسمبر"
        else -> "شهر $month"
    }

    private fun paymentMethodAr(method: String): String = when (method.uppercase(Locale.US)) {
        "CASH" -> "دفع نقدي"
        "BANK_TRANSFER", "TRANSFER" -> "تحويل بنكي"
        "VODAFONE_CASH", "WALLET" -> "محفظة إلكترونية"
        else -> "إيصال تحصيل"
    }
}
