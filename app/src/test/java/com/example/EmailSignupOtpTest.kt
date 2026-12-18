package com.example

import com.example.core.model.EducationalStages
import com.example.data.auth.AuthFeedbackBus
import com.example.data.auth.LocalOfflineSessionStoreContract
import com.example.data.auth.LocalSessionSnapshot
import com.example.data.repository.MockTeacherRepository
import com.example.ui.auth.AuthGateway
import com.example.ui.auth.AuthState
import com.example.ui.auth.AuthViewModel
import com.example.ui.auth.OtpInputState
import com.example.ui.auth.SignUpMetadata
import com.example.ui.auth.SignupOtpKind
import com.example.ui.auth.WhatsAppOtpRequestResult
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h780dp-xhdpi")
class EmailSignupOtpTest {

    private val dispatcher = StandardTestDispatcher()

    private class RecordingAuthGateway : AuthGateway {
        val signUpCalls = AtomicInteger()
        val whatsappSignupCalls = AtomicInteger()
        val verifyCalls = AtomicInteger()
        val resendCalls = AtomicInteger()
        val whatsappResendCalls = AtomicInteger()
        val signOutCalls = AtomicInteger()
        val activationCalls = AtomicInteger()
        var verifiedEmail: String? = null
        var verifiedToken: String? = null
        var resentEmail: String? = null
        var verifiedOtpKind: SignupOtpKind? = null
        var requestedPhone: String? = null
        var signupOtpResult = WhatsAppOtpRequestResult("teacher-verified-id", sent = true, otpKind = SignupOtpKind.SIGNUP)
        var resendOtpResult = WhatsAppOtpRequestResult("teacher-verified-id", sent = true, otpKind = SignupOtpKind.SIGNUP)
        var verifyFailure: Throwable? = null
        var activationFailure: Throwable? = null
        private var sessionCreated = false

        override suspend fun awaitInitialization(timeoutMs: Long) = Unit
        override fun currentSessionExists(): Boolean = sessionCreated
        override fun currentUserId(): String? = if (sessionCreated) "teacher-verified-id" else null
        override fun currentUserEmail(): String? = if (sessionCreated) verifiedEmail else null
        override suspend fun signInWithEmail(email: String, password: String) = Unit
        override suspend fun signInWithPhone(phone: String, password: String) = Unit
        override suspend fun signUpWithEmail(
            email: String,
            password: String,
            metadata: SignUpMetadata,
            redirectUrl: String
        ) {
            signUpCalls.incrementAndGet()
        }
        override suspend fun signOut() {
            signOutCalls.incrementAndGet()
        }
        override suspend fun resetPasswordForEmail(email: String, redirectUrl: String) = Unit

        override suspend fun requestSignupWhatsAppOtp(
            email: String,
            password: String,
            metadata: SignUpMetadata,
            redirectUrl: String
        ): WhatsAppOtpRequestResult {
            whatsappSignupCalls.incrementAndGet()
            requestedPhone = metadata.phone
            return signupOtpResult
        }

        override suspend fun resendSignupWhatsAppOtp(
            email: String,
            userId: String,
            phone: String
        ): WhatsAppOtpRequestResult {
            whatsappResendCalls.incrementAndGet()
            resentEmail = email
            requestedPhone = phone
            return resendOtpResult
        }

        override suspend fun verifySignupEmailOtp(
            email: String,
            token: String,
            otpKind: SignupOtpKind
        ) {
            verifyCalls.incrementAndGet()
            verifiedEmail = email
            verifiedToken = token
            verifiedOtpKind = otpKind
            verifyFailure?.let { throw it }
            sessionCreated = true
        }

        override suspend fun activateTeacherAfterEmailConfirmation() {
            activationCalls.incrementAndGet()
            activationFailure?.let { throw it }
        }

        override suspend fun resendSignupEmailOtp(email: String) {
            resendCalls.incrementAndGet()
            resentEmail = email
        }
    }

    private class RecordingOfflineSessionStore : LocalOfflineSessionStoreContract {
        private var snapshot: LocalSessionSnapshot? = null

        override fun saveAuthenticatedSession(
            teacherId: String,
            email: String?,
            accountStatus: String,
            verifiedAtMs: Long
        ) {
            snapshot = LocalSessionSnapshot(
                teacherId = teacherId,
                email = email,
                accountStatus = accountStatus,
                lastVerifiedAtMs = verifiedAtMs
            )
        }

        override suspend fun saveAuthenticatedSessionDurable(
            teacherId: String,
            email: String?,
            accountStatus: String,
            verifiedAtMs: Long
        ): Boolean {
            saveAuthenticatedSession(teacherId, email, accountStatus, verifiedAtMs)
            return true
        }

