package com.example

import com.example.core.model.EducationalStages
import com.example.core.model.NotificationEvent
import com.example.core.model.NotificationEventType
import com.example.core.model.NotificationDeliveryStatus
import com.example.core.model.ManualNotificationDeliveryItemDto
import com.example.core.model.ManualNotificationDeliveryStatusDto
import com.example.core.model.NotificationRecipient
import com.example.core.model.Teacher
import com.example.data.repository.ApproveRecitationResult
import com.example.data.repository.ManualNotificationRequestResult
import com.example.data.repository.MockAttendanceRepository
import com.example.data.repository.MockExamRepository
import com.example.data.repository.MockGradeRepository
import com.example.data.repository.MockGroupRepository
import com.example.data.repository.MockHomeworkRepository
import com.example.data.repository.MockRecitationRepository
import com.example.data.repository.MockStudentRepository
import com.example.data.repository.MockTeacherRepository
import com.example.data.repository.NotificationEventCreationResult
import com.example.data.repository.ManualNotificationSourceRef
import com.example.data.repository.NotificationEventRepository
import com.example.data.repository.NotificationWorkerResult
import com.example.ui.reports.NotificationBatchSummary
import com.example.ui.reports.ReportsViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReportsNotificationWorkerRetryTest {

    private val testDispatcher = StandardTestDispatcher()

    private val defaultTeacher = Teacher(
        id = "t_test_1",
        fullName = "المدرس التجريبي",
        phoneNumber = "01000000001",
        subject = "قرآن كريم",
        educationalStage = EducationalStages.PREPARATORY
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class TestNotificationEventRepository(
        var manualRequestResultBuilder: (String, String, String) -> Result<ManualNotificationRequestResult>,
        var workerResultBuilder: suspend () -> NotificationWorkerResult = { NotificationWorkerResult.Success("OK") },
        var deliveryStatusResultBuilder: suspend (List<ManualNotificationSourceRef>) -> Result<ManualNotificationDeliveryStatusDto> = { refs ->
            Result.success(
                ManualNotificationDeliveryStatusDto(
                    totalCount = refs.size,
                    deliveredCount = refs.size,
                    pendingCount = 0,
                    failedCount = 0,
                    items = refs.map { ref ->
                        ManualNotificationDeliveryItemDto(
                            eventType = ref.eventType,
                            sourceId = ref.sourceId,
                            eventId = "ev_${ref.sourceId}",
                            eventStatus = "SENT",
                            providerStatus = "SENT",
                            reconciliationStatus = "CONFIRMED_SENT",
                            providerAck = 2,
                            providerAckName = "DEVICE",
                            deliveryState = "DELIVERED"
                        )
                    }
                )
            )
        }
    ) : NotificationEventRepository {
        val manualRequests = mutableListOf<Triple<String, String, String>>()
        val workerTriggerCount = AtomicInteger(0)

        override suspend fun createNotificationEvent(event: NotificationEvent): NotificationEventCreationResult {
            return NotificationEventCreationResult.Created(event)
        }

        override suspend fun requestManualNotification(
            eventType: String,
            sourceId: String,
            requestKey: String
        ): Result<ManualNotificationRequestResult> {
            manualRequests.add(Triple(eventType, sourceId, requestKey))
            return manualRequestResultBuilder(eventType, sourceId, requestKey)
        }

        override suspend fun triggerNotificationWorker(eventType: String?): NotificationWorkerResult {
            workerTriggerCount.incrementAndGet()
            return workerResultBuilder()
        }

        override suspend fun getManualNotificationDeliveryStatus(
            items: List<ManualNotificationSourceRef>
        ): Result<ManualNotificationDeliveryStatusDto> = deliveryStatusResultBuilder(items)

        override suspend fun getPendingRecitations(): Result<List<com.example.core.model.PendingRecitationNotificationDto>> {
            return Result.success(emptyList())
        }

        override suspend fun approveRecitation(recitationId: String): Result<ApproveRecitationResult> {
            return Result.success(ApproveRecitationResult.Success("event_mock", recitationId))
        }
    }

    private fun createViewModel(repo: NotificationEventRepository): ReportsViewModel {
        return ReportsViewModel(
            studentRepository = MockStudentRepository(),
            gradeRepository = MockGradeRepository(),
            attendanceRepository = MockAttendanceRepository(),
            recitationRepository = MockRecitationRepository(),
            examRepository = MockExamRepository(),
            homeworkRepository = MockHomeworkRepository(),
            groupRepository = MockGroupRepository(),
            teacherRepository = MockTeacherRepository(defaultTeacher),
            notificationEventRepository = repo
        )
    }

    @Test
    fun testWorkerIsTriggeredWhenManualRequestIsIdempotentRetryable() = runTest {
        val testRepo = TestNotificationEventRepository(
            manualRequestResultBuilder = { _, sourceId, _ ->
                Result.success(
                    ManualNotificationRequestResult.Idempotent(
                        eventId = "ev_$sourceId",
                        status = "PENDING",
                        manualRetry = false
                    )
                )
            }
        )

        val vm = createViewModel(testRepo)
        testDispatcher.scheduler.advanceUntilIdle()

        val recipients = listOf(
            NotificationRecipient(
                studentId = "std_1",
                studentName = "طالب غائب",
                parentPhone = "01012345678",
                sourceId = "att_1",
                notificationType = NotificationEventType.ABSENCE,
                previewDetails = "غائب في تاريخ اليوم"
            )
        )

        var completedSummary: NotificationBatchSummary? = null
        vm.sendBatchNotifications(recipients) { summary ->
            completedSummary = summary
        }
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, testRepo.manualRequests.size)
        assertEquals(1, testRepo.workerTriggerCount.get())

        assertNotNull(completedSummary)
        assertEquals(0, completedSummary?.createdCount)
        assertEquals(1, completedSummary?.alreadyExistsCount)
        assertEquals(0, completedSummary?.failedCount)
        assertEquals(0, completedSummary?.skippedCount)
    }

    @Test
    fun testWorkerIsTriggeredWhenNewManualRequestIsRegistered() = runTest {
        val testRepo = TestNotificationEventRepository(
            manualRequestResultBuilder = { _, sourceId, _ ->
                Result.success(
                    ManualNotificationRequestResult.Requested(
                        eventId = "ev_$sourceId",
                        status = "PENDING"
                    )
                )
            }
        )

        val vm = createViewModel(testRepo)
        testDispatcher.scheduler.advanceUntilIdle()

        val recipients = listOf(
            NotificationRecipient(
                studentId = "std_2",
                studentName = "طالب جديد",
                parentPhone = "01098765432",
                sourceId = "att_2",
                notificationType = NotificationEventType.ABSENCE,
                previewDetails = "غائب اليوم"
            )
        )

        var completedSummary: NotificationBatchSummary? = null
        vm.sendBatchNotifications(recipients) { summary ->
            completedSummary = summary
        }
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, testRepo.manualRequests.size)
        assertEquals(1, testRepo.workerTriggerCount.get())

        assertNotNull(completedSummary)
        assertEquals(1, completedSummary?.createdCount)
        assertEquals(0, completedSummary?.alreadyExistsCount)
    }

    @Test
    fun testWorkerNotTriggeredWhenNoEligibleEvents() = runTest {
        val testRepo = TestNotificationEventRepository(
            manualRequestResultBuilder = { _, sourceId, _ ->
                Result.success(ManualNotificationRequestResult.Requested("ev_$sourceId", "PENDING"))
            }
        )

        val vm = createViewModel(testRepo)
        testDispatcher.scheduler.advanceUntilIdle()

        // All recipients have blank phone numbers (skipped)
        val recipients = listOf(
            NotificationRecipient(
                studentId = "std_3",
                studentName = "طالب بدون هاتف",
                parentPhone = "",
                sourceId = "att_3",
                notificationType = NotificationEventType.ABSENCE,
                previewDetails = "غائب بدون هاتف"
            )
        )

        var completedSummary: NotificationBatchSummary? = null
        vm.sendBatchNotifications(recipients) { summary ->
            completedSummary = summary
        }
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(0, testRepo.manualRequests.size)
        assertEquals(0, testRepo.workerTriggerCount.get())
        assertNotNull(completedSummary)
        assertEquals(1, completedSummary?.skippedCount)
        assertEquals(0, completedSummary?.createdCount)
    }

    @Test
    fun testBatchDoesNotMarkAllRecipientsDeliveredWhenOnlyOneDeviceAckExists() = runTest {
        val testRepo = TestNotificationEventRepository(
            manualRequestResultBuilder = { _, sourceId, _ ->
                Result.success(ManualNotificationRequestResult.Requested("ev_$sourceId", "PENDING"))
            },
            workerResultBuilder = {
                // The old implementation treated one successful message as success for
                // every recipient of this event type. This aggregate must not do that.
                NotificationWorkerResult.Success(
                    message = "Worker sent one item",
                    claimedCount = 100,
                    successCount = 1,
                    failedCount = 0
                )
            },
            deliveryStatusResultBuilder = { refs ->
                assertEquals(100, refs.size)
                val items = refs.mapIndexed { index, ref ->
                    if (index == 0) {
                        ManualNotificationDeliveryItemDto(
                            eventType = ref.eventType,
                            sourceId = ref.sourceId,
                            eventId = "ev_\${ref.sourceId}",
                            eventStatus = "SENT",
                            providerStatus = "SENT",
                            reconciliationStatus = "CONFIRMED_SENT",
                            providerAck = 2,
                            providerAckName = "DEVICE",
                            deliveryState = "DELIVERED"
                        )
                    } else {
                        ManualNotificationDeliveryItemDto(
                            eventType = ref.eventType,
                            sourceId = ref.sourceId,
                            eventId = "ev_\${ref.sourceId}",
                            eventStatus = "PENDING",
                            providerStatus = null,
                            deliveryState = "PENDING"
                        )
                    }
                }
                Result.success(
                    ManualNotificationDeliveryStatusDto(
                        totalCount = 100,
                        deliveredCount = 1,
                        pendingCount = 99,
                        failedCount = 0,
                        items = items
                    )
                )
            }
        )
        val vm = createViewModel(testRepo)
        testDispatcher.scheduler.advanceUntilIdle()

        val recipients = (1..100).map { index ->
            NotificationRecipient(
                studentId = "std_$index",
                studentName = "طالب $index",
                parentPhone = "0101234" + index.toString().padStart(4, '0'),
                sourceId = "attendance_$index",
                notificationType = NotificationEventType.ABSENCE
            )
        }

        var completedSummary: NotificationBatchSummary? = null
        vm.sendBatchNotifications(recipients) { completedSummary = it }
        testDispatcher.scheduler.advanceUntilIdle()

        val summary = completedSummary
        assertNotNull(summary)
        assertEquals(100, summary?.totalCount)
        assertEquals(1, summary?.deliveredCount)
        assertEquals(99, summary?.pendingDeliveryCount)
        assertEquals(NotificationDeliveryStatus.QUEUED, summary?.deliveryStatus)
        assertTrue(summary?.message?.contains("1 من 100") == true)
        assertEquals(100, testRepo.manualRequests.size)
        assertEquals(setOf("attendance_1"), vm.uiState.value.alreadySentSourceIds)
    }

    @Test
    fun testDuplicateRecipientInSameBatchIsRegisteredOnlyOnce() = runTest {
        val testRepo = TestNotificationEventRepository(
            manualRequestResultBuilder = { _, sourceId, _ ->
                Result.success(ManualNotificationRequestResult.Requested("ev_$sourceId", "PENDING"))
            },
            deliveryStatusResultBuilder = { refs ->
                assertEquals(1, refs.size)
                Result.success(
                    ManualNotificationDeliveryStatusDto(
                        totalCount = 1,
                        deliveredCount = 0,
                        pendingCount = 1,
                        failedCount = 0,
                        items = listOf(
                            ManualNotificationDeliveryItemDto(
                                eventType = "ABSENCE",
                                sourceId = "same-attendance",
                                eventStatus = "PENDING",
                                deliveryState = "PENDING"
                            )
                        )
                    )
                )
            }
        )
        val vm = createViewModel(testRepo)
        testDispatcher.scheduler.advanceUntilIdle()
        val recipient = NotificationRecipient(
            studentId = "std_1",
            studentName = "طالب واحد",
            parentPhone = "01012345678",
            sourceId = "same-attendance",
            notificationType = NotificationEventType.ABSENCE
        )

        var completedSummary: NotificationBatchSummary? = null
        vm.sendBatchNotifications(listOf(recipient, recipient)) { completedSummary = it }
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, testRepo.manualRequests.size)
        assertEquals(1, completedSummary?.skippedCount)
        assertEquals(0, completedSummary?.deliveredCount)
        assertEquals(NotificationDeliveryStatus.QUEUED, completedSummary?.deliveryStatus)
    }

    @Test
    fun testConcurrencyGuardRejectsConcurrentCallsWhileInFlight() = runTest {
        val workerStarted = CompletableDeferred<Unit>()
        val proceedWorker = CompletableDeferred<Unit>()

        val testRepo = TestNotificationEventRepository(
            manualRequestResultBuilder = { _, sourceId, _ ->
                Result.success(ManualNotificationRequestResult.Requested("ev_$sourceId", "PENDING"))
            },
            workerResultBuilder = {
                workerStarted.complete(Unit)
                proceedWorker.await()
                NotificationWorkerResult.Success("Done")
            }
        )

        val vm = createViewModel(testRepo)
        testDispatcher.scheduler.advanceUntilIdle()

        val recipient = NotificationRecipient(
            studentId = "std_4",
            studentName = "طالب اختبار تزامن",
            parentPhone = "01055556666",
            sourceId = "att_4",
            notificationType = NotificationEventType.ABSENCE,
            previewDetails = "غياب"
        )

        vm.sendBatchNotifications(listOf(recipient))
        testDispatcher.scheduler.runCurrent()

        assertTrue(workerStarted.isCompleted)

        vm.sendBatchNotifications(listOf(recipient))
        testDispatcher.scheduler.runCurrent()

        proceedWorker.complete(Unit)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, testRepo.manualRequests.size)
        assertEquals(1, testRepo.workerTriggerCount.get())
    }
}
