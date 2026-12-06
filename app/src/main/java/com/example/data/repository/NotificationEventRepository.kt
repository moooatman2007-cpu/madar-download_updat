package com.example.data.repository

import com.example.core.model.NotificationEvent
import com.example.core.model.NotificationEventType
import com.example.core.model.PendingRecitationNotificationDto

/**
 * Result abstraction for Notification Event creation operations.
 */
sealed interface NotificationEventCreationResult {
    /**
     * Successfully created and queued as PENDING in Supabase.
     */
    data class Created(val event: NotificationEvent) : NotificationEventCreationResult

    /**
     * The event already exists for this source and teacher (caught by DB Unique Index).
     * Non-fatal; callers should not retry or crash.
     */
    data class AlreadyExists(
        val sourceId: String,
        val eventType: NotificationEventType
    ) : NotificationEventCreationResult

    /**
     * Network, authorization, or unexpected failure.
     */
    data class Failed(
        val error: Throwable,
        val message: String
    ) : NotificationEventCreationResult
}

/**
 * Result abstraction for manual WhatsApp notification requests via Supabase RPC
 * `request_manual_whatsapp_notification`.
 */
sealed interface ManualNotificationRequestResult {
    data class Requested(
        val eventId: String,
        val status: String?,
        val manualRetry: Boolean = false
    ) : ManualNotificationRequestResult

    data class AlreadySent(
        val eventId: String,
        val status: String?
    ) : ManualNotificationRequestResult

    data class Idempotent(
        val eventId: String,
        val status: String?,
        val manualRetry: Boolean = false
    ) : ManualNotificationRequestResult

    data class Failed(
        val error: Throwable,
        val message: String,
        val status: String? = null
    ) : ManualNotificationRequestResult
}

/**
 * Result abstraction for triggering the Supabase notification worker.
 */
sealed interface NotificationWorkerResult {
    data class Success(
        val message: String,
        val detailsJson: String? = null,
        val claimedCount: Int = 1,
        val successCount: Int = 1,
        val failedCount: Int = 0
    ) : NotificationWorkerResult

    data class NoEligibleEvents(
        val message: String = "لم يعثر العامل على حدث مؤهل للمعالجة",
        val detailsJson: String? = null
    ) : NotificationWorkerResult

    data class Skipped(val reason: String) : NotificationWorkerResult
    data class Error(val error: Throwable, val message: String) : NotificationWorkerResult
}

/**
 * One student notification in an atomic teacher-initiated batch.
 */
data class ManualNotificationBatchRequest(
    val eventType: String,
    val sourceId: String,
    val requestKey: String
)

data class ManualNotificationBatchItemResult(
    val eventType: String,
    val sourceId: String,
    val eventId: String,
    val status: String?,
    val alreadySent: Boolean,
    val idempotent: Boolean
)

data class ManualNotificationBatchRequestResult(
    val inputCount: Int,
    val totalCount: Int,
    val requestedCount: Int,
    val idempotentCount: Int,
    val alreadySentCount: Int,
    val duplicateCount: Int,
    val items: List<ManualNotificationBatchItemResult>
)

data class ManualNotificationDeliveryStatusQueryItem(
    val eventType: String,
    val eventId: String
)

data class ManualNotificationDeliveryStatusItem(
    val eventType: String,
    val eventId: String,
    val status: String,
    val eventStatus: String? = null,
    val providerStatus: String? = null,
    val providerAck: Int? = null,
    val providerAckName: String? = null,
    val providerMessageId: String? = null,
    val deviceDeliveredAt: String? = null,
    val recipientReadAt: String? = null,
    val lastError: String? = null
)

data class ManualNotificationDeliveryStatus(
    val inputCount: Int,
    val totalCount: Int,
    val deliveredCount: Int,
    val readCount: Int,
    val serverSentCount: Int,
    val failedCount: Int,
    val pendingCount: Int,
    val missingCount: Int,
    val allDeviceDelivered: Boolean,
    val items: List<ManualNotificationDeliveryStatusItem>
)