        override fun updateAccountStatus(teacherId: String, accountStatus: String, verifiedAtMs: Long) {
            val current = snapshot?.takeIf { it.teacherId == teacherId } ?: LocalSessionSnapshot(teacherId = teacherId)
            snapshot = current.copy(accountStatus = accountStatus, lastVerifiedAtMs = verifiedAtMs)
        }

        override fun loadRestorableSession(): LocalSessionSnapshot? = snapshot

        override fun clear() {
            snapshot = null
        }

        override suspend fun clearDurable(): Boolean {
            clear()
            return true
        }

        fun savedSnapshot(): LocalSessionSnapshot? = snapshot
    }

    private fun buildViewModel(
        gateway: RecordingAuthGateway,
        teardownCalls: AtomicInteger = AtomicInteger(),
        offlineSessionStore: RecordingOfflineSessionStore = RecordingOfflineSessionStore()
    ): AuthViewModel = AuthViewModel(
        teacherRepository = MockTeacherRepository(),
        authGateway = gateway,
        onActiveTeacherBound = {},
        onSignOutSession = {
            teardownCalls.incrementAndGet()
            Result.success(Unit)
        },
        checkSessionOnInit = false,
        offlineSessionStore = offlineSessionStore
    )

    private fun prepareSignup(viewModel: AuthViewModel, email: String = "teacher@madar.app") {
        viewModel.onRegFullNameChange("أ. محمود أحمد")
        viewModel.onRegPhoneChange("01012345678")
        assertTrue(viewModel.nextRegistrationStep())

        viewModel.onRegStageSelected(EducationalStages.SECONDARY)
        assertTrue(viewModel.nextRegistrationStep())

        viewModel.onRegSubjectSelected("الفيزياء")
        assertTrue(viewModel.nextRegistrationStep())

        viewModel.onRegEmailChange(email)
        viewModel.onRegPasswordChange("Strong@2026")
        viewModel.onRegConfirmPasswordChange("Strong@2026")
        assertTrue(viewModel.nextRegistrationStep())
    }

