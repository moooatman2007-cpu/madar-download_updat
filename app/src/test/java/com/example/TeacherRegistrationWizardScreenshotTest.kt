package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.core.model.EducationalStages
import com.example.core.model.StageSubjectCatalog
import com.example.data.repository.ThemeMode
import com.example.ui.auth.LoginScreen
import com.example.ui.auth.RegistrationStep
import com.example.ui.auth.RegistrationWizardState
import com.example.ui.auth.ResetPasswordDialog
import com.example.ui.auth.SignUpWizardScreen
import com.example.ui.theme.StudentManagerTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h780dp-xhdpi")
class TeacherRegistrationWizardScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleState(step: RegistrationStep = RegistrationStep.REVIEW_AND_SUBMIT) = RegistrationWizardState(
        currentStep = step,
        fullName = "أ. محمود أحمد عبد الله",
        phone = "01012345678",
        educationalStage = EducationalStages.SECONDARY,
        selectedSubjectId = "الفيزياء",
        email = "mahmoud.physics.madar@example.com"
    )

    @Composable
    private fun HostedWizard(
        state: RegistrationWizardState,
        themeMode: ThemeMode = ThemeMode.LIGHT,
        simulatedStatusTopDp: Float = 24f,
        simulatedNavBottomDp: Float = 24f,
        simulatedImeBottomDp: Float = 0f,
        onNextStep: () -> Unit = {},
        onPreviousStep: () -> Unit = {},
        onGoToStep: (RegistrationStep) -> Unit = {}
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            StudentManagerTheme(themeMode = themeMode) {
                Scaffold(
                    contentWindowInsets = WindowInsets(
                        left = 0.dp,
                        top = simulatedStatusTopDp.dp,
                        right = 0.dp,
                        bottom = simulatedNavBottomDp.dp
                    )
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .consumeWindowInsets(innerPadding)
                            .padding(bottom = simulatedImeBottomDp.dp)
                    ) {
                        SignUpWizardScreen(
                            state = state,
                            isLoading = false,
                            errorMessage = null,
                            onFullNameChange = {},
                            onPhoneChange = {},
                            onStageSelected = {},
                            onSubjectSelected = {},
                            onSelectAllPrimarySubjects = {},
                            onClearAllPrimarySubjects = {},
                            onCustomSubjectChange = {},
                            onEmailChange = {},
                            onPasswordChange = {},
                            onConfirmPasswordChange = {},
                            onNextStep = onNextStep,
                            onPreviousStep = onPreviousStep,
                            onGoToStep = onGoToStep,
                            onBackToLogin = {},
                            onSubmitSignUp = {}
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun HostedLogin(
        themeMode: ThemeMode = ThemeMode.LIGHT,
        identifier: String = "mahmoud@madar.edu.eg",
        password: String = "Strong@2026",
        errorMessage: String? = null,
        successMessage: String? = null,
        simulatedStatusTopDp: Float = 24f,
        simulatedNavBottomDp: Float = 24f,
        overlay: @Composable () -> Unit = {}
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            StudentManagerTheme(themeMode = themeMode) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Scaffold(
                        contentWindowInsets = WindowInsets(
                            left = 0.dp,
                            top = simulatedStatusTopDp.dp,
                            right = 0.dp,
                            bottom = simulatedNavBottomDp.dp
                        )
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                                .consumeWindowInsets(innerPadding)
                        ) {
                            LoginScreen(
                                identifier = identifier,
                                onIdentifierChange = {},
                                password = password,
                                onPasswordChange = {},
                                isLoading = false,
                                errorMessage = errorMessage,
                                successMessage = successMessage,
                                isLoginValid = identifier.isNotBlank() && password.isNotBlank(),
                                onLogin = {},
                                onSwitchToSignup = {},
                                onForgotPassword = {},
                                onWhatsAppClick = {}
                            )
                        }
                    }
                    overlay()
                }
            }
        }
    }

    private fun assertLayoutIntegrity(
        expectScrollViewportAboveBottomBar: Boolean = true
    ) {
        val rootBounds = composeRule.onRoot().getBoundsInRoot()
        val viewportBounds = composeRule.onNodeWithTag("wizard_scroll_viewport").getBoundsInRoot()
        val bottomBarBounds = composeRule.onNodeWithTag("wizard_bottom_action_bar").getBoundsInRoot()

        if (expectScrollViewportAboveBottomBar) {
            assertTrue(
                "Scroll viewport bottom (${viewportBounds.bottom}) must not overlap bottom bar top (${bottomBarBounds.top})",
                viewportBounds.bottom <= bottomBarBounds.top + 0.5.dp
            )
        }
        assertTrue(
            "Bottom action bar (${bottomBarBounds.bottom}) must stay inside screen bounds (${rootBounds.bottom})",
            bottomBarBounds.bottom <= rootBounds.bottom + 0.5.dp
        )
    }

    @Test
    fun capture_step5_review_medium_light() {
        composeRule.setContent {
            HostedWizard(state = sampleState(RegistrationStep.REVIEW_AND_SUBMIT), themeMode = ThemeMode.LIGHT)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("review_name_value").assertIsDisplayed()
        composeRule.onNodeWithTag("review_phone_value").assertIsDisplayed()
        composeRule.onNodeWithTag("review_stage_value").assertIsDisplayed()
        composeRule.onNodeWithTag("review_subject_value").assertIsDisplayed()
        composeRule.onNodeWithTag("review_email_value").assertIsDisplayed()
        composeRule.onNodeWithTag("review_notice_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("signup_submit_button").assertIsDisplayed()
        composeRule.onNodeWithTag("wizard_back_button").assertIsDisplayed()
        assertLayoutIntegrity()

        composeRule.onRoot().captureRoboImage("src/test/screenshots/wizard_step5_review_medium_light.png")
    }

    @Test
    fun capture_step5_review_medium_dark() {
        composeRule.setContent {
            HostedWizard(state = sampleState(RegistrationStep.REVIEW_AND_SUBMIT), themeMode = ThemeMode.DARK)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("review_email_value").assertIsDisplayed()
        composeRule.onNodeWithTag("review_notice_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("signup_submit_button").assertIsDisplayed()
        assertLayoutIntegrity()

        composeRule.onRoot().captureRoboImage("src/test/screenshots/wizard_step5_review_medium_dark.png")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w320dp-h580dp-xhdpi")
    fun capture_step5_review_small_light() {
        composeRule.setContent {
            HostedWizard(
                state = sampleState(RegistrationStep.REVIEW_AND_SUBMIT),
                themeMode = ThemeMode.LIGHT,
                simulatedStatusTopDp = 24f,
                simulatedNavBottomDp = 16f
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("signup_submit_button").assertIsDisplayed()
        composeRule.onNodeWithTag("wizard_back_button").assertIsDisplayed()
        composeRule.onNodeWithTag("review_email_value").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("review_notice_banner").performScrollTo().assertIsDisplayed()
        assertLayoutIntegrity()

        composeRule.onRoot().captureRoboImage("src/test/screenshots/wizard_step5_review_small_light.png")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w412dp-h915dp-xhdpi")
    fun capture_step5_review_tall_light() {
        composeRule.setContent {
            HostedWizard(state = sampleState(RegistrationStep.REVIEW_AND_SUBMIT), themeMode = ThemeMode.LIGHT)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("review_name_value").assertIsDisplayed()
        composeRule.onNodeWithTag("review_email_value").assertIsDisplayed()
        composeRule.onNodeWithTag("review_notice_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("signup_submit_button").assertIsDisplayed()
        composeRule.onNodeWithTag("wizard_switch_to_login_button").assertIsDisplayed()
        assertLayoutIntegrity()

        composeRule.onRoot().captureRoboImage("src/test/screenshots/wizard_step5_review_tall_light.png")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w412dp-h915dp-xhdpi")
    fun capture_step1_tall_light() {
        composeRule.setContent {
            HostedWizard(state = sampleState(RegistrationStep.PERSONAL_INFO), themeMode = ThemeMode.LIGHT)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("signup_fullname_input").assertIsDisplayed()
        composeRule.onNodeWithTag("signup_phone_input").assertIsDisplayed()
        composeRule.onNodeWithTag("wizard_next_button").assertIsDisplayed()
        composeRule.onNodeWithTag("wizard_switch_to_login_button").assertIsDisplayed()
        assertLayoutIntegrity()

        composeRule.onRoot().captureRoboImage("src/test/screenshots/wizard_step1_tall_light.png")
    }

    @Test
    fun capture_step4_to_step5_transition() {
        var stepState by mutableStateOf(sampleState(RegistrationStep.CREDENTIALS))
        composeRule.setContent {
            HostedWizard(
                state = stepState,
                onNextStep = { stepState = stepState.copy(currentStep = RegistrationStep.REVIEW_AND_SUBMIT) }
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wizard_next_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("review_email_value").assertIsDisplayed()
        composeRule.onNodeWithTag("review_notice_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("signup_submit_button").assertIsDisplayed()
        assertLayoutIntegrity()

        composeRule.onRoot().captureRoboImage("src/test/screenshots/wizard_step5_after_transition.png")
    }

    @Test
    fun step5_edit_and_back_actions_work_without_clipping() {
        val jumpedTo = mutableListOf<RegistrationStep>()
        var backPressed = false

        composeRule.setContent {
            HostedWizard(
                state = sampleState(RegistrationStep.REVIEW_AND_SUBMIT),
                onPreviousStep = { backPressed = true },
                onGoToStep = { jumpedTo.add(it) }
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("review_edit_personal_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("review_edit_stage_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("review_edit_subject_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("review_edit_credentials_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("wizard_back_button").assertIsDisplayed().performClick()

        assertEquals(
            listOf(
                RegistrationStep.PERSONAL_INFO,
                RegistrationStep.EDUCATIONAL_STAGE,
                RegistrationStep.SUBJECT_SELECTION,
                RegistrationStep.CREDENTIALS
            ),
            jumpedTo
        )
        assertTrue(backPressed)
    }

    @Test
    fun input_steps_with_keyboard_remain_scrollable_and_cta_accessible() {
        composeRule.setContent {
            HostedWizard(
                state = sampleState(RegistrationStep.CREDENTIALS),
                simulatedImeBottomDp = 280f
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("wizard_next_button").assertIsDisplayed()
        composeRule.onNodeWithTag("signup_email_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("signup_confirm_password_input").performScrollTo().assertIsDisplayed()
        assertLayoutIntegrity()

        composeRule.onRoot().captureRoboImage("src/test/screenshots/wizard_step4_keyboard_light.png")
    }

    // =========================================================================
    // New Login & Primary Multi-Subject Screenshots + Layout Integrity
    // =========================================================================

    @Test
    fun capture_login_medium_light() {
        composeRule.setContent {
            HostedLogin(themeMode = ThemeMode.LIGHT)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("login_title_text").assertIsDisplayed()
        composeRule.onNodeWithTag("login_submit_button").assertIsDisplayed()
        composeRule.onNodeWithTag("switch_to_signup_button").assertIsDisplayed()
        composeRule.onNodeWithTag("login_whatsapp_support_button").assertIsDisplayed()

        composeRule.onRoot().captureRoboImage("src/test/screenshots/login_screen_medium_light.png")
    }

    @Test
    fun capture_login_medium_dark() {
        composeRule.setContent {
            HostedLogin(
                themeMode = ThemeMode.DARK,
                errorMessage = "بيانات الدخول غير صحيحة، يرجى التأكد من البريد وكلمة المرور"
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("login_error_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("login_submit_button").assertIsDisplayed()

        composeRule.onRoot().captureRoboImage("src/test/screenshots/login_screen_medium_dark.png")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w320dp-h580dp-xhdpi")
    fun capture_login_small_light() {
        composeRule.setContent {
            HostedLogin(
                themeMode = ThemeMode.LIGHT,
                simulatedStatusTopDp = 24f,
                simulatedNavBottomDp = 16f
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("login_title_text").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("login_submit_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("switch_to_signup_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("login_whatsapp_support_button").performScrollTo().assertIsDisplayed()

        composeRule.onRoot().captureRoboImage("src/test/screenshots/login_screen_small_light.png")
    }

    @Test
    fun capture_reset_password_dialog_light() {
        composeRule.setContent {
            HostedLogin(
                themeMode = ThemeMode.LIGHT,
                overlay = {
                    ResetPasswordDialog(
                        emailInput = "mahmoud@madar.edu.eg",
                        onEmailChange = {},
                        emailError = null,
                        serverErrorMessage = null,
                        isLoading = false,
                        onDismiss = {},
                        onSubmit = {}
                    )
                }
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reset_password_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("reset_password_submit_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("reset_password_cancel_btn").assertIsDisplayed()

        composeRule.onRoot().captureRoboImage("src/test/screenshots/login_reset_password_dialog_light.png")
    }

    @Test
    fun capture_step3_primary_multi_several_light() {
        val state = RegistrationWizardState(
            currentStep = RegistrationStep.SUBJECT_SELECTION,
            educationalStage = EducationalStages.PRIMARY,
            selectedSubjectIds = setOf("اللغة العربية", "الرياضيات", "العلوم")
        )
        composeRule.setContent {
            HostedWizard(state = state, themeMode = ThemeMode.LIGHT)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("primary_select_all_subjects_card").assertIsDisplayed()
        composeRule.onNodeWithTag("primary_selected_subjects_summary").performScrollTo().assertIsDisplayed()
        assertLayoutIntegrity()

        composeRule.onRoot().captureRoboImage("src/test/screenshots/wizard_step3_primary_multi_light.png")
    }

    @Test
    fun capture_step3_primary_all_selected_dark() {
        val allIds = StageSubjectCatalog.getCatalogSubjectIds(EducationalStages.PRIMARY).toSet()
        val state = RegistrationWizardState(
            currentStep = RegistrationStep.SUBJECT_SELECTION,
            educationalStage = EducationalStages.PRIMARY,
            selectedSubjectIds = allIds
        )
        composeRule.setContent {
            HostedWizard(state = state, themeMode = ThemeMode.DARK)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("primary_select_all_subjects_card").assertIsDisplayed()
        composeRule.onNodeWithTag("primary_selected_subjects_summary").performScrollTo().assertIsDisplayed()
        assertLayoutIntegrity()

        composeRule.onRoot().captureRoboImage("src/test/screenshots/wizard_step3_primary_all_dark.png")
    }

    @Test
    fun capture_step3_secondary_single_select_light() {
        val state = RegistrationWizardState(
            currentStep = RegistrationStep.SUBJECT_SELECTION,
            educationalStage = EducationalStages.SECONDARY,
            selectedSubjectIds = setOf("الفيزياء"),
            selectedSubjectId = "الفيزياء"
        )
        composeRule.setContent {
            HostedWizard(state = state, themeMode = ThemeMode.LIGHT)
        }
        composeRule.waitForIdle()

        assertEquals(0, composeRule.onAllNodesWithTag("primary_select_all_subjects_card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("primary_selected_subjects_summary").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("subject_card_الفيزياء").assertIsDisplayed()
        assertLayoutIntegrity()

        composeRule.onRoot().captureRoboImage("src/test/screenshots/wizard_step3_secondary_single_light.png")
    }

    @Test
    fun capture_step5_primary_all_review_light() {
        val allIds = StageSubjectCatalog.getCatalogSubjectIds(EducationalStages.PRIMARY).toSet()
        val state = sampleState(RegistrationStep.REVIEW_AND_SUBMIT).copy(
            educationalStage = EducationalStages.PRIMARY,
            selectedSubjectIds = allIds,
            selectedSubjectId = allIds.first()
        )
        composeRule.setContent {
            HostedWizard(state = state, themeMode = ThemeMode.LIGHT)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("review_all_primary_badge").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("review_subject_value").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("signup_submit_button").assertIsDisplayed()
        assertLayoutIntegrity()

        composeRule.onRoot().captureRoboImage("src/test/screenshots/wizard_step5_primary_all_review_light.png")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w320dp-h580dp-xhdpi")
    fun capture_step5_primary_multi_small_light() {
        val state = sampleState(RegistrationStep.REVIEW_AND_SUBMIT).copy(
            educationalStage = EducationalStages.PRIMARY,
            selectedSubjectIds = setOf("اللغة العربية", "الرياضيات", "العلوم", "الدراسات الاجتماعية"),
            selectedSubjectId = "اللغة العربية"
        )
        composeRule.setContent {
            HostedWizard(
                state = state,
                themeMode = ThemeMode.LIGHT,
                simulatedStatusTopDp = 24f,
                simulatedNavBottomDp = 16f
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("signup_submit_button").assertIsDisplayed()
        composeRule.onNodeWithTag("review_subject_value").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("review_notice_banner").performScrollTo().assertIsDisplayed()
        assertLayoutIntegrity()

        composeRule.onRoot().captureRoboImage("src/test/screenshots/wizard_step5_primary_multi_small_light.png")
    }
}
