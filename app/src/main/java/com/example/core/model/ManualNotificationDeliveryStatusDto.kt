package com.example.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ManualNotificationDeliveryStatusDto(
    @SerialName("total_count") val totalCount: Int = 0,
    @SerialName("delivered_count") val deliveredCount: Int = 0,
    @SerialName("pending_count") val pendingCount: Int = 0,
    @SerialName("failed_count") val failedCount: Int = 0,
    @SerialName("items") val items: List<ManualNotificationDeliveryItemDto> = emptyList()
)

@Serializable
data class ManualNotificationDeliveryItemDto(
    @SerialName("event_type") val eventType: String = "",
    @SerialName("source_id") val sourceId: String = "",
    @SerialName("event_id") val eventId: String? = null,
    @SerialName("event_status") val eventStatus: String? = null,
    @SerialName("provider_status") val providerStatus: String? = null,
    @SerialName("reconciliation_status") val reconciliationStatus: String? = null,
    @SerialName("provider_ack") val providerAck: Int? = null,
    @SerialName("provider_ack_name") val providerAckName: String? = null,
    @SerialName("delivered_at") val deliveredAt: String? = null,
    @SerialName("read_at") val readAt: String? = null,
    @SerialName("delivery_state") val deliveryState: String = "UNKNOWN",
    @SerialName("manual_authorized") val manualAuthorized: Boolean? = null
)
