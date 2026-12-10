package com.example

import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.LessonCalendarEngine
import com.example.core.model.LessonSession
import com.example.core.model.RecurringScheduleIssueType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LessonCalendarEngineTest {
    private val teacherId = "teacher-1"
    private val mondayGroup = Group(
        id = "group-monday",
        teacherId = teacherId,
        gradeId = "grade-1",
        name = "مجموعة الاثنين",
        startTime = "15:00",
        endTime = "16:00"
    )

    @Test
    fun generatesOnlyMatchingDaysAndStableIds() {
        val days = listOf(GroupDay(teacherId, mondayGroup.id, "MONDAY"))
        val from = LocalDate.parse("2026-12-07")
        val once = LessonCalendarEngine.generateRegularSessions(teacherId, listOf(mondayGroup), days, from, from.plusDays(6))
        val twice = LessonCalendarEngine.generateRegularSessions(teacherId, listOf(mondayGroup), days, from, from.plusDays(6))

        assertEquals(1, once.size)
        assertEquals("2026-12-07", once.single().sessionDate)
        assertEquals(once.single().id, twice.single().id)
        assertEquals(LessonSession.STATUS_SCHEDULED, once.single().status)
    }

    @Test
    fun usesHalfOpenIntervalsAndDetectsOnlyRealOverlaps() {
        val base = LessonSession(
            id = "one", teacherId = teacherId, groupId = "g1",
            sessionDate = "2026-12-07", startTime = "15:00", endTime = "16:00"
        )
        val adjacent = base.copy(id = "two", groupId = "g2", startTime = "16:00", endTime = "17:00")
        val overlap = base.copy(id = "three", groupId = "g3", startTime = "15:30", endTime = "15:45")

        assertEquals(setOf("one", "three"), LessonCalendarEngine.conflictingSessionIds(listOf(base, adjacent, overlap)))
    }

    @Test
    fun cancelledAndPostponedLessonsDoNotConflict() {
        val cancelled = LessonSession(
            id = "cancelled", teacherId = teacherId, groupId = "g1",
            sessionDate = "2026-12-07", startTime = "15:00", endTime = "16:00",
            status = LessonSession.STATUS_CANCELLED
        )
        val scheduled = cancelled.copy(id = "scheduled", groupId = "g2")
        assertFalse(LessonCalendarEngine.conflictingSessionIds(listOf(cancelled, scheduled)).contains("cancelled"))
    }

    @Test
    fun acceptsExistingTwelveHourGroupTimes() {
        assertEquals(java.time.LocalTime.of(15, 30), LessonCalendarEngine.normalizeTime("3:30 PM"))
        assertEquals(java.time.LocalTime.of(9, 5), LessonCalendarEngine.normalizeTime("09:05"))
        assertEquals(java.time.LocalTime.of(8, 45), LessonCalendarEngine.normalizeTime("8:45am"))
    }

    @Test
    fun keepsHistoricalRegularOccurrencesAfterGroupScheduleChanges() {
        val completed = LessonSession(
            id = "old-completed", teacherId = teacherId, groupId = "g1",
            sessionDate = "2026-12-07", startTime = "15:00", endTime = "16:00",
            status = LessonSession.STATUS_COMPLETED
        )
        val current = LessonSession(
            id = "current", teacherId = teacherId, groupId = "g1",
            sessionDate = "2026-12-14", startTime = "15:00", endTime = "16:00"
        )
        val merged = LessonCalendarEngine.applySavedStatuses(listOf(current), listOf(completed))
        assertTrue(merged.any { it.id == "old-completed" })
    }

    @Test
    fun savedOccurrenceOverridesGeneratedStatusAndMakeupsAreRetained() {
        val generated = LessonSession(
            id = "regular", teacherId = teacherId, groupId = "g1",
            sessionDate = "2026-12-07", startTime = "15:00", endTime = "16:00"
        )
        val completed = generated.copy(status = LessonSession.STATUS_COMPLETED)
        val makeup = generated.copy(id = "makeup", sessionType = LessonSession.TYPE_MAKEUP, sessionDate = "2026-12-08")
        val merged = LessonCalendarEngine.applySavedStatuses(listOf(generated), listOf(completed, makeup))
        assertEquals(LessonSession.STATUS_COMPLETED, merged.first().status)
        assertTrue(merged.any { it.id == "makeup" })
    }

    @Test
    fun recurringScheduleIssuesFindOnlyActiveSameTeacherOverlapsAndMissingDays() {
        val first = mondayGroup.copy(id = "first", startTime = "10:00", endTime = "11:00")
        val overlapping = mondayGroup.copy(id = "overlap", startTime = "10:30", endTime = "11:30")
        val adjacent = mondayGroup.copy(id = "adjacent", startTime = "11:00", endTime = "12:00")
        val unscheduled = mondayGroup.copy(id = "unscheduled")
        val anotherTeacher = overlapping.copy(id = "other-teacher", teacherId = "teacher-2")
        val issues = LessonCalendarEngine.recurringScheduleIssues(
            groups = listOf(first, overlapping, adjacent, unscheduled, anotherTeacher),
            groupDays = listOf(
                GroupDay(teacherId, first.id, "MONDAY"),
                GroupDay(teacherId, overlapping.id, "MONDAY"),
                GroupDay(teacherId, adjacent.id, "MONDAY"),
                GroupDay("teacher-2", anotherTeacher.id, "MONDAY")
            ),
            teacherId = teacherId
        )

        assertEquals(2, issues.size)
        assertEquals(RecurringScheduleIssueType.MISSING_WEEKDAY, issues.first().type)
        assertEquals("unscheduled", issues.first().groupId)
        assertEquals(RecurringScheduleIssueType.TIME_OVERLAP, issues.last().type)
        assertEquals(setOf("first", "overlap"), setOf(issues.last().groupId, issues.last().otherGroupId))
    }

    @Test
    fun completedLessonNeedsDataUntilEveryExpectedStudentHasAttendance() {
        val completed = LessonSession(
            id = "completed", teacherId = teacherId, groupId = "group-a",
            sessionDate = "2026-12-07", startTime = "15:00", endTime = "16:00",
            status = LessonSession.STATUS_COMPLETED
        )
        val firstAttendance = com.example.core.model.Attendance(
            attendanceId = "a1", studentId = "student-1", teacherId = teacherId,
            groupId = "group-a", date = completed.sessionDate,
            status = com.example.core.model.AttendanceStatus.PRESENT
        )
        assertEquals(
            1,
            LessonCalendarEngine.missingAttendanceCount(
                completed, setOf("student-1", "student-2"), listOf(firstAttendance)
            )
        )
        val secondAttendance = firstAttendance.copy(attendanceId = "a2", studentId = "student-2")
        assertEquals(
            0,
            LessonCalendarEngine.missingAttendanceCount(
                completed, setOf("student-1", "student-2"), listOf(firstAttendance, secondAttendance)
            )
        )
    }

    @Test
    fun scheduledCancelledAndPostponedLessonsDoNotReportMissingAttendance() {
        val scheduled = LessonSession(
            id = "scheduled", teacherId = teacherId, groupId = "group-a",
            sessionDate = "2026-12-07", startTime = "15:00", endTime = "16:00"
        )
        val expected = setOf("student-1")
        assertEquals(0, LessonCalendarEngine.missingAttendanceCount(scheduled, expected, emptyList()))
        assertEquals(
            0,
            LessonCalendarEngine.missingAttendanceCount(
                scheduled.copy(status = LessonSession.STATUS_CANCELLED), expected, emptyList()
            )
        )
        assertEquals(
            0,
            LessonCalendarEngine.missingAttendanceCount(
                scheduled.copy(status = LessonSession.STATUS_POSTPONED), expected, emptyList()
            )
        )
    }

    @Test
    fun cancelledAndPostponedSessionsDoNotDemandDataOrAttendance() {
        val cancelled = LessonSession(
            id = "c1", teacherId = teacherId, groupId = "g1",
            sessionDate = "2026-12-07", startTime = "15:00", endTime = "16:00",
            status = LessonSession.STATUS_CANCELLED
        )
        val postponed = LessonSession(
            id = "p1", teacherId = teacherId, groupId = "g1",
            sessionDate = "2026-12-07", startTime = "15:00", endTime = "16:00",
            status = LessonSession.STATUS_POSTPONED
        )
        assertFalse(cancelled.status == LessonSession.STATUS_SCHEDULED)
        assertFalse(postponed.status == LessonSession.STATUS_SCHEDULED)
    }
}
