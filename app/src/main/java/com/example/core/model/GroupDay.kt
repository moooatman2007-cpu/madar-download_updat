package com.example.core.model

import kotlinx.serialization.Serializable
import java.util.Calendar
import java.util.Locale

@Serializable
data class GroupDay(
    val teacherId: String,
    val groupId: String,
    val dayOfWeek: String
)

/**
 * Unified, single-source-of-truth mapping between Arabic UI weekday labels and
 * the canonical English weekday values enforced by Supabase `public.group_days`:
 * SATURDAY, SUNDAY, MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY.
 */
object GroupDayMapper {

    enum class WeekDay(
        val canonicalEnglish: String,
        val arabicDisplay: String,
        val calendarDayOfWeek: Int
    ) {
        SATURDAY("SATURDAY", "السبت", Calendar.SATURDAY),
        SUNDAY("SUNDAY", "الأحد", Calendar.SUNDAY),
        MONDAY("MONDAY", "الاثنين", Calendar.MONDAY),
        TUESDAY("TUESDAY", "الثلاثاء", Calendar.TUESDAY),
        WEDNESDAY("WEDNESDAY", "الأربعاء", Calendar.WEDNESDAY),
        THURSDAY("THURSDAY", "الخميس", Calendar.THURSDAY),
        FRIDAY("FRIDAY", "الجمعة", Calendar.FRIDAY);

        companion object {
            private val byCanonical: Map<String, WeekDay> = entries.associateBy { it.canonicalEnglish }
            private val byCalendarDay: Map<Int, WeekDay> = entries.associateBy { it.calendarDayOfWeek }
            private val arabicAliases: Map<String, WeekDay> = mapOf(
                "السبت" to SATURDAY,
                "الأحد" to SUNDAY,
                "الاحد" to SUNDAY,
                "الاثنين" to MONDAY,
                "الإثنين" to MONDAY,
                "الثلاثاء" to TUESDAY,
                "الأربعاء" to WEDNESDAY,
                "الاربعاء" to WEDNESDAY,
                "الخميس" to THURSDAY,
                "الجمعة" to FRIDAY
            )

            fun fromRaw(raw: String?): WeekDay? {
                val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                arabicAliases[trimmed]?.let { return it }
                return byCanonical[trimmed.uppercase(Locale.US)]
            }

            fun fromCalendarDay(calendarDayOfWeek: Int): WeekDay? = byCalendarDay[calendarDayOfWeek]
        }
    }

    val CANONICAL_ENGLISH_DAYS: List<String> = WeekDay.entries.map { it.canonicalEnglish }
    val ARABIC_WEEKDAYS: List<String> = WeekDay.entries.map { it.arabicDisplay }

    fun toCanonicalEnglishOrNull(raw: String?): String? =
        WeekDay.fromRaw(raw)?.canonicalEnglish

    fun isValidCanonicalEnglish(raw: String?): Boolean =
        raw != null && raw.trim().uppercase(Locale.US) == toCanonicalEnglishOrNull(raw)

    fun toArabicDisplayOrNull(raw: String?): String? =
        WeekDay.fromRaw(raw)?.arabicDisplay

    fun sortCanonicalEnglish(days: Iterable<String>): List<String> =
        days.mapNotNull { toCanonicalEnglishOrNull(it) }
            .distinct()
            .sortedBy { canonical -> WeekDay.fromRaw(canonical)?.ordinal ?: Int.MAX_VALUE }

    fun toCanonicalEnglishList(days: Iterable<String>): List<String> =
        sortCanonicalEnglish(days)

    fun toArabicDisplayList(days: Iterable<String>): List<String> =
        days.mapNotNull { WeekDay.fromRaw(it) }
            .distinct()
            .sortedBy { it.ordinal }
            .map { it.arabicDisplay }

    fun sortGroupDays(days: Iterable<GroupDay>): List<GroupDay> =
        days.sortedBy { WeekDay.fromRaw(it.dayOfWeek)?.ordinal ?: Int.MAX_VALUE }

    fun arabicForCalendarDay(calendarDayOfWeek: Int): String =
        WeekDay.fromCalendarDay(calendarDayOfWeek)?.arabicDisplay ?: ""

    fun canonicalEnglishForCalendarDay(calendarDayOfWeek: Int): String? =
        WeekDay.fromCalendarDay(calendarDayOfWeek)?.canonicalEnglish

    fun matchesCalendarDay(storedDayOfWeek: String?, calendarDayOfWeek: Int): Boolean {
        val target = WeekDay.fromCalendarDay(calendarDayOfWeek) ?: return false
        return WeekDay.fromRaw(storedDayOfWeek) == target
    }
}
