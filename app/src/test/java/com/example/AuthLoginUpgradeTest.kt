package com.example

import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.example.core.model.EducationalStages
import com.example.core.model.Teacher
import com.example.data.auth.AuthFeedbackBus
import com.example.data.auth.AuthFeedbackEvent
import com.example.data.auth.LocalOfflineSessionStoreContract
import com.example.data.auth.LocalSessionSnapshot
import com.example.data.repository.MockTeacherRepository
import com.example.ui.auth.AuthGateway
import com.example.ui.auth.AuthMode
import com.example.ui.auth.OtpFeedbackKind
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.AuthState
import com.example.ui.auth.AuthViewModel
import com.example.ui.auth.RegistrationValidators
import com.example.ui.auth.SignUpMetadata
import com.example.ui.theme.StudentManagerTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h780dp-xhdpi")
class AuthLoginUpgradeTest {

private class ImmediateOfflineSessionStore : LocalOfflineSessionStoreContract {
    override fun saveAuthenticatedSession(
        teacherId: String,
        email: String?,
        accountStatus: String,
        verifiedAtMs: Long
    ) = Unit

    override fun updateAccountStatus(
        teacherId: String,
        accountStatus: String,
        verifiedAtMs: Long
    ) = Unit

    override fun loadRestorableSession(): LocalSessionSnapshot? = null

    override fun clear() = Unit
}


    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()

    private class FakeLoginAuthGateway : AuthGateway {
        var sessionExists = false
        var userId: String? = null
        var userEmail: String? = null
        var signInError: Throwable? = null
        var resetError: Throwable? = null
        var recoveryOtpError: Throwable? = null
        var signInGate: CompletableDeferred<Unit>? = null

        val signInEmailCalls = AtomicInteger(0)
        val signInPhoneCalls = AtomicInteger(0)
        val resetPasswordCalls = AtomicInteger(0)
        val recoveryOtpCalls = AtomicInteger(0)
        val teacherActivationCalls = AtomicInteger(0)
        var lastRecoveryToken: String? = null
        var lastEmailUsed: String? = null
        var lastPhoneUsed: String? = null
        var lastResetRedirectUrl: String? = null

        override suspend fun awaitInitialization(timeoutMs: Long) {}
        override fun currentSessionExists(): Boolean = sessionExists
        override fun currentUserId(): String? = userId
        override fun currentUserEmail(): String? = userEmail

        override suspend fun signInWithEmail(email: String, password: String) {
            signInEmailCalls.incrementAndGet()
            lastEmailUsed = email
            signInGate?.await()
            signInError?.let { throw it }
            sessionExists = true
            userId = "teacher-active-1"
            userEmail = email
        }

        override suspend fun signInWithPhone(phone: String, password: String) {
            signInPhoneCalls.incrementAndGet()
            lastPhoneUsed = phone
            signInGate?.await()
            signInError?.let { throw it }
            sessionExists = true
            userId = "teacher-active-1"
            userEmail = null
        }

        override suspend fun signUpWithEmail(
            email: String,
            password: String,
            metadata: SignUpMetadata,
            redirectUrl: String
        ) {}

        override suspend fun signOut() {
            sessionExists = false
        }

        override suspend fun resetPasswordForEmail(email: String, redirectUrl: String) {
            resetPasswordCalls.incrementAndGet()
            lastEmailUsed = email
            lastResetRedirectUrl = redirectUrl
            resetError?.let { throw it }
        }

        override suspend fun verifyPasswordRecoveryOtp(email: String, token: String) {
            recoveryOtpCalls.incrementAndGet()
            lastEmailUsed = email
            lastRecoveryToken = token
            recoveryOtpError?.let { throw it }
            sessionExists = true
            userId = "teacher-active-1"
            userEmail = email
        }

        override suspend fun activateTeacherAfterEmailConfirmation() {
            teacherActivationCalls.incrementAndGet()
        }
    }

    private fun activeTeacherRepo(status: String = "active") = MockTeacherRepository(
        Teacher(
            id = "teacher-active-1",
            email = "mahmoud@madar.edu.eg",
            fullName = "أ. محمود أحمد",
            educationalStage = EducationalStages.PRIMARY,
            subject = "الرياضيات",
            accountStatus = status
        )
    )

    private fun buildViewModel(
        gateway: FakeLoginAuthGateway = FakeLoginAuthGateway(),
        teacherRepository: MockTeacherRepository = activeTeacherRepo(),
        nowMs: () -> Long = { System.currentTimeMillis() }
    ) = AuthViewModel(
        teacherRepository = teacherRepository,
        authGateway = gateway,
        onActiveTeacherBound = {},
        onSignOutSession = { Result.success(Unit) },
        checkSessionOnInit = false,
        offlineSessionStore = ImmediateOfflineSessionStore(),
        nowMs = nowMs
    )

