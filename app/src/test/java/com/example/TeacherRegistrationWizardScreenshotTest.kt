package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.core.model.EducationalStages
import com.example.data.repository.ThemeMode
import com.example.ui.auth.RegistrationStep
import com.example.ui.auth.RegistrationWizardState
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

        // Submit & Back buttons remain immediately visible and unclipped on small 320x580 phone
        composeRule.onNodeWithTag("signup_submit_button").assertIsDisplayed()
        composeRule.onNodeWithTag("wizard_back_button").assertIsDisplayed()
        // All review items and notice banner can be scrolled smoothly without overlap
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
}
