package com.example

import com.example.core.model.*
import com.example.ui.reports.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class ReportsRedesignComprehensiveTest {

    private val teacherId = "t-redesign"
    private val grade1 = Grade(id = "g1", teacherId = teacherId, name = "الأول الإعدادي", displayOrder = 1)
    private val grade2 = Grade(id = "g2", teacherId = teacherId, name = "الثاني الإعدادي", displayOrder = 2)
    private val groupA = Group(id = "grpA", teacherId = teacherId, gradeId = "g1", name = "مجموعة الفجر", startTime = "16:00", endTime = "17:30")
    private val groupB = Group(id = "grpB", teacherId = teacherId, gradeId = "g2", name = "مجموعة النور", startTime = "18:00", endTime = "19:30")

    private val s1 = Student(studentId = "s1", teacherId = teacherId, fullName = "أحمد علي", gradeId = "g1", groupId = "grpA", parentPhone = "01011111111")
    private val s2 = Student(studentId = "s2", teacherId = teacherId, fullName = "محمد حسن", gradeId = "g1", groupId = "grpA", parentPhone = "01022222222")
    private val s3 = Student(studentId = "s3", teacherId = teacherId, fullName = "يوسف عمر", gradeId = "g2", groupId = "grpB", parentPhone = "01033333333")

    private val today = LocalDate.of(2026, 5, 15)
    private val start = today.minusDays(29)
    private val end = today

    @Test
    fun performanceSummary_computesAveragesMasteryAndGroupBreakdowns() {
        val recs = listOf(
            Recitation(recitationId = "r1", studentId = "s1", teacherId = teacherId, title = "سورة الملك", content = "تسميع", score = 9.0, maxScore = 10.0, date = "2026-05-10"),
            Recitation(recitationId = "r2", studentId = "s2", teacherId = teacherId, title = "سورة القلم", content = "تسميع", score = 7.0, maxScore = 10.0, date = "2026-05-11")
        )
        val exams = listOf(
            Exam(examId = "e1", studentId = "s1", teacherId = teacherId, examName = "اختبار مايو", score = 18.0, maxScore = 20.0, date = "2026-05-12")
        )
        val hw = listOf(
            Homework(homeworkId = "h1", studentId = "s1", teacherId = teacherId, title = "واجب 1", status = HomeworkStatus.COMPLETED, date = "2026-05-12"),
            Homework(homeworkId = "h2", studentId = "s2", teacherId = teacherId, title = "واجب 1", status = HomeworkStatus.NOT_COMPLETED, date = "2026-05-12")
        )
        val att = listOf(
            Attendance(attendanceId = "a1", studentId = "s1", teacherId = teacherId, groupId = "grpA", status = AttendanceStatus.PRESENT, date = "2026-05-12"),
            Attendance(attendanceId = "a2", studentId = "s2", teacherId = teacherId, groupId = "grpA", status = AttendanceStatus.ABSENT, date = "2026-05-12")
        )

        val summary = ReportsAnalyticsCalculator.buildPerformanceSummary(
            filteredStudents = listOf(s1, s2, s3),
            filteredGrades = listOf(grade1, grade2),
            filteredGroups = listOf(groupA, groupB),
            startDate = start,
            endDate = end,
            allAttendance = att,
            allRecitations = recs,
            allExams = exams,
            allHomework = hw
        )

        assertEquals(80f, summary.recitationAvg!!, 0.5f)
        assertEquals(90f, summary.examAvg!!, 0.5f)
        assertEquals(50f, summary.homeworkPercent!!, 0.5f)
        assertEquals(66.67f, summary.masteryRate!!, 0.5f) // 2 of 3 >= 80%
        assertEquals(50f, summary.attendancePercent!!, 0.5f)
        assertEquals(2, summary.byGroup.size)
        assertEquals(2, summary.byGrade.size)
    }

    @Test
    fun groupMetrics_countLateStudentsAsAttendedConsistently() {
        val attendance = listOf(
            Attendance(
                attendanceId = "late-1",
                studentId = s1.studentId,
                teacherId = teacherId,
                groupId = groupA.id,
                status = AttendanceStatus.LATE,
                date = "2026-05-10"
            ),
            Attendance(
                attendanceId = "present-1",
                studentId = s1.studentId,
                teacherId = teacherId,
                groupId = groupA.id,
                status = AttendanceStatus.PRESENT,
                date = "2026-05-12"
            ),
            Attendance(
                attendanceId = "absent-1",
                studentId = s2.studentId,
                teacherId = teacherId,
                groupId = groupA.id,
                status = AttendanceStatus.ABSENT,
                date = "2026-05-12"
            )
        )

        val state = ReportsAnalyticsCalculator.buildUiState(
            ReportsSnapshotInput(
                tab = ReportsTab.GROUP_DAILY,
                isMonthlyReportMode = false,
                quickActionScope = QuickActionScope.SELECTED_DATE,
                selectedDate = today,
                startDate = start,
                endDate = end,
                selectedMonth = 5,
                selectedYear = 2026,
                monthlyGradeFilterId = null,
                monthlyGroupFilterId = null,
                selectedStudentId = null,
                selectedGradeId = grade1.id,
                selectedGroupId = groupA.id,
                groupReportMode = GroupReportMode.PERIOD,
                topStudentsMode = TopStudentsMode.CLASS,
                teacherId = teacherId,
                students = listOf(s1, s2),
                grades = listOf(grade1),
                groups = listOf(groupA),
                attendance = attendance,
                recitations = emptyList(),
                exams = emptyList(),
                homework = emptyList()
            )
        )

        val report = state.groupReport!!
        assertEquals(100f, report.studentStats.single { it.student.studentId == s1.studentId }.attendanceRate, 0.01f)
        assertEquals(0f, report.studentStats.single { it.student.studentId == s2.studentId }.attendanceRate, 0.01f)
        assertEquals(66.666f, report.avgAttendance, 0.01f)
    }

    @Test
    fun atRisk_enforcesInsufficientDataGuardForDeclineDetection() {
        // s1 has only 2 scored records -> MUST NOT be classified as declining
        val recs = listOf(
            Recitation(recitationId = "r1", studentId = "s1", teacherId = teacherId, title = "ت1", content = "محتوى", score = 10.0, maxScore = 10.0, date = "2026-05-01"),
            Recitation(recitationId = "r2", studentId = "s1", teacherId = teacherId, title = "ت2", content = "محتوى", score = 4.0, maxScore = 10.0, date = "2026-05-10"),
            // s2 has 4 scored records with clear drop from 95% to 65% -> MUST be classified
            Recitation(recitationId = "r3", studentId = "s2", teacherId = teacherId, title = "ت3", content = "محتوى", score = 10.0, maxScore = 10.0, date = "2026-05-01"),
            Recitation(recitationId = "r4", studentId = "s2", teacherId = teacherId, title = "ت4", content = "محتوى", score = 9.0, maxScore = 10.0, date = "2026-05-03"),
            Recitation(recitationId = "r5", studentId = "s2", teacherId = teacherId, title = "ت5", content = "محتوى", score = 6.0, maxScore = 10.0, date = "2026-05-10"),
            Recitation(recitationId = "r6", studentId = "s2", teacherId = teacherId, title = "ت6", content = "محتوى", score = 7.0, maxScore = 10.0, date = "2026-05-12")
        )
        val att = listOf(
            Attendance(attendanceId = "a1", studentId = "s3", teacherId = teacherId, groupId = "grpB", status = AttendanceStatus.ABSENT, date = "2026-05-05"),
            Attendance(attendanceId = "a2", studentId = "s3", teacherId = teacherId, groupId = "grpB", status = AttendanceStatus.ABSENT, date = "2026-05-06")
        )
        val hw = listOf(
            Homework(homeworkId = "h1", studentId = "s3", teacherId = teacherId, title = "و1", status = HomeworkStatus.NOT_COMPLETED, date = "2026-05-06"),
            Homework(homeworkId = "h2", studentId = "s3", teacherId = teacherId, title = "و2", status = HomeworkStatus.NOT_COMPLETED, date = "2026-05-08")
        )

        val result = ReportsAnalyticsCalculator.buildAtRiskAndFollowUp(
            filteredStudents = listOf(s1, s2, s3),
            filteredGrades = listOf(grade1, grade2),
            filteredGroups = listOf(groupA, groupB),
            startStr = start.toString(),
            endStr = end.toString(),
            allAttendance = att,
            allRecitations = recs,
            allExams = emptyList(),
            allHomework = hw
        )

        // s1 and s3 lack 4 scores -> insufficient count == 2
        assertEquals(2, result.insufficientDeclineDataCount)
        assertEquals(1, result.declining.size)
        assertEquals("s2", result.declining.first().student.studentId)
        assertEquals(1, result.mostAbsent.size)
        assertEquals("s3", result.mostAbsent.first().student.studentId)
        assertEquals(1, result.incompleteHomework.size)
        assertEquals(2, result.needsFollowUp.size) // s2 (declining) and s3 (absent >= 2)
    }

    @Test
    fun financeSummary_separatesRecordedDuesFromUnrecordedStudents() {
        val payments = listOf(
            LessonPayment(paymentId = "p1", studentId = "s1", teacherId = teacherId, year = 2026, month = 5, amount = 300.0, paidAmount = 300.0, isPaid = true),
            LessonPayment(paymentId = "p2", studentId = "s2", teacherId = teacherId, year = 2026, month = 5, amount = 300.0, paidAmount = 100.0, isPaid = false)
            // s3 has NO record -> MUST NOT be counted in totalDue or totalRemaining!
        )

        val fin = ReportsAnalyticsCalculator.buildFinanceSummary(
            year = 2026,
            month = 5,
            filteredStudents = listOf(s1, s2, s3),
            filteredGrades = listOf(grade1, grade2),
            filteredGroups = listOf(groupA, groupB),
            allPayments = payments
        )

        assertTrue(fin.hasRecordsForMonth)
        assertEquals(2, fin.recordedPaymentsCount)
        assertEquals(1, fin.studentsWithoutRecordCount)
        assertEquals(600.0, fin.totalDue, 0.01)
        assertEquals(400.0, fin.totalCollected, 0.01)
        assertEquals(200.0, fin.totalRemaining, 0.01)
        assertEquals(1, fin.paidCount)
        assertEquals(1, fin.partialCount)
        assertEquals(0, fin.unpaidCount)
        assertEquals(1, fin.studentsWithRemaining.size)
        assertEquals("s2", fin.studentsWithRemaining.first().student.studentId)
    }

    @Test
    fun monthlyComparison_comparesCurrentAndPreviousMonth() {
        val recs = listOf(
            Recitation(recitationId = "r1", studentId = "s1", teacherId = teacherId, title = "أ", content = "م", score = 8.0, maxScore = 10.0, date = "2026-04-10"),
            Recitation(recitationId = "r2", studentId = "s1", teacherId = teacherId, title = "ب", content = "م", score = 9.0, maxScore = 10.0, date = "2026-05-10")
        )
        val cmp = ReportsAnalyticsCalculator.buildMonthlyComparison(
            ym = YearMonth.of(2026, 5),
            filteredStudents = listOf(s1),
            allAttendance = emptyList(),
            allRecitations = recs,
            allExams = emptyList(),
            allHomework = emptyList()
        )
        assertEquals(80f, cmp.previousRecitation!!, 0.5f)
        assertEquals(90f, cmp.currentRecitation!!, 0.5f)
        assertNull(cmp.currentAttendance)
    }

    @Test
    fun emptyPeriod_returnsNullRatesInsteadOfMisleadingZeros() {
        val summary = ReportsAnalyticsCalculator.buildPerformanceSummary(
            filteredStudents = listOf(s1),
            filteredGrades = listOf(grade1),
            filteredGroups = listOf(groupA),
            startDate = start,
            endDate = end,
            allAttendance = emptyList(),
            allRecitations = emptyList(),
            allExams = emptyList(),
            allHomework = emptyList()
        )
        assertNull(summary.recitationAvg)
        assertNull(summary.examAvg)
        assertNull(summary.homeworkPercent)
        assertNull(summary.masteryRate)
        assertNull(summary.attendancePercent)
    }
}