    @Before
    fun setUp() {
        AuthFeedbackBus.clear()
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        AuthFeedbackBus.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun `login 01 - login screen renders all essential controls and disables submit when empty`() {
        val viewModel = buildViewModel()
        composeRule.setContent {
            StudentManagerTheme {
                AuthScreen(
                    viewModel = viewModel,
                    initialAuthMode = AuthMode.LOGIN,
                    onLoginSuccess = {},
                    onAccountRestricted = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("login_title_text").assertIsDisplayed()
        composeRule.onNodeWithTag("login_identifier_input").assertIsDisplayed()
        composeRule.onNodeWithTag("login_password_input").assertIsDisplayed()
        composeRule.onNodeWithTag("login_submit_button").assertIsDisplayed().assertIsNotEnabled()
        composeRule.onNodeWithTag("login_forgot_password_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("switch_to_signup_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("login_whatsapp_support_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `login 02 - active teacher email login transitions to LoggedIn and triggers callback`() = runTest(testDispatcher) {
        val gateway = FakeLoginAuthGateway()
        val viewModel = buildViewModel(gateway, activeTeacherRepo("active"))
        var loginSuccessCount = 0

        composeRule.setContent {
            StudentManagerTheme {
                AuthScreen(
                    viewModel = viewModel,
                    initialAuthMode = AuthMode.LOGIN,
                    onLoginSuccess = { loginSuccessCount++ },
                    onAccountRestricted = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("login_identifier_input").performTextInput("  mahmoud@madar.edu.eg  ")
        composeRule.onNodeWithTag("login_password_input").performTextInput("Strong@2026")
        composeRule.onNodeWithTag("login_submit_button").assertIsEnabled().performClick()
        advanceUntilIdle()
        composeRule.waitForIdle()

        assertEquals(1, gateway.signInEmailCalls.get())
        assertEquals("mahmoud@madar.edu.eg", gateway.lastEmailUsed)
        assertEquals(AuthState.LoggedIn("teacher-active-1", "mahmoud@madar.edu.eg"), viewModel.authState.value)
        assertEquals(1, loginSuccessCount)
    }

    @Test
    fun `login 03 - invalid credentials error renders Arabic error banner and stays LoggedOut`() = runTest(testDispatcher) {
        val gateway = FakeLoginAuthGateway().apply {
            signInError = Exception("Invalid login credentials")
        }
        val viewModel = buildViewModel(gateway)

        composeRule.setContent {
            StudentManagerTheme {
                AuthScreen(
                    viewModel = viewModel,
                    initialAuthMode = AuthMode.LOGIN,
                    onLoginSuccess = {},
                    onAccountRestricted = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("login_identifier_input").performTextInput("mahmoud@madar.edu.eg")
        composeRule.onNodeWithTag("login_password_input").performTextInput("WrongPass123")
        composeRule.onNodeWithTag("login_submit_button").performClick()
        advanceUntilIdle()
        composeRule.waitForIdle()

        assertEquals(AuthState.LoggedOut, viewModel.authState.value)
        composeRule.onNodeWithTag("login_error_banner").assertIsDisplayed()
        assertEquals(
            "بيانات الدخول غير صحيحة، يرجى التأكد من البريد وكلمة المرور",
            viewModel.errorMessage.value
        )
    }

    @Test
    fun `login 04 - blank or malformed identifier and blank password are blocked locally before network`() = runTest(testDispatcher) {
        val gateway = FakeLoginAuthGateway()
        val viewModel = buildViewModel(gateway)

        var res = true
        viewModel.signIn("", "Pass@123") { res = it }
        assertFalse(res)
        assertNotNull(viewModel.errorMessage.value)
        assertEquals(0, gateway.signInEmailCalls.get())
        assertEquals(0, gateway.signInPhoneCalls.get())

        viewModel.signIn("invalid_text", "Pass@123") { res = it }
        assertFalse(res)
        assertNotNull(viewModel.errorMessage.value)
        assertEquals(0, gateway.signInEmailCalls.get())

        viewModel.signIn("teacher@madar.app", "") { res = it }
        assertFalse(res)
        assertEquals("يرجى إدخال كلمة المرور", viewModel.errorMessage.value)
        assertEquals(0, gateway.signInEmailCalls.get())
    }

    @Test
    fun `login 05 - phone login normalizes Arabic numerals to E164 and detects SMS provider disabled`() = runTest(testDispatcher) {
        val gateway = FakeLoginAuthGateway().apply {
            signInError = Exception("phone_provider_disabled: Phone logins are disabled")
        }
        val viewModel = buildViewModel(gateway)

        val validation = RegistrationValidators.validateLoginIdentifier("٠١٠١٢٣٤٥٦٧٨")
        assertTrue(validation.isValid)
        assertFalse(validation.isEmail)
        assertEquals("+201012345678", validation.normalizedForGateway)

        var loginOk: Boolean? = null
        viewModel.signIn("٠١٠١٢٣٤٥٦٧٨", "Pass@123") { loginOk = it }
        advanceUntilIdle()

        assertEquals(false, loginOk)
        assertEquals(1, gateway.signInPhoneCalls.get())
        assertEquals("+201012345678", gateway.lastPhoneUsed)
        assertTrue(viewModel.errorMessage.value?.contains("SMS") == true)
    }

    @Test
    fun `login 06 - phone login offline or timeout shows real network error instead of SMS provider message`() = runTest(testDispatcher) {
        val gateway = FakeLoginAuthGateway().apply {
            signInError = UnknownHostException("Unable to resolve host")
        }
        val viewModel = buildViewModel(gateway)

        viewModel.signIn("01012345678", "Pass@123")
        advanceUntilIdle()

        assertEquals(
            "تعذر الاتصال بالخادم، يرجى التحقق من اتصال الإنترنت والمحاولة مرة أخرى.",
            viewModel.errorMessage.value
        )
        assertFalse(viewModel.errorMessage.value?.contains("SMS") == true)

        gateway.signInError = SocketTimeoutException("timeout")
        viewModel.signIn("01012345678", "Pass@123")
        advanceUntilIdle()
        assertEquals(
            "تعذر الاتصال بالخادم، يرجى التحقق من اتصال الإنترنت والمحاولة مرة أخرى.",
            viewModel.errorMessage.value
        )
    }

    @Test
    fun `login 07 - pending, suspended, and rejected teachers route to AccountRestricted`() = runTest(testDispatcher) {
        val gateway = FakeLoginAuthGateway()
        val pendingVm = buildViewModel(gateway, activeTeacherRepo("pending"))
        var restrictedCallback: String? = null

        composeRule.setContent {
            StudentManagerTheme {
                AuthScreen(
                    viewModel = pendingVm,
                    initialAuthMode = AuthMode.LOGIN,
                    onLoginSuccess = {},
                    onAccountRestricted = { restrictedCallback = it }
                )
            }
        }

        var ok: Boolean? = null
        pendingVm.signIn("mahmoud@madar.edu.eg", "Strong@2026") { ok = it }
        advanceUntilIdle()
        composeRule.waitForIdle()

        assertEquals(false, ok)
        assertEquals(AuthState.AccountRestricted("pending"), pendingVm.authState.value)
        assertEquals("pending", restrictedCallback)

        listOf("suspended", "rejected").forEach { restrictedStatus ->
            val vm = buildViewModel(FakeLoginAuthGateway(), activeTeacherRepo(restrictedStatus))
            var statusOk: Boolean? = null
            vm.signIn("mahmoud@madar.edu.eg", "Strong@2026") { statusOk = it }
            advanceUntilIdle()
            assertEquals(false, statusOk)
            assertEquals(AuthState.AccountRestricted(restrictedStatus), vm.authState.value)
        }
    }

    @Test
    fun `login 08 - duplicate submits and edits are locked while login request is in flight`() = runTest(testDispatcher) {
        val gate = CompletableDeferred<Unit>()
        val gateway = FakeLoginAuthGateway().apply { signInGate = gate }
        val viewModel = buildViewModel(gateway)

        composeRule.setContent {
            StudentManagerTheme {
                AuthScreen(
                    viewModel = viewModel,
                    initialAuthMode = AuthMode.LOGIN,
                    onLoginSuccess = {},
                    onAccountRestricted = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("login_identifier_input").performTextInput("mahmoud@madar.edu.eg")
        composeRule.onNodeWithTag("login_password_input").performTextInput("Strong@2026")
        composeRule.onNodeWithTag("login_submit_button").performClick()
        testDispatcher.scheduler.runCurrent()
        composeRule.waitForIdle()

        assertTrue(viewModel.isLoading.value)
        composeRule.onNodeWithTag("login_submit_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("login_identifier_input").assertIsNotEnabled()
        composeRule.onNodeWithTag("login_password_input").assertIsNotEnabled()
        composeRule.onNodeWithTag("switch_to_signup_button").assertIsNotEnabled()

        // Duplicate VM call ignored during loading
        viewModel.signIn("mahmoud@madar.edu.eg", "Strong@2026")
        testDispatcher.scheduler.runCurrent()
        assertEquals(1, gateway.signInEmailCalls.get())

        gate.complete(Unit)
        advanceUntilIdle()
        composeRule.waitForIdle()
        assertFalse(viewModel.isLoading.value)
        assertEquals(1, gateway.signInEmailCalls.get())
    }

    @Test
    fun `login 09 - password visibility toggle reveals and masks password safely`() {
        val viewModel = buildViewModel()
        composeRule.setContent {
            StudentManagerTheme {
                AuthScreen(
                    viewModel = viewModel,
                    initialAuthMode = AuthMode.LOGIN,
                    onLoginSuccess = {},
                    onAccountRestricted = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("login_password_input").performTextInput("Secret#99")
        // Masked initially
        assertEquals(0, composeRule.onAllNodesWithText("Secret#99").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("login_password_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Secret#99").assertIsDisplayed()

        composeRule.onNodeWithTag("login_password_toggle").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithText("Secret#99").fetchSemanticsNodes().size)
    }

    @Test
    fun `login 10 - reset password dialog validates email and opens recovery OTP after successful request`() {
        val gateway = FakeLoginAuthGateway().apply {
            resetError = UnknownHostException("offline")
        }
        val viewModel = buildViewModel(gateway)

        composeRule.setContent {
            StudentManagerTheme {
                AuthScreen(
                    viewModel = viewModel,
                    initialAuthMode = AuthMode.LOGIN,
                    onLoginSuccess = {},
                    onAccountRestricted = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("login_forgot_password_button").performScrollTo().performClick()
        testDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reset_password_dialog").assertIsDisplayed()

        // Invalid email stays inside dialog with error
        composeRule.onNodeWithTag("reset_password_email_input").performTextReplacement("bad-email")
        composeRule.onNodeWithTag("reset_password_submit_btn").performClick()
        testDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reset_password_email_error").assertIsDisplayed()
        assertEquals(0, gateway.resetPasswordCalls.get())

        // Valid email with offline server keeps dialog open and shows server error
        composeRule.onNodeWithTag("reset_password_email_input").performTextReplacement("mahmoud@madar.edu.eg")
        composeRule.onNodeWithTag("reset_password_submit_btn").performClick()
        testDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reset_password_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("reset_password_server_error").assertIsDisplayed()

        // Succeeds on retry and closes dialog
        gateway.resetError = null
        composeRule.onNodeWithTag("reset_password_submit_btn").performClick()
        testDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()

        assertEquals(2, gateway.resetPasswordCalls.get())
        assertEquals("studentmanager://login-callback?type=recovery", gateway.lastResetRedirectUrl)
        assertEquals("mahmoud@madar.edu.eg", viewModel.pendingPasswordRecoveryEmail.value)
        composeRule.onNodeWithTag("reset_password_dialog").assertDoesNotExist()
        composeRule.onNodeWithText("استعادة كلمة المرور").assertIsDisplayed()
        composeRule.onNodeWithText("أرسلنا رمز استعادة مكوّنًا من 8 أرقام إلى").assertIsDisplayed()
        composeRule.onNodeWithText("تأكيد الرمز").assertIsDisplayed()
    }

    @Test
    fun `login recovery 01 - valid 8 digit recovery OTP creates recovery session without teacher activation`() = runTest(testDispatcher) {
        val gateway = FakeLoginAuthGateway()
        val viewModel = buildViewModel(gateway)

        viewModel.resetPassword("mahmoud@madar.edu.eg")
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("mahmoud@madar.edu.eg", viewModel.pendingPasswordRecoveryEmail.value)
        viewModel.onPasswordRecoveryCodeChange("١٢٣٤٥٦٧٨")
        assertEquals("12345678", viewModel.passwordRecoveryCode.value)

        viewModel.verifyPasswordRecoveryOtp()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, gateway.recoveryOtpCalls.get())
        assertEquals("12345678", gateway.lastRecoveryToken)
        assertEquals("mahmoud@madar.edu.eg", gateway.lastEmailUsed)
        assertTrue(viewModel.passwordRecoveryVerified.value)
        assertTrue(gateway.sessionExists)
        assertTrue(AuthFeedbackBus.events.replayCache.lastOrNull() is AuthFeedbackEvent.PasswordRecovery)
        assertEquals(0, gateway.teacherActivationCalls.get())
    }

    @Test
    fun `login recovery 02 - invalid recovery OTP stays on verification and allows code clearing`() = runTest(testDispatcher) {
        val gateway = FakeLoginAuthGateway().apply {
            recoveryOtpError = Exception("otp_expired")
        }
        val viewModel = buildViewModel(gateway)

        viewModel.resetPassword("mahmoud@madar.edu.eg")
        testDispatcher.scheduler.advanceUntilIdle()
        viewModel.onPasswordRecoveryCodeChange("12345678")
        viewModel.verifyPasswordRecoveryOtp()
        testDispatcher.scheduler.advanceUntilIdle()

        assertFalse(viewModel.passwordRecoveryVerified.value)
        assertEquals(OtpFeedbackKind.INVALID_OR_EXPIRED, viewModel.recoveryOtpFeedbackKind.value)
        assertEquals(1, gateway.recoveryOtpCalls.get())
        viewModel.clearPasswordRecoveryCodeAfterError()
        assertEquals("", viewModel.passwordRecoveryCode.value)
        assertEquals(0, gateway.teacherActivationCalls.get())
    }

    @Test
    fun `login recovery 03 - resend sends a fresh recovery email after cooldown and ignores duplicate taps`() = runTest(testDispatcher) {
        var nowMs = 1_000_000L
        val gateway = FakeLoginAuthGateway()
        val viewModel = buildViewModel(gateway, nowMs = { nowMs })

        viewModel.resetPassword("mahmoud@madar.edu.eg")
        advanceUntilIdle()

        assertEquals(1, gateway.resetPasswordCalls.get())
        assertEquals("studentmanager://login-callback?type=recovery", gateway.lastResetRedirectUrl)
        val firstResendAt = viewModel.passwordRecoveryResendAvailableAtMs.value

        // The cooldown blocks an early resend without making another network request.
        viewModel.onPasswordRecoveryCodeChange("١٢٣٤٥٦٧٨")
        viewModel.resendPasswordRecoveryCode()
        advanceUntilIdle()
        assertEquals(1, gateway.resetPasswordCalls.get())
        assertEquals("12345678", viewModel.passwordRecoveryCode.value)

        // Once the cooldown expires, one tap requests one fresh recovery email.
        nowMs = firstResendAt
        viewModel.resendPasswordRecoveryCode()
        viewModel.resendPasswordRecoveryCode()
        advanceUntilIdle()

        assertEquals(2, gateway.resetPasswordCalls.get())
        assertEquals("mahmoud@madar.edu.eg", gateway.lastEmailUsed)
        assertEquals("studentmanager://login-callback?type=recovery", gateway.lastResetRedirectUrl)
        assertEquals("", viewModel.passwordRecoveryCode.value)
        assertTrue(viewModel.passwordRecoveryResendAvailableAtMs.value > nowMs)

        // The new cooldown blocks another immediate request.
        viewModel.resendPasswordRecoveryCode()
        advanceUntilIdle()
        assertEquals(2, gateway.resetPasswordCalls.get())
    }

    @Test
    fun `login 11 - switching between login and signup wizard clears stale banners`() {
        val gateway = FakeLoginAuthGateway().apply {
            signInError = Exception("Invalid login credentials")
        }
        val viewModel = buildViewModel(gateway)

        composeRule.setContent {
            StudentManagerTheme {
                AuthScreen(
                    viewModel = viewModel,
                    initialAuthMode = AuthMode.LOGIN,
                    onLoginSuccess = {},
                    onAccountRestricted = {}
                )
            }
        }
        composeRule.waitForIdle()

        viewModel.signIn("wrong", "pass")
        composeRule.waitForIdle()
        assertNotNull(viewModel.errorMessage.value)

        composeRule.onNodeWithTag("switch_to_signup_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertNull(viewModel.errorMessage.value)
        composeRule.onNodeWithTag("wizard_step_indicator").assertIsDisplayed()

        composeRule.onNodeWithTag("wizard_switch_to_login_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("login_title_text").assertIsDisplayed()
    }

    @Test
    fun `login 12 - whatsapp support button handles missing handler without crashing`() {
        val viewModel = buildViewModel()
        composeRule.setContent {
            StudentManagerTheme {
                AuthScreen(
                    viewModel = viewModel,
                    initialAuthMode = AuthMode.LOGIN,
                    onLoginSuccess = {},
                    onAccountRestricted = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("login_whatsapp_support_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("login_title_text").assertIsDisplayed()
    }
}
