package com.example.ui.auth

import com.example.util.isOfflineOrNetworkError

/**
 * High-level OTP verification outcome used by the UI and motion controller.
 * Supabase frequently returns `otp_expired` for both wrong and expired codes,
 * so wrong/expired are intentionally grouped into [INVALID_OR_EXPIRED].
 */
internal enum class OtpFeedbackKind {
    NONE,
    INVALID_OR_EXPIRED,
    RATE_LIMITED,
    OFFLINE
}

/**
 * Pure input normalization and formatting shared by the 8-digit OTP flow and its tests.
 * Supabase expects ASCII digits; Arabic and Persian numerals are normalized here.
 */
internal object OtpInputState {
    const val DEFAULT_LENGTH: Int = 8
    const val RESEND_COOLDOWN_MS: Long = 60_000L

    fun normalize(raw: String, maxLength: Int = DEFAULT_LENGTH): String = buildString {
        raw.forEach { char ->
            val digit = when (char) {
                in '0'..'9' -> char
                in '٠'..'٩' -> ('0'.code + (char.code - '٠'.code)).toChar()
                in '۰'..'۹' -> ('0'.code + (char.code - '۰'.code)).toChar()
                else -> null
            }
            if (digit != null && this.length < maxLength) append(digit)
        }
    }

    fun isComplete(value: String, length: Int = DEFAULT_LENGTH): Boolean =
        value.length == length && value.all { it in '0'..'9' }

    fun maskEmail(email: String): String {
        val trimmed = email.trim()
        val atIndex = trimmed.indexOf('@')
        if (atIndex <= 0 || atIndex == trimmed.lastIndex) return trimmed
        val local = trimmed.substring(0, atIndex)
        val domain = trimmed.substring(atIndex + 1)
        val maskedLocal = when {
            local.length <= 1 -> "*"
            local.length == 2 -> "${local.first()}*"
            else -> "${local.take(2)}${"*".repeat((local.length - 2).coerceAtMost(4))}"
        }
        return "$maskedLocal@$domain"
    }

    fun maskPhone(phone: String): String {
        val digits = normalize(phone, maxLength = 20)
        if (digits.length < 7) return "••••"
        val hiddenCount = (digits.length - 6).coerceAtMost(8)
        return "${digits.take(3)}${"•".repeat(hiddenCount)}${digits.takeLast(3)}"
    }

    fun classifyError(error: Throwable): OtpFeedbackKind {
        if (error.isOfflineOrNetworkError()) return OtpFeedbackKind.OFFLINE
        val message = error.message.orEmpty().lowercase()
        return if (
            message.contains("rate limit") ||
            message.contains("over_email_send_rate_limit") ||
            message.contains("over_request_rate_limit") ||
            message.contains("too many requests") ||
            message.contains("429")
        ) {
            OtpFeedbackKind.RATE_LIMITED
        } else {
            OtpFeedbackKind.INVALID_OR_EXPIRED
        }
    }
}
