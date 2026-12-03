package com.example.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SupabaseGroupDayDto(
    @SerialName("teacher_id") val teacherId: String,
    @SerialName("group_id") val groupId: String,
    @SerialName("day_of_week") val dayOfWeek: String
)

fun GroupDay.toSupabaseDto(): SupabaseGroupDayDto {
    val canonicalDay = GroupDayMapper.toCanonicalEnglishOrNull(dayOfWeek)
        ?: throw IllegalArgumentException("Invalid day_of_week for Supabase group_days: '$dayOfWeek'")
    return SupabaseGroupDayDto(
        teacherId = teacherId,
        groupId = groupId,
        dayOfWeek = canonicalDay
    )
}

fun SupabaseGroupDayDto.toDomain(): GroupDay = GroupDay(
    teacherId = teacherId,
    groupId = groupId,
    dayOfWeek = GroupDayMapper.toCanonicalEnglishOrNull(dayOfWeek) ?: dayOfWeek.trim()
)
