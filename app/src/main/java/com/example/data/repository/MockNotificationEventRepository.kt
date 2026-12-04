package com.example.data.repository

import com.example.core.model.NotificationEvent

typealias NotificationEventRepositoryMock = MockNotificationEventRepository

data class RecordedManualNotificationCall(
    val eventType: String,
    val sourceId: String,
    val requestKey: String
)

class MockNotificationEventRepository : NotificationEventRepository {
    private val createdEvents = mutableListOf<NotificationEvent>()
    private val manualRequests = mutableListOf<RecordedManualNotificationCall>()
    private val pendingRecitations = mutableListOf<com.example.core.model.PendingRecitationNotificationDto>()
    var getPendingFailure: Throwable? = null
    var approveResultBuilder: ((String) -> Result<ApproveRecitationResult>)? = null
    var manualRequestResultBuilder: ((String, String, String) -> Result<ManualNotificationRequestResult>)? = null
    var workerResultBuilder: ((String?) -> NotificationWorkerResult)? = null

    override suspend fun createNotificationEvent(event: NotificationEvent): NotificationEventCreationResult {
        createdEvents.add(event)
        return NotificationEventCreationResult.Created(event)
    }

    override suspend fun requestManualNotification(
        eventType: String,
        sourceId: String,
        requestKey: String
    ): Result<ManualNotificationRequestResult> {
        manualRequests.add(RecordedManualNotificationCall(eventType, sourceId, requestKey))
        val custom = manualRequestResultBuilder?.invoke(eventType, sourceId, requestKey)
        if (custom != null) return custom
        return Result.success(
            ManualNotificationRequestResult.Requested(
                eventId = "event_mock_$sourceId",
                status = "PENDING",
                manualRetry = false
            )
        )
    }

    override suspend fun getPendingRecitations(): Result<List<com.example.core.model.PendingRecitationNotificationDto>> {
        val failure = getPendingFailure
        if (failure != null) {
            return Result.failure(failure)
        }
        return Result.success(pendingRecitations.toList())
    }

    override suspend fun triggerNotificationWorker(eventType: String?): NotificationWorkerResult {
        workerResultBuilder?.let { return it(eventType) }
        return NotificationWorkerResult.Success(
            message = "تم إرسال الرسالة بنجاح (تجريبي)",
            claimedCount = 1,
            successCount = 1,
            failedCount = 0
        )
    }

    override suspend fun approveRecitation(recitationId: String): Result<ApproveRecitationResult> {
        val custom = approveResultBuilder?.invoke(recitationId)
        if (custom != null) {
            if (custom.isSuccess) {
                pendingRecitations.removeAll { it.recitationId == recitationId }
            }
            return custom
        }
        pendingRecitations.removeAll { it.recitationId == recitationId }
        return Result.success(ApproveRecitationResult.Success("event_mock", recitationId))
    }

    fun setPendingRecitations(items: List<com.example.core.model.PendingRecitationNotificationDto>) {
        pendingRecitations.clear()
        pendingRecitations.addAll(items)
    }

    fun addPendingRecitation(item: com.example.core.model.PendingRecitationNotificationDto) {
        pendingRecitations.add(item)
    }

    fun getCreatedEvents(): List<NotificationEvent> = createdEvents.toList()
    fun getManualRequests(): List<RecordedManualNotificationCall> = manualRequests.toList()

    fun clear() {
        createdEvents.clear()
        manualRequests.clear()
        pendingRecitations.clear()
        getPendingFailure = null
        approveResultBuilder = null
        manualRequestResultBuilder = null
        workerResultBuilder = null
    }
}
