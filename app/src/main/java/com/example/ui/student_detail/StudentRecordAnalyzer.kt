package com.example.ui.student_detail

import com.example.core.model.Attendance
import com.example.core.model.AttendanceStatus
import com.example.core.model.Exam
import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.core.model.LessonPayment
import com.example.core.model.MonthlyReport
import com.example.core.model.Recitation
import java.time.LocalDate
import java.time.YearMonth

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

    private fun parseDate(value: String): LocalDate? =
        runCatching { LocalDate.parse(value.take(10)) }.getOrNull()

    private fun within(date: String, today: LocalDate, days: Long): Boolean {
        val parsed = parseDate(date) ?: return false
        return !parsed.isAfter(today) && parsed.isAfter(today.minusDays(days))
    }

    private fun percent(score: Double, max: Double): Double? =
        if (max > 0) score / max * 100.0 else null

    fun followUp(
        today: LocalDate,
        attendance: List<Attendance>,
        exams: List<Exam>,
        recitations: List<Recitation>,
        homework: List<Homework>,
        payments: List<LessonPayment>
    ): FollowUpSummary {
        val items = mutableListOf<FollowUpItem>()

        val recent = attendance.filter { within(it.date, today, ATTENDANCE_WINDOW_DAYS) }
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
            exams.sortedByDescending { it.date }.mapNotNull { percent(it.score, it.maxScore) },
            StudentDetailTab.EXAMS
        )?.let { items += it }
        scoreItem(
            "التسميع",
            recitations.sortedByDescending { it.date }.mapNotNull { percent(it.score, it.maxScore) },
            StudentDetailTab.RECITATIONS
        )?.let { items += it }

        val missed = homework.count {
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

        // Same rule as the server view: a month before the current one that is not fully paid.
        val currentMonth = YearMonth.from(today)
        val overdue = payments.filter {
            it.month in 1..12 && !it.isPaid && it.remainingAmount > 0.0 &&
                YearMonth.of(it.year, it.month).isBefore(currentMonth)
        }
        if (overdue.isNotEmpty()) {
            val total = overdue.sumOf { it.remainingAmount }
            val totalText = if (total % 1.0 == 0.0) total.toLong().toString() else "%.2f".format(java.util.Locale.US, total)
            items += FollowUpItem(
                if (overdue.size >= 2) FollowUpSeverity.HIGH else FollowUpSeverity.MEDIUM,
                "مدفوعات متأخرة",
                "الشهور المتأخرة: ${overdue.size}، والمتبقي: $totalText جنيه",
                StudentDetailTab.PAYMENTS
            )
        }

        return FollowUpSummary(
            items = items.sortedBy { it.severity },
            hasData = attendance.isNotEmpty() || exams.isNotEmpty() || recitations.isNotEmpty() ||
                homework.isNotEmpty() || payments.isNotEmpty()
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
    val followUpRecordCount: Int
)

fun overviewMetrics(
    today: LocalDate,
    attendance: List<Attendance>,
    exams: List<Exam>,
    recitations: List<Recitation>,
    homework: List<Homework>,
    payments: List<LessonPayment>
): StudentOverviewMetrics {
    val recentAttendance = attendance.filter { within(it.date, today, ATTENDANCE_WINDOW_DAYS) }
    val present = recentAttendance.count {
        it.status == AttendanceStatus.PRESENT || it.status == AttendanceStatus.LATE
    }
    val absent = recentAttendance.count { it.status == AttendanceStatus.ABSENT }
    val examPercentages = exams.mapNotNull { percent(it.score, it.maxScore) }
    val recitationPercentages = recitations.mapNotNull { percent(it.score, it.maxScore) }
    val homeworkCompleted = homework.count { it.status == HomeworkStatus.COMPLETED }
    val currentMonth = YearMonth.from(today)
    val overdue = payments.filter {
        it.month in 1..12 && it.remainingAmount > 0.0 &&
            YearMonth.of(it.year, it.month).isBefore(currentMonth)
    }
    return StudentOverviewMetrics(
        attendanceRate = recentAttendance.takeIf { it.isNotEmpty() }?.let { present * 100 / it.size },
        attendancePresent = present,
        attendanceAbsent = absent,
        examAverage = examPercentages.takeIf { it.isNotEmpty() }?.average()?.toInt(),
        examCount = exams.size,
        recitationAverage = recitationPercentages.takeIf { it.isNotEmpty() }?.average()?.toInt(),
        recitationCount = recitations.size,
        homeworkCompleted = homeworkCompleted,
        homeworkTotal = homework.size,
        homeworkRate = homework.takeIf { it.isNotEmpty() }?.let { homeworkCompleted * 100 / it.size },
        paymentRemaining = payments.sumOf { it.remainingAmount },
        overduePaymentMonths = overdue.size,
        followUpRecordCount = attendance.size + exams.size + recitations.size + homework.size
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
        val startYear = if (today.monthValue >= 9) today.year else today.year - 1
        var month = YearMonth.of(startYear, 9)
        val last = YearMonth.from(today)
        val result = mutableListOf<MonthProgress>()
        while (!month.isAfter(last)) {
            val prefix = month.toString()
            val att = attendance.filter { it.date.startsWith(prefix) }
            val ex = exams.filter { it.date.startsWith(prefix) }.mapNotNull { percent(it.score, it.maxScore) }
            val rec = recitations.filter { it.date.startsWith(prefix) }.mapNotNull { percent(it.score, it.maxScore) }
            val hw = homework.filter { it.date.startsWith(prefix) }
            if (att.isNotEmpty() || ex.isNotEmpty() || rec.isNotEmpty() || hw.isNotEmpty()) {
                result += MonthProgress(
                    month = month,
                    attendanceRate = if (att.isEmpty()) null
                    else att.count { it.status == AttendanceStatus.PRESENT } * 100 / att.size,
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
            if (!text.isNullOrBlank()) notes += TeacherNoteEntry(date, source, text.trim())
        }
        reports.forEach {
            add("%04d-%02d".format(java.util.Locale.US, it.year, it.month), "التقرير الشهري", it.teacherNote)
        }
        attendance.forEach { add(it.date, "الحضور", it.note) }
        exams.forEach { add(it.date, "امتحان: ${it.examName}", it.note) }
        recitations.forEach { add(it.date, "تسميع: ${it.title}", it.note) }
        homework.forEach { add(it.date, "واجب: ${it.title}", it.note) }
        return notes.sortedByDescending { it.date }
    }
}
