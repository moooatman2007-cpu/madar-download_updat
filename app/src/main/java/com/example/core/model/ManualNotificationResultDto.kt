package com.example.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ManualNotificationResultDto(
    @SerialName("ok") val ok: Boolean = false,
    @SerialName("already_sent") val alreadySent: Boolean = false,
    @SerialName("idempotent") val idempotent: Boolean = false,
    @SerialName("status") val status: String? = null,
    @SerialName("event_id") val eventId: String? = null,
    @SerialName("manual_retry") val manualRetry: Boolean = false,
    @SerialName("error") val error: String? = null,
    @SerialName("message") val message: String? = null
) {
    val normalizedEventId: String?
        get() = eventId?.trim()?.takeIf { it.isNotBlank() }

    val hasValidEventId: Boolean
        get() = normalizedEventId != null
}
