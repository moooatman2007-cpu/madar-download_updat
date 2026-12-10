package com.example.core.model

import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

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
