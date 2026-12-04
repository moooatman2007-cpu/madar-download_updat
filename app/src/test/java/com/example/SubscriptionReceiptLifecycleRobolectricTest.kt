package com.example

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.SubscriptionPlan
import com.example.core.model.Teacher
import com.example.core.model.TeacherSubscription
import com.example.core.model.TeacherSubscriptionRequest
import com.example.data.repository.ReceiptWhatsAppSendParams
import com.example.data.repository.SubmitSubscriptionResult
import com.example.data.repository.SubscriptionRepository
import com.example.data.repository.TeacherRepository
import com.example.ui.subscription.ReceiptUploadState
import com.example.ui.subscription.SubscriptionPlansScreen
import com.example.ui.subscription.SubscriptionPlansViewModel
import com.example.ui.theme.StudentManagerTheme
import com.example.util.ProcessedReceipt
import com.example.util.ReceiptFileProcessor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import android.os.Looper
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SubscriptionReceiptLifecycleRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val freePlan = SubscriptionPlan(
        id = "plan-free",
        code = "free",
        name = "مجاني",
        monthlyPrice = 0.0,
        studentLimit = 20,
        isActive = true
    )

    private val proPlan = SubscriptionPlan(
        id = "plan-pro",
        code = "pro",
        name = "احترافي",
        monthlyPrice = 499.0,
        studentLimit = 500,
        isActive = true
    )

    private class FakeTeacherRepo : TeacherRepository {
        private val teacher = Teacher(
            id = "teacher-1",
            email = "teacher@example.com",
            fullName = "أحمد محمود",
            phoneNumber = "01055566677",
            accountStatus = "active",
            planId = "plan-free",
            subscriptionStatus = "active"
        )
        override fun getCurrentTeacher(): Flow<Teacher?> = MutableStateFlow(teacher)
        override suspend fun fetchCurrentTeacher(): Teacher? = teacher
        override suspend fun updateTeacherProfile(
            fullName: String,
            phoneNumber: String?,
            subject: String?,
            centerName: String?,
            educationalStage: String?,
            avatarUrl: String?
        ): Result<Teacher> = Result.success(teacher)
        override suspend fun uploadAvatar(bytes: ByteArray, fileName: String, mimeType: String): Result<String> =
            Result.success("avatar.jpg")
        override suspend fun deleteAvatar(): Result<Unit> = Result.success(Unit)
    }

    private class RecordingSubscriptionRepo(
        private val plans: List<SubscriptionPlan>,
        var uploadHandler: suspend (ByteArray, String, String, String) -> Result<String> = { _, fileName, teacherId, _ ->
            Result.success("$teacherId/$fileName")
        },
        var submitHandler: suspend (String, String, String, String, String?, String, String) -> Result<SubmitSubscriptionResult> = { _, _, _, _, _, _, _ ->
            Result.success(
                SubmitSubscriptionResult(
                    success = true,
                    requestId = "req-101",
                    status = "pending",
                    durationDays = 30,
                    price = 499.0
                )
            )
        }
    ) : SubscriptionRepository {
        val uploadCallCount = AtomicInteger(0)
        val submitCallCount = AtomicInteger(0)
        val deletedReceiptPaths = mutableListOf<String>()
        val submittedIdempotencyKeys = mutableListOf<String>()
        var lastUploadedBytes: ByteArray? = null
        var lastUploadedMime: String? = null
        var lastSubmittedReceiptPath: String? = null
        var lastSubmittedPlanId: String? = null
        var lastSubmittedPayerPhone: String? = null
        var lastSubmittedReceiptParams: ReceiptWhatsAppSendParams? = null

        override suspend fun getPlans(): List<SubscriptionPlan> = plans
        override suspend fun getCurrentSubscription(teacherId: String): TeacherSubscription? = null
        override suspend fun getPendingRequest(teacherId: String): TeacherSubscriptionRequest? = null
        override suspend fun getRequestHistory(teacherId: String): List<TeacherSubscriptionRequest> = emptyList()

        override suspend fun uploadReceipt(
            bytes: ByteArray,
            fileName: String,
            teacherId: String,
            mimeType: String
        ): Result<String> {
            uploadCallCount.incrementAndGet()
            lastUploadedBytes = bytes
            lastUploadedMime = mimeType
            return uploadHandler(bytes, fileName, teacherId, mimeType)
        }

        override suspend fun deleteReceipt(receiptPath: String): Result<Unit> {
            deletedReceiptPaths.add(receiptPath)
            return Result.success(Unit)
        }

        override suspend fun submitSubscriptionRequestWithReceipt(
            params: ReceiptWhatsAppSendParams
        ): Result<SubmitSubscriptionResult> {
            submitCallCount.incrementAndGet()
            submittedIdempotencyKeys.add(params.idempotencyKey)
            lastSubmittedPlanId = params.planId
            lastSubmittedPayerPhone = params.payerPhone
            lastSubmittedReceiptPath = "whatsapp://prepared"
            lastSubmittedReceiptParams = params
            return submitHandler(
                params.planId,
                params.billingPeriod,
                "vodafone_cash",
                params.payerPhone,
                params.transferReference,
                "whatsapp://prepared",
                params.idempotencyKey
            )
        }

        override suspend fun submitSubscriptionRequest(
            planId: String,
            billingPeriod: String,
            paymentMethod: String,
            payerPhone: String,
            transferReference: String?,
            receiptPath: String,
            idempotencyKey: String
        ): Result<SubmitSubscriptionResult> {
            submitCallCount.incrementAndGet()
            submittedIdempotencyKeys.add(idempotencyKey)
            lastSubmittedPlanId = planId
            lastSubmittedPayerPhone = payerPhone
            lastSubmittedReceiptPath = receiptPath
            return submitHandler(
                planId,
                billingPeriod,
                paymentMethod,
                payerPhone,
                transferReference,
                receiptPath,
                idempotencyKey
            )
        }
    }

    private class FakePickerRegistryOwner(
        private val uriProvider: (contract: ActivityResultContract<*, *>, input: Any?) -> Uri?
    ) : ActivityResultRegistryOwner {
        var launchCount = 0
        var lastContract: ActivityResultContract<*, *>? = null
        var lastInput: Any? = null

        override val activityResultRegistry: ActivityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?
            ) {
                launchCount++
                lastContract = contract
                lastInput = input
                @Suppress("UNCHECKED_CAST")
                val result = uriProvider(contract, input) as O
                dispatchResult(requestCode, result)
            }
        }
    }

    @Before
    fun clearFileProviderCache() {
        try {
            val field = FileProvider::class.java.getDeclaredField("sCache")
            field.isAccessible = true
            (field.get(null) as? MutableMap<*, *>)?.clear()
        } catch (_: Exception) {
        }
    }

    private fun createTempPngUri(fileName: String = "receipt_sample.png", width: Int = 160, height: Int = 100): Pair<File, Uri> {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()

        val dir = File(context.cacheDir, "subscription_receipts").apply { mkdirs() }
        val file = File(dir, fileName).apply { writeBytes(out.toByteArray()) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return file to uri
    }

    private fun createTempTextUri(fileName: String = "notes.txt"): Pair<File, Uri> {
        val dir = File(context.cacheDir, "subscription_receipts").apply { mkdirs() }
        val file = File(dir, fileName).apply { writeText("unsupported plain text file") }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return file to uri
    }

    private fun scrollToTag(tag: String) {
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag(tag))
        composeTestRule.waitForIdle()
    }

    // 1. اختبار فتح أداة اختيار الصورة واختيار صورة
    // 2. اختبار استقبال URI صالح
    // 3. اختبار عرض معاينة الصورة المختارة في Compose
    @Test
    fun `test 1_2_3_open_picker_select_image_receive_valid_uri_and_display_preview`() {
        val (imgFile, imgUri) = createTempPngUri("vodafone_receipt.png")
        val repo = RecordingSubscriptionRepo(listOf(freePlan, proPlan))
        val vm = SubscriptionPlansViewModel(repo, FakeTeacherRepo(), ioDispatcher = Dispatchers.Unconfined)
        val pickerRegistry = FakePickerRegistryOwner { _, _ -> imgUri }

        try {
            composeTestRule.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides pickerRegistry) {
                    StudentManagerTheme {
                        SubscriptionPlansScreen(onNavigateBack = {}, viewModel = vm)
                    }
                }
            }

            composeTestRule.waitUntil(5_000L) { !vm.uiState.value.isLoading }
            composeTestRule.waitForIdle()

            scrollToTag("select_plan_button_pro")
            composeTestRule.onNodeWithTag("select_plan_button_pro").performClick()
            composeTestRule.waitForIdle()

            scrollToTag("pick_receipt_button")
            composeTestRule.onNodeWithTag("receipt_status_idle").assertIsDisplayed()
            composeTestRule.onNodeWithTag("pick_receipt_button").performClick()

            composeTestRule.waitUntil(5_000L) {
                vm.uiState.value.receiptUploadState is ReceiptUploadState.Selected
            }
            composeTestRule.waitForIdle()

            assertEquals(1, pickerRegistry.launchCount)
            assertTrue(pickerRegistry.lastContract is ActivityResultContracts.PickVisualMedia)
            assertTrue(pickerRegistry.lastInput is PickVisualMediaRequest)
            // Selection alone must not prematurely upload or unlock submit
            assertEquals(0, repo.uploadCallCount.get())

            val selectedState = vm.uiState.value.receiptUploadState as ReceiptUploadState.Selected
            assertEquals("vodafone_receipt.png", selectedState.displayName)
            assertEquals(ReceiptFileProcessor.MIME_PNG, selectedState.mimeType)
            assertEquals(imgUri.toString(), selectedState.selectedUriString)
            assertTrue(selectedState.sizeBytes > 0L)
            assertNotNull(selectedState.cacheFilePath)

            scrollToTag("receipt_preview_row")
            composeTestRule.onNodeWithTag("receipt_thumbnail_image").assertIsDisplayed()
            composeTestRule.onNodeWithTag("receipt_file_name").assertIsDisplayed()
            composeTestRule.onNodeWithText("vodafone_receipt.png").assertIsDisplayed()
            composeTestRule.onNodeWithTag("receipt_status_selected").assertIsDisplayed()
            composeTestRule.onNodeWithTag("upload_receipt_button").assertIsDisplayed()

            scrollToTag("submit_subscription_button")
            composeTestRule.onNodeWithTag("submit_subscription_button").assertIsNotEnabled()
        } finally {
            imgFile.delete()
        }
    }

    // 4. اختبار تغيير الصورة بعد اختيارها + إزالتها
    @Test
    fun `test 4_change_selected_image_updates_preview_and_remove_returns_to_idle`() {
        val (firstFile, firstUri) = createTempPngUri("first_receipt.png", 120, 80)
        val (secondFile, secondUri) = createTempPngUri("second_receipt.png", 180, 120)
        val repo = RecordingSubscriptionRepo(listOf(freePlan, proPlan))
        val vm = SubscriptionPlansViewModel(repo, FakeTeacherRepo(), ioDispatcher = Dispatchers.Unconfined)
        var nextUri: Uri? = firstUri
        val pickerRegistry = FakePickerRegistryOwner { _, _ -> nextUri }

        try {
            composeTestRule.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides pickerRegistry) {
                    StudentManagerTheme {
                        SubscriptionPlansScreen(onNavigateBack = {}, viewModel = vm)
                    }
                }
            }

            composeTestRule.waitUntil(5_000L) { !vm.uiState.value.isLoading }
            composeTestRule.waitForIdle()

            scrollToTag("select_plan_button_pro")
            composeTestRule.onNodeWithTag("select_plan_button_pro").performClick()
            composeTestRule.waitForIdle()

            // Pick first image
            scrollToTag("pick_receipt_button")
            composeTestRule.onNodeWithTag("pick_receipt_button").performClick()
            composeTestRule.waitUntil(5_000L) {
                (vm.uiState.value.receiptUploadState as? ReceiptUploadState.Selected)?.displayName == "first_receipt.png"
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText("first_receipt.png").assertIsDisplayed()

            // Change image to second_receipt.png
            nextUri = secondUri
            scrollToTag("replace_receipt_button")
            composeTestRule.onNodeWithTag("replace_receipt_button").performClick()
            composeTestRule.waitUntil(5_000L) {
                (vm.uiState.value.receiptUploadState as? ReceiptUploadState.Selected)?.displayName == "second_receipt.png"
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText("second_receipt.png").assertIsDisplayed()
            composeTestRule.onNodeWithTag("receipt_thumbnail_image").assertIsDisplayed()

            // Remove returns to Idle
            scrollToTag("remove_receipt_button")
            composeTestRule.onNodeWithTag("remove_receipt_button").performClick()
            composeTestRule.waitForIdle()

            assertTrue(vm.uiState.value.receiptUploadState is ReceiptUploadState.Idle)
            composeTestRule.onNodeWithTag("receipt_status_idle").assertIsDisplayed()
        } finally {
            firstFile.delete()
            secondFile.delete()
        }
    }

    // 5. اختبار إلغاء اختيار الصورة (لا يظهر خطأ)
    @Test
    fun `test 5_cancel_picker_shows_no_error_and_preserves_existing_selection`() {
        val (imgFile, imgUri) = createTempPngUri("keep_receipt.png")
        val repo = RecordingSubscriptionRepo(listOf(freePlan, proPlan))
        val vm = SubscriptionPlansViewModel(repo, FakeTeacherRepo(), ioDispatcher = Dispatchers.Unconfined)
        var nextUri: Uri? = null
        val pickerRegistry = FakePickerRegistryOwner { _, _ -> nextUri }

        try {
            composeTestRule.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides pickerRegistry) {
                    StudentManagerTheme {
                        SubscriptionPlansScreen(onNavigateBack = {}, viewModel = vm)
                    }
                }
            }

            composeTestRule.waitUntil(5_000L) { !vm.uiState.value.isLoading }
            composeTestRule.waitForIdle()

            scrollToTag("select_plan_button_pro")
            composeTestRule.onNodeWithTag("select_plan_button_pro").performClick()
            composeTestRule.waitForIdle()

            // Cancel while Idle -> stays Idle with zero error
            scrollToTag("pick_receipt_button")
            composeTestRule.onNodeWithTag("pick_receipt_button").performClick()
            composeTestRule.waitForIdle()

            assertTrue(vm.uiState.value.receiptUploadState is ReceiptUploadState.Idle)
            assertNull(vm.uiState.value.submitErrorMessage)
            assertEquals(0, composeTestRule.onAllNodesWithTag("receipt_status_failed").fetchSemanticsNodes().size)
            assertEquals(0, composeTestRule.onAllNodesWithTag("submit_error_banner").fetchSemanticsNodes().size)

            // Now pick an image, then cancel on Replace -> preserves existing Selected image without error
            nextUri = imgUri
            composeTestRule.onNodeWithTag("pick_receipt_button").performClick()
            composeTestRule.waitUntil(5_000L) {
                vm.uiState.value.receiptUploadState is ReceiptUploadState.Selected
            }
            composeTestRule.waitForIdle()

            nextUri = null
            scrollToTag("replace_receipt_button")
            composeTestRule.onNodeWithTag("replace_receipt_button").performClick()
            composeTestRule.waitForIdle()

            val preserved = vm.uiState.value.receiptUploadState
            assertTrue(preserved is ReceiptUploadState.Selected)
            assertEquals("keep_receipt.png", (preserved as ReceiptUploadState.Selected).displayName)
            assertEquals(0, composeTestRule.onAllNodesWithTag("receipt_status_failed").fetchSemanticsNodes().size)
        } finally {
            imgFile.delete()
        }
    }

    // 6. اختبار ملف بنوع غير مدعوم
    @Test
    fun `test 6_unsupported_file_type_shows_error_and_blocks_upload`() {
        val (txtFile, txtUri) = createTempTextUri("receipt_notes.txt")
        val repo = RecordingSubscriptionRepo(listOf(freePlan, proPlan))
        val vm = SubscriptionPlansViewModel(repo, FakeTeacherRepo(), ioDispatcher = Dispatchers.Unconfined)

        try {
            composeTestRule.setContent {
                StudentManagerTheme {
                    SubscriptionPlansScreen(onNavigateBack = {}, viewModel = vm)
                }
            }

            composeTestRule.waitUntil(5_000L) { !vm.uiState.value.isLoading }
            composeTestRule.waitForIdle()

            scrollToTag("select_plan_button_pro")
            composeTestRule.onNodeWithTag("select_plan_button_pro").performClick()
            composeTestRule.waitForIdle()

            vm.onReceiptUriPicked(context, txtUri)
            composeTestRule.waitUntil(5_000L) {
                vm.uiState.value.receiptUploadState is ReceiptUploadState.Failed
            }
            composeTestRule.waitForIdle()

            val failedState = vm.uiState.value.receiptUploadState as ReceiptUploadState.Failed
            assertFalse(failedState.canRetryUpload)
            assertTrue(failedState.errorMessage.contains("غير مدعوم"))
            assertEquals(0, repo.uploadCallCount.get())
            assertFalse(vm.uiState.value.canSubmitRequest)

            scrollToTag("receipt_status_failed")
            composeTestRule.onNodeWithTag("receipt_status_failed").assertIsDisplayed()
            assertEquals(0, composeTestRule.onAllNodesWithTag("retry_receipt_upload_button").fetchSemanticsNodes().size)
        } finally {
            txtFile.delete()
        }
    }

    // 7. اختبار محاولة اختيار صورة أكبر من الحجم المسموح
    @Test
    fun `test 7_oversized_image_is_rejected_with_clear_size_error`() = runTest {
        val (imgFile, imgUri) = createTempPngUri("huge_receipt.png", 320, 240)
        val repo = RecordingSubscriptionRepo(listOf(freePlan, proPlan))
        val vm = SubscriptionPlansViewModel(repo, FakeTeacherRepo(), ioDispatcher = Dispatchers.Unconfined)

        try {
            // 1) Direct processor verification: reject image larger than maxUploadBytes
            val oversizedResult = ReceiptFileProcessor.processUri(
                context = context,
                uri = imgUri,
                maxUploadBytes = 50
            )
            assertTrue(oversizedResult.isFailure)
            assertTrue(oversizedResult.exceptionOrNull()?.message?.contains("5 ميجابايت") == true)

            // 2) Full ViewModel + Compose UI verification with oversized cap
            composeTestRule.setContent {
                StudentManagerTheme {
                    SubscriptionPlansScreen(onNavigateBack = {}, viewModel = vm)
                }
            }

            composeTestRule.waitUntil(5_000L) { !vm.uiState.value.isLoading }
            composeTestRule.waitForIdle()

            scrollToTag("select_plan_button_pro")
            composeTestRule.onNodeWithTag("select_plan_button_pro").performClick()
            composeTestRule.waitForIdle()

            vm.onReceiptUriPicked(context, imgUri, maxUploadBytes = 50)
            composeTestRule.waitUntil(5_000L) {
                vm.uiState.value.receiptUploadState is ReceiptUploadState.Failed
            }
            composeTestRule.waitForIdle()

            val failed = vm.uiState.value.receiptUploadState as ReceiptUploadState.Failed
            assertTrue(failed.errorMessage.contains("5 ميجابايت"))
            assertFalse(failed.canRetryUpload)
            assertEquals(0, repo.uploadCallCount.get())
            assertFalse(vm.uiState.value.canSubmitRequest)

            scrollToTag("receipt_status_failed")
            composeTestRule.onNodeWithTag("receipt_status_failed").assertIsDisplayed()
        } finally {
            imgFile.delete()
        }
    }

    // 8. اختبار فشل قراءة URI
    @Test
    fun `test 8_uri_read_failure_shows_error_without_crashing`() {
        val missingUri = Uri.parse("content://com.example.missing.provider/receipts/not_found_404.jpg")
        val repo = RecordingSubscriptionRepo(listOf(freePlan, proPlan))
        val vm = SubscriptionPlansViewModel(repo, FakeTeacherRepo(), ioDispatcher = Dispatchers.Unconfined)

        composeTestRule.setContent {
            StudentManagerTheme {
                SubscriptionPlansScreen(onNavigateBack = {}, viewModel = vm)
            }
        }

        composeTestRule.waitUntil(5_000L) { !vm.uiState.value.isLoading }
        composeTestRule.waitForIdle()

        scrollToTag("select_plan_button_pro")
        composeTestRule.onNodeWithTag("select_plan_button_pro").performClick()
        composeTestRule.waitForIdle()

        vm.onReceiptUriPicked(context, missingUri)
        composeTestRule.waitUntil(5_000L) {
            vm.uiState.value.receiptUploadState is ReceiptUploadState.Failed
        }
        composeTestRule.waitForIdle()

        val failed = vm.uiState.value.receiptUploadState as ReceiptUploadState.Failed
        assertFalse(failed.canRetryUpload)
        assertTrue(failed.errorMessage.isNotBlank())
        assertEquals(0, repo.uploadCallCount.get())
        assertFalse(vm.uiState.value.canSubmitRequest)

        scrollToTag("receipt_status_failed")
        composeTestRule.onNodeWithTag("receipt_status_failed").assertIsDisplayed()
    }

    // 9. اختبار نجاح الرفع إلى Storage (Mock)
    @Test
    fun `test 9_upload_selected_image_succeeds_against_mock_storage_and_updates_ui`() {
        val (imgFile, imgUri) = createTempPngUri("upload_ok.png")
        val repo = RecordingSubscriptionRepo(listOf(freePlan, proPlan))
        val vm = SubscriptionPlansViewModel(repo, FakeTeacherRepo(), ioDispatcher = Dispatchers.Unconfined)
        val pickerRegistry = FakePickerRegistryOwner { _, _ -> imgUri }

        try {
            composeTestRule.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides pickerRegistry) {
                    StudentManagerTheme {
                        SubscriptionPlansScreen(onNavigateBack = {}, viewModel = vm)
                    }
                }
            }

            composeTestRule.waitUntil(5_000L) { !vm.uiState.value.isLoading }
            composeTestRule.waitForIdle()

            scrollToTag("select_plan_button_pro")
            composeTestRule.onNodeWithTag("select_plan_button_pro").performClick()
            composeTestRule.waitForIdle()

            scrollToTag("pick_receipt_button")
            composeTestRule.onNodeWithTag("pick_receipt_button").performClick()
            composeTestRule.waitUntil(5_000L) {
                vm.uiState.value.receiptUploadState is ReceiptUploadState.Selected
            }
            composeTestRule.waitForIdle()

            // Explicit preparation button validates the selected file locally; the request sends it.
            scrollToTag("upload_receipt_button")
            composeTestRule.onNodeWithTag("upload_receipt_button").performClick()
            composeTestRule.waitUntil(5_000L) {
                vm.uiState.value.receiptUploadState is ReceiptUploadState.Uploaded
            }
            composeTestRule.waitForIdle()

            assertEquals(1, repo.uploadCallCount.get())
            assertTrue((repo.lastUploadedBytes?.size ?: 0) > 0)
            assertEquals(ReceiptFileProcessor.MIME_PNG, repo.lastUploadedMime)

            val uploaded = vm.uiState.value.receiptUploadState as ReceiptUploadState.Uploaded
            assertEquals("whatsapp://prepared", uploaded.storagePath)
            scrollToTag("receipt_status_uploaded")
            composeTestRule.onNodeWithTag("receipt_status_uploaded").assertIsDisplayed()

            scrollToTag("submit_subscription_button")
            composeTestRule.onNodeWithTag("submit_subscription_button").assertIsEnabled()
        } finally {
            imgFile.delete()
        }
    }

    // 10. اختبار فشل الرفع وظهور رسالة خطأ مع إمكانية إعادة المحاولة
    @Test
    fun `test 10_upload_failure_shows_error_keeps_preview_and_allows_retry_success`() {
        val (imgFile, imgUri) = createTempPngUri("retry_receipt.png")
        var failUpload = true
        val repo = RecordingSubscriptionRepo(
            plans = listOf(freePlan, proPlan),
            uploadHandler = { _, fileName, teacherId, _ ->
                if (failUpload) {
                    Result.failure(Exception("تعذر رفع الإيصال إلى الخادم. يرجى المحاولة مرة أخرى."))
                } else {
                    Result.success("$teacherId/$fileName")
                }
            }
        )
        val vm = SubscriptionPlansViewModel(repo, FakeTeacherRepo(), ioDispatcher = Dispatchers.Unconfined)
        val pickerRegistry = FakePickerRegistryOwner { _, _ -> imgUri }

        try {
            composeTestRule.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides pickerRegistry) {
                    StudentManagerTheme {
                        SubscriptionPlansScreen(onNavigateBack = {}, viewModel = vm)
                    }
                }
            }

            composeTestRule.waitUntil(5_000L) { !vm.uiState.value.isLoading }
            composeTestRule.waitForIdle()

            scrollToTag("select_plan_button_pro")
            composeTestRule.onNodeWithTag("select_plan_button_pro").performClick()
            composeTestRule.waitForIdle()

            scrollToTag("pick_receipt_button")
            composeTestRule.onNodeWithTag("pick_receipt_button").performClick()
            composeTestRule.waitUntil(5_000L) {
                vm.uiState.value.receiptUploadState is ReceiptUploadState.Selected
            }
            composeTestRule.waitForIdle()

            scrollToTag("upload_receipt_button")
            composeTestRule.onNodeWithTag("upload_receipt_button").performClick()
            composeTestRule.waitUntil(5_000L) {
                vm.uiState.value.receiptUploadState is ReceiptUploadState.Failed
            }
            composeTestRule.waitForIdle()

            assertEquals(1, repo.uploadCallCount.get())
            scrollToTag("receipt_status_failed")
            composeTestRule.onNodeWithTag("receipt_status_failed").assertIsDisplayed()
            composeTestRule.onNodeWithTag("receipt_thumbnail_image").assertIsDisplayed()
            scrollToTag("submit_subscription_button")
            composeTestRule.onNodeWithTag("submit_subscription_button").assertIsNotEnabled()

            // Retry the local preparation without needing to re-pick
            failUpload = false
            scrollToTag("retry_receipt_upload_button")
            composeTestRule.onNodeWithTag("retry_receipt_upload_button").performClick()
            composeTestRule.waitUntil(5_000L) {
                vm.uiState.value.receiptUploadState is ReceiptUploadState.Uploaded
            }
            composeTestRule.waitForIdle()

            assertEquals(2, repo.uploadCallCount.get())
            scrollToTag("receipt_status_uploaded")
            composeTestRule.onNodeWithTag("receipt_status_uploaded").assertIsDisplayed()
        } finally {
            imgFile.delete()
        }
    }

    // 11. اختبار حفظ طلب الاشتراك بعد الرفع
    @Test
    fun `test 11_saves_subscription_request_and_submits_receipt_in_one_call`() {
        val (imgFile, imgUri) = createTempPngUri("final_receipt.png")
        val repo = RecordingSubscriptionRepo(listOf(freePlan, proPlan))
        val vm = SubscriptionPlansViewModel(repo, FakeTeacherRepo(), ioDispatcher = Dispatchers.Unconfined)
        val pickerRegistry = FakePickerRegistryOwner { _, _ -> imgUri }

        try {
            composeTestRule.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides pickerRegistry) {
                    StudentManagerTheme {
                        SubscriptionPlansScreen(onNavigateBack = {}, viewModel = vm)
                    }
                }
            }

            composeTestRule.waitUntil(5_000L) { !vm.uiState.value.isLoading }
            composeTestRule.waitForIdle()

            scrollToTag("select_plan_button_pro")
            composeTestRule.onNodeWithTag("select_plan_button_pro").performClick()
            composeTestRule.waitForIdle()

            scrollToTag("payer_phone_input")
            composeTestRule.onNodeWithTag("payer_phone_input").performTextInput("01012345678")
            composeTestRule.waitForIdle()

            scrollToTag("pick_receipt_button")
            composeTestRule.onNodeWithTag("pick_receipt_button").performClick()
            composeTestRule.waitUntil(5_000L) {
                vm.uiState.value.receiptUploadState is ReceiptUploadState.Selected
            }
            composeTestRule.waitForIdle()

            scrollToTag("upload_receipt_button")
            composeTestRule.onNodeWithTag("upload_receipt_button").performClick()
            composeTestRule.waitUntil(5_000L) {
                vm.uiState.value.receiptUploadState is ReceiptUploadState.Uploaded
            }
            val preparedReference = (vm.uiState.value.receiptUploadState as ReceiptUploadState.Uploaded).storagePath
            assertEquals("whatsapp://prepared", preparedReference)
            composeTestRule.waitForIdle()

            scrollToTag("submit_subscription_button")
            composeTestRule.onNodeWithTag("submit_subscription_button").assertIsEnabled().performClick()
            composeTestRule.waitUntil(5_000L) {
                vm.uiState.value.submittedConfirmation != null
            }
            composeTestRule.waitForIdle()

            assertEquals(1, repo.uploadCallCount.get())
            assertEquals(1, repo.submitCallCount.get())
            assertEquals(proPlan.id, repo.lastSubmittedPlanId)
            assertEquals("01012345678", repo.lastSubmittedPayerPhone)
            assertEquals("whatsapp://prepared", repo.lastSubmittedReceiptPath)
            assertEquals(proPlan.id, repo.lastSubmittedReceiptParams?.planId)
            assertEquals(ReceiptFileProcessor.MIME_PNG, repo.lastSubmittedReceiptParams?.mimeType)
            assertTrue((repo.lastSubmittedReceiptParams?.bytes?.size ?: 0) > 0)
            composeTestRule.onNodeWithTag("subscription_confirmation_view").assertIsDisplayed()
        } finally {
            imgFile.delete()
        }
    }

    // 12. اختبار منع تكرار الرفع أو تكرار إنشاء الطلب
    @Test
    fun `test 12_prevents_duplicate_upload_and_duplicate_request_creation_across_double_tap_and_submit_retry`() {
        val testDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        try {
            kotlinx.coroutines.test.runTest(testDispatcher) {
                val uploadGate = CompletableDeferred<Unit>()
                var failNextSubmit = true
                val repo = RecordingSubscriptionRepo(
                    plans = listOf(freePlan, proPlan),
                    uploadHandler = { _, fileName, teacherId, _ ->
                        uploadGate.await()
                        Result.success("$teacherId/$fileName")
                    },
                    submitHandler = { _, _, _, _, _, _, _ ->
                        delay(100L)
                        if (failNextSubmit) {
                            Result.failure(Exception("انقطاع مؤقت في الشبكة"))
                        } else {
                            Result.success(
                                SubmitSubscriptionResult(
                                    success = true,
                                    requestId = "req-dedup-1",
                                    status = "pending",
                                    durationDays = 30,
                                    price = 499.0
                                )
                            )
                        }
                    }
                )
                val vm = SubscriptionPlansViewModel(repo, FakeTeacherRepo(), ioDispatcher = testDispatcher)
                testDispatcher.scheduler.advanceUntilIdle()

                vm.selectPlan(proPlan)
                vm.updatePayerPhone("01012345678")

                val processed = ProcessedReceipt(
                    bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3),
                    displayName = "receipt.jpg",
                    storageFileName = "receipt_dedup.jpg",
                    mimeType = ReceiptFileProcessor.MIME_JPEG,
                    sizeBytes = 7L,
                    cacheFilePath = null
                )
                vm.setProcessedReceipt(processed)
                assertTrue(vm.uiState.value.receiptUploadState is ReceiptUploadState.Selected)

                // Rapid double-tap on upload triggers only 1 upload
                vm.uploadSelectedReceipt()
                vm.uploadSelectedReceipt()
                vm.retryReceiptUpload()
                testDispatcher.scheduler.runCurrent()
                assertEquals(1, repo.uploadCallCount.get())

                uploadGate.complete(Unit)
                testDispatcher.scheduler.advanceUntilIdle()
                assertTrue(vm.uiState.value.receiptUploadState is ReceiptUploadState.Uploaded)

                // Calling uploadSelectedReceipt again after Uploaded must NOT re-upload
                vm.uploadSelectedReceipt()
                vm.retryReceiptUpload()
                testDispatcher.scheduler.advanceUntilIdle()
                assertEquals(1, repo.uploadCallCount.get())

                // Submit fails first time -> receipt stays Uploaded without re-uploading; idempotencyKey preserved on retry
                vm.submitRequest()
                vm.submitRequest() // blocked double-tap while in flight
                testDispatcher.scheduler.advanceUntilIdle()
                assertEquals(1, repo.submitCallCount.get())
                assertEquals(1, repo.uploadCallCount.get())
                assertNotNull(vm.uiState.value.submitErrorMessage)
                assertTrue(vm.uiState.value.receiptUploadState is ReceiptUploadState.Uploaded)

                // Retry submit succeeds using exact same idempotencyKey and no duplicate upload
                failNextSubmit = false
                vm.submitRequest()
                testDispatcher.scheduler.advanceUntilIdle()

                assertEquals(1, repo.uploadCallCount.get())
                assertEquals(2, repo.submitCallCount.get())
                assertEquals(2, repo.submittedIdempotencyKeys.size)
                assertEquals(repo.submittedIdempotencyKeys[0], repo.submittedIdempotencyKeys[1])
                assertEquals("whatsapp://prepared", repo.lastSubmittedReceiptPath)
                assertEquals("receipt_dedup.jpg", repo.lastSubmittedReceiptParams?.fileName)
                assertEquals(repo.submittedIdempotencyKeys.last(), repo.lastSubmittedReceiptParams?.idempotencyKey)
                assertNotNull(vm.uiState.value.submittedConfirmation)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
