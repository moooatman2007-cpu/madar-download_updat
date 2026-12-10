package com.example.core.model

import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

enum class RecurringScheduleIssueType { TIME_OVERLAP, MISSING_WEEKDAY }

data class RecurringScheduleIssue(
    val type: RecurringScheduleIssueType,
    val groupId: String,
    val groupName: String,
    val otherGroupId: String? = null,
    val otherGroupName: String? = null,
    val dayOfWeek: String? = null,
    val startTime: String,
    val endTime: String,
    val otherStartTime: String? = null,
    val otherEndTime: String? = null
)

object LessonCalendarEngine {
    private val dateFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun generateRegularSessions(
        teacherId: String,
        groups: List<Group>,
        groupDays: List<GroupDay>,
        fromDate: LocalDate,
        toDate: LocalDate
    ): List<LessonSession> {
        if (teacherId.isBlank() || toDate.isBefore(fromDate)) return emptyList()
        val daysByGroup = groupDays.filter { it.teacherId == teacherId }.groupBy { it.groupId }
        val result = mutableListOf<LessonSession>()
        groups.filter { it.teacherId == teacherId && it.active }.forEach { group ->
            val days = daysByGroup[group.id].orEmpty()
            if (days.isEmpty()) return@forEach
            val startTime = normalizeTime(group.startTime) ?: return@forEach
            val endTime = normalizeTime(group.endTime) ?: return@forEach
            if (!endTime.isAfter(startTime)) return@forEach

            var date = fromDate
            while (!date.isAfter(toDate)) {
                val calendarDay = (date.dayOfWeek.value % 7) + 1
                if (days.any { GroupDayMapper.matchesCalendarDay(it.dayOfWeek, calendarDay) }) {
                    val stableKey = "$teacherId|${group.id}|${date.format(dateFormatter)}|$startTime"
                    val stableId = UUID.nameUUIDFromBytes(stableKey.toByteArray(StandardCharsets.UTF_8)).toString()
                    result += LessonSession(
                        id = stableId,
                        teacherId = teacherId,
                        groupId = group.id,
                        sessionDate = date.format(dateFormatter),
                        startTime = startTime.toString(),
                        endTime = endTime.toString(),
                        sessionType = LessonSession.TYPE_REGULAR,
                        status = LessonSession.STATUS_SCHEDULED
                    )
                }
                date = date.plusDays(1)
            }
        }
        return result.sortedWith(compareBy<LessonSession> { it.sessionDate }.thenBy { it.startTime })
    }

    fun applySavedStatuses(scheduled: List<LessonSession>, saved: List<LessonSession>): List<LessonSession> {
        val scheduledIds = scheduled.mapTo(mutableSetOf()) { it.id }
        val savedById = saved.associateBy { it.id }
        return scheduled.map { savedById[it.id] ?: it } +
            saved.filter {
                it.id !in scheduledIds &&
                    (it.sessionType == LessonSession.TYPE_MAKEUP || it.status != LessonSession.STATUS_SCHEDULED)
            }
    }

    fun conflictingSessionIds(sessions: List<LessonSession>): Set<String> {
        val active = sessions.filter { it.status == LessonSession.STATUS_SCHEDULED }
        val conflicts = mutableSetOf<String>()
        active.groupBy { it.sessionDate }.values.forEach { sameDay ->
            val sorted = sameDay.sortedBy { it.startTime }
            for (i in sorted.indices) {
                val current = sorted[i]
                val currentStart = normalizeTime(current.startTime) ?: continue
                val currentEnd = normalizeTime(current.endTime) ?: continue
                for (j in i + 1 until sorted.size) {
                    val other = sorted[j]
                    val otherStart = normalizeTime(other.startTime) ?: continue
                    val otherEnd = normalizeTime(other.endTime) ?: continue
                    if (otherStart >= currentEnd) break
                    if (currentStart < otherEnd && otherStart < currentEnd) {
                        conflicts += current.id
                        conflicts += other.id
                    }
                }
            }
        }
        return conflicts
    }

