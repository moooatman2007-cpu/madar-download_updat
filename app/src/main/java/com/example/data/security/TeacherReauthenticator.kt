package com.example.data.security

import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.auth.AuthActionContext
import com.example.data.auth.SafeAuthErrorMapper
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email

sealed interface ReauthAvailability {
    data class Available(val email: String, val userId: String) : ReauthAvailability
    data class Unavailable(val reasonAr: String) : ReauthAvailability
}

sealed interface ReauthResult {
    data object Verified : ReauthResult
    data class Failed(val messageAr: String) : ReauthResult
}

interface TeacherReauthenticator {
    fun checkAvailability(): ReauthAvailability
    suspend fun verifyTeacherPassword(password: String): ReauthResult
}

/**
 * Verifies the active teacher's identity using their registered Supabase Auth credentials
 * before allowing a Forgot-PIN reset. Fails closed without bypassing PIN protection when
 * there is no active verified email session or when credentials cannot be verified online.
 */
class SupabaseTeacherReauthenticator : TeacherReauthenticator {

    override fun checkAvailability(): ReauthAvailability {
        val currentUser = try {
            SupabaseClientProvider.client.auth.currentUserOrNull()
        } catch (_: Throwable) {
            null
        }
        val activeTeacherId = AccountSessionManager.getActiveTeacherId()
        val email = currentUser?.email?.trim()
        if (currentUser == null || activeTeacherId.isNullOrBlank() || currentUser.id != activeTeacherId) {
            return ReauthAvailability.Unavailable(
                "لا يمكن إعادة ضبط الرمز حاليًا لعدم وجود جلسة حساب موثّقة نشطة. تظل المبالغ محمية."
            )
        }
        if (email.isNullOrBlank()) {
            return ReauthAvailability.Unavailable(
                "هذا الحساب لا يحتوي على بريد إلكتروني مسجّل للتحقق من كلمة المرور. تواصل مع الدعم أو أعد تسجيل الدخول بحسابك."
            )
        }
        return ReauthAvailability.Available(email = email, userId = currentUser.id)
    }

    override suspend fun verifyTeacherPassword(password: String): ReauthResult {
        if (password.isBlank()) {
            return ReauthResult.Failed("أدخل كلمة مرور حسابك أولاً.")
        }
        val availability = checkAvailability()
        if (availability is ReauthAvailability.Unavailable) {
            return ReauthResult.Failed(availability.reasonAr)
        }
        val available = availability as ReauthAvailability.Available

        return try {
            SupabaseClientProvider.client.auth.signInWith(Email) {
                email = available.email
                this.password = password
            }
            val verifiedUser = SupabaseClientProvider.client.auth.currentUserOrNull()
            if (verifiedUser != null && verifiedUser.id == available.userId) {
                ReauthResult.Verified
            } else {
                ReauthResult.Failed("تعذر مطابقة الهوية مع الحساب النشط.")
            }
        } catch (t: Throwable) {
            ReauthResult.Failed(
                SafeAuthErrorMapper.getArabicErrorMessage(t, AuthActionContext.SIGN_IN)
            )
        }
    }
}
