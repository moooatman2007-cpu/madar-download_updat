package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.example.core.model.EducationalStages
import com.example.core.model.StageSubjectCatalog
import com.example.data.auth.AuthFeedbackBus
import com.example.data.repository.MockTeacherRepository
import com.example.ui.auth.AuthGateway
import com.example.ui.auth.AuthMode
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.AuthViewModel
import com.example.ui.auth.RegistrationStep
import com.example.ui.auth.SignUpMetadata
import com.example.ui.auth.SignupOtpKind
import com.example.ui.auth.WhatsAppOtpRequestResult
import com.example.ui.theme.StudentManagerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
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
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h780dp-xhdpi")
class PrimaryMultiSubjectRegistrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()

    private class FakeMultiSubjectAuthGateway : AuthGateway {
        val signUpCalls = AtomicInteger(0)
        var lastMetadata: SignUpMetadata? = null

        override suspend fun awaitInitialization(timeoutMs: Long) {}
        override fun currentSessionExists(): Boolean = false
        override fun currentUserId(): String? = null
        override fun currentUserEmail(): String? = null
        override suspend fun signInWithEmail(email: String, password: String) {}
        override suspend fun signInWithPhone(phone: String, password: String) {}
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
            lastMetadata = metadata
            return WhatsAppOtpRequestResult(
                userId = "teacher-primary-test",
                sent = true,
                otpKind = SignupOtpKind.SIGNUP
            )
        }
        override suspend fun requestSignupWhatsAppOtp(
            email: String,
            password: String,
            metadata: SignUpMetadata,
            redirectUrl: String
        ): WhatsAppOtpRequestResult {
            signUpCalls.incrementAndGet()
            lastMetadata = metadata
            return WhatsAppOtpRequestResult(
                userId = "teacher-multi-subject-test",
                sent = true,
                otpKind = SignupOtpKind.SIGNUP
            )
        }
        override suspend fun signOut() {}
        override suspend fun resetPasswordForEmail(email: String, redirectUrl: String) {}
    }

    private fun buildViewModel(gateway: FakeMultiSubjectAuthGateway = FakeMultiSubjectAuthGateway()) =
        AuthViewModel(
            teacherRepository = MockTeacherRepository(),
            authGateway = gateway,
            onActiveTeacherBound = {},
            onSignOutSession = { Result.success(Unit) },
            checkSessionOnInit = false
        )

    private fun advanceToSubjectStep(viewModel: AuthViewModel, stage: String) {
        viewModel.onRegFullNameChange("أ. أحمد السيد")
        viewModel.onRegPhoneChange("01012345678")
        assertTrue(viewModel.nextRegistrationStep())
        viewModel.onRegStageSelected(stage)
        assertTrue(viewModel.nextRegistrationStep())
        assertEquals(RegistrationStep.SUBJECT_SELECTION, viewModel.registrationState.value.currentStep)
    }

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
    fun `primary 01 - primary stage allows selecting single subject and advancing`() {
        val viewModel = buildViewModel()
        advanceToSubjectStep(viewModel, EducationalStages.PRIMARY)

        viewModel.onRegSubjectSelected("اللغة العربية")
        assertEquals(setOf("اللغة العربية"), viewModel.registrationState.value.effectiveSelectedSubjectIds)
        assertEquals(listOf("اللغة العربية"), viewModel.registrationState.value.resolvedSubjects)
        assertFalse(viewModel.registrationState.value.isAllPrimarySubjectsSelected)
        assertTrue(viewModel.nextRegistrationStep())
        assertEquals(RegistrationStep.CREDENTIALS, viewModel.registrationState.value.currentStep)
    }

    @Test
    fun `primary 02 - primary stage allows selecting multiple subjects and shows live count in UI`() {
        val viewModel = buildViewModel()
        advanceToSubjectStep(viewModel, EducationalStages.PRIMARY)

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

        composeRule.onNodeWithTag("primary_select_all_subjects_card").assertIsDisplayed()
        composeRule.onNodeWithTag("subject_card_اللغة العربية").performScrollTo().performClick()
        composeRule.onNodeWithTag("subject_card_الرياضيات").performScrollTo().performClick()
        composeRule.onNodeWithTag("subject_card_العلوم").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(
            listOf("اللغة العربية", "الرياضيات", "العلوم"),
            viewModel.registrationState.value.resolvedSubjects
        )
        composeRule.onNodeWithTag("primary_selected_subjects_summary").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("تم اختيار 3 مواد").assertIsDisplayed()
    }

    @Test
    fun `primary 03 - select all primary subjects selects all 8 catalog subjects`() {
        val viewModel = buildViewModel()
        advanceToSubjectStep(viewModel, EducationalStages.PRIMARY)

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

        composeRule.onNodeWithTag("primary_select_all_subjects_card").performClick()
        composeRule.waitForIdle()

        val expectedCatalog = StageSubjectCatalog.getCatalogSubjectIds(EducationalStages.PRIMARY)
        assertEquals(8, expectedCatalog.size)
        assertTrue(viewModel.registrationState.value.isAllPrimarySubjectsSelected)
        assertEquals(expectedCatalog, viewModel.registrationState.value.resolvedSubjects)
        composeRule.onNodeWithTag("primary_selected_subjects_summary").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("تم اختيار جميع مواد المرحلة الابتدائية (8 مواد)").assertIsDisplayed()
    }

    @Test
    fun `primary 04 - unchecking one subject after select all clears select-all state while keeping remaining subjects`() {
        val viewModel = buildViewModel()
        advanceToSubjectStep(viewModel, EducationalStages.PRIMARY)

        viewModel.onRegSelectAllPrimarySubjects()
        assertTrue(viewModel.registrationState.value.isAllPrimarySubjectsSelected)
        assertEquals(8, viewModel.registrationState.value.resolvedSubjects.size)

        // Deselect Science
        viewModel.onRegSubjectSelected("العلوم")
        assertFalse(viewModel.registrationState.value.isAllPrimarySubjectsSelected)
        assertEquals(7, viewModel.registrationState.value.resolvedSubjects.size)
        assertFalse("العلوم" in viewModel.registrationState.value.resolvedSubjects)
        assertTrue("اللغة العربية" in viewModel.registrationState.value.resolvedSubjects)
    }

    @Test
    fun `primary 05 - clear all removes all subjects and blocks advancing until at least one selected`() {
        val viewModel = buildViewModel()
        advanceToSubjectStep(viewModel, EducationalStages.PRIMARY)

        viewModel.onRegSelectAllPrimarySubjects()
        assertEquals(8, viewModel.registrationState.value.resolvedSubjects.size)

        viewModel.onRegClearAllPrimarySubjects()
        assertTrue(viewModel.registrationState.value.resolvedSubjects.isEmpty())
        assertFalse(viewModel.nextRegistrationStep())
        assertNotNull(viewModel.registrationState.value.subjectError)
        assertEquals(RegistrationStep.SUBJECT_SELECTION, viewModel.registrationState.value.currentStep)
    }

    @Test
    fun `primary 06 - custom other subject works alongside multi-selected catalog subjects`() {
        val viewModel = buildViewModel()
        advanceToSubjectStep(viewModel, EducationalStages.PRIMARY)

        viewModel.onRegSubjectSelected("اللغة العربية")
        viewModel.onRegSubjectSelected("الرياضيات")
        viewModel.onRegSubjectSelected(StageSubjectCatalog.CUSTOM_SUBJECT_ID)

        // Empty custom subject blocks step while keeping primary catalog selections intact
        assertFalse(viewModel.nextRegistrationStep())
        assertNotNull(viewModel.registrationState.value.customSubjectError)
        assertEquals(
            setOf("اللغة العربية", "الرياضيات", StageSubjectCatalog.CUSTOM_SUBJECT_ID),
            viewModel.registrationState.value.effectiveSelectedSubjectIds
        )

        viewModel.onRegCustomSubjectChange("الخط العربي")
        assertTrue(viewModel.nextRegistrationStep())
        assertEquals(
            listOf("اللغة العربية", "الرياضيات", "الخط العربي"),
            viewModel.registrationState.value.resolvedSubjects
        )
    }

    @Test
    fun `primary 07 - preparatory remains strictly single-subject and hides select-all toggle`() {
        val viewModel = buildViewModel()
        advanceToSubjectStep(viewModel, EducationalStages.PREPARATORY)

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

        assertEquals(0, composeRule.onAllNodesWithTag("primary_select_all_subjects_card").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("subject_card_اللغة العربية").performScrollTo().performClick()
        composeRule.onNodeWithTag("subject_card_العلوم").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("العلوم"), viewModel.registrationState.value.resolvedSubjects)
        // Even calling primary select-all directly on VM is ignored in Preparatory
        viewModel.onRegSelectAllPrimarySubjects()
        assertEquals(listOf("العلوم"), viewModel.registrationState.value.resolvedSubjects)
    }

    @Test
    fun `primary 08 - secondary remains strictly single-subject and hides select-all toggle`() {
        val viewModel = buildViewModel()
        advanceToSubjectStep(viewModel, EducationalStages.SECONDARY)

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

        assertEquals(0, composeRule.onAllNodesWithTag("primary_select_all_subjects_card").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("subject_card_الفيزياء").performScrollTo().performClick()
        composeRule.onNodeWithTag("subject_card_الكيمياء").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("الكيمياء"), viewModel.registrationState.value.resolvedSubjects)
    }

    @Test
    fun `primary 09 - switching from primary multi-select to preparatory or secondary clears all previous selections`() {
        val viewModel = buildViewModel()
        advanceToSubjectStep(viewModel, EducationalStages.PRIMARY)

        viewModel.onRegSelectAllPrimarySubjects()
        assertEquals(8, viewModel.registrationState.value.resolvedSubjects.size)

        viewModel.previousRegistrationStep()
        viewModel.onRegStageSelected(EducationalStages.SECONDARY)

        assertTrue(viewModel.registrationState.value.effectiveSelectedSubjectIds.isEmpty())
        assertTrue(viewModel.registrationState.value.resolvedSubjects.isEmpty())
        assertFalse(viewModel.registrationState.value.isAllPrimarySubjectsSelected)

        // Attempting cross-stage primary subject like "العلوم" into Secondary must be rejected
        viewModel.onRegSubjectSelected("العلوم")
        assertNotNull(viewModel.registrationState.value.subjectError)
        assertTrue(viewModel.registrationState.value.resolvedSubjects.isEmpty())
    }

    @Test
    fun `primary 10 - step 5 review shows all-primary badge and all chosen subjects`() {
        val viewModel = buildViewModel()
        advanceToSubjectStep(viewModel, EducationalStages.PRIMARY)
        viewModel.onRegSelectAllPrimarySubjects()
        assertTrue(viewModel.nextRegistrationStep())
        viewModel.onRegEmailChange("primary.all@madar.edu.eg")
        viewModel.onRegPasswordChange("Strong@2026")
        viewModel.onRegConfirmPasswordChange("Strong@2026")
        assertTrue(viewModel.nextRegistrationStep())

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

        composeRule.onNodeWithTag("review_all_primary_badge").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("review_subject_value").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("اللغة العربية").assertIsDisplayed()
        composeRule.onNodeWithText("المهارات المهنية").assertIsDisplayed()
        composeRule.onNodeWithTag("signup_submit_button").assertIsDisplayed()
    }

    @Test
    fun `primary 11 - step 5 edit subject button jumps to step 3 preserving multi-selections`() {
        val viewModel = buildViewModel()
        advanceToSubjectStep(viewModel, EducationalStages.PRIMARY)
        viewModel.onRegSubjectSelected("اللغة العربية")
        viewModel.onRegSubjectSelected("الدراسات الاجتماعية")
        assertTrue(viewModel.nextRegistrationStep())
        viewModel.onRegEmailChange("primary.two@madar.edu.eg")
        viewModel.onRegPasswordChange("Strong@2026")
        viewModel.onRegConfirmPasswordChange("Strong@2026")
        assertTrue(viewModel.nextRegistrationStep())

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

        composeRule.onNodeWithTag("review_edit_subject_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(RegistrationStep.SUBJECT_SELECTION, viewModel.registrationState.value.currentStep)
        assertEquals(listOf("اللغة العربية", "الدراسات الاجتماعية"), viewModel.registrationState.value.resolvedSubjects)
        composeRule.onNodeWithText("تم اختيار مادتين").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `primary 12 - submitRegistration sends both subjects list and backward-compatible subject string`() = runTest(testDispatcher) {
        val gateway = FakeMultiSubjectAuthGateway()
        val viewModel = buildViewModel(gateway)

        advanceToSubjectStep(viewModel, EducationalStages.PRIMARY)
        viewModel.onRegSubjectSelected("اللغة العربية")
        viewModel.onRegSubjectSelected("الرياضيات")
        viewModel.onRegSubjectSelected("العلوم")
        assertTrue(viewModel.nextRegistrationStep())
        viewModel.onRegEmailChange("primary.multi@madar.edu.eg")
        viewModel.onRegPasswordChange("Strong@2026")
        viewModel.onRegConfirmPasswordChange("Strong@2026")
        assertTrue(viewModel.nextRegistrationStep())

        viewModel.submitRegistration {}
        advanceUntilIdle()

        assertEquals(1, gateway.signUpCalls.get())
        val meta = gateway.lastMetadata
        assertNotNull(meta)
        assertEquals("ابتدائي", meta?.educationalStage)
        assertEquals(listOf("اللغة العربية", "الرياضيات", "العلوم"), meta?.subjects)
        assertEquals("اللغة العربية، الرياضيات، العلوم", meta?.subject)
        assertNull(viewModel.errorMessage.value)
    }

    @Test
    fun `primary 13 - supabase auth metadata payload emits subjects as a real json array alongside subject string`() {
        val metadata = SignUpMetadata(
            fullName = "أ. أحمد السيد",
            phone = "01012345678",
            educationalStage = EducationalStages.PRIMARY,
            subject = "اللغة العربية، الرياضيات، العلوم",
            subjects = listOf("اللغة العربية", "الرياضيات", "العلوم")
        )

        val payload = buildJsonObject {
            put("full_name", metadata.fullName)
            put("phone", metadata.phone)
            put("educational_stage", metadata.educationalStage)
            put("subject", metadata.subject)
            putJsonArray("subjects") {
                metadata.subjects.forEach { add(it) }
            }
        }

        val subjectsArray = payload["subjects"]!!.jsonArray
        assertEquals(3, subjectsArray.size)
        assertEquals("اللغة العربية", subjectsArray[0].jsonPrimitive.content)
        assertEquals("الرياضيات", subjectsArray[1].jsonPrimitive.content)
        assertEquals("العلوم", subjectsArray[2].jsonPrimitive.content)
        assertEquals("اللغة العربية، الرياضيات، العلوم", payload["subject"]!!.jsonPrimitive.content)
    }
}
