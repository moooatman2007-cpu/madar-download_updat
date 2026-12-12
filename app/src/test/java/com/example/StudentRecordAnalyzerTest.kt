package com.example

import com.example.core.model.Attendance
import com.example.core.model.AttendanceStatus
import com.example.core.model.Exam
import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.core.model.LessonPayment
import com.example.core.model.MonthlyReport
import com.example.ui.student_detail.FollowUpSeverity
import com.example.ui.student_detail.StudentDetailTab
import com.example.ui.student_detail.StudentRecordAnalyzer
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudentRecordAnalyzerTest {
    private val today = LocalDate.of(2026, 12, 10)

    private fun absent(date: String) =
        Attendance(attendanceId = date, studentId = "s", date = date, status = AttendanceStatus.ABSENT)

    private fun exam(date: String, score: Double) =
        Exam(examId = date, studentId = "s", date = date, examName = "e", score = score)

    private fun followUp(
        attendance: List<Attendance> = emptyList(),
        exams: List<Exam> = emptyList(),
        homework: List<Homework> = emptyList(),
        payments: List<LessonPayment> = emptyList()
    ) = StudentRecordAnalyzer.followUp(today, attendance, exams, emptyList(), homework, payments)

    @Test
    fun noRecordsIsNotReportedAsData() {
        val summary = followUp()
        assertTrue(summary.items.isEmpty())
        assertFalse(summary.hasData)
    }

    @Test
    fun repeatedRecentAbsenceIsHighAndOldAbsenceIsIgnored() {
        val recent = followUp(attendance = listOf(absent("2026-12-01"), absent("2026-12-05"), absent("2026-12-09")))
        assertEquals(FollowUpSeverity.HIGH, recent.items.single().severity)
        assertEquals(StudentDetailTab.ATTENDANCE, recent.items.single().tab)
        val old = followUp(attendance = listOf(absent("2026-09-01"), absent("2026-09-05"), absent("2026-09-09")))
        assertTrue(old.items.isEmpty())
    }

    @Test
    fun scoreDropIsFlaggedAndStableScoresAreNot() {
        val dropped = followUp(
            exams = listOf(exam("2026-10-01", 95.0), exam("2026-10-15", 90.0), exam("2026-11-01", 70.0), exam("2026-11-15", 68.0))
        )
        assertEquals(StudentDetailTab.EXAMS, dropped.items.single().tab)
        val stable = followUp(exams = listOf(exam("2026-10-01", 80.0), exam("2026-11-01", 78.0)))
        assertTrue(stable.items.isEmpty())
    }

    @Test
    fun missedHomeworkCountsOnlyNotCompleted() {
        fun hw(date: String, status: HomeworkStatus) =
            Homework(homeworkId = date, studentId = "s", date = date, title = "h", status = status)
        val pending = followUp(homework = listOf(hw("2026-12-01", HomeworkStatus.PENDING), hw("2026-12-02", HomeworkStatus.PENDING)))
        assertTrue(pending.items.isEmpty())
        val missed = followUp(homework = listOf(hw("2026-12-01", HomeworkStatus.NOT_COMPLETED), hw("2026-12-02", HomeworkStatus.NOT_COMPLETED)))
        assertEquals(StudentDetailTab.HOMEWORK, missed.items.single().tab)
    }

    @Test
    fun onlyPastUnpaidMonthsAreOverdue() {
        val current = followUp(payments = listOf(LessonPayment(studentId = "s", year = 2026, month = 12, amount = 200.0)))
        assertTrue(current.items.isEmpty())
        val partial = followUp(
            payments = listOf(LessonPayment(studentId = "s", year = 2026, month = 11, amount = 200.0, paidAmount = 50.0))
        )
        assertEquals(StudentDetailTab.PAYMENTS, partial.items.single().tab)
        assertTrue(partial.items.single().detail.contains("150"))
    }

    @Test
    fun overviewMetricsCombineAttendanceAssessmentsHomeworkAndOutstandingPayments() {
        val metrics = StudentRecordAnalyzer.overviewMetrics(
            today = today,
            attendance = listOf(
                Attendance(attendanceId = "a1", studentId = "s", date = "2026-12-01", status = AttendanceStatus.PRESENT),
                Attendance(attendanceId = "a2", studentId = "s", date = "2026-12-02", status = AttendanceStatus.LATE),
                Attendance(attendanceId = "a3", studentId = "s", date = "2026-12-03", status = AttendanceStatus.ABSENT),
                absent("2026-10-01")
            ),
            exams = listOf(exam("2026-12-01", 80.0)),
            recitations = emptyList(),
            homework = listOf(
                Homework(homeworkId = "h1", studentId = "s", date = "2026-12-01", title = "واجب", status = HomeworkStatus.COMPLETED),
                Homework(homeworkId = "h2", studentId = "s", date = "2026-12-02", title = "واجب", status = HomeworkStatus.PENDING)
            ),
            payments = listOf(
                LessonPayment(studentId = "s", year = 2026, month = 11, amount = 200.0, paidAmount = 50.0),
                LessonPayment(studentId = "s", year = 2026, month = 12, amount = 100.0, paidAmount = 20.0)
            )
        )
        assertEquals(66, metrics.attendanceRate)
        assertEquals(2, metrics.attendancePresent)
        assertEquals(1, metrics.attendanceAbsent)
        assertEquals(80, metrics.examAverage)
        assertEquals(50, metrics.homeworkRate)
        assertEquals(2, metrics.homeworkTotal)
        assertEquals(230.0, metrics.paymentRemaining, 0.001)
        assertEquals(1, metrics.overduePaymentMonths)
    }

    @Test
    fun schoolYearStartsInSeptemberAndNotesAreNewestFirst() {
        val months = StudentRecordAnalyzer.schoolYear(
            today, listOf(absent("2026-08-30"), absent("2026-09-02")), listOf(exam("2026-11-01", 80.0)), emptyList(), emptyList()
        )
        assertEquals(listOf("2026-09", "2026-11"), months.map { it.month.toString() })
        val notes = StudentRecordAnalyzer.teacherNotes(
            reports = listOf(
                MonthlyReport(reportId = "1", studentId = "s", month = 9, year = 2026, teacherNote = "a"),
                MonthlyReport(reportId = "2", studentId = "s", month = 11, year = 2026, teacherNote = "b"),
                MonthlyReport(reportId = "3", studentId = "s", month = 10, year = 2026, teacherNote = " ")
            ),
            attendance = emptyList(), exams = emptyList(), recitations = emptyList(), homework = emptyList()
        )
        assertEquals(listOf("b", "a"), notes.map { it.text })
    }
}
