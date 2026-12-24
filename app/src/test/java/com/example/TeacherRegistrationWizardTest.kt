package com.example

import androidx.compose.ui.test.assertIsDisplayed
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
import com.example.core.model.StageSubjectCatalog
import com.example.core.model.Teacher
import com.example.data.auth.AuthFeedbackBus
import com.example.data.auth.LocalOfflineSessionStoreContract
import com.example.data.auth.LocalSessionSnapshot
import com.example.data.repository.MockTeacherRepository
import com.example.ui.auth.AuthGateway
import com.example.ui.auth.AuthMode
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.AuthState
import com.example.ui.auth.AuthViewModel
import com.example.ui.auth.RegistrationStep
import com.example.ui.auth.RegistrationValidators
import com.example.ui.auth.SignUpMetadata
import com.example.ui.auth.SignupOtpKind
import com.example.ui.auth.WhatsAppOtpRequestResult
import com.example.ui.auth.checkPasswordRequirements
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
class TeacherRegistrationWizardTest {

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

    private class FakeAuthGateway : AuthGateway {
        var sessionExists = false
        var userId: String? = null
        var userEmail: String? = null
        var signUpError: Throwable? = null
        var signInError: Throwable? = null
        var signUpGate: CompletableDeferred<Unit>? = null

        val signUpCalls = AtomicInteger(0)
        val signOutCalls = AtomicInteger(0)
        var lastSignUpEmail: String? = null
        var lastSignUpPassword: String? = null
        var lastSignUpMetadata: SignUpMetadata? = null
        var lastRedirectUrl: String? = null

        override suspend fun awaitInitialization(timeoutMs: Long) {}
        override fun currentSessionExists(): Boolean = sessionExists
        override fun currentUserId(): String? = userId
        override fun currentUserEmail(): String? = userEmail

        override suspend fun signInWithEmail(email: String, password: String) {
            signInError?.let { throw it }
            sessionExists = true
            userId = "teacher-123"
            userEmail = email
        }

        override suspend fun signInWithPhone(phone: String, password: String) {
            signInError?.let { throw it }
        }

        override suspend fun signUpWithEmail(
            email: String,
            password: String,
            metadata: SignUpMetadata,
            redirectUrl: String
        ) = Unit

        override suspend fun requestSignupWhatsAppOtp(
            email: String,
            password: String,
            metadata: SignUpMetadata,
            redirectUrl: String
        ): WhatsAppOtpRequestResult {
            signUpCalls.incrementAndGet()
            signUpGate?.await()
            signUpError?.let { throw it }
            lastSignUpEmail = email
            lastSignUpPassword = password
            lastSignUpMetadata = metadata
            lastRedirectUrl = redirectUrl
            return WhatsAppOtpRequestResult(
                userId = "teacher-123",
                sent = true,
                otpKind = SignupOtpKind.SIGNUP
            )
        }


        override suspend fun signOut() {
            signOutCalls.incrementAndGet()
            sessionExists = false
        }

        override suspend fun resetPasswordForEmail(email: String, redirectUrl: String) {}
    }

