package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.example.core.model.Teacher
import com.example.data.SupabaseClientProvider
import com.example.data.repository.MockGradeRepository
import com.example.data.repository.MockSettingsRepository
import com.example.data.repository.TeacherRepository
import com.example.ui.more.MoreScreen
import com.example.ui.more.MoreViewModel
import com.example.ui.more.WahaSessionNormalizer
import com.example.ui.theme.StudentManagerTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WhatsAppAutoPollingAndLifecycleTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var settingsRepository: MockSettingsRepository
    private lateinit var gradeRepository: MockGradeRepository
    private lateinit var teacherRepository: TrackingTeacherRepository

    private class TrackingTeacherRepository(initialTeacher: Teacher?) : TeacherRepository {
        private val _teacher = MutableStateFlow(initialTeacher)
        val fetchCount = AtomicInteger(0)

        override fun getCurrentTeacher(): Flow<Teacher?> = _teacher

        override suspend fun fetchCurrentTeacher(): Teacher? {
            fetchCount.incrementAndGet()
            return _teacher.value
        }

        override suspend fun updateTeacherProfile(
            fullName: String,
            phoneNumber: String?,
            subject: String?,
            centerName: String?,
            educationalStage: String?,
            avatarUrl: String?
        ): Result<Teacher> {
            val updated = (_teacher.value ?: Teacher(id = "teacher_1")).copy(
                fullName = fullName,
                phoneNumber = phoneNumber,
                subject = subject,
                centerName = centerName,
                educationalStage = educationalStage,
                avatarUrl = avatarUrl
            )
            _teacher.value = updated
            return Result.success(updated)
        }

        override suspend fun uploadAvatar(bytes: ByteArray, fileName: String, mimeType: String): Result<String> =
            Result.success("https://example.com/avatar.jpg")

        override suspend fun deleteAvatar(): Result<Unit> = Result.success(Unit)
    }

    private class FakeLifecycleOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry

        fun handleEvent(event: Lifecycle.Event) {
            registry.handleLifecycleEvent(event)
        }
    }

    private data class CapturedRequest(
        val action: String,
        val payload: JSONObject
    )

    private fun readBody(request: Request): String {
        val buffer = Buffer()
        request.body?.writeTo(buffer)
        return buffer.readUtf8()
    }

    private fun jsonResponse(request: Request, code: Int, json: String): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "ERR")
            .body(json.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()
    }

    private fun createDynamicClient(
        captured: CopyOnWriteArrayList<CapturedRequest>,
        handler: (index: Int, action: String, payload: JSONObject, request: Request) -> Response
    ): OkHttpClient {
        val counter = AtomicInteger(0)
        val interceptor = Interceptor { chain ->
            val request = chain.request()
            val bodyStr = readBody(request)
            val json = try {
                if (bodyStr.isNotBlank()) JSONObject(bodyStr) else JSONObject()
            } catch (_: Exception) {
                JSONObject()
            }
            val action = json.optString("action", "")
            captured.add(CapturedRequest(action = action, payload = json))
            val idx = counter.incrementAndGet()
            handler(idx, action, json, request)
        }
        return OkHttpClient.Builder().addInterceptor(interceptor).build()
    }

    private fun createVm(
        client: OkHttpClient,
        pollIntervalMs: Long = 3_000L,
        maxPollAttempts: Int = 50,
        runInitialCheck: Boolean = false
    ): MoreViewModel {
        return MoreViewModel(
            settingsRepository = settingsRepository,
            gradeRepository = gradeRepository,
            teacherRepository = teacherRepository,
            okHttpClient = client,
            ioDispatcher = testDispatcher,
            runInitialCheck = runInitialCheck,
            edgeFunctionUrl = "https://example.supabase.co/functions/v1/waha-session",
            pollIntervalMs = pollIntervalMs,
            maxPollAttempts = maxPollAttempts
        )
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        SupabaseClientProvider.mockTeacherId = "teacher_1"
        settingsRepository = MockSettingsRepository()
        gradeRepository = MockGradeRepository()
        teacherRepository = TrackingTeacherRepository(
            Teacher(
                id = "teacher_1",
                email = "teacher@test.com",
                fullName = "أ. محمود",
                phoneNumber = "01012345678",
                subject = "القرآن",
                centerName = "دار الهدى"
            )
        )
    }

    @After
    fun tearDown() {
        SupabaseClientProvider.mockTeacherId = null
        Dispatchers.resetMain()
    }

    // 1. بدء الربط (QR أو Pairing Code) يدخل في حالة انتظار مناسبة ويبدأ الفحص التلقائي
    @Test
    fun scenario01_startQrAndPairingCodeEnterWaitingAndBeginAutoPolling() = runTest {
        val captured = CopyOnWriteArrayList<CapturedRequest>()
        val client = createDynamicClient(captured) { _, action, _, request ->
            when (action) {
                "START" -> jsonResponse(
                    request, 200,
                    """{"success":true,"status":"SCAN_QR_CODE","session_name":"teacher_teacher_1","qr":{"data":"iVBORw0KGgo="}}"""
                )
                "REQUEST_PAIRING_CODE" -> jsonResponse(
                    request, 200,
                    """{"success":true,"code":"ABCD-1234","status":"SCAN_QR_CODE","session_status":"SCAN_QR_CODE","session_name":"teacher_teacher_1"}"""
                )
                else -> jsonResponse(
                    request, 200,
                    """{"reachable":true,"session_exists":true,"status":200,"session_name":"teacher_teacher_1","session_status":"SCAN_QR_CODE","whatsapp_connected":false,"success":false}"""
                )
            }
        }

        val vm = createVm(client)
        testDispatcher.scheduler.advanceUntilIdle()

        // QR flow
        vm.openWahaPairingDialog()
        testDispatcher.scheduler.advanceTimeBy(100)
        vm.selectPairingTab("QR")
        testDispatcher.scheduler.advanceTimeBy(100)
        assertEquals(WahaSessionNormalizer.STATUS_SCAN_QR_CODE, vm.uiState.value.wahaSessionStatus)
        assertTrue(vm.uiState.value.isPollingWahaStatus)
        assertFalse(WahaSessionNormalizer.isConnected(vm.uiState.value.wahaSessionStatus))

        testDispatcher.scheduler.advanceTimeBy(3100)
        assertTrue(captured.any { it.action == "TEST_WAHA_CONNECTION" })

        // Pairing Code flow
        captured.clear()
        vm.selectPairingTab("CODE")
        vm.onPairingPhoneNumberChange("01012345678")
        vm.requestPairingCode()
        testDispatcher.scheduler.advanceTimeBy(100)
        assertEquals("ABCD-1234", vm.uiState.value.pairingCode)
        assertEquals(WahaSessionNormalizer.STATUS_SCAN_QR_CODE, vm.uiState.value.wahaSessionStatus)
        assertTrue(vm.uiState.value.isPollingWahaStatus)

        testDispatcher.scheduler.advanceTimeBy(3100)
        assertEquals("TEST_WAHA_CONNECTION", captured.last().action)
        vm.stopWahaPolling()
    }

    // 2 & 3 & 4. الانتقال من SCAN_QR_CODE -> WORKING/CONNECTED عبر TEST_WAHA_CONNECTION يحدّث الواجهة تلقائيًا، يجلب بيانات المدرس، ويوقف Polling نهائيًا
    @Test
    fun scenario02_03_04_transitionScanQrToWorkingAndConnectedStopsPollingAndRefreshesTeacher() = runTest {
        val captured = CopyOnWriteArrayList<CapturedRequest>()
        var pollStep = 0
        val client = createDynamicClient(captured) { _, action, _, request ->
            when (action) {
                "REQUEST_PAIRING_CODE" -> jsonResponse(
                    request, 200,
                    """{"success":true,"code":"LINK-9876","status":"SCAN_QR_CODE","session_name":"teacher_teacher_1"}"""
                )
                "TEST_WAHA_CONNECTION" -> {
                    pollStep++
                    if (pollStep == 1) {
                        // Typical WAHA Edge Function payload during waiting: HTTP 200 inside JSON, success=false!
                        jsonResponse(
                            request, 200,
                            """{"reachable":true,"session_exists":true,"status":200,"session_name":"teacher_teacher_1","session_status":"SCAN_QR_CODE","whatsapp_connected":false,"success":false}"""
                        )
                    } else {
                        jsonResponse(
                            request, 200,
                            """{"reachable":true,"session_exists":true,"status":200,"session_name":"teacher_teacher_1","session_status":"WORKING","whatsapp_connected":true,"connected_phone":"201012345678","success":true}"""
                        )
                    }
                }
                else -> jsonResponse(request, 200, """{"success":true}""")
            }
        }

        val vm = createVm(client)
        testDispatcher.scheduler.advanceUntilIdle()
        val fetchesBeforeLink = teacherRepository.fetchCount.get()

        vm.onPairingPhoneNumberChange("01012345678")
        vm.requestPairingCode()
        testDispatcher.scheduler.advanceTimeBy(100)
        assertEquals("LINK-9876", vm.uiState.value.pairingCode)

        // Poll 1 -> still SCAN_QR_CODE
        testDispatcher.scheduler.advanceTimeBy(3100)
        assertEquals(WahaSessionNormalizer.STATUS_SCAN_QR_CODE, vm.uiState.value.wahaSessionStatus)
        assertTrue(vm.uiState.value.isPollingWahaStatus)

        // Poll 2 -> WORKING -> normalized CONNECTED
        testDispatcher.scheduler.advanceTimeBy(3000)
        testDispatcher.scheduler.advanceTimeBy(100)
        assertEquals(WahaSessionNormalizer.STATUS_CONNECTED, vm.uiState.value.wahaSessionStatus)
        assertEquals("201012345678", vm.uiState.value.wahaConnectedPhone)
        assertNull(vm.uiState.value.pairingCode)
        assertFalse(vm.uiState.value.isPollingWahaStatus)
        assertTrue(teacherRepository.fetchCount.get() > fetchesBeforeLink)

        // Scenario 4: Polling stops completely after CONNECTED (zero further requests)
        val countAfterConnected = captured.size
        testDispatcher.scheduler.advanceTimeBy(30_000)
        assertEquals(countAfterConnected, captured.size)
    }

    // 5. التعامل مع STARTING دون خطأ وإظهار حالة الانتظار واستمرار الفحص + timeout -> continueWahaPolling
    @Test
    fun scenario05_startingStatusShowsWaitingContinuesPollingAndTimeoutSupportsContinue() = runTest {
        val captured = CopyOnWriteArrayList<CapturedRequest>()
        var checkIdx = 0
        val client = createDynamicClient(captured) { _, action, _, request ->
            when (action) {
                "START" -> jsonResponse(
                    request, 200,
                    """{"success":false,"status":"STARTING","session_status":"STARTING","message":"Starting session"}"""
                )
                "GET_QR" -> {
                    checkIdx++
                    when (checkIdx) {
                        1 -> jsonResponse(
                            request, 200,
                            """{"success":true,"status":"STARTING","session_status":"STARTING"}"""
                        )
                        else -> jsonResponse(
                            request, 200,
                            """{"success":true,"status":"SCAN_QR_CODE","session_status":"SCAN_QR_CODE","qr":{"data":"qr_after_starting"}}"""
                        )
                    }
                }
                else -> {
                    if (checkIdx < 2) {
                        jsonResponse(
                            request, 200,
                            """{"reachable":true,"session_exists":true,"status":200,"session_status":"STARTING","whatsapp_connected":false,"success":false}"""
                        )
                    } else {
                        jsonResponse(
                            request, 200,
                            """{"reachable":true,"session_exists":true,"status":200,"session_status":"WORKING","whatsapp_connected":true,"connected_phone":"201099988877","success":true}"""
                        )
                    }
                }
            }
        }

        val vm = createVm(client, maxPollAttempts = 2)
        testDispatcher.scheduler.advanceUntilIdle()

        vm.openWahaPairingDialog()
        testDispatcher.scheduler.advanceTimeBy(100)
        vm.selectPairingTab("QR")
        testDispatcher.scheduler.advanceTimeBy(100)

        assertEquals(WahaSessionNormalizer.STATUS_STARTING, vm.uiState.value.wahaSessionStatus)
        assertNull(vm.uiState.value.wahaPairingError)
        assertTrue(vm.uiState.value.isPollingWahaStatus)

        // Cycle 1: still STARTING
        testDispatcher.scheduler.advanceTimeBy(3100)
        assertEquals(WahaSessionNormalizer.STATUS_STARTING, vm.uiState.value.wahaSessionStatus)
        assertTrue(vm.uiState.value.isPollingWahaStatus)

        // Cycle 2 (hits maxPollAttempts = 2): QR loads, timeout flag marks pause after max cycles
        testDispatcher.scheduler.advanceTimeBy(3000)
        assertEquals(WahaSessionNormalizer.STATUS_SCAN_QR_CODE, vm.uiState.value.wahaSessionStatus)
        assertEquals("qr_after_starting", vm.uiState.value.wahaQrBase64)
        assertTrue(vm.uiState.value.isPollingTimedOut)
        assertFalse(vm.uiState.value.isPollingWahaStatus)

        // User taps continueWahaPolling() -> immediately checks TEST_WAHA_CONNECTION and detects WORKING -> CONNECTED!
        vm.continueWahaPolling()
        testDispatcher.scheduler.advanceTimeBy(100)
        assertEquals(WahaSessionNormalizer.STATUS_CONNECTED, vm.uiState.value.wahaSessionStatus)
        assertEquals("201099988877", vm.uiState.value.wahaConnectedPhone)
        assertFalse(vm.uiState.value.isPollingWahaStatus)
        assertFalse(vm.uiState.value.isPollingTimedOut)
    }

    // 6. التعامل مع فشل فحص الحالة أو خطأ الخادم وإتاحة إعادة المحاولة دون تكرار Polling
    @Test
    fun scenario06_serverErrorStopsAfterConsecutiveFailuresAndRetryWorksWithoutDuplicatePolling() = runTest {
        val captured = CopyOnWriteArrayList<CapturedRequest>()
        var failMode = true
        val client = createDynamicClient(captured) { _, action, _, request ->
            if (failMode && action == "TEST_WAHA_CONNECTION") {
                jsonResponse(request, 500, """{"message":"خطأ داخلي في الخادم"}""")
            } else {
                jsonResponse(
                    request, 200,
                    """{"reachable":true,"session_exists":true,"status":200,"session_status":"SCAN_QR_CODE","whatsapp_connected":false,"success":false}"""
                )
            }
        }

        val vm = createVm(client)
        testDispatcher.scheduler.advanceUntilIdle()
        vm.startWahaPolling()

        // 3 consecutive HTTP 500 responses stop polling cleanly
        testDispatcher.scheduler.advanceTimeBy(9500)
        assertFalse(vm.uiState.value.isPollingWahaStatus)
        assertFalse(WahaSessionNormalizer.isConnected(vm.uiState.value.wahaSessionStatus))
        assertEquals("خطأ داخلي في الخادم", vm.uiState.value.wahaStatusError)

        // Retry when server recovers
        captured.clear()
        failMode = false
        vm.checkStatusImmediately(resumePollingIfWaiting = true)
        testDispatcher.scheduler.advanceTimeBy(100)
        assertNull(vm.uiState.value.wahaStatusError)
        assertEquals(WahaSessionNormalizer.STATUS_SCAN_QR_CODE, vm.uiState.value.wahaSessionStatus)
        assertTrue(vm.uiState.value.isPollingWahaStatus)

        // Only 1 request per 3000ms interval (no duplicate polling!)
        val countBeforeInterval = captured.size
        testDispatcher.scheduler.advanceTimeBy(3100)
        assertEquals(countBeforeInterval + 1, captured.size)
        vm.stopWahaPolling()
    }

    // 7. العودة من التطبيق الآخر / ON_RESUME تفحص الحالة فورًا وتعرض متصل مباشرة أو توقف Polling عند ON_STOP
    @Test
    fun scenario07_lifecycleResumeFetchesLiveStatusAndStopCancelsPolling() = runTest {
        val captured = CopyOnWriteArrayList<CapturedRequest>()
        var remoteStatus = "SCAN_QR_CODE"
        val client = createDynamicClient(captured) { _, action, _, request ->
            if (action == "REQUEST_PAIRING_CODE") {
                jsonResponse(request, 200, """{"success":true,"code":"RESU-1111","status":"SCAN_QR_CODE"}""")
            } else {
                val connected = remoteStatus == "CONNECTED"
                jsonResponse(
                    request, 200,
                    """{"reachable":true,"session_exists":true,"status":200,"session_name":"teacher_teacher_1","session_status":"$remoteStatus","whatsapp_connected":$connected,"connected_phone":"201055544433","success":$connected}"""
                )
            }
        }

        val vm = createVm(client)
        val lifecycleOwner = FakeLifecycleOwner()
        lifecycleOwner.handleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleOwner.handleEvent(Lifecycle.Event.ON_START)
        lifecycleOwner.handleEvent(Lifecycle.Event.ON_RESUME)

        composeRule.setContent {
            StudentManagerTheme {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.lifecycle.compose.LocalLifecycleOwner provides lifecycleOwner
                ) {
                    MoreScreen(viewModel = vm)
                }
            }
        }

        // Open dialog and request pairing code
        vm.openWahaPairingDialog()
        vm.onPairingPhoneNumberChange("01012345678")
        vm.requestPairingCode()
        testDispatcher.scheduler.advanceTimeBy(100)
        composeRule.waitForIdle()
        assertTrue(vm.uiState.value.isPollingWahaStatus)

        // Teacher leaves to WhatsApp app -> ON_STOP cancels polling
        composeRule.runOnUiThread {
            lifecycleOwner.handleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleOwner.handleEvent(Lifecycle.Event.ON_STOP)
        }
        composeRule.waitForIdle()
        assertFalse(vm.uiState.value.isPollingWahaStatus)

        val requestsBeforeResume = captured.size
        testDispatcher.scheduler.advanceTimeBy(9000)
        assertEquals(requestsBeforeResume, captured.size)

        // Meanwhile teacher completed linking in WhatsApp; returns -> ON_RESUME checks live status immediately
        remoteStatus = "CONNECTED"
        composeRule.runOnUiThread {
            lifecycleOwner.handleEvent(Lifecycle.Event.ON_START)
            lifecycleOwner.handleEvent(Lifecycle.Event.ON_RESUME)
        }
        testDispatcher.scheduler.advanceTimeBy(100)
        composeRule.waitForIdle()

        // Must immediately show connected without calling START / REQUEST_PAIRING_CODE again!
        assertEquals(WahaSessionNormalizer.STATUS_CONNECTED, vm.uiState.value.wahaSessionStatus)
        assertFalse(vm.uiState.value.isPollingWahaStatus)
        assertEquals("TEST_WAHA_CONNECTION", captured.last().action)
        composeRule.onNodeWithText("WhatsApp متصل ✓").assertIsDisplayed()
        composeRule.onNodeWithText("الرقم المرتبط: 201055544433").assertIsDisplayed()
    }

    // 8. عدم إنشاء Polling مكرر عند استدعاءات متكررة لـ checkStatusImmediately / startWahaPolling / selectPairingTab
    @Test
    fun scenario08_repeatedChecksAndTabSwitchesNeverCreateDuplicatePolling() = runTest {
        val captured = CopyOnWriteArrayList<CapturedRequest>()
        val client = createDynamicClient(captured) { _, action, _, request ->
            when (action) {
                "START", "GET_QR" -> jsonResponse(
                    request, 200,
                    """{"success":true,"status":"SCAN_QR_CODE","qr":{"data":"qr_code_1"}}"""
                )
                else -> jsonResponse(
                    request, 200,
                    """{"reachable":true,"session_exists":true,"status":200,"session_status":"SCAN_QR_CODE","whatsapp_connected":false,"success":false}"""
                )
            }
        }

        val vm = createVm(client)
        testDispatcher.scheduler.advanceUntilIdle()
        vm.openWahaPairingDialog()
        testDispatcher.scheduler.advanceTimeBy(100)

        vm.selectPairingTab("QR")
        testDispatcher.scheduler.advanceTimeBy(100)
        vm.selectPairingTab("CODE")
        vm.selectPairingTab("QR")
        vm.startWahaPolling()
        vm.startWahaPolling()
        vm.checkStatusImmediately(resumePollingIfWaiting = true)
        testDispatcher.scheduler.advanceTimeBy(100)

        captured.clear()
        testDispatcher.scheduler.advanceTimeBy(9100) // Exactly 3 cycles of 3000ms
        assertEquals(3, captured.size)
        vm.stopWahaPolling()
    }

    // 9. منع استجابة متأخرة قديمة من الكتابة فوق حالة عملية أحدث أو جلسة معلم مختلف
    @Test
    fun scenario09_staleSlowResponseCannotOverwriteNewerPairingOrWrongTeacherSession() = runTest {
        val captured = CopyOnWriteArrayList<CapturedRequest>()
        val callNum = AtomicInteger(0)
        val client = createDynamicClient(captured) { idx, action, _, request ->
            val currentCall = callNum.incrementAndGet()
            if (action == "START" && idx == 1) {
                // Slow first START response arriving after a newer REQUEST_PAIRING_CODE!
                Thread.sleep(250)
                jsonResponse(request, 200, """{"success":true,"status":"STOPPED","session_name":"teacher_teacher_1"}""")
            } else if (action == "REQUEST_PAIRING_CODE") {
                jsonResponse(request, 200, """{"success":true,"code":"FRESH-2026","status":"SCAN_QR_CODE","session_name":"teacher_teacher_1"}""")
            } else if (currentCall >= 3) {
                // Mismatched teacher session_name from another account must be rejected
                jsonResponse(request, 200, """{"reachable":true,"session_exists":true,"status":200,"session_name":"teacher_other_teacher","session_status":"CONNECTED","whatsapp_connected":true,"connected_phone":"999999999","success":true}""")
            } else {
                jsonResponse(request, 200, """{"success":true,"status":"SCAN_QR_CODE"}""")
            }
        }

        val ioPoolDispatcher = Dispatchers.IO
        val vm = MoreViewModel(
            settingsRepository = settingsRepository,
            gradeRepository = gradeRepository,
            teacherRepository = teacherRepository,
            okHttpClient = client,
            ioDispatcher = ioPoolDispatcher,
            runInitialCheck = false,
            edgeFunctionUrl = "https://example.supabase.co/functions/v1/waha-session",
            pollIntervalMs = 3_000L,
            maxPollAttempts = 50
        )
        testDispatcher.scheduler.advanceUntilIdle()

        // Launch slow START (call 1)
        vm.startWaha()
        Thread.sleep(40)
        // Immediately supersede with REQUEST_PAIRING_CODE (call 2, bumps operationGeneration)
        vm.onPairingPhoneNumberChange("01012345678")
        vm.requestPairingCode()

        // Wait for both HTTP calls to complete
        val deadline = System.currentTimeMillis() + 3000
        while (vm.uiState.value.pairingCode == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
            testDispatcher.scheduler.advanceTimeBy(20)
        }
        Thread.sleep(300)
        testDispatcher.scheduler.advanceTimeBy(50)

        // Newer pairing state MUST remain intact and NOT overwritten by stale STOPPED
        assertEquals("FRESH-2026", vm.uiState.value.pairingCode)
        assertEquals(WahaSessionNormalizer.STATUS_SCAN_QR_CODE, vm.uiState.value.wahaSessionStatus)

        // Now trigger check with mismatched session_name -> must be ignored!
        vm.checkStatusImmediately(resumePollingIfWaiting = false)
        Thread.sleep(150)
        testDispatcher.scheduler.advanceTimeBy(50)
        assertFalse(WahaSessionNormalizer.isConnected(vm.uiState.value.wahaSessionStatus))
        vm.stopWahaPolling()
    }

    // 10. عدم ظهور حالة متصل أبدًا عند انقطاع الإنترنت أو فشل التحقق (حتى لو كانت الحالة السابقة CONNECTED)
    @Test
    fun scenario10_offlineAndReachableFalseNeverShowConnectedAndExposeRetryInUi() = runTest {
        val captured = CopyOnWriteArrayList<CapturedRequest>()
        var mode = "CONNECTED"
        val client = createDynamicClient(captured) { _, _, _, request ->
            when (mode) {
                "CONNECTED" -> jsonResponse(
                    request, 200,
                    """{"reachable":true,"session_exists":true,"status":200,"session_name":"teacher_teacher_1","session_status":"CONNECTED","whatsapp_connected":true,"connected_phone":"201012345678","success":true}"""
                )
                "UNREACHABLE" -> jsonResponse(
                    request, 200,
                    """{"reachable":false,"session_exists":false,"status":0,"session_status":"NOT_FOUND","whatsapp_connected":false,"success":false,"message":"خادم واتساب غير متاح"}"""
                )
                else -> throw IOException("No network connection")
            }
        }

        val vm = createVm(client)
        composeRule.setContent {
            StudentManagerTheme {
                MoreScreen(viewModel = vm)
            }
        }

        // First verify connected
        vm.checkStatusImmediately(resumePollingIfWaiting = false)
        testDispatcher.scheduler.advanceTimeBy(100)
        composeRule.waitForIdle()
        assertEquals(WahaSessionNormalizer.STATUS_CONNECTED, vm.uiState.value.wahaSessionStatus)

        // Next, WAHA becomes unreachable -> MUST NOT stay CONNECTED
        mode = "UNREACHABLE"
        vm.openWahaPairingDialog()
        testDispatcher.scheduler.advanceTimeBy(100)
        composeRule.waitForIdle()

        assertFalse(WahaSessionNormalizer.isConnected(vm.uiState.value.wahaSessionStatus))
        assertEquals(WahaSessionNormalizer.STATUS_NETWORK_ERROR, vm.uiState.value.wahaSessionStatus)
        composeRule.onNodeWithTag("waha_status_error_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("retry_waha_status_button").assertIsDisplayed()

        // Next, full offline IOException -> MUST NOT show connected
        mode = "OFFLINE"
        composeRule.onNodeWithTag("retry_waha_status_button").performClick()
        testDispatcher.scheduler.advanceTimeBy(100)
        composeRule.waitForIdle()

        assertFalse(WahaSessionNormalizer.isConnected(vm.uiState.value.wahaSessionStatus))
        assertEquals(WahaSessionNormalizer.STATUS_NETWORK_ERROR, vm.uiState.value.wahaSessionStatus)
        assertTrue(vm.uiState.value.wahaStatusError?.contains("الإنترنت") == true)
    }

    // 11. استخراج ملخص التشخيص وحماية الجلسة من أي Logout تلقائي عند FAILED أو requires_reauth
    @Test
    fun scenario11_failedWithRequiresReauthNeverAutoLogsOutAndShowsDiagnostics() = runTest {
        val captured = CopyOnWriteArrayList<CapturedRequest>()
        val client = createDynamicClient(captured) { _, action, _, request ->
            if (action == "START") {
                jsonResponse(
                    request, 502,
                    """{
                        "success":false,
                        "status":"FAILED",
                        "session_status":"FAILED",
                        "raw_session_status":"FAILED",
                        "waha_http_status":422,
                        "waha_version":"2026.2.1",
                        "waha_engine":"NOWEB",
                        "requires_reauth":true,
                        "next_action":"CONFIRM_LOGOUT_AND_START",
                        "diagnostic":{"failure_reason":"logged out on device","waha_http_status":422},
                        "message":"تعذرت إعادة تشغيل جلسة واتساب (logged out on device)"
                    }"""
                )
            } else {
                jsonResponse(
                    request, 200,
                    """{"reachable":true,"session_exists":true,"status":200,"session_name":"teacher_teacher_1","session_status":"FAILED","raw_session_status":"FAILED","waha_version":"2026.2.1","waha_engine":"NOWEB","requires_reauth":true,"diagnostic":{"failure_reason":"logged out on device"},"whatsapp_connected":false,"success":false,"message":"WAHA session is in FAILED state: logged out on device"}"""
                )
            }
        }

        val vm = createVm(client)
        composeRule.setContent {
            StudentManagerTheme {
                MoreScreen(viewModel = vm)
            }
        }

        vm.openWahaPairingDialog()
        testDispatcher.scheduler.advanceTimeBy(100)
        composeRule.waitForIdle()

        assertEquals(WahaSessionNormalizer.STATUS_FAILED, vm.uiState.value.wahaSessionStatus)
        assertTrue(vm.uiState.value.wahaRequiresReauth)
        assertFalse(vm.uiState.value.showWahaReauthConfirmDialog)
        val summary = vm.uiState.value.wahaDiagnosticSummary ?: ""
        assertTrue(summary.contains("NOWEB"))
        assertTrue(summary.contains("2026.2.1"))
        assertTrue(summary.contains("logged out on device"))

        // CRITICAL: Never automatically calls LOGOUT or REINIT_AFTER_CONFIRMATION!
        assertFalse(captured.any { it.action == "LOGOUT" || it.action == "REINIT_AFTER_CONFIRMATION" })

        composeRule.onNodeWithTag("waha_status_error_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("waha_diagnostic_summary").assertIsDisplayed()
        composeRule.onNodeWithTag("request_waha_reinit_button").assertIsDisplayed()
    }

    // 12. المرحلة الثالثة: طلب تأكيد المدرس قبل فصل الجلسة وإرسال REINIT_AFTER_CONFIRMATION فقط بعد الموافقة الصريحة
    @Test
    fun scenario12_reinitRequiresExplicitTeacherConfirmationBeforeDispatching() = runTest {
        val captured = CopyOnWriteArrayList<CapturedRequest>()
        val client = createDynamicClient(captured) { _, action, _, request ->
            when (action) {
                "REINIT_AFTER_CONFIRMATION" -> jsonResponse(
                    request, 200,
                    """{"success":true,"reinitialized":true,"status":"SCAN_QR_CODE","session_status":"SCAN_QR_CODE","session_name":"teacher_teacher_1","qr":{"data":"fresh_qr_1"}}"""
                )
                else -> jsonResponse(
                    request, 200,
                    """{"reachable":true,"session_exists":true,"status":200,"session_name":"teacher_teacher_1","session_status":"FAILED","raw_session_status":"FAILED","requires_reauth":true,"diagnostic":{"failure_reason":"conflict"},"whatsapp_connected":false,"success":false,"message":"Session FAILED"}"""
                )
            }
        }

        val vm = createVm(client)
        composeRule.setContent {
            StudentManagerTheme {
                MoreScreen(viewModel = vm)
            }
        }

        vm.openWahaPairingDialog()
        testDispatcher.scheduler.advanceTimeBy(100)
        composeRule.waitForIdle()

        // Tap reinit button -> opens confirmation dialog, ZERO logout/reinit network calls yet
        composeRule.onNodeWithTag("request_waha_reinit_button").performClick()
        composeRule.waitForIdle()
        assertTrue(vm.uiState.value.showWahaReauthConfirmDialog)
        composeRule.onNodeWithTag("waha_reauth_confirm_dialog").assertIsDisplayed()
        assertFalse(captured.any { it.action == "REINIT_AFTER_CONFIRMATION" || it.action == "LOGOUT" })

        // Cancel -> dismisses dialog with ZERO network calls
        composeRule.onNodeWithTag("cancel_waha_reauth_button").performClick()
        composeRule.waitForIdle()
        assertFalse(vm.uiState.value.showWahaReauthConfirmDialog)
        assertFalse(captured.any { it.action == "REINIT_AFTER_CONFIRMATION" || it.action == "LOGOUT" })

        // Open again and explicitly confirm -> sends REINIT_AFTER_CONFIRMATION with confirm_logout=true
        composeRule.onNodeWithTag("request_waha_reinit_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("confirm_waha_reauth_button").performClick()
        testDispatcher.scheduler.advanceTimeBy(100)
        composeRule.waitForIdle()

        val reinitReq = captured.firstOrNull { it.action == "REINIT_AFTER_CONFIRMATION" }
        assertTrue(reinitReq != null)
        assertTrue(reinitReq!!.payload.optBoolean("confirm_logout", false))
        assertEquals(WahaSessionNormalizer.STATUS_SCAN_QR_CODE, vm.uiState.value.wahaSessionStatus)
        assertEquals("fresh_qr_1", vm.uiState.value.wahaQrBase64)
        vm.stopWahaPolling()
    }

    // 13. حالات PASSKEY_REQUIRED / PASSKEY_CONFIRMATION_REQUIRED والحالات غير المعروفة لا تتحول إلى CONNECTED أو FAILED
    @Test
    fun scenario13_passkeyAndUnknownFutureStatesNeverConvertToConnectedOrFailed() = runTest {
        assertEquals(
            WahaSessionNormalizer.STATUS_PASSKEY_REQUIRED,
            WahaSessionNormalizer.normalize("PASSKEY_REQUIRED", whatsappConnected = false, reachable = true)
        )
        assertEquals(
            WahaSessionNormalizer.STATUS_PASSKEY_CONFIRMATION_REQUIRED,
            WahaSessionNormalizer.normalize("PASSKEY_CONFIRMATION_REQUIRED", whatsappConnected = false, reachable = true)
        )
        assertEquals(
            "FUTURE_CUSTOM_STATE",
            WahaSessionNormalizer.normalize("FUTURE_CUSTOM_STATE", whatsappConnected = true, reachable = true)
        )
        assertTrue(WahaSessionNormalizer.isWaitingForPairing(WahaSessionNormalizer.STATUS_PASSKEY_REQUIRED))
        assertTrue(WahaSessionNormalizer.isPasskeyRequired(WahaSessionNormalizer.STATUS_PASSKEY_CONFIRMATION_REQUIRED))
        assertFalse(WahaSessionNormalizer.isKnownStatus("FUTURE_CUSTOM_STATE"))
        assertFalse(WahaSessionNormalizer.isConnected("FUTURE_CUSTOM_STATE"))
        assertFalse(WahaSessionNormalizer.isError("FUTURE_CUSTOM_STATE"))

        val captured = CopyOnWriteArrayList<CapturedRequest>()
        var mode = "PASSKEY"
        val client = createDynamicClient(captured) { _, _, _, request ->
            when (mode) {
                "PASSKEY" -> jsonResponse(
                    request, 200,
                    """{"reachable":true,"session_exists":true,"status":"PASSKEY_REQUIRED","session_status":"PASSKEY_REQUIRED","raw_session_status":"PASSKEY_REQUIRED","session_name":"teacher_teacher_1","whatsapp_connected":false,"success":true}"""
                )
                else -> jsonResponse(
                    request, 200,
                    """{"reachable":true,"session_exists":true,"status":"FUTURE_CUSTOM_STATE","session_status":"FUTURE_CUSTOM_STATE","raw_session_status":"FUTURE_CUSTOM_STATE","session_name":"teacher_teacher_1","whatsapp_connected":false,"success":false,"message":"أرجع خادم واتساب حالة غير معروفة (FUTURE_CUSTOM_STATE)."}"""
                )
            }
        }

        val vm = createVm(client)
        composeRule.setContent {
            StudentManagerTheme {
                MoreScreen(viewModel = vm)
            }
        }

        vm.openWahaPairingDialog()
        testDispatcher.scheduler.advanceTimeBy(100)
        composeRule.waitForIdle()
        assertEquals(WahaSessionNormalizer.STATUS_PASSKEY_REQUIRED, vm.uiState.value.wahaSessionStatus)
        composeRule.onNodeWithTag("waha_starting_banner").assertIsDisplayed()

        mode = "FUTURE"
        vm.checkStatusImmediately(resumePollingIfWaiting = false)
        testDispatcher.scheduler.advanceTimeBy(100)
        composeRule.waitForIdle()
        assertEquals("FUTURE_CUSTOM_STATE", vm.uiState.value.wahaSessionStatus)
        assertFalse(WahaSessionNormalizer.isConnected(vm.uiState.value.wahaSessionStatus))
        assertFalse(vm.uiState.value.wahaRequiresReauth)
        vm.stopWahaPolling()
    }

    // 14. منع تكرار عمليات START / REINIT المتزامنة عند الضغط المزدوج
    @Test
    fun scenario14_concurrentStartWahaAndReinitArePreventedOnDoubleTap() = runTest {
        val captured = CopyOnWriteArrayList<CapturedRequest>()
        val client = createDynamicClient(captured) { _, action, _, request ->
            when (action) {
                "START" -> {
                    Thread.sleep(150)
                    jsonResponse(
                        request, 200,
                        """{"success":true,"status":"SCAN_QR_CODE","session_status":"SCAN_QR_CODE","session_name":"teacher_teacher_1","qr":{"data":"qr_1"}}"""
                    )
                }
                "REINIT_AFTER_CONFIRMATION" -> {
                    Thread.sleep(150)
                    jsonResponse(
                        request, 200,
                        """{"success":true,"reinitialized":true,"status":"SCAN_QR_CODE","session_status":"SCAN_QR_CODE","session_name":"teacher_teacher_1","qr":{"data":"qr_2"}}"""
                    )
                }
                else -> jsonResponse(
                    request, 200,
                    """{"reachable":true,"session_exists":true,"status":"SCAN_QR_CODE","session_status":"SCAN_QR_CODE","session_name":"teacher_teacher_1","whatsapp_connected":false,"success":true}"""
                )
            }
        }

        val vm = MoreViewModel(
            settingsRepository = settingsRepository,
            gradeRepository = gradeRepository,
            teacherRepository = teacherRepository,
            okHttpClient = client,
            ioDispatcher = Dispatchers.IO,
            runInitialCheck = false,
            edgeFunctionUrl = "https://example.supabase.co/functions/v1/waha-session",
            pollIntervalMs = 3_000L,
            maxPollAttempts = 50
        )
        testDispatcher.scheduler.advanceUntilIdle()

        // Double tap startWaha rapidly
        vm.startWaha()
        vm.startWaha()
        testDispatcher.scheduler.runCurrent()
        // Wait for single START request to finish
        val startDeadline = System.currentTimeMillis() + 3000
        while (vm.uiState.value.isStartingWaha && System.currentTimeMillis() < startDeadline) {
            Thread.sleep(20)
            testDispatcher.scheduler.runCurrent()
        }
        assertEquals(1, captured.count { it.action == "START" })
        vm.stopWahaPolling()

        // Double tap confirmWahaReauthAndRestart rapidly
        vm.confirmWahaReauthAndRestart()
        vm.confirmWahaReauthAndRestart()
        testDispatcher.scheduler.runCurrent()
        val reinitDeadline = System.currentTimeMillis() + 3000
        while (vm.uiState.value.isReinitializingWaha && System.currentTimeMillis() < reinitDeadline) {
            Thread.sleep(20)
            testDispatcher.scheduler.runCurrent()
        }
        assertEquals(1, captured.count { it.action == "REINIT_AFTER_CONFIRMATION" })
        vm.stopWahaPolling()
    }
}
