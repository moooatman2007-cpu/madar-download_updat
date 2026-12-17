package com.example.ui.auth

/**
 * Pure input normalization shared by the OTP field and its tests.
 * Supabase expects ASCII digits; Arabic and Persian numerals are normalized here.
 */
internal const val SIGNUP_EMAIL_OTP_LENGTH = 8

internal object OtpInputState {
    fun normalize(raw: String, maxLength: Int = SIGNUP_EMAIL_OTP_LENGTH): String = buildString {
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

    fun isComplete(value: String, length: Int = SIGNUP_EMAIL_OTP_LENGTH): Boolean =
        value.length == length && value.all { it in '0'..'9' }
}
