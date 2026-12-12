package com.example.ui.auth

import com.example.core.model.StageSubjectCatalog
import com.example.util.PhoneUtil

data class PasswordRequirements(
    val hasMinLength: Boolean,
    val hasUppercase: Boolean,
    val hasLowercase: Boolean,
    val hasDigit: Boolean,
    val hasSpecialChar: Boolean
) {
    val isValid: Boolean
        get() = hasMinLength && hasUppercase && hasLowercase && hasDigit && hasSpecialChar
}

fun checkPasswordRequirements(password: String): PasswordRequirements {
    return PasswordRequirements(
        hasMinLength = password.length >= 8,
        hasUppercase = password.any { it in 'A'..'Z' },
        hasLowercase = password.any { it in 'a'..'z' },
        hasDigit = password.any { it in '0'..'9' },
        hasSpecialChar = password.any { "!@#$%^&*()_+-=[]{}|;:,.<>?".contains(it) }
    )
}

data class PhoneValidationResult(
    val isValid: Boolean,
    val normalizedPhone: String,
    val errorMessage: String? = null
)

data class LoginIdentifierValidationResult(
    val isValid: Boolean,
    val isEmail: Boolean,
    val normalizedForGateway: String,
    val errorMessage: String? = null
)

object RegistrationValidators {

    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private val LOCAL_EGYPTIAN_MOBILE_REGEX = Regex("^01[0125][0-9]{8}$")

    fun normalizeDigits(input: String): String {
        val withArabicIndicNormalized = PhoneUtil.normalizeDigits(input)
        val persianDigits = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')
        val builder = StringBuilder(withArabicIndicNormalized.length)
        for (ch in withArabicIndicNormalized) {
            val idx = persianDigits.indexOf(ch)
            if (idx >= 0) builder.append(idx) else builder.append(ch)
        }
        return builder.toString()
    }

    /**
     * Validates and normalizes an Egyptian mobile phone number to local 11-digit format (01xxxxxxxxx).
     * Accepts Arabic-Indic and English numerals as well as +20 / 0020 / 20 prefixes and common separators.
     */
    fun validateAndNormalizeEgyptianPhone(rawPhone: String): PhoneValidationResult {
        val trimmed = rawPhone.trim()
        if (trimmed.isEmpty()) {
            return PhoneValidationResult(
                isValid = false,
                normalizedPhone = "",
                errorMessage = "يرجى إدخال رقم الهاتف المحمول"
            )
        }

        val normalizedInput = normalizeDigits(trimmed)
        if (normalizedInput.any { it.isLetter() }) {
            return PhoneValidationResult(
                isValid = false,
                normalizedPhone = "",
                errorMessage = "رقم الهاتف يجب أن يحتوي على أرقام فقط"
            )
        }

        val hasLeadingPlus = normalizedInput.startsWith("+")
        val digitsOnly = normalizedInput.replace(Regex("[\\s\\-().+]"), "")

        if (digitsOnly.isEmpty() || digitsOnly.any { !it.isDigit() }) {
            return PhoneValidationResult(
                isValid = false,
                normalizedPhone = "",
                errorMessage = "يرجى إدخال رقم هاتف مصري صحيح يبدأ بـ 010 أو 011 أو 012 أو 015"
            )
        }

        val normalizedLocal = when {
            hasLeadingPlus && digitsOnly.startsWith("20") -> {
                "0" + digitsOnly.removePrefix("20")
            }
            hasLeadingPlus -> {
                // Non-Egyptian country code such as +966
                return PhoneValidationResult(
                    isValid = false,
                    normalizedPhone = "",
                    errorMessage = "يرجى إدخال رقم هاتف محمول مصري صحيح (مثال: 01012345678 أو +201012345678)"
                )
            }
            digitsOnly.startsWith("0020") -> {
                "0" + digitsOnly.removePrefix("0020")
            }
            digitsOnly.startsWith("20") && digitsOnly.length == 12 -> {
                "0" + digitsOnly.removePrefix("20")
            }
            else -> digitsOnly
        }

        return if (LOCAL_EGYPTIAN_MOBILE_REGEX.matches(normalizedLocal)) {
            PhoneValidationResult(
                isValid = true,
                normalizedPhone = normalizedLocal,
                errorMessage = null
            )
        } else {
            PhoneValidationResult(
                isValid = false,
                normalizedPhone = "",
                errorMessage = "يرجى إدخال رقم هاتف مصري صحيح من 11 رقمًا يبدأ بـ 010 أو 011 أو 012 أو 015"
            )
        }
    }

    fun validateFullName(fullName: String): String? {
        val cleaned = fullName.trim().replace(Regex("\\s+"), " ")
        return when {
            cleaned.isEmpty() -> "يرجى إدخال الاسم الكامل"
            cleaned.length < 2 -> "يجب أن يكون الاسم الكامل حرفين على الأقل"
            else -> null
        }
    }

