package com.example.data

import java.net.URI
import java.util.Base64

enum class SupabaseKeyKind(val labelAr: String) {
    PUBLISHABLE("مفتاح نشر حديث (sb_publishable_)"),
    LEGACY_ANON("مفتاح anon قديم"),
    SECRET_REJECTED("مفتاح سري مرفوض (secret/service_role)"),
    PLACEHOLDER("قيمة تجريبية غير صالحة"),
    MISSING("غير مضبوط"),
    UNKNOWN("صيغة غير معروفة")
}

data class SupabaseConfigValidationResult(
    val isValid: Boolean,
    val projectRef: String?,
    val expectedProjectRef: String,
    val urlMatchesExpected: Boolean,
    val isUrlValid: Boolean,
    val isKeyPresent: Boolean,
    val isKeyValid: Boolean,
    val keyKind: SupabaseKeyKind,
    val maskedKey: String,
    val isEdgeUrlValid: Boolean,
    val errorCodes: List<String> = emptyList(),
    val errorsAr: List<String> = emptyList()
)

class SupabaseConfigurationException(
    val validation: SupabaseConfigValidationResult
) : IllegalStateException(
    validation.errorsAr.joinToString("\n").ifBlank { "إعدادات اتصال Supabase غير صالحة أو ناقصة." }
)

/**
 * Pure Kotlin centralized validator for Supabase client configuration.
 * Never logs or exposes API keys, JWTs, or secret values.
 */
object SupabaseConfigValidator {
    const val EXPECTED_PROJECT_REF = "oknpfsvmopdsgsfbbdcs"
    const val EXPECTED_URL = "https://oknpfsvmopdsgsfbbdcs.supabase.co"
    const val EXPECTED_EDGE_URL = "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1"

    fun validate(
        supabaseUrl: String?,
        supabaseKey: String?,
        supabaseEdgeUrl: String?,
        expectedProjectRef: String = EXPECTED_PROJECT_REF,
        enforceExpectedRef: Boolean = true
    ): SupabaseConfigValidationResult {
        val cleanUrl = supabaseUrl?.trim().orEmpty().trimEnd('/')
        val cleanKey = supabaseKey?.trim().orEmpty()
        val cleanEdge = supabaseEdgeUrl?.trim().orEmpty().trimEnd('/')
        val errorCodes = mutableListOf<String>()
        val errorsAr = mutableListOf<String>()

        // 1. Validate URL
        val host = extractHost(cleanUrl)
        val extractedRef = extractProjectRef(host)
        var isUrlValid = true
        when {
            cleanUrl.isBlank() -> {
                isUrlValid = false
                errorCodes += "MISSING_URL"
                errorsAr += "رابط قاعدة البيانات (SUPABASE_URL) غير مضبوط."
            }
            cleanUrl.contains("placeholder", ignoreCase = true) -> {
                isUrlValid = false
                errorCodes += "PLACEHOLDER_URL"
                errorsAr += "رابط قاعدة البيانات يحتوي على قيمة تجريبية (placeholder) غير صالحة."
            }
            !cleanUrl.startsWith("https://", ignoreCase = true) -> {
                isUrlValid = false
                errorCodes += "INSECURE_URL"
                errorsAr += "رابط قاعدة البيانات يجب أن يستخدم بروتوكول HTTPS فقط."
            }
            host.isNullOrBlank() || !host.endsWith(".supabase.co", ignoreCase = true) -> {
                isUrlValid = false
                errorCodes += "INVALID_URL_HOST"
                errorsAr += "رابط قاعدة البيانات لا يشير إلى نطاق Supabase صالح."
            }
            enforceExpectedRef && extractedRef != expectedProjectRef -> {
                isUrlValid = false
                errorCodes += "PROJECT_REF_MISMATCH"
                errorsAr += "معرّف مشروع Supabase في الرابط لا يطابق المشروع المطلوب ($expectedProjectRef)."
            }
        }
        val urlMatchesExpected = !extractedRef.isNullOrBlank() && extractedRef == expectedProjectRef

        // 2. Validate Publishable / Legacy Anon Key (strictly reject secret/service_role)
        val keyKind = classifyKey(cleanKey)
        val isKeyPresent = cleanKey.isNotBlank()
        var isKeyValid = true
        when (keyKind) {
            SupabaseKeyKind.MISSING -> {
                isKeyValid = false
                errorCodes += "MISSING_KEY"
                errorsAr += "مفتاح الوصول العام (SUPABASE_PUBLISHABLE_KEY) غير مضبوط."
            }
            SupabaseKeyKind.PLACEHOLDER -> {
                isKeyValid = false
                errorCodes += "PLACEHOLDER_KEY"
                errorsAr += "مفتاح الوصول العام يحتوي على قيمة تجريبية (placeholder) غير صالحة."
            }
            SupabaseKeyKind.SECRET_REJECTED -> {
                isKeyValid = false
                errorCodes += "SECRET_KEY_REJECTED"
                errorsAr += "تم رفض مفتاح سري أو service_role. يجب استخدام مفتاح عام (sb_publishable_ أو anon) فقط داخل التطبيق."
            }
            SupabaseKeyKind.LEGACY_ANON -> {
                val keyRef = extractJwtRefClaim(cleanKey)
                if (enforceExpectedRef && !keyRef.isNullOrBlank() && keyRef != expectedProjectRef) {
                    isKeyValid = false
                    errorCodes += "KEY_PROJECT_REF_MISMATCH"
                    errorsAr += "مفتاح الوصول العام يعود لمشروع Supabase مختلف عن المشروع المطلوب ($expectedProjectRef)."
                }
            }
            SupabaseKeyKind.PUBLISHABLE -> Unit
            SupabaseKeyKind.UNKNOWN -> {
                isKeyValid = false
                errorCodes += "INVALID_KEY_FORMAT"
                errorsAr += "صيغة مفتاح الوصول العام (SUPABASE_PUBLISHABLE_KEY) غير صالحة."
            }
        }

        // 3. Validate Edge Function URL
        var isEdgeUrlValid = true
        val edgeHost = extractHost(cleanEdge)
        val edgeRef = extractProjectRef(edgeHost)
        when {
            cleanEdge.isBlank() -> {
                isEdgeUrlValid = false
                errorCodes += "MISSING_EDGE_URL"
                errorsAr += "رابط الوظائف السحابية (SUPABASE_EDGE_FUNCTION_URL) غير مضبوط."
            }
            cleanEdge.contains("placeholder", ignoreCase = true) -> {
                isEdgeUrlValid = false
                errorCodes += "PLACEHOLDER_EDGE_URL"
                errorsAr += "رابط الوظائف السحابية يحتوي على قيمة تجريبية (placeholder)."
            }
            !cleanEdge.startsWith("https://", ignoreCase = true) -> {
                isEdgeUrlValid = false
                errorCodes += "INSECURE_EDGE_URL"
                errorsAr += "رابط الوظائف السحابية يجب أن يستخدم HTTPS فقط."
            }
            enforceExpectedRef && edgeRef != expectedProjectRef -> {
                isEdgeUrlValid = false
                errorCodes += "EDGE_PROJECT_REF_MISMATCH"
                errorsAr += "رابط الوظائف السحابية لا يطابق المشروع المطلوب ($expectedProjectRef)."
            }
            !cleanEdge.endsWith("/functions/v1") -> {
                isEdgeUrlValid = false
                errorCodes += "INVALID_EDGE_PATH"
                errorsAr += "رابط الوظائف السحابية يجب أن ينتهي بـ /functions/v1."
            }
        }

        return SupabaseConfigValidationResult(
            isValid = isUrlValid && isKeyValid && isEdgeUrlValid,
            projectRef = extractedRef,
            expectedProjectRef = expectedProjectRef,
            urlMatchesExpected = urlMatchesExpected,
            isUrlValid = isUrlValid,
            isKeyPresent = isKeyPresent,
            isKeyValid = isKeyValid,
            keyKind = keyKind,
            maskedKey = maskKey(cleanKey, keyKind),
            isEdgeUrlValid = isEdgeUrlValid,
            errorCodes = errorCodes,
            errorsAr = errorsAr
        )
    }

