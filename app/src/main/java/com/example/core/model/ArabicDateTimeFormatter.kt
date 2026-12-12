package com.example.core.model

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.YearMonth
import java.util.Locale

object ArabicDateTimeFormatter {

    private val arabicMonths = mapOf(
        Month.JANUARY to "يناير",
        Month.FEBRUARY to "فبراير",
        Month.MARCH to "مارس",
        Month.APRIL to "أبريل",
        Month.MAY to "مايو",
        Month.JUNE to "يونيو",
        Month.JULY to "يوليو",
        Month.AUGUST to "أغسطس",
        Month.SEPTEMBER to "سبتمبر",
        Month.OCTOBER to "أكتوبر",
        Month.NOVEMBER to "نوفمبر",
        Month.DECEMBER to "ديسمبر"
    )

    private val arabicDays = mapOf(
        DayOfWeek.SATURDAY to "السبت",
        DayOfWeek.SUNDAY to "الأحد",
        DayOfWeek.MONDAY to "الاثنين",
        DayOfWeek.TUESDAY to "الثلاثاء",
        DayOfWeek.WEDNESDAY to "الأربعاء",
        DayOfWeek.THURSDAY to "الخميس",
        DayOfWeek.FRIDAY to "الجمعة"
    )

    private val arabicShortDays = mapOf(
        DayOfWeek.SATURDAY to "سبت",
        DayOfWeek.SUNDAY to "أحد",
        DayOfWeek.MONDAY to "اثنين",
        DayOfWeek.TUESDAY to "ثلاثاء",
        DayOfWeek.WEDNESDAY to "أربعاء",
        DayOfWeek.THURSDAY to "خميس",
        DayOfWeek.FRIDAY to "جمعة"
    )

    fun dayNameAr(dayOfWeek: DayOfWeek): String = arabicDays[dayOfWeek].orEmpty()

    fun shortDayNameAr(dayOfWeek: DayOfWeek): String = arabicShortDays[dayOfWeek].orEmpty()

    fun monthNameAr(month: Month): String = arabicMonths[month].orEmpty()

    fun formatDateHeaderAr(date: LocalDate): String =
        "${dayNameAr(date.dayOfWeek)} • ${date.dayOfMonth} ${monthNameAr(date.month)} ${date.year}"

    fun formatShortDateAr(date: LocalDate): String =
        "${date.dayOfMonth} ${monthNameAr(date.month)}"

    fun formatMonthYearAr(date: LocalDate): String =
        "${monthNameAr(date.month)} ${date.year}"

    fun formatMonthYearAr(yearMonth: YearMonth): String =
        "${monthNameAr(yearMonth.month)} ${yearMonth.year}"

    fun formatWeekRangeAr(from: LocalDate, to: LocalDate): String =
        if (from.month == to.month && from.year == to.year) {
            "${from.dayOfMonth} – ${to.dayOfMonth} ${monthNameAr(to.month)} ${to.year}"
        } else if (from.year == to.year) {
            "${from.dayOfMonth} ${monthNameAr(from.month)} – ${to.dayOfMonth} ${monthNameAr(to.month)} ${to.year}"
        } else {
            "${from.dayOfMonth} ${monthNameAr(from.month)} ${from.year} – ${to.dayOfMonth} ${monthNameAr(to.month)} ${to.year}"
        }

    fun formatTime12hAr(rawTime: String?): String {
        val cleaned = rawTime?.trim().orEmpty()
        if (cleaned.isEmpty()) return ""
        val parsed = LessonCalendarEngine.normalizeTime(cleaned)
        if (parsed == null) {
            return cleaned.takeIf { it.length >= 5 }?.take(5) ?: cleaned
        }
        return formatLocalTime12hAr(parsed)
    }

    fun formatLocalTime12hAr(time: LocalTime): String {
        val hour12 = when (val h = time.hour % 12) {
            0 -> 12
            else -> h
        }
        val period = if (time.hour < 12) "ص" else "م"
        val minuteStr = String.format(Locale.US, "%02d", time.minute)
        return "$hour12:$minuteStr $period"
    }

    fun formatTimeRangeAr(startRaw: String?, endRaw: String?): String {
        val start = formatTime12hAr(startRaw)
        val end = formatTime12hAr(endRaw)
        return when {
            start.isNotBlank() && end.isNotBlank() -> "$start – $end"
            start.isNotBlank() -> start
            end.isNotBlank() -> end
            else -> ""
        }
    }

    fun formatDurationAr(startRaw: String?, endRaw: String?): String {
        val start = startRaw?.let(LessonCalendarEngine::normalizeTime) ?: return ""
        val end = endRaw?.let(LessonCalendarEngine::normalizeTime) ?: return ""
        if (!end.isAfter(start)) return ""
        val minutes = Duration.between(start, end).toMinutes()
        val hours = minutes / 60
        val rem = minutes % 60
        return when {
            minutes == 60L -> "ساعة واحدة"
            minutes == 90L -> "ساعة ونصف"
            minutes == 120L -> "ساعتان"
            hours == 0L -> "$minutes دقيقة"
            rem == 0L -> "$hours ساعات"
            else -> "$hours س و$rem د"
        }
    }

    fun formatHhMmForInput(rawTime: String?): String {
        val parsed = rawTime?.let(LessonCalendarEngine::normalizeTime) ?: return rawTime.orEmpty().trim().take(5)
        return String.format(Locale.US, "%02d:%02d", parsed.hour, parsed.minute)
    }
}
