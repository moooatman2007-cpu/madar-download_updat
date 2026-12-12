package com.example.ui.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Balance
import androidx.compose.material.icons.outlined.Biotech
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.HistoryEdu
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PrecisionManufacturing
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.SubjectIconType

@Immutable
data class RegistrationPalette(
    val isDark: Boolean,
    val backgroundTop: Color,
    val backgroundBottom: Color,
    val cardSurface: Color,
    val cardBorder: Color,
    val elevatedSurface: Color,
    val elevatedBorder: Color,
    val inputBackground: Color,
    val inputBorder: Color,
    val inputFocusedBorder: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val navyPrimary: Color,
    val navyOnPrimary: Color,
    val accentBlue: Color,
    val accentBlueSoft: Color,
    val goldAccent: Color,
    val goldSoft: Color,
    val goldBorder: Color,
    val emerald: Color,
    val emeraldSoft: Color,
    val errorText: Color,
    val errorBg: Color,
    val errorBorder: Color
)

private val LightRegistrationPalette = RegistrationPalette(
    isDark = false,
    backgroundTop = Color(0xFFFAF7F0),
    backgroundBottom = Color(0xFFF3EFE4),
    cardSurface = Color(0xFFFFFFFF),
    cardBorder = Color(0xFFE6DEC9),
    elevatedSurface = Color(0xFFFAF8F3),
    elevatedBorder = Color(0xFFE2DAC5),
    inputBackground = Color(0xFFFDFCF9),
    inputBorder = Color(0xFFD8D0BE),
    inputFocusedBorder = Color(0xFF0F2347),
    textPrimary = Color(0xFF10192D),
    textSecondary = Color(0xFF475569),
    textMuted = Color(0xFF7B8598),
    navyPrimary = Color(0xFF0F2347),
    navyOnPrimary = Color(0xFFFFFFFF),
    accentBlue = Color(0xFF1E40AF),
    accentBlueSoft = Color(0xFFEFF6FF),
    goldAccent = Color(0xFFA97B1E),
    goldSoft = Color(0xFFFBF4E2),
    goldBorder = Color(0xFFE2C98A),
    emerald = Color(0xFF0D9488),
    emeraldSoft = Color(0xFFECF8F4),
    errorText = Color(0xFFB91C1C),
    errorBg = Color(0xFFFEF2F2),
    errorBorder = Color(0xFFFECACA)
)

private val DarkRegistrationPalette = RegistrationPalette(
    isDark = true,
    backgroundTop = Color(0xFF07132B),
    backgroundBottom = Color(0xFF0B1A38),
    cardSurface = Color(0xFF0F1D36),
    cardBorder = Color(0xFF213659),
    elevatedSurface = Color(0xFF142544),
    elevatedBorder = Color(0xFF29416B),
    inputBackground = Color(0xFF0A1529),
    inputBorder = Color(0xFF233B6E),
    inputFocusedBorder = Color(0xFF60A5FA),
    textPrimary = Color(0xFFF8FAFC),
    textSecondary = Color(0xFFCBD5E1),
    textMuted = Color(0xFF94A3B8),
    navyPrimary = Color(0xFF2563EB),
    navyOnPrimary = Color(0xFFFFFFFF),
    accentBlue = Color(0xFF60A5FA),
    accentBlueSoft = Color(0xFF172B4D),
    goldAccent = Color(0xFFE0B85C),
    goldSoft = Color(0xFF2A2213),
    goldBorder = Color(0xFF634F23),
    emerald = Color(0xFF10B981),
    emeraldSoft = Color(0xFF0E2C27),
    errorText = Color(0xFFFCA5A5),
    errorBg = Color(0xFF33181D),
    errorBorder = Color(0xFF7F1D1D)
)

@Composable
fun rememberRegistrationPalette(): RegistrationPalette {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return remember(isDark) {
        if (isDark) DarkRegistrationPalette else LightRegistrationPalette
    }
}

