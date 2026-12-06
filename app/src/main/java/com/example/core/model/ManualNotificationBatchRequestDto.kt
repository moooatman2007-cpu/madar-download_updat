package com.example.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ManualNotificationBatchRequestDto(
    @SerialName("input_count") val inputCount: Int = 0,
    @SerialName("total_count") val totalCount: Int = 0,
    @SerialName("requested_count") val requestedCount: Int = 0,
    @SerialName("idempotent_count") val idempotentCount: Int = 0,
    @SerialName("already_sent_count") val alreadySentCount: Int = 0,
    @SerialName("failed_count") val failedCount: Int = 0,
    @SerialName("duplicate_count") val duplicateCount: Int = 0,
    @SerialName("items") val items: List<ManualNotificationBatchRequestItemDto> = emptyList()
)

@Serializable
data class ManualNotificationBatchRequestItemDto(
    @SerialName("event_type") val eventType: String = "",
    @SerialName("source_id") val sourceId: String = "",
    @SerialName("event_id") val eventId: String? = null,
    @SerialName("status") val status: String? = null,
    @SerialName("already_sent") val alreadySent: Boolean = false,
    @SerialName("idempotent") val idempotent: Boolean = false
)
