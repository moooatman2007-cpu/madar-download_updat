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
import com.example.data.repository.buildNotificationWorkerRequest
import com.example.data.repository.decodeManualNotificationRpcResult
import com.example.data.repository.mapManualNotificationDto
import com.example.data.repository.parseNotificationWorkerResponse
import com.example.ui.reports.NotificationBatchSummary
import com.example.ui.reports.ReportsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
                message = "تم إرسال الرسالة بنجاح (1)",
                claimedCount = 1,
                successCount = 1,
                failedCount = 0
            )
        }
    ) : NotificationEventRepository {
        val createdPendingEvents = mutableListOf<NotificationEvent>()
        val manualRpcCalls = mutableListOf<ManualRpcCall>()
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

        override suspend fun triggerNotificationWorker(eventType: String?): NotificationWorkerResult {
            workerTriggers += eventType
            return workerHandler(eventType)
        }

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
        assertEquals(listOf("ABSENCE"), repo.workerTriggers)
        assertEquals(NotificationDeliveryStatus.SENT, summary?.deliveryStatus)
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
        assertEquals(NotificationDeliveryStatus.ALREADY_SENT, summary?.deliveryStatus)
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

        assertEquals(listOf("EXAM"), repo.workerTriggers)
        assertEquals(1, summary?.createdCount)
        assertEquals(NotificationDeliveryStatus.SENT, summary?.deliveryStatus)
    }

    @Test
    fun `6_batch_notifications_process_each_student_independently_and_trigger_worker_once_per_type`() = runTest {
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

        assertEquals(3, repo.manualRpcCalls.size)
        assertEquals("att-1", repo.manualRpcCalls[0].sourceId)
        assertEquals("att-2", repo.manualRpcCalls[1].sourceId)
        assertEquals("rec-4", repo.manualRpcCalls[2].sourceId)
        assertEquals(listOf("ABSENCE", "RECITATION"), repo.workerTriggers)
        assertEquals(3, summary?.createdCount)
        assertEquals(1, summary?.skippedCount)
    }

    @Test
    fun `7_failure_for_one_student_does_not_block_remaining_students`() = runTest {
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

        assertEquals(3, repo.manualRpcCalls.size)
        assertEquals(listOf("ABSENCE"), repo.workerTriggers)
        assertEquals(2, summary?.createdCount)
        assertEquals(1, summary?.failedCount)
        assertEquals(NotificationDeliveryStatus.SENT, summary?.deliveryStatus)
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
        assertEquals(NotificationDeliveryStatus.NO_ELIGIBLE_EVENT, summary?.deliveryStatus)
        assertEquals(NotificationDeliveryStatus.NO_ELIGIBLE_EVENT, vm.uiState.value.notificationStatus)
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
        assertEquals(listOf("ABSENCE", "HOMEWORK", "RECITATION", "EXAM", "MONTHLY_REPORT"), repo.workerTriggers)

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
    fun `10_rpc_object_response_decodes_without_array_expectation`() {
        val dto = decodeManualNotificationRpcResult(
            """
            {
              "ok": true,
              "status": "PENDING",
              "event_id": "abbfabc4-826d-42c6-9bf2-3f864bdf39ce",
              "idempotent": false,
              "already_sent": false
            }
            """.trimIndent()
        )

        assertTrue(dto.ok)
        assertEquals("PENDING", dto.status)
        assertEquals("abbfabc4-826d-42c6-9bf2-3f864bdf39ce", dto.normalizedEventId)
        assertTrue(dto.hasValidEventId)
        assertFalse(dto.alreadySent)
        assertFalse(dto.idempotent)
    }

    @Test
    fun `11_single_item_array_response_is_supported_defensively`() {
        val dto = decodeManualNotificationRpcResult(
            """[{"ok":true,"status":"PENDING","event_id":"evt-array-1"}]"""
        )

        assertTrue(dto.ok)
        assertEquals("evt-array-1", dto.normalizedEventId)
    }

    @Test
    fun `12_empty_or_multi_item_arrays_are_rejected`() {
        val invalidPayloads = listOf(
            "[]",
            """[{"ok":true,"status":"PENDING","event_id":"evt-1"},{"ok":true,"status":"PENDING","event_id":"evt-2"}]""",
            "null"
        )

        invalidPayloads.forEach { payload ->
            assertTrue(
                "Expected invalid response to be rejected: $payload",
                runCatching { decodeManualNotificationRpcResult(payload) }.isFailure
            )
        }
    }

    @Test
    fun `13_invalid_json_missing_event_id_or_unexpected_status_is_rejected`() {
        assertTrue(runCatching { decodeManualNotificationRpcResult("") }.isFailure)
        assertTrue(runCatching { decodeManualNotificationRpcResult("{not-json") }.isFailure)

        val missingEventId = mapManualNotificationDto(
            ManualNotificationResultDto(ok = true, status = "PENDING", eventId = "  ")
        )
        assertTrue(missingEventId is ManualNotificationRequestResult.Failed)

        val unexpectedStatus = mapManualNotificationDto(
            ManualNotificationResultDto(ok = true, status = "PROCESSING", eventId = "evt-2")
        )
        assertTrue(unexpectedStatus is ManualNotificationRequestResult.Failed)

        val alreadySent = mapManualNotificationDto(
            ManualNotificationResultDto(ok = true, alreadySent = true, status = "SENT")
        )
        assertTrue(alreadySent is ManualNotificationRequestResult.AlreadySent)
    }
}
