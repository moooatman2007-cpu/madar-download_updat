package com.example.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class LessonSession(
    val id: String,
    @SerialName("teacher_id") val teacherId: String,
    @SerialName("group_id") val groupId: String,
    @SerialName("session_date") val sessionDate: String,
    @SerialName("start_time") val startTime: String,
    @SerialName("end_time") val endTime: String,
    @SerialName("session_type") val sessionType: String = TYPE_REGULAR,
    val status: String = STATUS_SCHEDULED,
    @SerialName("source_session_id") val sourceSessionId: String? = null,
    val notes: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
) {
    companion object {
        const val TYPE_REGULAR = "REGULAR"
        const val TYPE_MAKEUP = "MAKEUP"
        const val STATUS_SCHEDULED = "SCHEDULED"
        const val STATUS_COMPLETED = "COMPLETED"
        const val STATUS_CANCELLED = "CANCELLED"
        const val STATUS_POSTPONED = "POSTPONED"
    }
}
