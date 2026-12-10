package com.example

import com.example.core.model.EducationalStages
import com.example.core.model.ManualNotificationResultDto
import com.example.core.model.MonthlyReport
import com.example.core.model.NotificationDeliveryStatus
import com.example.core.model.NotificationEvent
import com.example.core.model.NotificationEventType
import com.example.core.model.NotificationRecipient
import com.example.core.model.PendingRecitationNotificationDto
import com.example.core.model.Student
import com.example.core.model.Teacher
import com.example.data.repository.ApproveRecitationResult
import com.example.data.repository.ManualNotificationRequestResult
import com.example.data.repository.ManualNotificationDeliveryStatus
import com.example.data.repository.ManualNotificationDeliveryStatusItem
import com.example.data.repository.ManualNotificationDeliveryStatusQueryItem
import com.example.data.repository.ManualNotificationBatchRequest
import com.example.data.repository.ManualNotificationBatchItemResult
import com.example.data.repository.ManualNotificationBatchRequestResult
import com.example.data.repository.MockAttendanceRepository
import com.example.data.repository.MockExamRepository
import com.example.data.repository.MockGradeRepository
import com.example.data.repository.MockGroupRepository
import com.example.data.repository.MockHomeworkRepository
import com.example.data.repository.MockRecitationRepository
import com.example.data.repository.MockStudentRepository
import com.example.data.repository.MockTeacherRepository
import com.example.data.repository.NotificationEventCreationResult
import com.example.data.repository.NotificationEventRepository
import com.example.data.repository.NotificationWorkerResult
import com.example.data.repository.SupabaseNotificationEventRepository
import com.example.data.repository.buildNotificationWorkerRequest
import com.example.data.repository.decodeManualNotificationRpcResult
import com.example.data.repository.mapManualNotificationDto
import com.example.data.repository.parseNotificationWorkerResponse
import com.example.ui.reports.NotificationBatchSummary
import com.example.ui.reports.ReportsViewModel
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.serializer.KotlinXSerializer
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ManualWhatsAppNotificationFlowTest {

    private val testDispatcher = StandardTestDispatcher()

    private val teacher = Teacher(
        id = "teacher-uuid-001",
        fullName = "أ. محمود",
        phoneNumber = "01000000001",
        subject = "القرآن الكريم",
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

    private data class ManualRpcCall(
        val eventType: String,
        val sourceId: String,
        val requestKey: String
    )

    private class FakeManualNotificationRepository(
        var rpcHandler: (ManualRpcCall) -> Result<ManualNotificationRequestResult> = { call ->
            Result.success(
                ManualNotificationRequestResult.Requested(
                    eventId = "evt-${call.sourceId}",
                    status = "PENDING",
                    manualRetry = false
                )
            )
        },
        var workerHandler: (String?) -> NotificationWorkerResult = {
            NotificationWorkerResult.Success(
                message = "تم تشغيل العامل",
                claimedCount = 1,
                successCount = 1,
                failedCount = 0
            )
        },
        var deliveryStatusHandler: suspend (
            List<ManualNotificationDeliveryStatusQueryItem>
        ) -> Result<ManualNotificationDeliveryStatus> = {
            Result.failure(UnsupportedOperationException("Delivery status not configured in this test"))
        }
    ) : NotificationEventRepository {
        val createdPendingEvents = mutableListOf<NotificationEvent>()
        val manualRpcCalls = mutableListOf<ManualRpcCall>()
        val batchCalls = mutableListOf<List<ManualNotificationBatchRequest>>()
        val workerTriggers = mutableListOf<String?>()

        override suspend fun createNotificationEvent(event: NotificationEvent): NotificationEventCreationResult {
            createdPendingEvents += event
            return NotificationEventCreationResult.Created(event)
        }

        override suspend fun requestManualNotification(
            eventType: String,
            sourceId: String,
            requestKey: String
        ): Result<ManualNotificationRequestResult> {
            val call = ManualRpcCall(eventType, sourceId, requestKey)
            manualRpcCalls += call
            return rpcHandler(call)
        }

        override suspend fun requestManualNotificationBatch(
            items: List<ManualNotificationBatchRequest>
        ): Result<ManualNotificationBatchRequestResult> {
            batchCalls += items.toList()
            if (items.isEmpty() || items.size > 500) {
                return Result.failure(IllegalArgumentException("Invalid atomic batch size"))
            }
            val unique = items.distinctBy { it.eventType.uppercase() to it.sourceId }
            if (unique.size != items.size) {
                return Result.failure(IllegalArgumentException("Duplicate event in atomic batch"))
            }

            val stagedCalls = mutableListOf<ManualRpcCall>()
            val stagedItems = mutableListOf<ManualNotificationBatchItemResult>()
            var requested = 0
            var idempotent = 0
            var alreadySent = 0

            for (item in unique) {
                val call = ManualRpcCall(item.eventType, item.sourceId, item.requestKey)
                val result = rpcHandler(call).getOrElse { return Result.failure(it) }
                when (result) {
                    is ManualNotificationRequestResult.Requested -> {
                        requested++
                        stagedItems += ManualNotificationBatchItemResult(item.eventType, item.sourceId, result.eventId, result.status, false, false)
                    }
                    is ManualNotificationRequestResult.Idempotent -> {
                        idempotent++
                        stagedItems += ManualNotificationBatchItemResult(item.eventType, item.sourceId, result.eventId, result.status, false, true)
                    }
                    is ManualNotificationRequestResult.AlreadySent -> {
                        alreadySent++
                        stagedItems += ManualNotificationBatchItemResult(item.eventType, item.sourceId, result.eventId, result.status, true, false)
                    }
                    is ManualNotificationRequestResult.Failed -> return Result.failure(result.error)
                }
                stagedCalls += call
            }

            // Commit fake writes only after every item passes, mirroring the database transaction.
            manualRpcCalls += stagedCalls
            return Result.success(
                ManualNotificationBatchRequestResult(
                    inputCount = items.size,
                    totalCount = stagedItems.size,
                    requestedCount = requested,
                    idempotentCount = idempotent,
                    alreadySentCount = alreadySent,
                    duplicateCount = items.size - stagedItems.size,
                    items = stagedItems
                )
            )
        }

        override suspend fun triggerNotificationWorker(eventType: String?): NotificationWorkerResult {
            workerTriggers += eventType
            return workerHandler(eventType)
        }

        override suspend fun getManualNotificationDeliveryStatus(
            items: List<ManualNotificationDeliveryStatusQueryItem>
        ): Result<ManualNotificationDeliveryStatus> = deliveryStatusHandler(items)

        override suspend fun getPendingRecitations(): Result<List<PendingRecitationNotificationDto>> =
            Result.success(emptyList())

        override suspend fun approveRecitation(recitationId: String): Result<ApproveRecitationResult> =
            Result.success(ApproveRecitationResult.Success("evt-rec", recitationId))
    }

    private fun buildViewModel(repo: NotificationEventRepository): ReportsViewModel {
        return ReportsViewModel(
            studentRepository = MockStudentRepository(),
            gradeRepository = MockGradeRepository(),
            attendanceRepository = MockAttendanceRepository(),
            recitationRepository = MockRecitationRepository(),
            examRepository = MockExamRepository(),
            homeworkRepository = MockHomeworkRepository(),
            groupRepository = MockGroupRepository(),
            teacherRepository = MockTeacherRepository(teacher),
            notificationEventRepository = repo
        )
    }

    @Test
    fun `batch of 100 never reports success when only one device ACK is confirmed`() = runTest {
        val recipients = (1..100).map { index ->
            NotificationRecipient(
                studentId = "student-$index",
                studentName = "طالب $index",
                parentPhone = "20100000" + index.toString().padStart(4, '0'),
                sourceId = "attendance-$index",
                notificationType = NotificationEventType.ABSENCE,
                previewDetails = "غياب"
            )
        }
        val statusCalls = AtomicInteger(0)
        val repo = FakeManualNotificationRepository(
            deliveryStatusHandler = { items ->
                assertEquals(100, items.size)
                if (statusCalls.getAndIncrement() == 0) {
                    Result.success(
                        ManualNotificationDeliveryStatus(
                            inputCount = 100,
                            totalCount = 100,
                            deliveredCount = 1,
                            readCount = 0,
                            serverSentCount = 0,
                            failedCount = 0,
                            pendingCount = 99,
                            missingCount = 0,
                            allDeviceDelivered = false,
                            items = items.mapIndexed { index, item ->
                                ManualNotificationDeliveryStatusItem(
                                    eventType = item.eventType,
                                    eventId = item.eventId,
                                    status = if (index == 0) "DEVICE_DELIVERED" else "PENDING",
                                    providerStatus = if (index == 0) "SENT" else "NOT_STARTED",
                                    providerAck = if (index == 0) 2 else 0
                                )
                            }
                        )
                    )
                } else {
                    Result.failure(UnsupportedOperationException("Stop monitor after assertion"))
                }
            }
        )

        val vm = buildViewModel(repo)
        testDispatcher.scheduler.advanceUntilIdle()

        var summary: NotificationBatchSummary? = null
        vm.sendBatchNotifications(recipients) { summary = it }
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, repo.batchCalls.size)
        assertEquals(100, repo.batchCalls.single().size)
        assertEquals(1, repo.workerTriggers.size)
        assertEquals(100, summary?.totalCount)
        assertEquals(1, summary?.deviceDeliveredCount)
        assertEquals(99, summary?.pendingDeliveryCount)
        assertEquals(NotificationDeliveryStatus.QUEUED, summary?.deliveryStatus)
        assertTrue(summary?.deliveryStatus != NotificationDeliveryStatus.SENT)
    }

    @Test
    fun `1_existing_pending_absence_without_manual_fields_is_requested_via_rpc_and_claimed_by_worker`() = runTest {
        val repo = FakeManualNotificationRepository(
            rpcHandler = { call ->
                // Simulates existing PENDING row getting stamped with manual_send_requested_* by RPC
                Result.success(
                    ManualNotificationRequestResult.Requested(
                        eventId = "absence-event-uuid-1",
                        status = "PENDING",
                        manualRetry = false
                    )
                )
            },
            workerHandler = {
                parseNotificationWorkerResponse(
                    """
                    {
                      "ok": true,
                      "summary": {
                        "ABSENCE": {
                          "claimedCount": 1,
                          "successCount": 1,
                          "failedCount": 0,
                          "processed": [{"id": "absence-event-uuid-1", "outcome": {"success": true}}]
                        }
                      }
                    }
                    """.trimIndent()
                )
            }
        )
        val vm = buildViewModel(repo)
        testDispatcher.scheduler.advanceUntilIdle()

        var summary: NotificationBatchSummary? = null
        vm.sendBatchNotifications(
            listOf(
                NotificationRecipient(
                    studentId = "std-1",
                    studentName = "أحمد",
                    parentPhone = "01012345678",
                    sourceId = "attendance-uuid-101",
                    notificationType = NotificationEventType.ABSENCE
                )
            )
        ) { summary = it }
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue("Old createNotificationEvent path must NOT be called", repo.createdPendingEvents.isEmpty())
        assertEquals(1, repo.manualRpcCalls.size)
        assertEquals("ABSENCE", repo.manualRpcCalls[0].eventType)
        assertEquals("attendance-uuid-101", repo.manualRpcCalls[0].sourceId)
        assertEquals(listOf<String?>(null), repo.workerTriggers)
        assertEquals(NotificationDeliveryStatus.QUEUED, summary?.deliveryStatus)
        assertEquals(1, summary?.workerClaimedCount)
        assertEquals(1, summary?.workerSuccessCount)
    }

    @Test
    fun `2_rpc_mapping_reads_all_expected_fields_including_manual_retry`() {
        val dtoRequested = ManualNotificationResultDto(
            ok = true,
            alreadySent = false,
            idempotent = false,
            status = "PENDING",
            eventId = "evt-1",
            manualRetry = false
        )
        val resRequested = mapManualNotificationDto(dtoRequested)
        assertTrue(resRequested is ManualNotificationRequestResult.Requested)
        assertEquals("evt-1", (resRequested as ManualNotificationRequestResult.Requested).eventId)

        val dtoIdempotent = ManualNotificationResultDto(
            ok = true,
            alreadySent = false,
            idempotent = true,
            status = "PENDING",
            eventId = "evt-1",
            manualRetry = true
        )
        val resIdempotent = mapManualNotificationDto(dtoIdempotent)
        assertTrue(resIdempotent is ManualNotificationRequestResult.Idempotent)
        assertTrue((resIdempotent as ManualNotificationRequestResult.Idempotent).manualRetry)
    }

    @Test
    fun `3_repeating_request_uses_identical_deterministic_key_and_handles_idempotent_safely`() = runTest {
        val seenKeys = mutableSetOf<String>()
        val repo = FakeManualNotificationRepository(
            rpcHandler = { call ->
                if (seenKeys.add(call.requestKey)) {
                    Result.success(ManualNotificationRequestResult.Requested("evt-1", "PENDING"))
                } else {
                    Result.success(ManualNotificationRequestResult.Idempotent("evt-1", "PENDING"))
                }
            }
        )
        val vm = buildViewModel(repo)
        testDispatcher.scheduler.advanceUntilIdle()

        val recipient = NotificationRecipient(
            studentId = "std-1",
            studentName = "أحمد",
            parentPhone = "01012345678",
            sourceId = "attendance-uuid-202",
            notificationType = NotificationEventType.ABSENCE
        )

        vm.sendBatchNotifications(listOf(recipient))
        testDispatcher.scheduler.advanceUntilIdle()
        vm.sendBatchNotifications(listOf(recipient))
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(2, repo.manualRpcCalls.size)
        assertEquals(repo.manualRpcCalls[0].requestKey, repo.manualRpcCalls[1].requestKey)
        assertEquals("manual:${teacher.id}:ABSENCE:attendance-uuid-202", repo.manualRpcCalls[0].requestKey)
        assertEquals(1, seenKeys.size)
    }

    @Test
    fun `4_already_sent_notification_does_not_trigger_worker_again`() = runTest {
        val repo = FakeManualNotificationRepository(
            rpcHandler = {
                Result.success(
                    mapManualNotificationDto(
                        ManualNotificationResultDto(
                            ok = true,
                            alreadySent = true,
                            idempotent = true,
                            status = "SENT",
                            eventId = "evt-sent-1"
                        )
                    )
                )
            }
        )
        val vm = buildViewModel(repo)
        testDispatcher.scheduler.advanceUntilIdle()

        var summary: NotificationBatchSummary? = null
        vm.sendBatchNotifications(
            listOf(
                NotificationRecipient(
                    studentId = "std-1",
                    studentName = "أحمد",
                    parentPhone = "01012345678",
                    sourceId = "attendance-uuid-303",
                    notificationType = NotificationEventType.ABSENCE
                )
            )
        ) { summary = it }
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, repo.manualRpcCalls.size)
        assertTrue("Worker MUST NOT be triggered when already_sent=true", repo.workerTriggers.isEmpty())
        assertEquals(NotificationDeliveryStatus.QUEUED, summary?.deliveryStatus)
        assertEquals(1, summary?.alreadyExistsCount)
    }

    @Test
    fun `5_failed_notification_can_be_re_requested_when_reconciliation_allows_manual_retry`() = runTest {
        val repo = FakeManualNotificationRepository(
            rpcHandler = {
                Result.success(
                    mapManualNotificationDto(
                        ManualNotificationResultDto(
                            ok = true,
                            alreadySent = false,
                            idempotent = false,
                            status = "PENDING",
                            eventId = "evt-retry-1",
                            manualRetry = true
                        )
                    )
                )
            }
        )
        val vm = buildViewModel(repo)
        testDispatcher.scheduler.advanceUntilIdle()

        var summary: NotificationBatchSummary? = null
        vm.sendBatchNotifications(
            listOf(
                NotificationRecipient(
                    studentId = "std-1",
                    studentName = "أحمد",
                    parentPhone = "01012345678",
                    sourceId = "exam-uuid-404",
                    notificationType = NotificationEventType.EXAM
                )
            )
        ) { summary = it }
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf<String?>(null), repo.workerTriggers)
        assertEquals(1, summary?.createdCount)
        assertEquals(NotificationDeliveryStatus.QUEUED, summary?.deliveryStatus)
    }

    @Test
    fun `6_missing_phone_prevents_the_whole_batch_from_being_registered`() = runTest {
        val repo = FakeManualNotificationRepository()
        val vm = buildViewModel(repo)
        testDispatcher.scheduler.advanceUntilIdle()

        var summary: NotificationBatchSummary? = null
        vm.sendBatchNotifications(
            listOf(
                NotificationRecipient("s1", "طالب 1", "01011111111", sourceId = "att-1", notificationType = NotificationEventType.ABSENCE),
                NotificationRecipient("s2", "طالب 2", "01022222222", sourceId = "att-2", notificationType = NotificationEventType.ABSENCE),
                NotificationRecipient("s3", "طالب 3", "", sourceId = "att-3", notificationType = NotificationEventType.ABSENCE),
                NotificationRecipient("s4", "طالب 4", "01044444444", sourceId = "rec-4", notificationType = NotificationEventType.RECITATION)
            )
        ) { summary = it }
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue("One missing phone must stop the complete 4-recipient batch", repo.manualRpcCalls.isEmpty())
        // Invalid phone data is rejected locally before any batch RPC is sent.
        assertTrue(repo.batchCalls.isEmpty())
        assertTrue(repo.workerTriggers.isEmpty())
        assertEquals(0, summary?.createdCount)
        assertEquals(0, summary?.failedCount)
        assertEquals(4, summary?.skippedCount)
        assertEquals(NotificationDeliveryStatus.NO_PHONE, summary?.deliveryStatus)
    }

    @Test
    fun `7_atomic_batch_rolls_back_all_requests_when_any_selected_event_is_invalid`() = runTest {
        val repo = FakeManualNotificationRepository(
            rpcHandler = { call ->
                if (call.sourceId == "att-fail") {
                    Result.failure(RuntimeException("فشل مؤقت لطلب الطالب الأول"))
                } else {
                    Result.success(ManualNotificationRequestResult.Requested("evt-${call.sourceId}", "PENDING"))
                }
            }
        )
        val vm = buildViewModel(repo)
        testDispatcher.scheduler.advanceUntilIdle()

        var summary: NotificationBatchSummary? = null
        vm.sendBatchNotifications(
            listOf(
                NotificationRecipient("s1", "طالب فاشل", "01011111111", sourceId = "att-fail", notificationType = NotificationEventType.ABSENCE),
                NotificationRecipient("s2", "طالب ناجح 1", "01022222222", sourceId = "att-ok-1", notificationType = NotificationEventType.ABSENCE),
                NotificationRecipient("s3", "طالب ناجح 2", "01033333333", sourceId = "att-ok-2", notificationType = NotificationEventType.ABSENCE)
            )
        ) { summary = it }
        testDispatcher.scheduler.advanceUntilIdle()

        // The production batch RPC is transactional: one invalid event rolls
        // back the complete selection, and the worker is not started.
        assertEquals(1, repo.batchCalls.size)
        assertTrue("A failed transaction must not commit per-item event writes", repo.manualRpcCalls.isEmpty())
        assertTrue(repo.workerTriggers.isEmpty())
        assertEquals(0, summary?.createdCount)
        assertEquals(3, summary?.failedCount)
        assertEquals(NotificationDeliveryStatus.FAILED, summary?.deliveryStatus)
    }

    @Test
    fun `8_worker_returning_claimedCount_zero_never_reports_delivery_success`() = runTest {
        val zeroClaimJson = """
            {
              "ok": true,
              "summary": {
                "ABSENCE": {
                  "claimedCount": 0,
                  "successCount": 0,
                  "failedCount": 0,
                  "processed": []
                }
              }
            }
        """.trimIndent()

        val parsed = parseNotificationWorkerResponse(zeroClaimJson)
        assertTrue(parsed is NotificationWorkerResult.NoEligibleEvents)

        val repo = FakeManualNotificationRepository(
            workerHandler = { parseNotificationWorkerResponse(zeroClaimJson) }
        )
        val vm = buildViewModel(repo)
        testDispatcher.scheduler.advanceUntilIdle()

        var summary: NotificationBatchSummary? = null
        vm.sendBatchNotifications(
            listOf(
                NotificationRecipient("s1", "طالب", "01011111111", sourceId = "att-1", notificationType = NotificationEventType.ABSENCE)
            )
        ) { summary = it }
        testDispatcher.scheduler.advanceUntilIdle()

        assertNotNull(summary)
        assertEquals(NotificationDeliveryStatus.QUEUED, summary?.deliveryStatus)
        assertEquals(NotificationDeliveryStatus.QUEUED, vm.uiState.value.notificationStatus)
        assertFalse(summary!!.message.contains("تم إرسال الرسالة بنجاح"))
        assertTrue(summary!!.message.contains("لم يعثر العامل على حدث مؤهل"))

        // Also verify worker failure outcome inside processed is reported as Error
        val failedWorkerJson = """
            {
              "ok": true,
              "summary": {
                "ABSENCE": {
                  "claimedCount": 1,
                  "successCount": 0,
                  "failedCount": 1,
                  "processed": [
                    {"id": "evt-1", "outcome": {"success": false, "error": "WAHA_SESSION_DISCONNECTED"}}
                  ]
                }
              }
            }
        """.trimIndent()
        val parsedFailure = parseNotificationWorkerResponse(failedWorkerJson)
        assertTrue(parsedFailure is NotificationWorkerResult.Error)
        assertTrue((parsedFailure as NotificationWorkerResult.Error).message.contains("WAHA_SESSION_DISCONNECTED"))
    }

    @Test
    fun `9_all_five_notification_types_use_correct_source_ids_and_worker_headers`() = runTest {
        val repo = FakeManualNotificationRepository()
        val vm = buildViewModel(repo)
        testDispatcher.scheduler.advanceUntilIdle()

        vm.sendBatchNotifications(
            listOf(
                NotificationRecipient("s1", "ط1", "01011111111", sourceId = "attendance-id-1", notificationType = NotificationEventType.ABSENCE),
                NotificationRecipient("s2", "ط2", "01022222222", sourceId = "homework-id-2", notificationType = NotificationEventType.HOMEWORK),
                NotificationRecipient("s3", "ط3", "01033333333", sourceId = "recitation-id-3", notificationType = NotificationEventType.RECITATION),
                NotificationRecipient("s4", "ط4", "01044444444", sourceId = "exam-id-4", notificationType = NotificationEventType.EXAM),
                NotificationRecipient("s5", "ط5", "01055555555", sourceId = "monthly-report-id-5", notificationType = NotificationEventType.MONTHLY_REPORT)
            )
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(5, repo.manualRpcCalls.size)
        assertEquals("ABSENCE" to "attendance-id-1", repo.manualRpcCalls[0].eventType to repo.manualRpcCalls[0].sourceId)
        assertEquals("HOMEWORK" to "homework-id-2", repo.manualRpcCalls[1].eventType to repo.manualRpcCalls[1].sourceId)
        assertEquals("RECITATION" to "recitation-id-3", repo.manualRpcCalls[2].eventType to repo.manualRpcCalls[2].sourceId)
        assertEquals("EXAM" to "exam-id-4", repo.manualRpcCalls[3].eventType to repo.manualRpcCalls[3].sourceId)
        assertEquals("MONTHLY_REPORT" to "monthly-report-id-5", repo.manualRpcCalls[4].eventType to repo.manualRpcCalls[4].sourceId)
        assertEquals(listOf<String?>(null), repo.workerTriggers)

        // Verify sendMonthlyReportNotification also uses requestManualNotification
        val student = Student(studentId = "s5", studentCode = "5", fullName = "ط5", gradeId = "g1", parentPhone = "01055555555")
        val monthlyReport = MonthlyReport(reportId = "monthly-report-id-6", studentId = "s5", month = 12, year = 2026)
        vm.sendMonthlyReportNotification(student, monthlyReport)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(6, repo.manualRpcCalls.size)
        assertEquals("MONTHLY_REPORT" to "monthly-report-id-6", repo.manualRpcCalls[5].eventType to repo.manualRpcCalls[5].sourceId)

        // Verify worker HTTP request includes Authorization + apikey + Edge Function path
        val req = buildNotificationWorkerRequest(
            workerUrl = "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/studentmanager-notification-worker",
            accessToken = "user-jwt-abc",
            publishableKey = "sb_publishable_xyz",
            eventType = "ABSENCE"
        )
        assertEquals("Bearer user-jwt-abc", req.header("Authorization"))
        assertEquals("sb_publishable_xyz", req.header("apikey"))
        assertTrue(req.url.toString().endsWith("/functions/v1/studentmanager-notification-worker"))
    }


    @Test
    fun `100_selected_notifications_are_never_reported_delivered_from_one_worker_success`() = runTest {
        val repo = FakeManualNotificationRepository(
            workerHandler = {
                NotificationWorkerResult.Success(
                    message = "عامل الإشعارات نجح في رسالة واحدة",
                    claimedCount = 100,
                    successCount = 1,
                    failedCount = 0
                )
            }
        )
        val vm = buildViewModel(repo)
        testDispatcher.scheduler.advanceUntilIdle()

        val recipients = (1..100).map { index ->
            NotificationRecipient(
                studentId = "student-$index",
                studentName = "طالب $index",
                parentPhone = "010${index.toString().padStart(8, '0')}",
                sourceId = "attendance-$index",
                notificationType = NotificationEventType.ABSENCE
            )
        }

        var summary: NotificationBatchSummary? = null
        vm.sendBatchNotifications(recipients) { summary = it }
        testDispatcher.scheduler.advanceUntilIdle()

        assertNotNull(summary)
        assertEquals(100, summary?.totalCount)
        assertEquals(100, summary?.createdCount)
        assertEquals(1, summary?.workerSuccessCount)
        assertEquals(0, summary?.deviceDeliveredCount)
        assertEquals(100, summary?.pendingDeliveryCount)
        assertEquals(NotificationDeliveryStatus.QUEUED, summary?.deliveryStatus)
        assertFalse(summary!!.message.contains("تم تأكيد وصول كل الإشعارات"))
    }

    private fun buildTestSupabaseRepo(responseBody: String, statusCode: Int = 200): SupabaseNotificationEventRepository {
        val client = createSupabaseClient(
            supabaseUrl = "https://oknpfsvmopdsgsfbbdcs.supabase.co",
            supabaseKey = "sb_publishable_test_key"
        ) {
            httpEngine = OkHttp.create {
                addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(statusCode)
                        .message("OK")
                        .body(responseBody.toResponseBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                }
            }
            install(Postgrest)
            defaultSerializer = KotlinXSerializer(Json {
                ignoreUnknownKeys = true
                isLenient = true
            })
        }
        return SupabaseNotificationEventRepository(
            client = client,
            teacherIdProvider = { teacher.id },
            sessionActiveChecker = { true },
            ioDispatcher = testDispatcher,
            publishableKeyProvider = { "sb_publishable_test_key" }
        )
    }

    @Test
    fun `10_rpc_decodes_exact_single_json_object_without_array_error`() = runTest {
        val exactServerJson = """
            {
              "ok": true,
              "status": "PENDING",
              "event_id": "abbfabc4-826d-42c6-9bf2-3f864bdf39ce",
              "idempotent": false,
              "already_sent": false
            }
        """.trimIndent()

        // Direct DTO / raw JSON decode
        val decodedDto = decodeManualNotificationRpcResult(exactServerJson)
        assertTrue(decodedDto.ok)
        assertEquals("PENDING", decodedDto.status)
        assertEquals("abbfabc4-826d-42c6-9bf2-3f864bdf39ce", decodedDto.eventId)
        assertFalse(decodedDto.idempotent)
        assertFalse(decodedDto.alreadySent)
        assertFalse(decodedDto.manualRetry)
        assertTrue(decodedDto.hasValidEventId)

        // End-to-end through SupabaseNotificationEventRepository + Postgrest RPC
        val repo = buildTestSupabaseRepo(exactServerJson)
        val result = repo.requestManualNotification(
            eventType = "ABSENCE",
            sourceId = "att-uuid-exact",
            requestKey = "manual:${teacher.id}:ABSENCE:att-uuid-exact"
        )

        assertTrue("Expected success decoding JSON object, got: ${result.exceptionOrNull()?.message}", result.isSuccess)
        val mapped = result.getOrThrow()
        assertTrue(mapped is ManualNotificationRequestResult.Requested)
        val requested = mapped as ManualNotificationRequestResult.Requested
        assertEquals("abbfabc4-826d-42c6-9bf2-3f864bdf39ce", requested.eventId)
        assertEquals("PENDING", requested.status)
        assertFalse(requested.manualRetry)
    }

    @Test
    fun `11_rpc_single_object_already_sent_and_manual_retry_variants_decode_accurately`() = runTest {
        val alreadySentJson = """
            {
              "ok": true,
              "status": "SENT",
              "event_id": "evt-already-sent-99",
              "idempotent": true,
              "already_sent": true,
              "manual_retry": false
            }
        """.trimIndent()
        val alreadySentRepo = buildTestSupabaseRepo(alreadySentJson)
        val alreadySentResult = alreadySentRepo.requestManualNotification(
            eventType = "RECITATION",
            sourceId = "rec-99",
            requestKey = "manual:${teacher.id}:RECITATION:rec-99"
        ).getOrThrow()
        assertTrue(alreadySentResult is ManualNotificationRequestResult.AlreadySent)
        assertEquals("evt-already-sent-99", (alreadySentResult as ManualNotificationRequestResult.AlreadySent).eventId)

        val manualRetryJson = """
            {
              "ok": true,
              "status": "PENDING",
              "event_id": "evt-retry-55",
              "idempotent": false,
              "already_sent": false,
              "manual_retry": true
            }
        """.trimIndent()
        val retryRepo = buildTestSupabaseRepo(manualRetryJson)
        val retryResult = retryRepo.requestManualNotification(
            eventType = "HOMEWORK",
            sourceId = "hw-55",
            requestKey = "manual:${teacher.id}:HOMEWORK:hw-55"
        ).getOrThrow()
        assertTrue(retryResult is ManualNotificationRequestResult.Requested)
        assertTrue((retryResult as ManualNotificationRequestResult.Requested).manualRetry)
        assertEquals("evt-retry-55", retryResult.eventId)
    }

    @Test
    fun `12_rpc_handles_invalid_incomplete_and_ok_false_responses_without_array_error`() = runTest {
        // 1. ok = false returns Failed with clear reason (no array crash)
        val okFalseJson = """
            {
              "ok": false,
              "status": "REJECTED",
              "error": "لا يوجد رقم ولي أمر مسجل"
            }
        """.trimIndent()
        val okFalseRes = buildTestSupabaseRepo(okFalseJson).requestManualNotification(
            eventType = "ABSENCE",
            sourceId = "att-no-phone",
            requestKey = "manual:${teacher.id}:ABSENCE:att-no-phone"
        ).getOrThrow()
        assertTrue(okFalseRes is ManualNotificationRequestResult.Failed)
        assertEquals("لا يوجد رقم ولي أمر مسجل", (okFalseRes as ManualNotificationRequestResult.Failed).message)

        // 2. ok = true but blank event_id MUST NOT be accepted as a valid request
        val blankEventIdJson = """
            {
              "ok": true,
              "status": "PENDING",
              "event_id": "   ",
              "idempotent": false,
              "already_sent": false
            }
        """.trimIndent()
        val blankEventRes = buildTestSupabaseRepo(blankEventIdJson).requestManualNotification(
            eventType = "EXAM",
            sourceId = "exam-blank",
            requestKey = "manual:${teacher.id}:EXAM:exam-blank"
        ).getOrThrow()
        assertTrue(blankEventRes is ManualNotificationRequestResult.Failed)

        // 3. ok = true but missing event_id MUST NOT be accepted as a valid request
        val missingEventIdJson = """
            {
              "ok": true,
              "status": "PENDING",
              "idempotent": false,
              "already_sent": false
            }
        """.trimIndent()
        val missingEventRes = mapManualNotificationDto(decodeManualNotificationRpcResult(missingEventIdJson))
        assertTrue(missingEventRes is ManualNotificationRequestResult.Failed)

        // 4. Malformed / empty / non-object JSON fails cleanly without Expected '[' message
        val malformedResult = buildTestSupabaseRepo("{not-valid-json").requestManualNotification(
            eventType = "ABSENCE",
            sourceId = "att-bad",
            requestKey = "manual:${teacher.id}:ABSENCE:att-bad"
        )
        assertTrue(malformedResult.isFailure)
        assertFalse(malformedResult.exceptionOrNull()?.message.orEmpty().contains("Expected start of the array"))

        val emptyResult = buildTestSupabaseRepo("   ").requestManualNotification(
            eventType = "ABSENCE",
            sourceId = "att-empty",
            requestKey = "manual:${teacher.id}:ABSENCE:att-empty"
        )
        assertTrue(emptyResult.isFailure)
    }

    @Test
    fun `13_pending_registration_triggers_worker_and_does_not_equate_pending_with_delivery`() = runTest {
        val exactServerJson = """
            {
              "ok": true,
              "input_count": 1,
              "total_count": 1,
              "requested_count": 1,
              "idempotent_count": 0,
              "already_sent_count": 0,
              "duplicate_count": 0,
              "items": [{
                "event_type": "ABSENCE",
                "source_id": "att-pending-check",
                "event_id": "abbfabc4-826d-42c6-9bf2-3f864bdf39ce",
                "status": "PENDING",
                "idempotent": false,
                "already_sent": false
              }]
            }
        """.trimIndent()
        val realRepo = buildTestSupabaseRepo(exactServerJson)

        // Wrap real RPC decoding with a controlled worker that reports NoEligibleEvents
        // to prove PENDING RPC success alone does NOT mark the message as SENT.
        val wrapperRepo = object : NotificationEventRepository by realRepo {
            var workerCalledCount = 0

            override suspend fun triggerNotificationWorker(eventType: String?): NotificationWorkerResult {
                workerCalledCount++
                return NotificationWorkerResult.NoEligibleEvents()
            }

            // This test verifies the immediate worker kick after the real batch RPC.
            // Keep the long-running delivery monitor out of this assertion; its retry
            // behavior is covered by the dedicated notification retry tests.
            override suspend fun getManualNotificationDeliveryStatus(
                items: List<ManualNotificationDeliveryStatusQueryItem>
            ): Result<ManualNotificationDeliveryStatus> =
                Result.failure(UnsupportedOperationException("Delivery polling is isolated in this test"))
        }

        val vm = buildViewModel(wrapperRepo)
        testDispatcher.scheduler.advanceUntilIdle()

        var summary: NotificationBatchSummary? = null
        vm.sendBatchNotifications(
            listOf(
                NotificationRecipient(
                    studentId = "std-1",
                    studentName = "أحمد",
                    parentPhone = "01012345678",
                    sourceId = "att-pending-check",
                    notificationType = NotificationEventType.ABSENCE
                )
            )
        ) { summary = it }

        val deadline = System.currentTimeMillis() + 5_000L
        while (summary == null && System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.advanceUntilIdle()
            if (summary == null) Thread.sleep(10)
        }

        assertNotNull("Expected batch summary callback after real RPC decode", summary)
        assertEquals(1, wrapperRepo.workerCalledCount)
        assertEquals(1, summary?.createdCount)
        assertEquals(NotificationDeliveryStatus.QUEUED, summary?.deliveryStatus)

        // Verify already_sent = true via real RPC decode NEVER calls worker
        val alreadySentRepo = buildTestSupabaseRepo(
            """
            {
              "ok": true,
              "input_count": 1,
              "total_count": 1,
              "requested_count": 0,
              "idempotent_count": 0,
              "already_sent_count": 1,
              "duplicate_count": 0,
              "items": [{
                "event_type": "ABSENCE",
                "source_id": "att-already-sent",
                "event_id": "evt-already-sent-2",
                "status": "SENT",
                "idempotent": true,
                "already_sent": true
              }]
            }
            """.trimIndent()
        )
        val alreadySentWrapper = object : NotificationEventRepository by alreadySentRepo {
            var workerCalledCount = 0
            override suspend fun triggerNotificationWorker(eventType: String?): NotificationWorkerResult {
                workerCalledCount++
                return NotificationWorkerResult.Success("unexpected")
            }
        }
        val vm2 = buildViewModel(alreadySentWrapper)
        testDispatcher.scheduler.advanceUntilIdle()

        var alreadySentSummary: NotificationBatchSummary? = null
        vm2.sendBatchNotifications(
            listOf(
                NotificationRecipient(
                    studentId = "std-2",
                    studentName = "محمد",
                    parentPhone = "01099999999",
                    sourceId = "att-already-sent",
                    notificationType = NotificationEventType.ABSENCE
                )
            )
        ) { alreadySentSummary = it }

        val deadline2 = System.currentTimeMillis() + 5_000L
        while (alreadySentSummary == null && System.currentTimeMillis() < deadline2) {
            testDispatcher.scheduler.advanceUntilIdle()
            if (alreadySentSummary == null) Thread.sleep(10)
        }

        assertNotNull(alreadySentSummary)
        assertEquals(0, alreadySentWrapper.workerCalledCount)
        assertEquals(NotificationDeliveryStatus.QUEUED, alreadySentSummary?.deliveryStatus)
    }
}