    fun validateEducationalStage(stage: String): String? {
        val canonical = StageSubjectCatalog.canonicalStageId(stage)
        return if (canonical == null) {
            "يرجى اختيار المرحلة التعليمية للمتابعة"
        } else null
    }

    fun validateLoginIdentifier(rawIdentifier: String): LoginIdentifierValidationResult {
        val trimmed = rawIdentifier.trim()
        if (trimmed.isEmpty()) {
            return LoginIdentifierValidationResult(
                isValid = false,
                isEmail = false,
                normalizedForGateway = "",
                errorMessage = "يرجى إدخال البريد الإلكتروني أو رقم الهاتف"
            )
        }
        if (trimmed.contains("@")) {
            val emailErr = validateEmail(trimmed)
            return if (emailErr != null) {
                LoginIdentifierValidationResult(
                    isValid = false,
                    isEmail = true,
                    normalizedForGateway = "",
                    errorMessage = emailErr
                )
            } else {
                LoginIdentifierValidationResult(
                    isValid = true,
                    isEmail = true,
                    normalizedForGateway = trimmed,
                    errorMessage = null
                )
            }
        }
        val normalizedDigits = normalizeDigits(trimmed)
        val hasPhoneCharacters = normalizedDigits.any { it.isDigit() } && !normalizedDigits.any { it.isLetter() }
        if (!hasPhoneCharacters) {
            return LoginIdentifierValidationResult(
                isValid = false,
                isEmail = false,
                normalizedForGateway = "",
                errorMessage = "يرجى إدخال بريد إلكتروني صحيح أو رقم هاتف مصري صالح"
            )
        }
        val phoneResult = validateAndNormalizeEgyptianPhone(trimmed)
        return if (phoneResult.isValid) {
            val e164 = "+2${phoneResult.normalizedPhone}"
            LoginIdentifierValidationResult(
                isValid = true,
                isEmail = false,
                normalizedForGateway = e164,
                errorMessage = null
            )
        } else {
            LoginIdentifierValidationResult(
                isValid = false,
                isEmail = false,
                normalizedForGateway = "",
                errorMessage = phoneResult.errorMessage
            )
        }
    }

    fun validateLoginPassword(password: String): String? {
        return if (password.isEmpty()) {
            "يرجى إدخال كلمة المرور"
        } else null
    }

    fun validateSubjectSelection(
        stage: String,
        selectedSubjectId: String,
        customSubject: String
    ): Pair<String?, String?> {
        val ids = if (selectedSubjectId.isBlank()) emptySet() else setOf(selectedSubjectId.trim())
        return validateSubjectSelection(
            stage = stage,
            selectedSubjectIds = ids,
            customSubject = customSubject
        )
    }

    fun validateSubjectSelection(
        stage: String,
        selectedSubjectIds: Set<String>,
        customSubject: String
    ): Pair<String?, String?> {
        val isMulti = StageSubjectCatalog.isMultiSubjectStage(stage)
        val cleaned = selectedSubjectIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (cleaned.isEmpty()) {
            val msg = if (isMulti) {
                "يرجى اختيار مادة دراسية واحدة على الأقل للمرحلة الابتدائية"
            } else {
                "يرجى اختيار المادة الدراسية"
            }
            return msg to null
        }
        if (cleaned.any { !StageSubjectCatalog.isSubjectAllowedForStage(stage, it) }) {
            return "المادة المختارة غير متوافقة مع المرحلة التعليمية الحالية" to null
        }
        if (!isMulti && cleaned.size > 1) {
            return "يمكن اختيار مادة دراسية واحدة فقط لهذه المرحلة" to null
        }
        if (StageSubjectCatalog.CUSTOM_SUBJECT_ID in cleaned) {
            val trimmedCustom = customSubject.trim()
            if (trimmedCustom.isEmpty()) {
                return null to "يرجى كتابة اسم المادة الدراسية"
            }
            if (trimmedCustom.length < 2) {
                return null to "يرجى كتابة اسم مادة صحيح (حرفين على الأقل)"
            }
        }
        return null to null
    }

    fun validateEmail(email: String): String? {
        val trimmed = email.trim()
        return when {
            trimmed.isEmpty() -> "يرجى إدخال البريد الإلكتروني"
            !EMAIL_REGEX.matches(trimmed) -> "صيغة البريد الإلكتروني غير صحيحة (مثال: teacher@example.com)"
            else -> null
        }
    }

    fun validatePassword(password: String): String? {
        if (password.isEmpty()) {
            return "يرجى إدخال كلمة المرور"
        }
        val reqs = checkPasswordRequirements(password)
        return if (!reqs.isValid) {
            "يرجى استيفاء جميع متطلبات كلمة المرور الموضحة أدناه"
        } else null
    }

    fun validateConfirmPassword(password: String, confirmPassword: String): String? {
        return when {
            confirmPassword.isEmpty() -> "يرجى تأكيد كلمة المرور"
            password != confirmPassword -> "كلمتا المرور غير متطابقتين"
            else -> null
        }
    }
}
