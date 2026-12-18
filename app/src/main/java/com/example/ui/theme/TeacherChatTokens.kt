package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R

val CairoFontFamily: FontFamily = FontFamily(
    Font(R.font.cairo, FontWeight.Normal),
    Font(R.font.cairo, FontWeight.Medium),
    Font(R.font.cairo, FontWeight.SemiBold),
    Font(R.font.cairo, FontWeight.Bold),
)

@Immutable
data class TeacherChatColorTokens(
    val chatBackground: Color,
    val chatPatternDot: Color,
    val headerBackground: Color,
    val headerBorder: Color,
    val headerTitle: Color,
    val headerSubtitle: Color,
    val avatarBackground: Color,
    val avatarText: Color,
    val sentBubbleBackground: Color,
    val sentBubbleText: Color,
    val sentBubbleMeta: Color,
    val sentAttachmentContainer: Color,
    val sentAttachmentText: Color,
    val sentAttachmentSubtext: Color,
    val receivedBubbleBackground: Color,
    val receivedBubbleBorder: Color,
    val receivedBubbleText: Color,
    val receivedBubbleMeta: Color,
    val receivedAttachmentContainer: Color,
    val receivedAttachmentText: Color,
    val receivedAttachmentSubtext: Color,
    val checkPendingTint: Color,
    val checkSentTint: Color,
    val checkDeliveredTint: Color,
    val checkReadTint: Color,
    val failedTint: Color,
    val failedContainer: Color,
    val failedOnContainer: Color,
    val dateHeaderBackground: Color,
    val dateHeaderBorder: Color,
    val dateHeaderText: Color,
    val inputBarBackground: Color,
    val inputBarBorder: Color,
    val inputPillBackground: Color,
    val inputPillBorder: Color,
    val inputText: Color,
    val inputPlaceholder: Color,
    val sendButtonBackground: Color,
    val sendButtonContent: Color,
    val sendButtonDisabledBackground: Color,
    val sendButtonDisabledContent: Color,
    val recordingTint: Color,
    val scrollToBottomBackground: Color,
    val scrollToBottomContent: Color,
    val scrollToBottomBorder: Color,
    val quickChipBackground: Color,
    val quickChipBorder: Color,
    val quickChipText: Color,
    val reactionActiveContainer: Color,
    val reactionInactiveContainer: Color,
)

@Immutable
data class TeacherChatDimensionTokens(
    val bubbleCornerRadius: Dp = 16.dp,
    val bubbleTailCornerRadius: Dp = 4.dp,
    val bubbleMaxWidthFraction: Float = 0.78f,
    val bubbleHorizontalPadding: Dp = 14.dp,
    val bubbleVerticalPadding: Dp = 9.dp,
    val sameSenderSpacing: Dp = 4.dp,
    val differentSenderSpacing: Dp = 12.dp,
    val dateHeaderVerticalPadding: Dp = 8.dp,
    val headerAvatarSize: Dp = 42.dp,
    val headerElevation: Dp = 3.dp,
    val receivedBubbleElevation: Dp = 1.dp,
    val sentBubbleElevation: Dp = 1.dp,
    val inputPillCornerRadius: Dp = 26.dp,
    val inputMinLines: Int = 1,
    val inputMaxLines: Int = 5,
    val actionButtonSize: Dp = 48.dp,
    val minTouchTarget: Dp = 48.dp,
    val statusIconSize: Dp = 14.dp,
    val messageBodySize: TextUnit = 15.5.sp,
    val messageBodyLineHeight: TextUnit = 23.sp,
    val messageTimeSize: TextUnit = 11.sp,
    val headerTitleSize: TextUnit = 16.sp,
    val headerSubtitleSize: TextUnit = 12.sp,
    val dateHeaderSize: TextUnit = 12.sp,
)

object TeacherChatTokens {
    val Dimensions: TeacherChatDimensionTokens = TeacherChatDimensionTokens()