fun SubjectIconType.toVectorIcon(): ImageVector = when (this) {
    SubjectIconType.ARABIC -> Icons.Outlined.AutoStories
    SubjectIconType.MATH -> Icons.Outlined.Calculate
    SubjectIconType.ENGLISH -> Icons.Outlined.Translate
    SubjectIconType.SCIENCE -> Icons.Outlined.Science
    SubjectIconType.SOCIAL_STUDIES -> Icons.Outlined.Public
    SubjectIconType.RELIGION -> Icons.AutoMirrored.Filled.MenuBook
    SubjectIconType.ICT -> Icons.Outlined.Computer
    SubjectIconType.SKILLS -> Icons.Outlined.PrecisionManufacturing
    SubjectIconType.FOREIGN_LANG_1 -> Icons.Outlined.Language
    SubjectIconType.FOREIGN_LANG_2 -> Icons.Outlined.Translate
    SubjectIconType.PHYSICS -> Icons.Outlined.Bolt
    SubjectIconType.CHEMISTRY -> Icons.Outlined.Science
    SubjectIconType.BIOLOGY -> Icons.Outlined.Biotech
    SubjectIconType.GEOLOGY -> Icons.Outlined.Explore
    SubjectIconType.HISTORY -> Icons.Outlined.HistoryEdu
    SubjectIconType.GEOGRAPHY -> Icons.Outlined.Public
    SubjectIconType.PHILOSOPHY -> Icons.Outlined.Balance
    SubjectIconType.PSYCHOLOGY -> Icons.Outlined.Psychology
    SubjectIconType.OTHER -> Icons.Outlined.EditNote
}

@Composable
fun WizardFieldLabel(
    label: String,
    icon: ImageVector,
    palette: RegistrationPalette,
    required: Boolean = true
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = palette.accentBlue,
            modifier = Modifier.size(17.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = if (required) "$label *" else label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            ),
            color = palette.textPrimary
        )
    }
}

@Composable
fun WizardInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    palette: RegistrationPalette,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    inputTestTag: String? = null,
    errorText: String? = null,
    errorTestTag: String? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) {
    val focusRequester = remember { FocusRequester() }
    val borderColor = when {
        errorText != null -> palette.errorText
        !enabled -> palette.inputBorder.copy(alpha = 0.6f)
        value.isNotBlank() -> palette.accentBlue.copy(alpha = 0.7f)
        else -> palette.inputBorder
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(16.dp),
            color = if (enabled) palette.inputBackground else palette.inputBackground.copy(alpha = 0.75f),
            border = BorderStroke(
                width = if (errorText != null) 1.5.dp else 1.dp,
                color = borderColor
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        enabled = enabled,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { focusRequester.requestFocus() }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (leadingIcon != null) {
                    leadingIcon()
                    Spacer(modifier = Modifier.width(10.dp))
                }

                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    enabled = enabled,
                    singleLine = true,
                    textStyle = TextStyle(
                        fontSize = 14.sp,
                        color = if (enabled) palette.textPrimary else palette.textMuted,
                        fontWeight = FontWeight.Medium
                    ),
                    visualTransformation = visualTransformation,
                    keyboardOptions = keyboardOptions,
                    keyboardActions = keyboardActions,
                    cursorBrush = SolidColor(palette.accentBlue),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .focusRequester(focusRequester)
                        .then(if (inputTestTag != null) Modifier.testTag(inputTestTag) else Modifier),
                    decorationBox = { innerTextField ->
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (value.isEmpty()) {
                                Text(
                                    text = placeholder,
                                    style = TextStyle(
                                        fontSize = 13.sp,
                                        color = palette.textMuted
                                    )
                                )
                            }
                            innerTextField()
                        }
                    }
                )

                if (trailingIcon != null) {
                    trailingIcon()
                }
            }
        }

        if (errorText != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = errorText,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp
                ),
                color = palette.errorText,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .then(if (errorTestTag != null) Modifier.testTag(errorTestTag) else Modifier)
            )
        }
    }
}