    private fun buildViewModel(
        gateway: FakeAuthGateway = FakeAuthGateway(),
        teacherRepository: MockTeacherRepository = MockTeacherRepository()
    ): AuthViewModel = AuthViewModel(
        teacherRepository = teacherRepository,
        authGateway = gateway,
        onActiveTeacherBound = {},
        onSignOutSession = { Result.success(Unit) },
        checkSessionOnInit = false,
        offlineSessionStore = ImmediateOfflineSessionStore()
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

    // =========================================================================
    // 1. Navigation through all 5 steps (Compose UI + ViewModel)
    // =========================================================================

    @Test
    fun `test 01 - multi step wizard navigates sequentially through all 5 steps in UI`() = runTest(testDispatcher) {
        val gateway = FakeAuthGateway()
        val viewModel = buildViewModel(gateway)

        composeRule.setContent {
            StudentManagerTheme {
                AuthScreen(
                    viewModel = viewModel,
                    initialAuthMode = AuthMode.SIGNUP,
                    onLoginSuccess = {},
                    onAccountRestricted = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Step 1: Personal Info
        composeRule.onNodeWithTag("wizard_step_indicator").assertIsDisplayed()
        composeRule.onNodeWithText("الخطوة 1 من 5").assertIsDisplayed()
        composeRule.onNodeWithText("خلينا نتعرف عليك").assertIsDisplayed()

        composeRule.onNodeWithTag("signup_fullname_input").performTextInput("أ. محمود أحمد")
        composeRule.onNodeWithTag("signup_phone_input").performTextInput("01012345678")
        composeRule.onNodeWithTag("wizard_next_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Step 2: Educational Stage
        composeRule.onNodeWithText("الخطوة 2 من 5").assertIsDisplayed()
        composeRule.onNodeWithText("ما المرحلة التعليمية التي تدرسها؟").assertIsDisplayed()
        composeRule.onNodeWithTag("stage_card_ثانوي").performScrollTo().performClick()
        composeRule.onNodeWithTag("wizard_next_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Step 3: Subject Selection
        composeRule.onNodeWithText("الخطوة 3 من 5").assertIsDisplayed()
        composeRule.onNodeWithText("ما المادة التي تقوم بتدريسها؟").assertIsDisplayed()
        composeRule.onNodeWithTag("subject_card_الفيزياء").performScrollTo().performClick()
        composeRule.onNodeWithTag("wizard_next_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Step 4: Credentials
        composeRule.onNodeWithText("الخطوة 4 من 5").assertIsDisplayed()
        composeRule.onNodeWithText("أمّن حسابك").assertIsDisplayed()
        composeRule.onNodeWithTag("signup_email_input").performTextInput("mahmoud@madar.edu.eg")
        composeRule.onNodeWithTag("signup_password_input").performTextInput("Strong@2026")
        composeRule.onNodeWithTag("signup_password_rules").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("wizard_next_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Step 5: Review & Submit (and verify password is NEVER rendered on review screen)
        composeRule.onNodeWithText("الخطوة 5 من 5").assertIsDisplayed()
        composeRule.onNodeWithText("راجع بياناتك قبل الانضمام").assertIsDisplayed()
        composeRule.onNodeWithTag("review_name_value").assertIsDisplayed()
        composeRule.onNodeWithTag("review_phone_value").assertIsDisplayed()
        composeRule.onNodeWithTag("review_stage_value").assertIsDisplayed()
        composeRule.onNodeWithTag("review_subject_value").assertIsDisplayed()
        composeRule.onNodeWithTag("review_email_value").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Strong@2026").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("signup_submit_button").assertIsDisplayed().performClick()
        advanceUntilIdle()
        composeRule.waitForIdle()

        assertEquals(1, gateway.signUpCalls.get())
        assertEquals("الفيزياء", gateway.lastSignUpMetadata?.subject)
        assertEquals("ثانوي", gateway.lastSignUpMetadata?.educationalStage)
        assertEquals("01012345678", gateway.lastSignUpMetadata?.phone)
        assertEquals("أ. محمود أحمد", gateway.lastSignUpMetadata?.fullName)
    }

    // =========================================================================
    // 2. Back navigation preserves entered data
    // =========================================================================

    @Test
    fun `test 02 - navigating backwards preserves previously entered wizard data`() {
        val viewModel = buildViewModel()

        viewModel.onRegFullNameChange("أ. سارة علي")
        viewModel.onRegPhoneChange("01122334455")
        assertTrue(viewModel.nextRegistrationStep())

        viewModel.onRegStageSelected(EducationalStages.PREPARATORY)
        assertTrue(viewModel.nextRegistrationStep())

        viewModel.onRegSubjectSelected("الرياضيات")
        assertTrue(viewModel.nextRegistrationStep())

        viewModel.onRegEmailChange("sara@madar.app")
        viewModel.onRegPasswordChange("Pass@1234")
        viewModel.onRegConfirmPasswordChange("Pass@1234")
        assertTrue(viewModel.nextRegistrationStep())
        assertEquals(RegistrationStep.REVIEW_AND_SUBMIT, viewModel.registrationState.value.currentStep)

        // Go back to Step 4 -> Step 3 -> Step 2 -> Step 1
        assertTrue(viewModel.previousRegistrationStep())
        assertEquals(RegistrationStep.CREDENTIALS, viewModel.registrationState.value.currentStep)
        assertEquals("sara@madar.app", viewModel.registrationState.value.email)

        assertTrue(viewModel.previousRegistrationStep())
        assertEquals(RegistrationStep.SUBJECT_SELECTION, viewModel.registrationState.value.currentStep)
        assertEquals("الرياضيات", viewModel.registrationState.value.selectedSubjectId)

        assertTrue(viewModel.previousRegistrationStep())
        assertEquals(RegistrationStep.EDUCATIONAL_STAGE, viewModel.registrationState.value.currentStep)
        assertEquals(EducationalStages.PREPARATORY, viewModel.registrationState.value.educationalStage)

        assertTrue(viewModel.previousRegistrationStep())
        assertEquals(RegistrationStep.PERSONAL_INFO, viewModel.registrationState.value.currentStep)
        assertEquals("أ. سارة علي", viewModel.registrationState.value.fullName)
        assertEquals("01122334455", viewModel.registrationState.value.phone)
    }

    // =========================================================================
    // 3. Personal info validation
    // =========================================================================

    @Test
    fun `test 03 - personal info validation blocks advancing when name is empty or too short`() {
        val viewModel = buildViewModel()

        viewModel.onRegFullNameChange("")
        viewModel.onRegPhoneChange("01012345678")
        assertFalse(viewModel.nextRegistrationStep())
        assertEquals(RegistrationStep.PERSONAL_INFO, viewModel.registrationState.value.currentStep)
        assertNotNull(viewModel.registrationState.value.fullNameError)

        viewModel.onRegFullNameChange("أ")
        assertFalse(viewModel.nextRegistrationStep())
        assertEquals(RegistrationStep.PERSONAL_INFO, viewModel.registrationState.value.currentStep)
        assertNotNull(viewModel.registrationState.value.fullNameError)

        viewModel.onRegFullNameChange("أ. طارق")
        assertTrue(viewModel.nextRegistrationStep())
        assertNull(viewModel.registrationState.value.fullNameError)
        assertEquals(RegistrationStep.EDUCATIONAL_STAGE, viewModel.registrationState.value.currentStep)
    }

    // =========================================================================
    // 4. Egyptian phone validation & normalization (Arabic & English numerals)
    // =========================================================================

    @Test
    fun `test 04 - egyptian phone validator normalizes Arabic and international numbers and rejects invalid ones`() {
        // Valid local English
        val r1 = RegistrationValidators.validateAndNormalizeEgyptianPhone("01012345678")
        assertTrue(r1.isValid)
        assertEquals("01012345678", r1.normalizedPhone)

        // Valid Arabic-Indic numerals
        val r2 = RegistrationValidators.validateAndNormalizeEgyptianPhone("٠١٢٣٤٥٦٧٨٩٠")
        assertTrue(r2.isValid)
        assertEquals("01234567890", r2.normalizedPhone)

        // Valid +20 with spaces/dashes
        val r3 = RegistrationValidators.validateAndNormalizeEgyptianPhone("+20 155-123-4567")
        assertTrue(r3.isValid)
        assertEquals("01551234567", r3.normalizedPhone)

        // Valid 0020 with Arabic numerals
        val r4 = RegistrationValidators.validateAndNormalizeEgyptianPhone("٠٠٢٠١١٢٢٣٣٤٤٥٥")
        assertTrue(r4.isValid)
        assertEquals("01122334455", r4.normalizedPhone)

        // Invalid prefix 013
        val inv1 = RegistrationValidators.validateAndNormalizeEgyptianPhone("01312345678")
        assertFalse(inv1.isValid)
        assertNotNull(inv1.errorMessage)

        // Too short
        val inv2 = RegistrationValidators.validateAndNormalizeEgyptianPhone("01012345")
        assertFalse(inv2.isValid)

        // Non-Egyptian +966
        val inv3 = RegistrationValidators.validateAndNormalizeEgyptianPhone("+966501234567")
        assertFalse(inv3.isValid)

        // Letters
        val inv4 = RegistrationValidators.validateAndNormalizeEgyptianPhone("0101234abcd")
        assertFalse(inv4.isValid)
    }

    // =========================================================================
    // 5. Email validation
    // =========================================================================

    @Test
    fun `test 05 - email validation rejects malformed addresses and accepts valid emails`() {
        assertNotNull(RegistrationValidators.validateEmail(""))
        assertNotNull(RegistrationValidators.validateEmail("not-an-email"))
        assertNotNull(RegistrationValidators.validateEmail("teacher@"))
        assertNotNull(RegistrationValidators.validateEmail("teacher@domain"))
        assertNull(RegistrationValidators.validateEmail("teacher.madar+1@school.edu.eg"))
    }

    // =========================================================================
    // 6. All 5 password rules validation
    // =========================================================================

    @Test
    fun `test 06 - all 5 password strength rules are enforced accurately`() {
        // Missing length (< 8)
        val shortPass = checkPasswordRequirements("Ab1!xyz")
        assertFalse(shortPass.hasMinLength)
        assertFalse(shortPass.isValid)

        // Missing uppercase
        val noUpper = checkPasswordRequirements("abcdef1!")
        assertFalse(noUpper.hasUppercase)
        assertFalse(noUpper.isValid)

        // Missing lowercase
        val noLower = checkPasswordRequirements("ABCDEF1!")
        assertFalse(noLower.hasLowercase)
        assertFalse(noLower.isValid)

        // Missing digit
        val noDigit = checkPasswordRequirements("Abcdefg!")
        assertFalse(noDigit.hasDigit)
        assertFalse(noDigit.isValid)

        // Missing special char
        val noSpecial = checkPasswordRequirements("Abcdefg1")
        assertFalse(noSpecial.hasSpecialChar)
        assertFalse(noSpecial.isValid)

        // Valid strong password
        val valid = checkPasswordRequirements("Abcdef1!")
        assertTrue(valid.hasMinLength)
        assertTrue(valid.hasUppercase)
        assertTrue(valid.hasLowercase)
        assertTrue(valid.hasDigit)
        assertTrue(valid.hasSpecialChar)
        assertTrue(valid.isValid)
    }

    // =========================================================================
    // 7. Password confirmation mismatch
    // =========================================================================

    @Test
    fun `test 07 - one strong password and visible rules are enough to advance without a duplicate field`() {
        val viewModel = buildViewModel()
        viewModel.onRegFullNameChange("أ. كريم")
        viewModel.onRegPhoneChange("01012345678")
        assertTrue(viewModel.nextRegistrationStep())
        viewModel.onRegStageSelected(EducationalStages.PRIMARY)
        assertTrue(viewModel.nextRegistrationStep())
        viewModel.onRegSubjectSelected("الرياضيات")
        assertTrue(viewModel.nextRegistrationStep())

        viewModel.onRegEmailChange("kareem@madar.app")
        viewModel.onRegPasswordChange("weak")
        assertFalse(viewModel.nextRegistrationStep())
        assertEquals(RegistrationStep.CREDENTIALS, viewModel.registrationState.value.currentStep)
        assertNotNull(viewModel.registrationState.value.passwordError)

        viewModel.onRegPasswordChange("Strong@2026")
        assertTrue(viewModel.nextRegistrationStep())
        assertEquals(RegistrationStep.REVIEW_AND_SUBMIT, viewModel.registrationState.value.currentStep)
        assertEquals("Strong@2026", viewModel.registrationState.value.confirmPassword)
    }

    // =========================================================================
    // 8, 9, 10, 11. Stage subjects & cross-stage isolation
    // =========================================================================

    @Test
    fun `test 08 - primary stage exposes exact primary subjects plus other`() {
        val primarySubjects = StageSubjectCatalog.getSubjectsForStage(EducationalStages.PRIMARY).map { it.id }
        assertEquals(
            listOf(
                "اللغة العربية",
                "الرياضيات",
                "اللغة الإنجليزية",
                "العلوم",
                "الدراسات الاجتماعية",
                "التربية الدينية والقرآن الكريم",
                "تكنولوجيا المعلومات والاتصالات",
                "المهارات المهنية",
                StageSubjectCatalog.CUSTOM_SUBJECT_ID
            ),
            primarySubjects
        )
    }

    @Test
    fun `test 09 - preparatory stage exposes exact preparatory subjects including second foreign language`() {
        val prepSubjects = StageSubjectCatalog.getSubjectsForStage(EducationalStages.PREPARATORY).map { it.id }
        assertEquals(
            listOf(
                "اللغة العربية",
                "الرياضيات",
                "اللغة الإنجليزية",
                "العلوم",
                "الدراسات الاجتماعية",
                "التربية الدينية والقرآن الكريم",
                "اللغة الأجنبية الثانية",
                "تكنولوجيا المعلومات والاتصالات",
                "المهارات المهنية",
                StageSubjectCatalog.CUSTOM_SUBJECT_ID
            ),
            prepSubjects
        )
    }

    @Test
    fun `test 10 - general secondary stage exposes only general secondary subjects plus other`() {
        val secSubjects = StageSubjectCatalog.getSubjectsForStage(EducationalStages.SECONDARY).map { it.id }
        assertEquals(
            listOf(
                "اللغة العربية",
                "اللغة الأجنبية الأولى",
                "اللغة الأجنبية الثانية",
                "الرياضيات",
                "الفيزياء",
                "الكيمياء",
                "الأحياء",
                "الجيولوجيا وعلوم البيئة",
                "التاريخ",
                "الجغرافيا",
                "الفلسفة والمنطق",
                "علم النفس والاجتماع",
                StageSubjectCatalog.CUSTOM_SUBJECT_ID
            ),
            secSubjects
        )
    }

    @Test
    fun `test 10a - Baccalaureate stage exposes its separate subject catalog plus other`() {
        val baccalaureateSubjects = StageSubjectCatalog
            .getSubjectsForStage(EducationalStages.BACCALAUREATE)
            .map { it.id }
        assertEquals(
            listOf(
                "اللغة العربية",
                "التاريخ المصري",
                "الرياضيات",
                "العلوم المتكاملة",
                "الفلسفة والمنطق",
                "اللغة الأجنبية الأولى",
                "التربية الدينية",
                "اللغة الأجنبية الثانية",
                "البرمجة والذكاء الاصطناعي",
                "نشاط التربية الرياضية",
                "المحاسبة",
                "إدارة الأعمال",
                "علم النفس",
                "الثقافة المالية",
                "الأحياء (مستوى متقدم)",
                "الكيمياء (مستوى متقدم)",
                "الرياضيات (مستوى متقدم)",
                "الفيزياء (مستوى متقدم)",
                "الاقتصاد (مستوى متقدم)",
                "الجغرافيا (مستوى متقدم)",
                "الإحصاء",
                StageSubjectCatalog.CUSTOM_SUBJECT_ID
            ),
            baccalaureateSubjects
        )
    }

    @Test
    fun `test 11 - subjects do not leak between primary, preparatory, and secondary stages`() {
        val primary = StageSubjectCatalog.getSubjectsForStage(EducationalStages.PRIMARY, includeOtherOption = false).map { it.id }.toSet()
        val prep = StageSubjectCatalog.getSubjectsForStage(EducationalStages.PREPARATORY, includeOtherOption = false).map { it.id }.toSet()
        val secondary = StageSubjectCatalog.getSubjectsForStage(EducationalStages.SECONDARY, includeOtherOption = false).map { it.id }.toSet()
        val baccalaureate = StageSubjectCatalog.getSubjectsForStage(EducationalStages.BACCALAUREATE, includeOtherOption = false).map { it.id }.toSet()

        val secondaryOnly = listOf(
            "الفيزياء", "الكيمياء", "الأحياء", "الجيولوجيا وعلوم البيئة",
            "التاريخ", "الجغرافيا", "الفلسفة والمنطق", "علم النفس والاجتماع", "اللغة الأجنبية الأولى"
        )
        secondaryOnly.forEach { subj ->
            assertFalse("Primary must not contain $subj", primary.contains(subj))
            assertFalse("Preparatory must not contain $subj", prep.contains(subj))
        }

        val basicOnly = listOf(
            "العلوم", "الدراسات الاجتماعية", "التربية الدينية والقرآن الكريم",
            "تكنولوجيا المعلومات والاتصالات", "المهارات المهنية"
        )
        basicOnly.forEach { subj ->
            assertFalse("Secondary must not contain $subj", secondary.contains(subj))
        }

        assertFalse("Primary must not include second foreign language", primary.contains("اللغة الأجنبية الثانية"))
        assertTrue("Preparatory must include second foreign language", prep.contains("اللغة الأجنبية الثانية"))

        val baccalaureateOnly = listOf(
            "التاريخ المصري", "العلوم المتكاملة", "البرمجة والذكاء الاصطناعي",
            "الثقافة المالية", "الأحياء (مستوى متقدم)", "الإحصاء"
        )
        baccalaureateOnly.forEach { subject ->
            assertFalse("General secondary must not contain $subject", secondary.contains(subject))
            assertTrue("Baccalaureate must contain $subject", baccalaureate.contains(subject))
        }
        assertFalse("Baccalaureate must not contain General Secondary geology", baccalaureate.contains("الجيولوجيا وعلوم البيئة"))
    }

    // =========================================================================
    // 12. Resetting subject when stage changes
    // =========================================================================

    @Test
    fun `test 12 - changing educational stage resets previously selected subject and UI updates cards`() {
        val viewModel = buildViewModel()

        viewModel.onRegFullNameChange("أ. نور الهدى")
        viewModel.onRegPhoneChange("01012345678")
        assertTrue(viewModel.nextRegistrationStep())

        // Choose Primary and select "العلوم"
        viewModel.onRegStageSelected(EducationalStages.PRIMARY)
        assertTrue(viewModel.nextRegistrationStep())
        viewModel.onRegSubjectSelected("العلوم")
        assertEquals("العلوم", viewModel.registrationState.value.selectedSubjectId)

        // Go back and change stage to Secondary -> must reset subject
        assertTrue(viewModel.previousRegistrationStep())
        viewModel.onRegStageSelected(EducationalStages.SECONDARY)

        assertEquals(EducationalStages.SECONDARY, viewModel.registrationState.value.educationalStage)
        assertEquals("", viewModel.registrationState.value.selectedSubjectId)
        assertEquals("", viewModel.registrationState.value.customSubject)

        // Trying to advance from Step 3 without picking a secondary subject must be blocked
        assertTrue(viewModel.nextRegistrationStep())
        assertFalse(viewModel.nextRegistrationStep())
        assertEquals(RegistrationStep.SUBJECT_SELECTION, viewModel.registrationState.value.currentStep)
        assertNotNull(viewModel.registrationState.value.subjectError)
    }

    // =========================================================================
    // 13. Custom "مادة أخرى" option validation & submission
    // =========================================================================

    @Test
    fun `test 13 - selecting other subject reveals input in UI, validates non empty, and submits custom value`() = runTest(testDispatcher) {
        val gateway = FakeAuthGateway()
        val viewModel = buildViewModel(gateway)

        viewModel.onRegFullNameChange("أ. يوسف حسن")
        viewModel.onRegPhoneChange("01555556666")
        viewModel.nextRegistrationStep()
        viewModel.onRegStageSelected(EducationalStages.PRIMARY)
        viewModel.nextRegistrationStep()

        composeRule.setContent {
            StudentManagerTheme {
                AuthScreen(
                    viewModel = viewModel,
                    initialAuthMode = AuthMode.SIGNUP,
                    onLoginSuccess = {},
                    onAccountRestricted = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Tap "مادة أخرى"
        composeRule.onNodeWithTag("subject_card_${StageSubjectCatalog.CUSTOM_SUBJECT_ID}")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()

        // Try clicking Next with empty custom subject -> blocked with error
        composeRule.onNodeWithTag("wizard_next_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("signup_custom_subject_error").performScrollTo().assertIsDisplayed()

        // Enter custom subject and proceed
        composeRule.onNodeWithTag("signup_custom_subject_input")
            .performScrollTo()
            .performTextReplacement("التربية الموسيقية")
        composeRule.onNodeWithTag("wizard_next_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Credentials
        composeRule.onNodeWithTag("signup_email_input").performTextInput("youssef@madar.app")
        composeRule.onNodeWithTag("signup_password_input").performTextInput("Youssef@2026")
        composeRule.onNodeWithTag("signup_password_rules").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("wizard_next_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Review should display custom subject
        composeRule.onNodeWithText("التربية الموسيقية").assertIsDisplayed()
        composeRule.onNodeWithTag("signup_submit_button").assertIsDisplayed().performClick()
        advanceUntilIdle()

        assertEquals(1, gateway.signUpCalls.get())
        assertEquals("التربية الموسيقية", gateway.lastSignUpMetadata?.subject)
    }

    // =========================================================================
    // 14. Full signup submission sends normalized phone, stage, fullName, and subject metadata
    // =========================================================================

    @Test
    fun `test 14 - submitRegistration transmits full_name, normalized phone, educational_stage, and subject metadata`() = runTest(testDispatcher) {
        val gateway = FakeAuthGateway()
        val viewModel = buildViewModel(gateway)
        var callbackEmail: String? = null

        viewModel.onRegFullNameChange("  أ.   حسام الدين  ")
        viewModel.onRegPhoneChange("٠١٠٠٩٩٨٨٧٧٦")
        assertTrue(viewModel.nextRegistrationStep())

        viewModel.onRegStageSelected(EducationalStages.PREPARATORY)
        assertTrue(viewModel.nextRegistrationStep())

        viewModel.onRegSubjectSelected("اللغة الأجنبية الثانية")
        assertTrue(viewModel.nextRegistrationStep())

        viewModel.onRegEmailChange("  hossam@madar.app  ")
        viewModel.onRegPasswordChange("Hossam@2026")
        viewModel.onRegConfirmPasswordChange("Hossam@2026")
        assertTrue(viewModel.nextRegistrationStep())

        viewModel.submitRegistration { callbackEmail = it }
        advanceUntilIdle()

        assertEquals(1, gateway.signUpCalls.get())
        assertEquals("hossam@madar.app", gateway.lastSignUpEmail)
        assertEquals("hossam@madar.app", callbackEmail)
        assertEquals("أ. حسام الدين", gateway.lastSignUpMetadata?.fullName)
        assertEquals("01009988776", gateway.lastSignUpMetadata?.phone)
        assertEquals("إعدادي", gateway.lastSignUpMetadata?.educationalStage)
        assertEquals("اللغة الأجنبية الثانية", gateway.lastSignUpMetadata?.subject)
        assertNotNull(viewModel.successMessage.value)
        assertNull(viewModel.errorMessage.value)
        // Passwords wiped cleanly after registration
        assertEquals("", viewModel.registrationState.value.password)
        assertEquals("", viewModel.registrationState.value.confirmPassword)
    }

    // =========================================================================
    // 15. Duplicate submit prevention
    // =========================================================================

    @Test
    fun `test 15 - concurrent or double taps on submit trigger only a single signup request`() = runTest(testDispatcher) {
        val gate = CompletableDeferred<Unit>()
        val gateway = FakeAuthGateway().apply { signUpGate = gate }
        val viewModel = buildViewModel(gateway)

        viewModel.onRegFullNameChange("أ. منى")
        viewModel.onRegPhoneChange("01012345678")
        viewModel.nextRegistrationStep()
        viewModel.onRegStageSelected(EducationalStages.SECONDARY)
        viewModel.nextRegistrationStep()
        viewModel.onRegSubjectSelected("الكيمياء")
        viewModel.nextRegistrationStep()
        viewModel.onRegEmailChange("mona@madar.app")
        viewModel.onRegPasswordChange("Mona@2026")
        viewModel.onRegConfirmPasswordChange("Mona@2026")
        viewModel.nextRegistrationStep()

        composeRule.setContent {
            StudentManagerTheme {
                AuthScreen(
                    viewModel = viewModel,
                    initialAuthMode = AuthMode.SIGNUP,
                    onLoginSuccess = {},
                    onAccountRestricted = {}
                )
            }
        }
        composeRule.waitForIdle()

        // First click starts request and locks button + viewModel isLoading
        composeRule.onNodeWithTag("signup_submit_button").assertIsDisplayed().performClick()
        assertTrue(viewModel.isLoading.value)
        testDispatcher.scheduler.runCurrent()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("signup_submit_button").assertIsNotEnabled()

        // Second direct VM call while in flight must also be ignored
        viewModel.submitRegistration {}
        testDispatcher.scheduler.runCurrent()
        assertEquals(1, gateway.signUpCalls.get())

        gate.complete(Unit)
        advanceUntilIdle()
        composeRule.waitForIdle()

        assertEquals(1, gateway.signUpCalls.get())
        assertFalse(viewModel.isLoading.value)
    }

    // =========================================================================
    // 16. Failure / network / timeout handling during signup
    // =========================================================================

    @Test
    fun `test 16 - network, timeout, and rate limit errors show safe Arabic message and never report success`() = runTest(testDispatcher) {
        val gateway = FakeAuthGateway()
        val viewModel = buildViewModel(gateway)

        fun populateAllSteps() {
            viewModel.onRegFullNameChange("أ. خالد")
            viewModel.onRegPhoneChange("01234567890")
            viewModel.nextRegistrationStep()
            viewModel.onRegStageSelected(EducationalStages.PRIMARY)
            viewModel.nextRegistrationStep()
            viewModel.onRegSubjectSelected("العلوم")
            viewModel.nextRegistrationStep()
            viewModel.onRegEmailChange("khaled@madar.app")
            viewModel.onRegPasswordChange("Khaled@2026")
            viewModel.onRegConfirmPasswordChange("Khaled@2026")
            viewModel.nextRegistrationStep()
        }

        // Case A: Offline / UnknownHostException
        populateAllSteps()
        gateway.signUpError = UnknownHostException("Unable to resolve host")
        var succeeded = false
        viewModel.submitRegistration { succeeded = true }
        advanceUntilIdle()

        assertFalse(succeeded)
        assertNull(viewModel.successMessage.value)
        assertEquals(
            "تعذر الاتصال بالخادم، يرجى التحقق من اتصال الإنترنت والمحاولة مرة أخرى.",
            viewModel.errorMessage.value
        )
        assertEquals(RegistrationStep.REVIEW_AND_SUBMIT, viewModel.registrationState.value.currentStep)

        // Case B: Timeout
        gateway.signUpError = SocketTimeoutException("timeout")
        viewModel.submitRegistration { succeeded = true }
        advanceUntilIdle()
        assertFalse(succeeded)
        assertNotNull(viewModel.errorMessage.value)

        // Case C: Rate Limit
        gateway.signUpError = Exception("over_email_send_rate_limit")
        viewModel.submitRegistration { succeeded = true }
        advanceUntilIdle()
        assertFalse(succeeded)
        assertEquals("تم تجاوز عدد محاولات التسجيل، حاول مرة أخرى بعد قليل.", viewModel.errorMessage.value)
    }

    // =========================================================================
    // 17. Pending account approval flow preserved (no auto-activation or auto-login)
    // =========================================================================

    @Test
    fun `test 17 - signup keeps authState LoggedOut and pending teacher remains restricted on login`() = runTest(testDispatcher) {
        val gateway = FakeAuthGateway()
        val pendingTeacher = Teacher(
            id = "teacher-123",
            email = "newteacher@madar.app",
            fullName = "أ. ريم",
            educationalStage = EducationalStages.SECONDARY,
            subject = "الأحياء",
            accountStatus = "pending"
        )
        val teacherRepo = MockTeacherRepository(pendingTeacher)
        val viewModel = buildViewModel(gateway, teacherRepo)

        viewModel.onRegFullNameChange("أ. ريم")
        viewModel.onRegPhoneChange("01098765432")
        viewModel.nextRegistrationStep()
        viewModel.onRegStageSelected(EducationalStages.SECONDARY)
        viewModel.nextRegistrationStep()
        viewModel.onRegSubjectSelected("الأحياء")
        viewModel.nextRegistrationStep()
        viewModel.onRegEmailChange("newteacher@madar.app")
        viewModel.onRegPasswordChange("Reem@2026")
        viewModel.onRegConfirmPasswordChange("Reem@2026")
        viewModel.nextRegistrationStep()

        viewModel.submitRegistration {}
        advanceUntilIdle()

        // Must log out cleanly after sign-up and never auto-login
        assertEquals(AuthState.LoggedOut, viewModel.authState.value)
        assertTrue(gateway.signOutCalls.get() >= 2)

        // Subsequent signIn while teacher is pending must route to AccountRestricted("pending")
        var loginSucceeded: Boolean? = null
        viewModel.signIn("newteacher@madar.app", "Reem@2026") { loginSucceeded = it }
        advanceUntilIdle()

        assertEquals(false, loginSucceeded)
        assertEquals(AuthState.AccountRestricted("pending"), viewModel.authState.value)
    }
}
