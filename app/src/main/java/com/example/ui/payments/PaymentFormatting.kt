package com.example.ui.payments

import androidx.compose.ui.graphics.Color
import com.example.ui.theme.AvatarBlueBg
import com.example.ui.theme.AvatarBlueText
import com.example.ui.theme.AvatarPeachBg
import com.example.ui.theme.AvatarPeachText
import com.example.ui.theme.AvatarPinkBg
import com.example.ui.theme.AvatarPinkText
import com.example.ui.theme.AvatarPurpleBg
import com.example.ui.theme.AvatarPurpleText
import com.example.ui.theme.AvatarTealBg
import com.example.ui.theme.AvatarTealText
import com.example.ui.theme.AvatarYellowBg
import com.example.ui.theme.AvatarYellowText
import java.util.Locale
import kotlin.math.abs

internal const val MASKED_AMOUNT = "••••••"
internal const val MASKED_PERCENT = "--%"

internal fun formatMoneyPlain(value: Double): String =
    String.format(Locale.US, "%.2f", value)

internal fun formatDisplayMoney(value: Double, isUnlocked: Boolean, prefix: String = ""): String {
    return if (isUnlocked) {
        "$prefix${formatMoneyPlain(value)} ج.م"
    } else {
        MASKED_AMOUNT
    }
}

internal fun paymentMethodLabel(method: String): String = when (method) {
    "cash" -> "نقدي"
    "bank_transfer" -> "تحويل بنكي"
    "mobile_wallet" -> "محفظة إلكترونية"
    else -> "أخرى"
}

internal data class AvatarStyle(
    val initials: String,
    val background: Color,
    val content: Color
)

internal fun studentAvatarStyle(fullName: String): AvatarStyle {
    val parts = fullName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    val initials = when {
        parts.isEmpty() -> "ط"
        parts.size == 1 -> parts[0].take(1)
        else -> parts[0].take(1) + parts[1].take(1)
    }
    val palettes = listOf(
        AvatarBlueBg to AvatarBlueText,
        AvatarTealBg to AvatarTealText,
        AvatarPurpleBg to AvatarPurpleText,
        AvatarPeachBg to AvatarPeachText,
        AvatarPinkBg to AvatarPinkText,
        AvatarYellowBg to AvatarYellowText
    )
    val index = abs(fullName.hashCode()) % palettes.size
    val (bg, fg) = palettes[index]
    return AvatarStyle(initials = initials, background = bg, content = fg)
}

internal enum class StudentPaymentStatus(val label: String) {
    NO_DUE("لم يحدد المستحق"),
    ZERO_SUBSCRIPTION("بدون اشتراك"),
    PAID("مسدد"),
    PARTIAL("جزئي"),
    UNPAID("غير مسدد")
}

internal fun classifyStudentPayment(row: PaymentCollectionRow): StudentPaymentStatus = when {
    row.dueAmount <= 0.0 && row.isZeroFeeGrade -> StudentPaymentStatus.ZERO_SUBSCRIPTION
    row.dueAmount <= 0.0 -> StudentPaymentStatus.NO_DUE
    row.remainingAmount <= 0.0001 -> StudentPaymentStatus.PAID
    row.paidAmount > 0.0 -> StudentPaymentStatus.PARTIAL
    else -> StudentPaymentStatus.UNPAID
}