    val LightColors = TeacherChatColorTokens(
        chatBackground = Color(0xFFF4F7FB),
        chatPatternDot = Color(0xFF94A3B8).copy(alpha = 0.16f),
        headerBackground = Color(0xFFFFFFFF),
        headerBorder = Color(0xFFE2E8F0),
        headerTitle = Color(0xFF0F172A),
        headerSubtitle = Color(0xFF475569),
        avatarBackground = Color(0xFFDBEAFE),
        avatarText = Color(0xFF1E40AF),
        sentBubbleBackground = MidarBlue,
        sentBubbleText = Color(0xFFFFFFFF),
        sentBubbleMeta = Color(0xFFDBEAFE),
        sentAttachmentContainer = Color(0xFF1E3A8A),
        sentAttachmentText = Color(0xFFFFFFFF),
        sentAttachmentSubtext = Color(0xFFDBEAFE),
        receivedBubbleBackground = Color(0xFFFFFFFF),
        receivedBubbleBorder = Color(0xFFE2E8F0),
        receivedBubbleText = Color(0xFF0F172A),
        receivedBubbleMeta = Color(0xFF475569),
        receivedAttachmentContainer = Color(0xFFF1F5F9),
        receivedAttachmentText = Color(0xFF0F172A),
        receivedAttachmentSubtext = Color(0xFF475569),
        checkPendingTint = Color(0xFFDBEAFE),
        checkSentTint = Color(0xFFDBEAFE),
        checkDeliveredTint = Color(0xFFDBEAFE),
        checkReadTint = Color(0xFF7DD3FC),
        failedTint = Color(0xFFB91C1C),
        failedContainer = Color(0xFFFEE2E2),
        failedOnContainer = Color(0xFF991B1B),
        dateHeaderBackground = Color(0xFFFFFFFF),
        dateHeaderBorder = Color(0xFFE2E8F0),
        dateHeaderText = Color(0xFF334155),
        inputBarBackground = Color(0xFFF8FAFC),
        inputBarBorder = Color(0xFFE2E8F0),
        inputPillBackground = Color(0xFFFFFFFF),
        inputPillBorder = Color(0xFFCBD5E1),
        inputText = Color(0xFF0F172A),
        inputPlaceholder = Color(0xFF64748B),
        sendButtonBackground = MidarBlue,
        sendButtonContent = Color(0xFFFFFFFF),
        sendButtonDisabledBackground = Color(0xFFCBD5E1),
        sendButtonDisabledContent = Color(0xFF475569),
        recordingTint = Color(0xFFDC2626),
        scrollToBottomBackground = Color(0xFFFFFFFF),
        scrollToBottomContent = MidarBlue,
        scrollToBottomBorder = Color(0xFFCBD5E1),
        quickChipBackground = Color(0xFFFFFFFF),
        quickChipBorder = Color(0xFFCBD5E1),
        quickChipText = Color(0xFF1E3A8A),
        reactionActiveContainer = Color(0xFFDBEAFE),
        reactionInactiveContainer = Color(0xFFF1F5F9),
    )

    val DarkColors = TeacherChatColorTokens(
        chatBackground = BackgroundDark,
        chatPatternDot = Color(0xFF64748B).copy(alpha = 0.14f),
        headerBackground = SurfaceDark,
        headerBorder = Color(0xFF1E293B),
        headerTitle = OnSurfaceDark,
        headerSubtitle = OnSurfaceVariantDark,
        avatarBackground = Color(0xFF1E3A8A),
        avatarText = Color(0xFFDBEAFE),
        sentBubbleBackground = MidarBlueDark,
        sentBubbleText = Color(0xFFFFFFFF),
        sentBubbleMeta = Color(0xFFDBEAFE),
        sentAttachmentContainer = Color(0xFF172554),
        sentAttachmentText = Color(0xFFFFFFFF),
        sentAttachmentSubtext = Color(0xFFBFDBFE),
        receivedBubbleBackground = SurfaceVariantDark,
        receivedBubbleBorder = Color(0xFF334155),
        receivedBubbleText = OnSurfaceDark,
        receivedBubbleMeta = Color(0xFF94A3B8),
        receivedAttachmentContainer = Color(0xFF0F172A),
        receivedAttachmentText = OnSurfaceDark,
        receivedAttachmentSubtext = Color(0xFF94A3B8),
        checkPendingTint = Color(0xFFDBEAFE),
        checkSentTint = Color(0xFFDBEAFE),
        checkDeliveredTint = Color(0xFFDBEAFE),
        checkReadTint = Color(0xFF7DD3FC),
        failedTint = Color(0xFFFCA5A5),
        failedContainer = Color(0xFF7F1D1D),
        failedOnContainer = Color(0xFFFECACA),
        dateHeaderBackground = SurfaceVariantDark,
        dateHeaderBorder = Color(0xFF334155),
        dateHeaderText = Color(0xFFE2E8F0),
        inputBarBackground = SurfaceDark,
        inputBarBorder = Color(0xFF1E293B),
        inputPillBackground = SurfaceVariantDark,
        inputPillBorder = Color(0xFF334155),
        inputText = OnSurfaceDark,
        inputPlaceholder = Color(0xFF94A3B8),
        sendButtonBackground = MidarBlue,
        sendButtonContent = Color(0xFFFFFFFF),
        sendButtonDisabledBackground = Color(0xFF334155),
        sendButtonDisabledContent = Color(0xFF94A3B8),
        recordingTint = Color(0xFFEF4444),
        scrollToBottomBackground = SurfaceVariantDark,
        scrollToBottomContent = Color(0xFF93C5FD),
        scrollToBottomBorder = Color(0xFF334155),
        quickChipBackground = SurfaceVariantDark,
        quickChipBorder = Color(0xFF334155),
        quickChipText = Color(0xFFDBEAFE),
        reactionActiveContainer = Color(0xFF1E3A8A),
        reactionInactiveContainer = SurfaceVariantDark,
    )

    @Composable
    @ReadOnlyComposable
    fun colors(isDark: Boolean = isSystemInDarkTheme()): TeacherChatColorTokens {
        // Prefer active MaterialTheme surface luminance so ThemeMode.LIGHT / DARK overrides work reliably.
        val isThemeDark = androidx.compose.material3.MaterialTheme.colorScheme.background == BackgroundDark || isDark
        return if (isThemeDark) DarkColors else LightColors
    }
}