    fun classifyKey(rawKey: String): SupabaseKeyKind {
        val key = rawKey.trim()
        if (key.isBlank()) return SupabaseKeyKind.MISSING
        if (key.contains("placeholder", ignoreCase = true)) return SupabaseKeyKind.PLACEHOLDER
        if (key.startsWith("sb_secret_", ignoreCase = true) || key.contains("service_role", ignoreCase = true)) {
            return SupabaseKeyKind.SECRET_REJECTED
        }
        if (key.startsWith("sb_publishable_")) {
            return if (key.length > "sb_publishable_".length) SupabaseKeyKind.PUBLISHABLE else SupabaseKeyKind.UNKNOWN
        }
        if (looksLikeJwt(key)) {
            val role = extractJwtClaim(key, "role")
            return when {
                role.equals("service_role", ignoreCase = true) -> SupabaseKeyKind.SECRET_REJECTED
                role.equals("anon", ignoreCase = true) -> SupabaseKeyKind.LEGACY_ANON
                role == null -> SupabaseKeyKind.LEGACY_ANON
                else -> SupabaseKeyKind.UNKNOWN
            }
        }
        return SupabaseKeyKind.UNKNOWN
    }

    fun maskKey(rawKey: String, kind: SupabaseKeyKind = classifyKey(rawKey)): String = when (kind) {
        SupabaseKeyKind.MISSING -> "غير مضبوط"
        SupabaseKeyKind.PLACEHOLDER -> "placeholder (غير صالح)"
        SupabaseKeyKind.SECRET_REJECTED -> "مفتاح سري مرفوض (مخفي)"
        SupabaseKeyKind.PUBLISHABLE -> "sb_publishable_••••"
        SupabaseKeyKind.LEGACY_ANON -> "anon_jwt_••••"
        SupabaseKeyKind.UNKNOWN -> "غير معروف (مخفي)"
    }

    private fun extractHost(url: String): String? = runCatching {
        URI(url).host?.lowercase()
    }.getOrNull()

    private fun extractProjectRef(host: String?): String? {
        if (host.isNullOrBlank()) return null
        val suffix = ".supabase.co"
        if (!host.endsWith(suffix, ignoreCase = true)) return null
        return host.removeSuffix(suffix).substringBefore('.').takeIf { it.isNotBlank() }
    }

    private fun looksLikeJwt(value: String): Boolean {
        val parts = value.split('.')
        return parts.size == 3 && parts[0].startsWith("eyJ") && parts[1].isNotBlank()
    }

    private fun extractJwtRefClaim(jwt: String): String? = extractJwtClaim(jwt, "ref")

    private fun extractJwtClaim(jwt: String, claimName: String): String? {
        if (!looksLikeJwt(jwt)) return null
        return runCatching {
            val payloadPart = jwt.split('.')[1]
            val padded = payloadPart + "=".repeat((4 - payloadPart.length % 4) % 4)
            val decoded = String(Base64.getUrlDecoder().decode(padded), Charsets.UTF_8)
            Regex(""""$claimName"\s*:\s*"([^"]+)"""").find(decoded)?.groupValues?.getOrNull(1)
        }.getOrNull()
    }
}