    @Before
    fun setUp() {
        AuthFeedbackBus.clear()
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        AuthFeedbackBus.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun `signup sends code screen state without auto logging in`() = runTest(dispatcher) {
        val gateway = RecordingAuthGateway()
        val viewModel = buildViewModel(gateway)
        var callbackCount = 0

        prepareSignup(viewModel)
        viewModel.submitRegistration { callbackCount++ }
        advanceUntilIdle()

        assertEquals(1, gateway.whatsappSignupCalls.get())
        assertEquals(1, callbackCount)
        assertEquals("teacher@madar.app", viewModel.pendingVerificationEmail.value)
        assertEquals("01012345678", viewModel.pendingVerificationPhone.value)
        assertEquals("01012345678", gateway.requestedPhone)
        assertEquals("", viewModel.verificationCode.value)
        assertEquals(AuthState.LoggedOut, viewModel.authState.value)
        assertTrue(viewModel.successMessage.value.orEmpty().contains("8 أرقام"))
        assertTrue(viewModel.successMessage.value.orEmpty().contains("واتساب"))
        assertTrue(viewModel.resendAvailableAtMs.value > System.currentTimeMillis())
    }

    @Test
    fun `signup send failure still keeps user verification state for resend`() = runTest(dispatcher) {
        val gateway = RecordingAuthGateway().apply {
            signupOtpResult = WhatsAppOtpRequestResult(
                userId = "teacher-verified-id",
                sent = false,
                message = "تعذر إرسال الرمز. أعد الإرسال.",
                otpKind = SignupOtpKind.SIGNUP
            )
        }
        val viewModel = buildViewModel(gateway)
        var callbackCount = 0
        prepareSignup(viewModel)
        viewModel.submitRegistration { callbackCount++ }
        advanceUntilIdle()

        assertEquals(1, callbackCount)
        assertEquals("teacher@madar.app", viewModel.pendingVerificationEmail.value)
        assertEquals("01012345678", viewModel.pendingVerificationPhone.value)
        assertTrue(viewModel.errorMessage.value.orEmpty().contains("تعذر إرسال الرمز"))
        assertEquals(AuthState.LoggedOut, viewModel.authState.value)
    }

    @Test
    fun `valid signup OTP activates teacher and keeps session for direct entry`() = runTest(dispatcher) {
        val gateway = RecordingAuthGateway()
        val teardownCalls = AtomicInteger()
        val offlineSessionStore = RecordingOfflineSessionStore()
        val viewModel = buildViewModel(gateway, teardownCalls, offlineSessionStore)
        prepareSignup(viewModel)
        viewModel.submitRegistration {}
        advanceUntilIdle()
        val signOutCallsBeforeOtp = gateway.signOutCalls.get()

        viewModel.onVerificationCodeChange("١٢٣٤٥٦٧٨")
        assertEquals("12345678", viewModel.verificationCode.value)

        var successCount = 0
        viewModel.verifySignupEmail { successCount++ }
        advanceUntilIdle()
        viewModel.verifySignupEmail { successCount++ }
        advanceUntilIdle()

        assertEquals(1, gateway.verifyCalls.get())
        assertEquals("teacher@madar.app", gateway.verifiedEmail)
        assertEquals("12345678", gateway.verifiedToken)
        assertEquals(SignupOtpKind.SIGNUP, gateway.verifiedOtpKind)
        assertEquals(1, gateway.activationCalls.get())
        // signUp intentionally clears any previous session before and after creating the account;
        // OTP verification itself must not issue another sign-out or tear down the accepted session.
        assertEquals(signOutCallsBeforeOtp, gateway.signOutCalls.get())
        assertEquals(0, teardownCalls.get())
        assertEquals(1, successCount)
        assertTrue(viewModel.emailVerificationVerified.value)
        assertTrue(viewModel.otpActivationPending.value)
        assertEquals(AuthState.LoggedOut, viewModel.authState.value)
        assertEquals("teacher-verified-id", offlineSessionStore.savedSnapshot()?.teacherId)
        assertEquals("active", offlineSessionStore.savedSnapshot()?.accountStatus)

        viewModel.finishSignupEmailVerification()
        assertFalse(viewModel.otpActivationPending.value)
        assertEquals(AuthState.LoggedIn("teacher-verified-id", "teacher@madar.app"), viewModel.authState.value)
    }

    @Test
    fun `activation retry does not consume the already verified OTP again`() = runTest(dispatcher) {
        val gateway = RecordingAuthGateway().apply {
            activationFailure = java.io.IOException("Unable to resolve host")
        }
        val teardownCalls = AtomicInteger()
        val offlineSessionStore = RecordingOfflineSessionStore()
        val viewModel = buildViewModel(gateway, teardownCalls, offlineSessionStore)
        prepareSignup(viewModel)
        viewModel.submitRegistration {}
        advanceUntilIdle()

        viewModel.onVerificationCodeChange("12345678")
        viewModel.verifySignupEmail {}
        advanceUntilIdle()

        assertEquals(1, gateway.verifyCalls.get())
        assertEquals(1, gateway.activationCalls.get())
        assertEquals("12345678", viewModel.verificationCode.value)
        assertFalse(viewModel.emailVerificationVerified.value)
        assertTrue(viewModel.otpActivationPending.value)
        assertTrue(viewModel.errorMessage.value.orEmpty().contains("تم تأكيد الحساب بالفعل"))

        gateway.activationFailure = null
        viewModel.verifySignupEmail {}
        advanceUntilIdle()

        assertEquals(1, gateway.verifyCalls.get())
        assertEquals(2, gateway.activationCalls.get())
        assertTrue(viewModel.emailVerificationVerified.value)
        assertTrue(viewModel.otpActivationPending.value)
        assertEquals(0, teardownCalls.get())
    }

    @Test
    fun `incomplete OTP cannot be sent to Supabase`() = runTest(dispatcher) {
        val gateway = RecordingAuthGateway()
        val viewModel = buildViewModel(gateway)
        prepareSignup(viewModel)
        viewModel.submitRegistration {}
        advanceUntilIdle()

        viewModel.onVerificationCodeChange("123456")
        viewModel.verifySignupEmail {}
        advanceUntilIdle()

        assertEquals(0, gateway.verifyCalls.get())
        assertFalse(viewModel.emailVerificationVerified.value)
        assertNotNull(viewModel.errorMessage.value)
    }

    @Test
    fun `rejected signup OTP increments errorGeneration every time even with identical error`() = runTest(dispatcher) {
        val gateway = RecordingAuthGateway().apply {
            verifyFailure = IllegalArgumentException("otp_expired")
        }
        val viewModel = buildViewModel(gateway)
        prepareSignup(viewModel)
        viewModel.submitRegistration {}
        advanceUntilIdle()

        viewModel.onVerificationCodeChange("12345678")
        viewModel.verifySignupEmail {}
        advanceUntilIdle()
        assertEquals(1, viewModel.otpErrorGeneration.value)
        assertEquals(com.example.ui.auth.OtpFeedbackKind.INVALID_OR_EXPIRED, viewModel.otpFeedbackKind.value)
        assertTrue(viewModel.errorMessage.value.orEmpty().contains("الكود غير صحيح أو انتهت صلاحيته"))
        viewModel.clearVerificationCodeAfterError()
        assertEquals("", viewModel.verificationCode.value)

        // Second identical failure must bump errorGeneration so the animation replays.
        viewModel.onVerificationCodeChange("87654321")
        viewModel.verifySignupEmail {}
        advanceUntilIdle()
        assertEquals(2, viewModel.otpErrorGeneration.value)
        assertFalse(viewModel.emailVerificationVerified.value)
    }

    @Test
    fun `offline OTP verification preserves entered digits and marks offline kind`() = runTest(dispatcher) {
        val gateway = RecordingAuthGateway().apply {
            verifyFailure = java.io.IOException("Unable to resolve host")
        }
        val viewModel = buildViewModel(gateway)
        prepareSignup(viewModel)
        viewModel.submitRegistration {}
        advanceUntilIdle()

        viewModel.onVerificationCodeChange("12345678")
        viewModel.verifySignupEmail {}
        advanceUntilIdle()

        assertEquals("12345678", viewModel.verificationCode.value)
        assertEquals(com.example.ui.auth.OtpFeedbackKind.OFFLINE, viewModel.otpFeedbackKind.value)
        assertEquals(0, viewModel.otpErrorGeneration.value)
        assertTrue(viewModel.errorMessage.value.orEmpty().contains("إعادة المحاولة"))
    }

    @Test
    fun `rate limited OTP verification keeps digits and enforces cooldown`() = runTest(dispatcher) {
        val gateway = RecordingAuthGateway().apply {
            verifyFailure = IllegalStateException("over_request_rate_limit")
        }
        val viewModel = buildViewModel(gateway)
        prepareSignup(viewModel)
        viewModel.submitRegistration {}
        advanceUntilIdle()

        viewModel.onVerificationCodeChange("12345678")
        viewModel.verifySignupEmail {}
        advanceUntilIdle()

        assertEquals("12345678", viewModel.verificationCode.value)
        assertEquals(com.example.ui.auth.OtpFeedbackKind.RATE_LIMITED, viewModel.otpFeedbackKind.value)
        assertEquals(0, viewModel.otpErrorGeneration.value)
        assertTrue(viewModel.resendAvailableAtMs.value > System.currentTimeMillis())
    }

    @Test
    fun `resend is blocked during active 60 second cooldown`() = runTest(dispatcher) {
        val gateway = RecordingAuthGateway()
        val viewModel = buildViewModel(gateway)
        prepareSignup(viewModel, email = "resend@madar.app")
        viewModel.submitRegistration {}
        advanceUntilIdle()

        viewModel.resendSignupVerificationCode()
        advanceUntilIdle()

        assertEquals(0, gateway.whatsappResendCalls.get())
    }

    @Test
    fun `WhatsApp phone is masked before display`() {
        assertEquals("010•••••678", OtpInputState.maskPhone("01012345678"))
    }

    @Test
    fun `OTP normalization accepts Arabic and Persian digits and caps at eight`() {
        assertEquals("01234567", OtpInputState.normalize("٠١۲۳۴۵xyz6789"))
        assertEquals("12345678", OtpInputState.normalize("1234567890", maxLength = 8))
        assertTrue(OtpInputState.isComplete("12345678"))
        assertFalse(OtpInputState.isComplete("1234567"))
        assertFalse(OtpInputState.isComplete("1234567x"))
    }

    @Test
    fun `finishing confirmation clears pending OTP and exposes login success message`() = runTest(dispatcher) {
        val gateway = RecordingAuthGateway()
        val viewModel = buildViewModel(gateway)
        prepareSignup(viewModel)
        viewModel.submitRegistration {}
        advanceUntilIdle()
        viewModel.onVerificationCodeChange("12345678")
        viewModel.verifySignupEmail {}
        advanceUntilIdle()

        viewModel.finishSignupEmailVerification()

        assertNull(viewModel.pendingVerificationEmail.value)
        assertNull(viewModel.pendingVerificationPhone.value)
        assertEquals("", viewModel.verificationCode.value)
        assertFalse(viewModel.emailVerificationVerified.value)
        assertTrue(viewModel.successMessage.value.orEmpty().contains("تأكيد حسابك"))
        assertEquals(AuthState.LoggedIn("teacher-verified-id", "teacher@madar.app"), viewModel.authState.value)
    }
}