/**
 * Contract for inserting notification events, requesting manual WhatsApp delivery via RPC,
 * and triggering processing.
 */
interface NotificationEventRepository {
    /**
     * Creates a single notification event as PENDING for the authenticated teacher.
     */
    suspend fun createNotificationEvent(event: NotificationEvent): NotificationEventCreationResult

    /**
     * Requests manual WhatsApp notification via Supabase RPC `request_manual_whatsapp_notification`.
     */
    suspend fun requestManualNotification(
        eventType: String,
        sourceId: String,
        requestKey: String
    ): Result<ManualNotificationRequestResult> = Result.failure(
        UnsupportedOperationException("requestManualNotification is not implemented")
    )

    /**
     * Registers a teacher-selected notification batch in one database transaction.
     * Production implementations must use request_manual_whatsapp_notification_batch_v1.
     */
    suspend fun requestManualNotificationBatch(
        items: List<ManualNotificationBatchRequest>
    ): Result<ManualNotificationBatchRequestResult> {
        if (items.isEmpty()) return Result.failure(IllegalArgumentException("لا توجد إشعارات صالحة"))
        val results = mutableListOf<ManualNotificationBatchItemResult>()
        var requested = 0
        var idempotent = 0
        var alreadySent = 0
        val unique = items.distinctBy { it.eventType.uppercase() to it.sourceId }
        for (item in unique) {
            val result = requestManualNotification(item.eventType, item.sourceId, item.requestKey)
                .getOrElse { return Result.failure(it) }
            when (result) {
                is ManualNotificationRequestResult.Requested -> {
                    requested++
                    results += ManualNotificationBatchItemResult(item.eventType, item.sourceId, result.eventId, result.status, false, false)
                }
                is ManualNotificationRequestResult.Idempotent -> {
                    idempotent++
                    results += ManualNotificationBatchItemResult(item.eventType, item.sourceId, result.eventId, result.status, false, true)
                }
                is ManualNotificationRequestResult.AlreadySent -> {
                    alreadySent++
                    results += ManualNotificationBatchItemResult(item.eventType, item.sourceId, result.eventId, result.status, true, false)
                }
                is ManualNotificationRequestResult.Failed -> return Result.failure(result.error)
            }
        }
        return Result.success(
            ManualNotificationBatchRequestResult(
                inputCount = items.size,
                totalCount = results.size,
                requestedCount = requested,
                idempotentCount = idempotent,
                alreadySentCount = alreadySent,
                duplicateCount = items.size - unique.size,
                items = results
            )
        )
    }

    /**
     * Reads the per-recipient status from the authoritative database ledger.
     * SENT by WAHA is not treated as device delivery; allDeviceDelivered requires ACK >= DEVICE.
     */
    suspend fun getManualNotificationDeliveryStatus(
        items: List<ManualNotificationDeliveryStatusQueryItem>
    ): Result<ManualNotificationDeliveryStatus> = Result.failure(
        UnsupportedOperationException("Manual delivery status is not implemented")
    )

    /**
     * Retrieves all pending recitation notification events awaiting teacher approval.
     */
    suspend fun getPendingRecitations(): Result<List<PendingRecitationNotificationDto>>

    /**
     * Approves a recitation notification event for sending.
     */
    suspend fun approveRecitation(recitationId: String): Result<ApproveRecitationResult>

    /**
     * Dispatches an asynchronous cycle of the notification worker Edge Function.
     * Optionally filters execution to a specific event type (e.g. "ABSENCE").
     * Safe no-op in test/mock environments or when configured with placeholder endpoints.
     */
    suspend fun triggerNotificationWorker(eventType: String? = null): NotificationWorkerResult =
        NotificationWorkerResult.Skipped("Default implementation")
}

sealed interface ApproveRecitationResult {
    data class Success(val eventId: String, val recitationId: String) : ApproveRecitationResult
    data class AlreadyApproved(val eventId: String, val recitationId: String) : ApproveRecitationResult
}
