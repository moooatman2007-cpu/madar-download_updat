package com.example.data.repository

import com.example.core.model.NotificationEvent
import com.example.core.model.NotificationEventType
import com.example.core.model.PendingRecitationNotificationDto
import com.example.core.model.ManualNotificationDeliveryStatusDto
import com.example.core.model.ManualNotificationBatchRequestDto
import com.example.core.model.ManualNotificationBatchRequestItemDto

data class ManualNotificationSourceRef(
    val eventType: String,
    val sourceId: String
)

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

    suspend fun requestManualNotificationBatch(
        items: List<ManualNotificationSourceRef>,
        requestKeyPrefix: String
    ): Result<ManualNotificationBatchRequestDto> {
        val uniqueItems = items.distinctBy { "${it.eventType.uppercase()}:${it.sourceId}" }
        var requested = 0
        var idempotent = 0
        var alreadySent = 0
        var failed = 0
        val results = mutableListOf<ManualNotificationBatchRequestItemDto>()

        for (item in uniqueItems) {
            val result = requestManualNotification(
                eventType = item.eventType,
                sourceId = item.sourceId,
                requestKey = "$requestKeyPrefix:${item.eventType}:${item.sourceId}"
            )
            result.fold(
                onSuccess = { value ->
                    when (value) {
                        is ManualNotificationRequestResult.Requested -> {
                            requested++
                            results.add(ManualNotificationBatchRequestItemDto(
                                eventType = item.eventType, sourceId = item.sourceId,
                                eventId = value.eventId, status = value.status
                            ))
                        }
                        is ManualNotificationRequestResult.Idempotent -> {
                            idempotent++
                            results.add(ManualNotificationBatchRequestItemDto(
                                eventType = item.eventType, sourceId = item.sourceId,
                                eventId = value.eventId, status = value.status, idempotent = true
                            ))
                        }
                        is ManualNotificationRequestResult.AlreadySent -> {
                            alreadySent++
                            results.add(ManualNotificationBatchRequestItemDto(
                                eventType = item.eventType, sourceId = item.sourceId,
                                eventId = value.eventId, status = value.status, alreadySent = true
                            ))
                        }
                        is ManualNotificationRequestResult.Failed -> {
                            failed++
                            results.add(ManualNotificationBatchRequestItemDto(
                                eventType = item.eventType, sourceId = item.sourceId,
                                status = "FAILED"
                            ))
                        }
                    }
                },
                onFailure = {
                    failed++
                    results.add(ManualNotificationBatchRequestItemDto(
                        eventType = item.eventType, sourceId = item.sourceId,
                        status = "FAILED"
                    ))
                }
            )
        }

        return Result.success(
            ManualNotificationBatchRequestDto(
                inputCount = items.size,
                totalCount = uniqueItems.size,
                requestedCount = requested,
                idempotentCount = idempotent,
                alreadySentCount = alreadySent,
                failedCount = failed,
                duplicateCount = items.size - uniqueItems.size,
                items = results
            )
        )
    }

    /**
     * Retrieves all pending recitation notification events awaiting teacher approval.
     */
    /**
     * Reads delivery state for the exact source records in a manual-send batch.
     * DELIVERED means WAHA reported DEVICE acknowledgement (ack >= 2).
     */
    suspend fun getManualNotificationDeliveryStatus(
        items: List<ManualNotificationSourceRef>
    ): Result<ManualNotificationDeliveryStatusDto> = Result.failure(
        UnsupportedOperationException("getManualNotificationDeliveryStatus is not implemented")
    )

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