    /**
     * Finds recurring schedule problems from the same Room-backed group/day data used
     * to generate the calendar. It deliberately does not change existing teacher times.
     */
    fun recurringScheduleIssues(
        groups: List<Group>,
        groupDays: List<GroupDay>,
        teacherId: String? = null
    ): List<RecurringScheduleIssue> {
        val activeGroups = groups.filter { it.active && (teacherId == null || it.teacherId == teacherId) }
        val activeById = activeGroups.associateBy { it.id }
        val daysByGroup = groupDays
            .filter { day -> activeById[day.groupId]?.teacherId == day.teacherId }
            .mapNotNull { day ->
                val canonicalDay = GroupDayMapper.toCanonicalEnglishOrNull(day.dayOfWeek) ?: return@mapNotNull null
                day.copy(dayOfWeek = canonicalDay)
            }
            .distinctBy { Triple(it.teacherId, it.groupId, it.dayOfWeek) }
            .groupBy { it.groupId }

        val issues = mutableListOf<RecurringScheduleIssue>()
        activeGroups.forEach { group ->
            if (daysByGroup[group.id].isNullOrEmpty()) {
                issues += RecurringScheduleIssue(
                    type = RecurringScheduleIssueType.MISSING_WEEKDAY,
                    groupId = group.id,
                    groupName = group.name,
                    startTime = group.startTime,
                    endTime = group.endTime
                )
            }
        }

        val groupsByTeacherAndDay = daysByGroup.entries.flatMap { (groupId, days) ->
            val group = activeById[groupId] ?: return@flatMap emptyList()
            days.map { day -> Triple(group, day.teacherId, day.dayOfWeek) }
        }.groupBy { it.second to it.third }

        groupsByTeacherAndDay.forEach { (teacherAndDay, entries) ->
            val dayGroups = entries.map { it.first }.distinctBy { it.id }.sortedBy { it.id }
            for (i in dayGroups.indices) {
                val first = dayGroups[i]
                val firstStart = normalizeTime(first.startTime) ?: continue
                val firstEnd = normalizeTime(first.endTime) ?: continue
                if (!firstEnd.isAfter(firstStart)) continue
                for (j in i + 1 until dayGroups.size) {
                    val second = dayGroups[j]
                    val secondStart = normalizeTime(second.startTime) ?: continue
                    val secondEnd = normalizeTime(second.endTime) ?: continue
                    if (!secondEnd.isAfter(secondStart)) continue
                    if (firstStart < secondEnd && secondStart < firstEnd) {
                        issues += RecurringScheduleIssue(
                            type = RecurringScheduleIssueType.TIME_OVERLAP,
                            groupId = first.id,
                            groupName = first.name,
                            otherGroupId = second.id,
                            otherGroupName = second.name,
                            dayOfWeek = teacherAndDay.second,
                            startTime = first.startTime,
                            endTime = first.endTime,
                            otherStartTime = second.startTime,
                            otherEndTime = second.endTime
                        )
                    }
                }
            }
        }

        return issues.sortedWith(
            compareBy<RecurringScheduleIssue> { it.type.name }
                .thenBy { it.dayOfWeek.orEmpty() }
                .thenBy { it.groupName }
        )
    }

    /**
     * Returns the number of expected students still missing an attendance record for
     * a completed lesson. Optional activities (recitation, exam, homework) are excluded.
     */
    fun missingAttendanceCount(
        session: LessonSession,
        expectedStudentIds: Set<String>,
        attendanceRecords: List<Attendance>
    ): Int {
        if (session.status != LessonSession.STATUS_COMPLETED || expectedStudentIds.isEmpty()) return 0
        val recordedStudentIds = attendanceRecords.asSequence()
            .filter { it.teacherId == session.teacherId && it.date == session.sessionDate }
            .filter {
                it.groupId == session.groupId ||
                    (it.groupId.isNullOrBlank() && it.studentId in expectedStudentIds)
            }
            .map { it.studentId }
            .toSet()
        return expectedStudentIds.count { it !in recordedStudentIds }
    }

    fun normalizeTime(raw: String): LocalTime? {
        val value = raw.trim().uppercase(Locale.ENGLISH)
        val formats = listOf(
            DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("h:mma", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("hh:mma", Locale.ENGLISH)
        )
        return formats.firstNotNullOfOrNull { formatter ->
            runCatching { LocalTime.parse(value, formatter) }.getOrNull()
        }
    }

    fun dayOffsetForCalendar(date: LocalDate): Int = (date.dayOfWeek.value % 7) + 1
}
