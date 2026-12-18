package com.example.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.EducationalStages
import com.example.core.model.StageSubjectCatalog
import com.example.core.model.Teacher
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.auth.AuthActionContext
import com.example.data.auth.AuthFeedbackBus
import com.example.data.auth.AuthFeedbackEvent
import com.example.data.auth.LocalOfflineSessionStore
import com.example.data.auth.LocalOfflineSessionStoreContract
import com.example.data.auth.SafeAuthErrorMapper
import com.example.data.auth.SafeAuthLogger
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.TeacherRepository
import com.example.notifications.LessonReminderScheduler
import com.example.notifications.MadarPushTokenManager
import com.example.util.isAuthOrForbiddenError
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.builtin.Phone
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

sealed interface AuthState {
    data object Loading : AuthState
    data object LoggedOut : AuthState
    data class LoggedIn(val userId: String, val email: String?) : AuthState
    data class AccountRestricted(val status: String) : AuthState
}

enum class AuthMode { LOGIN, SIGNUP, VERIFY_EMAIL, VERIFY_PASSWORD_RECOVERY }

enum class RegistrationStep(val index: Int, val title: String) {
    PERSONAL_INFO(1, "البيانات الشخصية"),
    EDUCATIONAL_STAGE(2, "المرحلة التعليمية"),
    SUBJECT_SELECTION(3, "المادة الدراسية"),
    CREDENTIALS(4, "بيانات الدخول"),
    REVIEW_AND_SUBMIT(5, "المراجعة والإنشاء");

    companion object {
        val ALL = entries.toList()
        const val TOTAL_STEPS = 5
    }
}

data class SignUpMetadata(
    val fullName: String,
    val phone: String,
    val educationalStage: String,
    val subject: String,
    val subjects: List<String> = if (subject.isBlank()) emptyList() else listOf(subject)
)

data class RegistrationWizardState(
    val currentStep: RegistrationStep = RegistrationStep.PERSONAL_INFO,
    val fullName: String = "",
    val phone: String = "",
    val educationalStage: String = "",
    val selectedSubjectId: String = "",
    val selectedSubjectIds: Set<String> = emptySet(),
    val customSubject: String = "",
    val email: String = "",
    val password: String = "",
    val confirmPassword: String = "",
    val fullNameError: String? = null,
    val phoneError: String? = null,
    val stageError: String? = null,
    val subjectError: String? = null,
    val customSubjectError: String? = null,
    val emailError: String? = null,
    val passwordError: String? = null,
    val confirmPasswordError: String? = null
) {
    val effectiveSelectedSubjectIds: Set<String>
        get() = when {
            selectedSubjectIds.isNotEmpty() -> selectedSubjectIds
            selectedSubjectId.isNotBlank() -> setOf(selectedSubjectId)
            else -> emptySet()
        }

    val isMultiSubjectStage: Boolean
        get() = StageSubjectCatalog.isMultiSubjectStage(educationalStage)

    val isCustomSubjectSelected: Boolean
        get() = StageSubjectCatalog.CUSTOM_SUBJECT_ID in effectiveSelectedSubjectIds

    val isAllPrimarySubjectsSelected: Boolean
        get() = StageSubjectCatalog.isAllCatalogSubjectsSelected(educationalStage, effectiveSelectedSubjectIds)

    val resolvedSubjects: List<String>
        get() = StageSubjectCatalog.resolveFinalSubjects(
            stage = educationalStage,
            selectedSubjectIds = effectiveSelectedSubjectIds,
            customSubject = customSubject
        )

    val resolvedSubject: String
        get() = StageSubjectCatalog.formatSubjectsDisplay(resolvedSubjects)

    val normalizedPhone: String
        get() = RegistrationValidators.validateAndNormalizeEgyptianPhone(phone).normalizedPhone

    val passwordRequirements: PasswordRequirements
        get() = checkPasswordRequirements(password)

    val isPasswordMatching: Boolean
        get() = confirmPassword.isNotEmpty() && password == confirmPassword
}

enum class SignupOtpKind(val serverValue: String) {
    SIGNUP("signup"),
    MAGIC_LINK("magiclink")
}

data class WhatsAppOtpRequestResult(
    val userId: String?,
    val sent: Boolean,
    val message: String? = null,
    val otpKind: SignupOtpKind? = null
)

interface AuthGateway {
    suspend fun awaitInitialization(timeoutMs: Long)
    fun currentSessionExists(): Boolean
    fun currentUserId(): String?
    fun currentUserEmail(): String?
    suspend fun signInWithEmail(email: String, password: String)
    suspend fun signInWithPhone(phone: String, password: String)
    suspend fun signUpWithEmail(
        email: String,
        password: String,
        metadata: SignUpMetadata,
        redirectUrl: String
    )
    suspend fun signOut()
    suspend fun resetPasswordForEmail(email: String, redirectUrl: String)
    suspend fun requestSignupWhatsAppOtp(
        email: String,
        password: String,
        metadata: SignUpMetadata,
        redirectUrl: String
    ): WhatsAppOtpRequestResult {
        throw UnsupportedOperationException("WhatsApp signup OTP is not implemented by this gateway")
    }
    suspend fun resendSignupWhatsAppOtp(
        email: String,
        userId: String,
        phone: String
    ): WhatsAppOtpRequestResult {
        throw UnsupportedOperationException("WhatsApp OTP resend is not implemented by this gateway")
    }
    suspend fun verifySignupEmailOtp(
        email: String,
        token: String,
        otpKind: SignupOtpKind
    ) {
        throw UnsupportedOperationException("Signup email OTP verification is not implemented by this gateway")
    }
    suspend fun activateTeacherAfterEmailConfirmation() {
        throw UnsupportedOperationException("Teacher activation after email confirmation is not implemented by this gateway")
    }
    suspend fun resendSignupEmailOtp(email: String) {
        throw UnsupportedOperationException("Signup email OTP resend is not implemented by this gateway")
    }
    suspend fun verifyPasswordRecoveryOtp(email: String, token: String) {
        throw UnsupportedOperationException("Password recovery OTP verification is not implemented by this gateway")
    }
}

class SupabaseAuthGateway : AuthGateway {
    private val whatsappOtpHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private suspend fun requestWhatsAppOtp(payload: JSONObject): WhatsAppOtpRequestResult =
        withContext(Dispatchers.IO) {
            val endpoint = SupabaseClientProvider.getEdgeFunctionUrl("madar-whatsapp-signup-otp")
            val publishableKey = SupabaseClientProvider.getPublishableKey()
            if (endpoint.isBlank() || publishableKey.isBlank()) {
                throw IllegalStateException("إعدادات الاتصال بخدمة التحقق غير مكتملة.")
            }

            val requestBody = payload.toString().toRequestBody(
                "application/json; charset=utf-8".toMediaType()
            )
            val request = Request.Builder()
                .url(endpoint)
                .header("apikey", publishableKey)
                .header("Accept", "application/json")
                .post(requestBody)
                .build()

            whatsappOtpHttpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(rawBody) }.getOrNull()
                val userId = json?.optString("user_id")
                    ?.takeIf { !it.isNullOrBlank() && it != "null" }
                val sent = response.isSuccessful && json?.optBoolean("ok", false) == true
                val rawMessage = json?.optString("message")
                    ?.takeIf { !it.isNullOrBlank() && it != "null" }
                val otpKind = when (json?.optString("otp_kind")) {
                    SignupOtpKind.SIGNUP.serverValue -> SignupOtpKind.SIGNUP
                    SignupOtpKind.MAGIC_LINK.serverValue -> SignupOtpKind.MAGIC_LINK
                    else -> null
                }
                WhatsAppOtpRequestResult(
                    userId = userId,
                    sent = sent,
                    message = rawMessage ?: if (sent) null else "تعذر إرسال رمز واتساب. حاول مرة أخرى بعد قليل.",
                    otpKind = otpKind
                )
            }
        }

    override suspend fun requestSignupWhatsAppOtp(
        email: String,
        password: String,
        metadata: SignUpMetadata,
        redirectUrl: String
    ): WhatsAppOtpRequestResult {
        val subjects = JSONArray().apply {
            metadata.subjects.forEach { put(it) }
        }
        val payload = JSONObject()
            .put("action", SignupOtpKind.SIGNUP.serverValue)
            .put("email", email)
            .put("password", password)
            .put("full_name", metadata.fullName)
            .put("phone", metadata.phone)
            .put("educational_stage", metadata.educationalStage)
            .put("subject", metadata.subject)
            .put("subjects", subjects)
            .put("redirect_url", redirectUrl)
        return requestWhatsAppOtp(payload)
    }

    override suspend fun resendSignupWhatsAppOtp(
        email: String,
        userId: String,
        phone: String
    ): WhatsAppOtpRequestResult {
        val payload = JSONObject()
            .put("action", "resend")
            .put("email", email)
            .put("user_id", userId)
            .put("phone", phone)
            .put("redirect_url", "studentmanager://login-callback")
        val result = requestWhatsAppOtp(payload)
        return if (result.userId.isNullOrBlank()) result.copy(userId = userId) else result
    }
    override suspend fun awaitInitialization(timeoutMs: Long) {
        withTimeoutOrNull(timeoutMs) {
            SupabaseClientProvider.client.auth.awaitInitialization()
        }
    }

    override fun currentSessionExists(): Boolean =
        SupabaseClientProvider.client.auth.currentSessionOrNull() != null

    override fun currentUserId(): String? =
        SupabaseClientProvider.client.auth.currentUserOrNull()?.id

    override fun currentUserEmail(): String? =
        SupabaseClientProvider.client.auth.currentUserOrNull()?.email

    override suspend fun signInWithEmail(email: String, password: String) {
        SupabaseClientProvider.client.auth.signInWith(Email) {
            this.email = email
            this.password = password
        }
    }

    override suspend fun signInWithPhone(phone: String, password: String) {
        SupabaseClientProvider.client.auth.signInWith(Phone) {
            this.phone = phone
            this.password = password
        }
    }

    override suspend fun signUpWithEmail(
        email: String,
        password: String,
        metadata: SignUpMetadata,
        redirectUrl: String
    ) {
        SupabaseClientProvider.client.auth.signUpWith(
            provider = Email,
            redirectUrl = redirectUrl
        ) {
            this.email = email
            this.password = password
            data = buildJsonObject {
                put("full_name", metadata.fullName)
                put("phone", metadata.phone)
                put("educational_stage", metadata.educationalStage)
                put("subject", metadata.subject)
                putJsonArray("subjects") {
                    metadata.subjects.forEach { add(it) }
                }
            }
        }
    }

    override suspend fun verifySignupEmailOtp(
        email: String,
        token: String,
        otpKind: SignupOtpKind
    ) {
        val verifyType = when (otpKind) {
            SignupOtpKind.SIGNUP -> OtpType.Email.SIGNUP
            SignupOtpKind.MAGIC_LINK -> OtpType.Email.MAGIC_LINK
        }
        SupabaseClientProvider.client.auth.verifyEmailOtp(
            type = verifyType,
            email = email,
            token = token
        )
    }

    override suspend fun activateTeacherAfterEmailConfirmation() {
        // The RPC independently checks auth.uid() and email_confirmed_at, then activates
        // the verified teacher on the 20-student FREE plan and prepares the organization.
        SupabaseClientProvider.client.postgrest.rpc(function = "activate_teacher_after_email_confirmation")
    }

    override suspend fun verifyPasswordRecoveryOtp(email: String, token: String) {
        SupabaseClientProvider.client.auth.verifyEmailOtp(
            type = OtpType.Email.RECOVERY,
            email = email,
            token = token
        )
    }

    override suspend fun resendSignupEmailOtp(email: String) {
        SupabaseClientProvider.client.auth.resendEmail(OtpType.Email.SIGNUP, email)
    }

    override suspend fun signOut() {
        SupabaseClientProvider.client.auth.signOut()
    }

    override suspend fun resetPasswordForEmail(email: String, redirectUrl: String) {
        SupabaseClientProvider.client.auth.resetPasswordForEmail(
            email = email,
            redirectUrl = redirectUrl
        )
    }
}

class AuthViewModel @JvmOverloads constructor(
    private val teacherRepository: TeacherRepository = RepositoryProvider.teacherRepository,
    private val authGateway: AuthGateway = SupabaseAuthGateway(),
    private val onActiveTeacherBound: (String) -> Unit = { AccountSessionManager.setActiveTeacherId(it) },
    private val onSignOutSession: suspend () -> Result<Unit> = { AccountSessionManager.logout() },
    private val checkSessionOnInit: Boolean = true,
    private val offlineSessionStore: LocalOfflineSessionStoreContract = LocalOfflineSessionStore,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    private val _authState = MutableStateFlow<AuthState>(AuthState.Loading)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _successMessage = MutableStateFlow<String?>(null)
    val successMessage: StateFlow<String?> = _successMessage.asStateFlow()

    private val _registrationState = MutableStateFlow(RegistrationWizardState())
    val registrationState: StateFlow<RegistrationWizardState> = _registrationState.asStateFlow()

    private val _pendingVerificationEmail = MutableStateFlow<String?>(null)
    val pendingVerificationEmail: StateFlow<String?> = _pendingVerificationEmail.asStateFlow()

    private val _pendingVerificationPhone = MutableStateFlow<String?>(null)
    val pendingVerificationPhone: StateFlow<String?> = _pendingVerificationPhone.asStateFlow()
    private var pendingVerificationUserId: String? = null
    private var pendingSignupOtpKind: SignupOtpKind = SignupOtpKind.SIGNUP

    private val _verificationCode = MutableStateFlow("")
    val verificationCode: StateFlow<String> = _verificationCode.asStateFlow()

    private val _emailVerificationVerified = MutableStateFlow(false)
    val emailVerificationVerified: StateFlow<Boolean> = _emailVerificationVerified.asStateFlow()

    // Successful OTP verification creates a Supabase session. Keep it alive while the
    // activation RPC is retried, then route into the app after the success animation.
    private var otpAcceptedPendingActivation: Boolean = false
    private val _otpActivationPending = MutableStateFlow(false)
    val otpActivationPending: StateFlow<Boolean> = _otpActivationPending.asStateFlow()
    private var verifiedSignupUserId: String? = null
    private var verifiedSignupEmail: String? = null

    private val _otpFeedbackKind = MutableStateFlow(OtpFeedbackKind.NONE)
    internal val otpFeedbackKind: StateFlow<OtpFeedbackKind> = _otpFeedbackKind.asStateFlow()

    private val _otpErrorGeneration = MutableStateFlow(0)
    val otpErrorGeneration: StateFlow<Int> = _otpErrorGeneration.asStateFlow()

    private val _resendAvailableAtMs = MutableStateFlow(0L)
    val resendAvailableAtMs: StateFlow<Long> = _resendAvailableAtMs.asStateFlow()

    private val _pendingPasswordRecoveryEmail = MutableStateFlow<String?>(null)
    val pendingPasswordRecoveryEmail: StateFlow<String?> = _pendingPasswordRecoveryEmail.asStateFlow()

    private val _passwordRecoveryCode = MutableStateFlow("")
    val passwordRecoveryCode: StateFlow<String> = _passwordRecoveryCode.asStateFlow()

    private val _passwordRecoveryVerified = MutableStateFlow(false)
    val passwordRecoveryVerified: StateFlow<Boolean> = _passwordRecoveryVerified.asStateFlow()

    private val _passwordRecoveryOtpFeedbackKind = MutableStateFlow(OtpFeedbackKind.NONE)
    internal val recoveryOtpFeedbackKind: StateFlow<OtpFeedbackKind> = _passwordRecoveryOtpFeedbackKind.asStateFlow()

    private val _passwordRecoveryOtpErrorGeneration = MutableStateFlow(0)
    val passwordRecoveryOtpErrorGeneration: StateFlow<Int> = _passwordRecoveryOtpErrorGeneration.asStateFlow()

    private val _passwordRecoveryResendAvailableAtMs = MutableStateFlow(0L)
    val passwordRecoveryResendAvailableAtMs: StateFlow<Long> = _passwordRecoveryResendAvailableAtMs.asStateFlow()

    init {
        if (checkSessionOnInit) {
            checkSession()
        } else {
            _authState.value = AuthState.LoggedOut
        }
        listenToAuthFeedback()
    }

    private fun listenToAuthFeedback() {
        viewModelScope.launch {
            AuthFeedbackBus.events.collect { event ->
                when (event) {
                    is AuthFeedbackEvent.Success -> {
                        _errorMessage.value = null
                        _successMessage.value = event.message
                        _authState.value = AuthState.LoggedOut
                    }
                    is AuthFeedbackEvent.Error -> {
                        _successMessage.value = null
                        _errorMessage.value = event.message
                    }
                    is AuthFeedbackEvent.PasswordRecovery -> {
                        _errorMessage.value = null
                        _authState.value = AuthState.LoggedOut
                    }
                }
            }
        }
    }

    fun checkSession() {
        viewModelScope.launch {
            val localSnapshot = offlineSessionStore.loadRestorableSession()
            if (localSnapshot != null) {
                onActiveTeacherBound(localSnapshot.teacherId)
                if (localSnapshot.accountStatus == "active") {
                    _authState.value = AuthState.LoggedIn(
                        userId = localSnapshot.teacherId,
                        email = localSnapshot.email
                    )
                    // Rebuild from the encrypted local Room snapshot while offline or during startup.
                    LessonReminderScheduler.scheduleForTeacher(localSnapshot.teacherId)
                } else {
                    _authState.value = AuthState.AccountRestricted(localSnapshot.accountStatus)
                }
            }

            try {
                authGateway.awaitInitialization(3_000)
                val hasSession = authGateway.currentSessionExists()
                val userId = authGateway.currentUserId()
                if (hasSession && userId != null) {
                    onActiveTeacherBound(userId)
                    val teacher = teacherRepository.fetchCurrentTeacher()
                    val status = teacher?.accountStatus ?: "pending"
                    offlineSessionStore.saveAuthenticatedSessionDurable(
                        teacherId = userId,
                        email = authGateway.currentUserEmail(),
                        accountStatus = status
                    )
                    if (status == "active") {
                        _authState.value = AuthState.LoggedIn(userId = userId, email = authGateway.currentUserEmail())
                        MadarPushTokenManager.scheduleSyncForCurrentSession()
                        LessonReminderScheduler.scheduleForTeacher(userId)
                    } else {
                        _authState.value = AuthState.AccountRestricted(status)
                    }
                } else if (localSnapshot == null) {
                    _authState.value = AuthState.LoggedOut
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                SafeAuthLogger.logAuthError("AuthViewModel", "checkSession", e)
                if (e.isAuthOrForbiddenError()) {
                    offlineSessionStore.clearDurable()
                    _authState.value = AuthState.LoggedOut
                } else if (localSnapshot != null) {
                    // Keep the restored local offline session intact on network/timeout/DNS failures.
                    return@launch
                } else {
                    val hasSession = runCatching { authGateway.currentSessionExists() }.getOrDefault(false)
                    val userId = runCatching { authGateway.currentUserId() }.getOrNull()
                    if (hasSession && userId != null) {
                        onActiveTeacherBound(userId)
                        _authState.value = AuthState.LoggedIn(userId = userId, email = runCatching { authGateway.currentUserEmail() }.getOrNull())
                        LessonReminderScheduler.scheduleForTeacher(userId)
                        _errorMessage.value = "تعذر التحقق من الخادم حاليًا. سيتم الاحتفاظ بجلستك والمحاولة عند عودة الإنترنت."
                    } else {
                        _authState.value = AuthState.LoggedOut
                    }
                }
            }
        }
    }

    fun clearMessages() {
        _errorMessage.value = null
        _successMessage.value = null
    }

    // =========================================================================
    // Multi-Step Registration Wizard Actions
    // =========================================================================

    fun onRegFullNameChange(value: String) {
        _errorMessage.value = null
        _registrationState.update { state ->
            state.copy(
                fullName = value,
                fullNameError = if (state.fullNameError != null) RegistrationValidators.validateFullName(value) else null
            )
        }
    }

    fun onRegPhoneChange(value: String) {
        _errorMessage.value = null
        _registrationState.update { state ->
            state.copy(
                phone = value,
                phoneError = if (state.phoneError != null) {
                    RegistrationValidators.validateAndNormalizeEgyptianPhone(value).errorMessage
                } else null
            )
        }
    }

    fun onRegStageSelected(stageId: String) {
        _errorMessage.value = null
        val canonicalStage = StageSubjectCatalog.canonicalStageId(stageId) ?: stageId.trim()
        _registrationState.update { state ->
            val stageChanged = state.educationalStage != canonicalStage
            state.copy(
                educationalStage = canonicalStage,
                stageError = null,
                // Reset subject selections whenever the educational stage changes to prevent cross-stage leakage
                selectedSubjectId = if (stageChanged) "" else state.selectedSubjectId,
                selectedSubjectIds = if (stageChanged) emptySet() else state.selectedSubjectIds,
                customSubject = if (stageChanged) "" else state.customSubject,
                subjectError = if (stageChanged) null else state.subjectError,
                customSubjectError = if (stageChanged) null else state.customSubjectError
            )
        }
    }

    fun onRegSubjectSelected(subjectId: String) {
        _errorMessage.value = null
        val trimmedId = subjectId.trim()
        _registrationState.update { state ->
            if (!StageSubjectCatalog.isSubjectAllowedForStage(state.educationalStage, trimmedId)) {
                return@update state.copy(
                    subjectError = "المادة المختارة غير متوافقة مع المرحلة التعليمية الحالية"
                )
            }
            if (StageSubjectCatalog.isMultiSubjectStage(state.educationalStage)) {
                val currentIds = state.effectiveSelectedSubjectIds
                val nextIds = if (trimmedId in currentIds) {
                    currentIds - trimmedId
                } else {
                    currentIds + trimmedId
                }
                val hasCustom = StageSubjectCatalog.CUSTOM_SUBJECT_ID in nextIds
                state.copy(
                    selectedSubjectIds = nextIds,
                    selectedSubjectId = nextIds.firstOrNull() ?: "",
                    customSubject = if (hasCustom) state.customSubject else "",
                    subjectError = null,
                    customSubjectError = if (hasCustom) state.customSubjectError else null
                )
            } else {
                val nextIds = setOf(trimmedId)
                val clearCustom = trimmedId != StageSubjectCatalog.CUSTOM_SUBJECT_ID
                state.copy(
                    selectedSubjectIds = nextIds,
                    selectedSubjectId = trimmedId,
                    customSubject = if (clearCustom) "" else state.customSubject,
                    subjectError = null,
                    customSubjectError = if (clearCustom) null else state.customSubjectError
                )
            }
        }
    }

    fun onRegSelectAllPrimarySubjects() {
        _errorMessage.value = null
        _registrationState.update { state ->
            if (!StageSubjectCatalog.isMultiSubjectStage(state.educationalStage)) {
                return@update state
            }
            val catalogIds = StageSubjectCatalog.getCatalogSubjectIds(state.educationalStage).toSet()
            val currentIds = state.effectiveSelectedSubjectIds
            val allSelected = catalogIds.isNotEmpty() && catalogIds.all { it in currentIds }
            val nextIds = if (allSelected) {
                currentIds - catalogIds
            } else {
                currentIds + catalogIds
            }
            val hasCustom = StageSubjectCatalog.CUSTOM_SUBJECT_ID in nextIds
            state.copy(
                selectedSubjectIds = nextIds,
                selectedSubjectId = nextIds.firstOrNull() ?: "",
                customSubject = if (hasCustom) state.customSubject else "",
                subjectError = null,
                customSubjectError = if (hasCustom) state.customSubjectError else null
            )
        }
    }

    fun onRegClearAllPrimarySubjects() {
        _errorMessage.value = null
        _registrationState.update { state ->
            state.copy(
                selectedSubjectIds = emptySet(),
                selectedSubjectId = "",
                customSubject = "",
                subjectError = null,
                customSubjectError = null
            )
        }
    }

    fun onRegCustomSubjectChange(value: String) {
        _errorMessage.value = null
        _registrationState.update { state ->
            state.copy(
                customSubject = value,
                customSubjectError = if (state.customSubjectError != null) {
                    RegistrationValidators.validateSubjectSelection(
                        stage = state.educationalStage,
                        selectedSubjectIds = state.effectiveSelectedSubjectIds,
                        customSubject = value
                    ).second
                } else null
            )
        }
    }

    fun onRegEmailChange(value: String) {
        _errorMessage.value = null
        _registrationState.update { state ->
            state.copy(
                email = value,
                emailError = if (state.emailError != null) RegistrationValidators.validateEmail(value) else null
            )
        }
    }

    fun onRegPasswordChange(value: String) {
        _errorMessage.value = null
        _registrationState.update { state ->
            state.copy(
                password = value,
                // The confirmation field was removed; mirror internally for compatibility only.
                confirmPassword = value,
                passwordError = if (state.passwordError != null) RegistrationValidators.validatePassword(value) else null,
                confirmPasswordError = null
            )
        }
    }

    fun onRegConfirmPasswordChange(value: String) {
        _errorMessage.value = null
        _registrationState.update { state ->
            state.copy(
                confirmPassword = value,
                confirmPasswordError = if (value.isNotEmpty() || state.confirmPasswordError != null) {
                    RegistrationValidators.validateConfirmPassword(state.password, value)
                } else null
            )
        }
    }

    fun validateStep(step: RegistrationStep): Boolean {
        val current = _registrationState.value
        return when (step) {
            RegistrationStep.PERSONAL_INFO -> {
                val nameErr = RegistrationValidators.validateFullName(current.fullName)
                val phoneRes = RegistrationValidators.validateAndNormalizeEgyptianPhone(current.phone)
                _registrationState.update {
                    it.copy(fullNameError = nameErr, phoneError = phoneRes.errorMessage)
                }
                nameErr == null && phoneRes.isValid
            }

            RegistrationStep.EDUCATIONAL_STAGE -> {
                val stageErr = RegistrationValidators.validateEducationalStage(current.educationalStage)
                _registrationState.update { it.copy(stageError = stageErr) }
                stageErr == null
            }

            RegistrationStep.SUBJECT_SELECTION -> {
                val (subjectErr, customErr) = RegistrationValidators.validateSubjectSelection(
                    stage = current.educationalStage,
                    selectedSubjectIds = current.effectiveSelectedSubjectIds,
                    customSubject = current.customSubject
                )
                _registrationState.update {
                    it.copy(subjectError = subjectErr, customSubjectError = customErr)
                }
                subjectErr == null && customErr == null
            }

            RegistrationStep.CREDENTIALS -> {
                val emailErr = RegistrationValidators.validateEmail(current.email)
                val passErr = RegistrationValidators.validatePassword(current.password)
                _registrationState.update {
                    it.copy(
                        emailError = emailErr,
                        passwordError = passErr,
                        confirmPassword = current.password,
                        confirmPasswordError = null
                    )
                }
                emailErr == null && passErr == null
            }

            RegistrationStep.REVIEW_AND_SUBMIT -> true
        }
    }

    fun nextRegistrationStep(): Boolean {
        val current = _registrationState.value.currentStep
        if (!validateStep(current)) {
            return false
        }
        val nextIndex = (current.ordinal + 1).coerceAtMost(RegistrationStep.ALL.lastIndex)
        _registrationState.update {
            it.copy(currentStep = RegistrationStep.ALL[nextIndex])
        }
        _errorMessage.value = null
        return true
    }

    fun previousRegistrationStep(): Boolean {
        val current = _registrationState.value.currentStep
        if (current == RegistrationStep.PERSONAL_INFO) {
            return false
        }
        val prevIndex = (current.ordinal - 1).coerceAtLeast(0)
        _registrationState.update {
            it.copy(currentStep = RegistrationStep.ALL[prevIndex])
        }
        _errorMessage.value = null
        return true
    }

    fun goToRegistrationStep(step: RegistrationStep) {
        _errorMessage.value = null
        _registrationState.update { it.copy(currentStep = step) }
    }

    fun clearSensitivePasswords() {
        _registrationState.update {
            it.copy(
                password = "",
                confirmPassword = "",
                passwordError = null,
                confirmPasswordError = null
            )
        }
    }

    fun resetRegistrationWizard() {
        _registrationState.value = RegistrationWizardState()
    }

    fun submitRegistration(onSignUpSuccess: (registeredEmail: String) -> Unit) {
        if (_isLoading.value) return

        val orderedSteps = listOf(
            RegistrationStep.PERSONAL_INFO,
            RegistrationStep.EDUCATIONAL_STAGE,
            RegistrationStep.SUBJECT_SELECTION,
            RegistrationStep.CREDENTIALS
        )
        for (step in orderedSteps) {
            if (!validateStep(step)) {
                _registrationState.update { it.copy(currentStep = step) }
                return
            }
        }

        val state = _registrationState.value
        val normalizedPhone = RegistrationValidators
            .validateAndNormalizeEgyptianPhone(state.phone)
            .normalizedPhone
        val canonicalStage = StageSubjectCatalog.canonicalStageId(state.educationalStage)
            ?: EducationalStages.PREPARATORY
        val resolvedSubjects = state.resolvedSubjects
        val resolvedSubject = state.resolvedSubject
        val trimmedEmail = state.email.trim()
        val trimmedName = state.fullName.trim().replace(Regex("\\s+"), " ")

        signUp(
            fullName = trimmedName,
            phone = normalizedPhone,
            emailInput = trimmedEmail,
            passwordInput = state.password,
            educationalStage = canonicalStage,
            subject = resolvedSubject,
            subjects = resolvedSubjects,
            onSignUpSuccess = {
                resetRegistrationWizard()
                onSignUpSuccess(trimmedEmail)
            }
        )
    }

    // =========================================================================
    // Core Auth Operations
    // =========================================================================

    fun signOut(onSuccess: () -> Unit, onError: (String) -> Unit) {
        if (_isLoading.value) return
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            try {
                val result = onSignOutSession()
                if (result.isSuccess) {
                    _authState.value = AuthState.LoggedOut
                    onSuccess()
                } else {
                    val ex = result.exceptionOrNull() ?: Exception("Sign out failed")
                    SafeAuthLogger.logAuthError("AuthViewModel", "signOut", ex)
                    val safeMsg = SafeAuthErrorMapper.getArabicErrorMessage(ex, AuthActionContext.SIGN_OUT)
                    _errorMessage.value = safeMsg
                    onError(safeMsg)
                }
            } catch (e: Exception) {
                SafeAuthLogger.logAuthError("AuthViewModel", "signOut", e)
                val safeMsg = SafeAuthErrorMapper.getArabicErrorMessage(e, AuthActionContext.SIGN_OUT)
                _errorMessage.value = safeMsg
                onError(safeMsg)
            } finally {
                _isLoading.value = false
            }
        }
    }

    private fun isPhoneProviderDisabledError(throwable: Throwable): Boolean {
        val candidates = listOfNotNull(
            throwable.message,
            throwable.localizedMessage,
            throwable.cause?.message
        ).joinToString(" ").lowercase()
        return candidates.contains("phone_provider_disabled") ||
            candidates.contains("phone logins are disabled") ||
            candidates.contains("unsupported_provider") ||
            candidates.contains("sms provider") ||
            (candidates.contains("phone") && candidates.contains("provider") && candidates.contains("disabled")) ||
            (candidates.contains("sms") && (candidates.contains("disabled") || candidates.contains("not configured")))
    }

    fun signIn(identifier: String, passwordInput: String, onResult: ((Boolean) -> Unit)? = null) {
        if (_isLoading.value) return
        _errorMessage.value = null
        _successMessage.value = null

        val idResult = RegistrationValidators.validateLoginIdentifier(identifier)
        if (!idResult.isValid) {
            _errorMessage.value = idResult.errorMessage
            onResult?.invoke(false)
            return
        }

        val passErr = RegistrationValidators.validateLoginPassword(passwordInput)
        if (passErr != null) {
            _errorMessage.value = passErr
            onResult?.invoke(false)
            return
        }

        _isLoading.value = true
        viewModelScope.launch {
            try {
                if (idResult.isEmail) {
                    authGateway.signInWithEmail(idResult.normalizedForGateway, passwordInput)
                } else {
                    try {
                        authGateway.signInWithPhone(idResult.normalizedForGateway, passwordInput)
                    } catch (e: Exception) {
                        if (isPhoneProviderDisabledError(e)) {
                            SafeAuthLogger.logAuthError("AuthViewModel", "signInPhone", e)
                            _errorMessage.value = "تسجيل الدخول برقم الهاتف غير مفعّل حالياً ويتطلب تفعيل موفّر SMS. يرجى استخدام البريد الإلكتروني."
                            onResult?.invoke(false)
                            return@launch
                        }
                        throw e
                    }
                }

                val userId = authGateway.currentUserId()
                if (userId != null) {
                    onActiveTeacherBound(userId)
                    val teacher: Teacher? = try {
                        teacherRepository.fetchCurrentTeacher()
                    } catch (e: Exception) {
                        SafeAuthLogger.logAuthError("AuthViewModel", "fetchCurrentTeacher", e)
                        _errorMessage.value = "تم التحقق من بيانات الدخول بنجاح، ولكن تعذر تحميل ملف المدرس من الخادم. يرجى التحقق من اتصال الإنترنت والمحاولة مرة أخرى."
                        onResult?.invoke(false)
                        return@launch
                    }

                    val status = teacher?.accountStatus ?: "pending"
                    offlineSessionStore.saveAuthenticatedSessionDurable(
                        teacherId = userId,
                        email = authGateway.currentUserEmail(),
                        accountStatus = status
                    )
                    if (status == "active") {
                        _authState.value = AuthState.LoggedIn(userId = userId, email = authGateway.currentUserEmail())
                        MadarPushTokenManager.scheduleSyncForCurrentSession()
                        LessonReminderScheduler.scheduleForTeacher(userId)
                        onResult?.invoke(true)
                    } else {
                        _authState.value = AuthState.AccountRestricted(status)
                        onResult?.invoke(false)
                    }
                } else {
                    _authState.value = AuthState.LoggedOut
                    _errorMessage.value = "لم يتم إنشاء جلسة دخول صالحة، يرجى المحاولة مرة أخرى."
                    onResult?.invoke(false)
                }
            } catch (e: Exception) {
                SafeAuthLogger.logAuthError("AuthViewModel", "signIn", e)
                _errorMessage.value = SafeAuthErrorMapper.getArabicErrorMessage(e, AuthActionContext.SIGN_IN)
                onResult?.invoke(false)
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun signUp(
        fullName: String,
        phone: String,
        emailInput: String,
        passwordInput: String,
        educationalStage: String,
        subject: String = "",
        subjects: List<String> = emptyList(),
        onSignUpSuccess: () -> Unit
    ) {
        if (_isLoading.value) return
        _errorMessage.value = null
        _successMessage.value = null

        val nameErr = RegistrationValidators.validateFullName(fullName)
        if (nameErr != null) {
            _errorMessage.value = nameErr
            return
        }

        val phoneResult = RegistrationValidators.validateAndNormalizeEgyptianPhone(phone)
        if (!phoneResult.isValid) {
            _errorMessage.value = phoneResult.errorMessage
            return
        }

        val canonicalStage = StageSubjectCatalog.canonicalStageId(educationalStage)
        if (canonicalStage == null) {
            _errorMessage.value = "يرجى اختيار المرحلة التعليمية (ابتدائي، إعدادي، أو ثانوي)."
            return
        }

        val cleanedSubjects = subjects
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .let { list ->
                if (list.isNotEmpty()) {
                    if (StageSubjectCatalog.isMultiSubjectStage(canonicalStage)) list else list.take(1)
                } else {
                    val trimmed = subject.trim()
                    if (trimmed.isNotEmpty()) listOf(trimmed) else emptyList()
                }
            }
        val finalSubjectSummary = subject.trim().ifBlank {
            StageSubjectCatalog.formatSubjectsDisplay(cleanedSubjects)
        }
        if (finalSubjectSummary.isBlank() || cleanedSubjects.isEmpty()) {
            _errorMessage.value = "يرجى اختيار أو كتابة المادة الدراسية."
            return
        }

        val emailErr = RegistrationValidators.validateEmail(emailInput)
        if (emailErr != null) {
            _errorMessage.value = emailErr
            return
        }

        val passwordErr = RegistrationValidators.validatePassword(passwordInput)
        if (passwordErr != null) {
            _errorMessage.value = passwordErr
            return
        }

        _isLoading.value = true
        viewModelScope.launch {
            try {
                try {
                    authGateway.signOut()
                } catch (_: Exception) {
                    // Ignore pre-signup cleanup error
                }
                _authState.value = AuthState.LoggedOut

                val trimmedEmail = emailInput.trim()
                val metadata = SignUpMetadata(
                    fullName = fullName.trim().replace(Regex("\\s+"), " "),
                    phone = phoneResult.normalizedPhone,
                    educationalStage = canonicalStage,
                    subject = finalSubjectSummary,
                    subjects = cleanedSubjects
                )

                val otpRequest = authGateway.requestSignupWhatsAppOtp(
                    email = trimmedEmail,
                    password = passwordInput,
                    metadata = metadata,
                    redirectUrl = "studentmanager://login-callback"
                )
                val createdUserId = otpRequest.userId?.takeIf { it.isNotBlank() }
                if (createdUserId == null) {
                    _errorMessage.value = otpRequest.message
                        ?: "تعذر إنشاء الحساب. راجع البيانات أو سجّل الدخول إذا كان لديك حساب بالفعل."
                    return@launch
                }

                try {
                    authGateway.signOut()
                } catch (_: Exception) {
                    // The service creates the unconfirmed user without creating a local session.
                }
                _authState.value = AuthState.LoggedOut
                pendingVerificationUserId = createdUserId
                pendingSignupOtpKind = otpRequest.otpKind ?: SignupOtpKind.SIGNUP
                _pendingVerificationEmail.value = trimmedEmail
                _pendingVerificationPhone.value = phoneResult.normalizedPhone
                _verificationCode.value = ""
                _emailVerificationVerified.value = false
                _otpFeedbackKind.value = OtpFeedbackKind.NONE
                _resendAvailableAtMs.value = System.currentTimeMillis() + OtpInputState.RESEND_COOLDOWN_MS
                if (otpRequest.sent) {
                    _errorMessage.value = null
                    _successMessage.value = otpRequest.message
                        ?: "أرسلنا رمز تأكيد مكوّنًا من ${OtpInputState.DEFAULT_LENGTH} أرقام إلى واتساب. أدخله داخل مدار لتأكيد الحساب."
                } else {
                    _successMessage.value = null
                    _errorMessage.value = otpRequest.message
                        ?: "تم إنشاء الحساب لكن تعذر إرسال الرمز. اضغط إعادة الإرسال للمحاولة."
                }
                onSignUpSuccess()
            } catch (e: Exception) {
                SafeAuthLogger.logAuthError("AuthViewModel", "signUp", e)
                _errorMessage.value = SafeAuthErrorMapper.getArabicErrorMessage(e, AuthActionContext.SIGN_UP)
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun onVerificationCodeChange(value: String) {
        if (_emailVerificationVerified.value || _isLoading.value || otpAcceptedPendingActivation) return
        val normalized = OtpInputState.normalize(value, maxLength = OtpInputState.DEFAULT_LENGTH)
        val changed = normalized != _verificationCode.value
        _verificationCode.value = normalized
        if (changed) {
            _errorMessage.value = null
            _otpFeedbackKind.value = OtpFeedbackKind.NONE
        }
    }

    fun clearVerificationCodeAfterError() {
        if (_otpFeedbackKind.value == OtpFeedbackKind.INVALID_OR_EXPIRED) {
            _verificationCode.value = ""
        }
    }

    /**
     * Verifies the 8-digit signup code, activates the verified teacher on the server's
     * 20-student FREE plan, and keeps the resulting Supabase session for immediate entry.
     *
     * If the OTP succeeds but the activation RPC has a temporary failure, the authenticated
     * session is retained and a retry repeats activation without consuming the OTP again.
     */
    fun verifySignupEmail(onSuccess: () -> Unit) {
        if (_isLoading.value || _emailVerificationVerified.value) return
        val email = _pendingVerificationEmail.value?.trim().orEmpty()
        val token = _verificationCode.value

        if (email.isBlank()) {
            _errorMessage.value = "انتهت جلسة تأكيد الحساب. أعد إنشاء الحساب أو اطلب رمزًا جديدًا."
            return
        }
        if (!otpAcceptedPendingActivation &&
            !OtpInputState.isComplete(token, length = OtpInputState.DEFAULT_LENGTH)
        ) {
            _errorMessage.value = "أدخل رمز التحقق المكوّن من ${OtpInputState.DEFAULT_LENGTH} أرقام."
            return
        }

        _isLoading.value = true
        _errorMessage.value = null
        _otpFeedbackKind.value = OtpFeedbackKind.NONE
        viewModelScope.launch {
            val otpWasAlreadyAccepted = otpAcceptedPendingActivation
            try {
                if (!otpAcceptedPendingActivation) {
                    authGateway.verifySignupEmailOtp(email, token, pendingSignupOtpKind)
                    otpAcceptedPendingActivation = true
                    _otpActivationPending.value = true
                }

                authGateway.activateTeacherAfterEmailConfirmation()

                val userId = authGateway.currentUserId()?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("تم تأكيد الحساب لكن جلسة الدخول لم تكتمل. أعد المحاولة.")
                val verifiedEmail = authGateway.currentUserEmail()?.takeIf { it.isNotBlank() } ?: email

                onActiveTeacherBound(userId)
                offlineSessionStore.saveAuthenticatedSessionDurable(
                    teacherId = userId,
                    email = verifiedEmail,
                    accountStatus = "active"
                )
                MadarPushTokenManager.scheduleSyncForCurrentSession()
                LessonReminderScheduler.scheduleForTeacher(userId)

                verifiedSignupUserId = userId
                verifiedSignupEmail = verifiedEmail
                _errorMessage.value = null
                _successMessage.value = "تم تأكيد حسابك وتفعيله. جارٍ فتح مدار..."
                _otpFeedbackKind.value = OtpFeedbackKind.NONE
                _emailVerificationVerified.value = true
                onSuccess()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                SafeAuthLogger.logAuthError("AuthViewModel", "verifySignupEmailOtpOrActivate", e)
                if (otpAcceptedPendingActivation || otpWasAlreadyAccepted) {
                    // The Auth OTP is already accepted and the session must stay alive for retry.
                    _otpFeedbackKind.value = if (OtpInputState.classifyError(e) == OtpFeedbackKind.OFFLINE) {
                        OtpFeedbackKind.OFFLINE
                    } else {
                        OtpFeedbackKind.NONE
                    }
                    _errorMessage.value = "تم تأكيد الحساب بالفعل، لكن تعذر تجهيزه الآن. اضغط «إعادة المحاولة» لإكمال الدخول دون إعادة إدخال الرمز."
                } else {
                    when (OtpInputState.classifyError(e)) {
                        OtpFeedbackKind.OFFLINE -> {
                            _otpFeedbackKind.value = OtpFeedbackKind.OFFLINE
                            _errorMessage.value = "انقطع الاتصال بالإنترنت. تحقق من الشبكة واضغط «إعادة المحاولة»."
                        }
                        OtpFeedbackKind.RATE_LIMITED -> {
                            _otpFeedbackKind.value = OtpFeedbackKind.RATE_LIMITED
                            val cooldownUntil = System.currentTimeMillis() + OtpInputState.RESEND_COOLDOWN_MS
                            if (cooldownUntil > _resendAvailableAtMs.value) {
                                _resendAvailableAtMs.value = cooldownUntil
                            }
                            _errorMessage.value = "تم تجاوز عدد المحاولات. انتظر قليلًا ثم حاول مرة أخرى."
                        }
                        OtpFeedbackKind.INVALID_OR_EXPIRED,
                        OtpFeedbackKind.NONE -> {
                            _otpFeedbackKind.value = OtpFeedbackKind.INVALID_OR_EXPIRED
                            _otpErrorGeneration.value += 1
                            _errorMessage.value = "الكود غير صحيح أو انتهت صلاحيته. تحقق من الرمز أو أعد إرسال رمز جديد."
                        }
                    }
                }
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun resendSignupVerificationCode() {
        if (_isLoading.value || _emailVerificationVerified.value || otpAcceptedPendingActivation) return
        val now = System.currentTimeMillis()
        if (now < _resendAvailableAtMs.value) {
            return
        }
        val email = _pendingVerificationEmail.value?.trim().orEmpty()
        val phone = _pendingVerificationPhone.value?.trim().orEmpty()
        val userId = pendingVerificationUserId.orEmpty()
        if (email.isBlank() || phone.isBlank() || userId.isBlank()) {
            _errorMessage.value = "انتهت جلسة التحقق. ابدأ التسجيل مرة أخرى."
            return
        }

        _isLoading.value = true
        _errorMessage.value = null
        _otpFeedbackKind.value = OtpFeedbackKind.NONE
        viewModelScope.launch {
            try {
                val otpRequest = authGateway.resendSignupWhatsAppOtp(
                    email = email,
                    userId = userId,
                    phone = phone
                )
                otpRequest.otpKind?.let { pendingSignupOtpKind = it }
                _verificationCode.value = ""
                _resendAvailableAtMs.value = System.currentTimeMillis() + OtpInputState.RESEND_COOLDOWN_MS
                if (otpRequest.sent) {
                    _successMessage.value = otpRequest.message ?: "أرسلنا رمز تحقق جديدًا إلى واتساب."
                } else {
                    _successMessage.value = null
                    _errorMessage.value = otpRequest.message
                        ?: "تعذر إرسال الرمز. حاول مرة أخرى بعد قليل."
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                SafeAuthLogger.logAuthError("AuthViewModel", "resendSignupWhatsAppOtp", e)
                if (OtpInputState.classifyError(e) == OtpFeedbackKind.RATE_LIMITED) {
                    _otpFeedbackKind.value = OtpFeedbackKind.RATE_LIMITED
                    val cooldownUntil = System.currentTimeMillis() + OtpInputState.RESEND_COOLDOWN_MS
                    if (cooldownUntil > _resendAvailableAtMs.value) {
                        _resendAvailableAtMs.value = cooldownUntil
                    }
                    _errorMessage.value = "تم تجاوز عدد محاولات الإرسال. انتظر قليلًا ثم حاول مرة أخرى."
                } else {
                    _errorMessage.value = SafeAuthErrorMapper.getArabicErrorMessage(
                        e,
                        AuthActionContext.EMAIL_CONFIRM
                    )
                }
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun finishSignupEmailVerification() {
        if (!_emailVerificationVerified.value) return
        val userId = verifiedSignupUserId
        val email = verifiedSignupEmail
        _emailVerificationVerified.value = false
        _pendingVerificationEmail.value = null
        _pendingVerificationPhone.value = null
        pendingVerificationUserId = null
        pendingSignupOtpKind = SignupOtpKind.SIGNUP
        _verificationCode.value = ""
        _otpFeedbackKind.value = OtpFeedbackKind.NONE
        _resendAvailableAtMs.value = 0L
        otpAcceptedPendingActivation = false
        _otpActivationPending.value = false
        verifiedSignupUserId = null
        verifiedSignupEmail = null

        if (!userId.isNullOrBlank()) {
            _authState.value = AuthState.LoggedIn(userId = userId, email = email)
            _successMessage.value = "تم تفعيل حسابك بنجاح."
        } else {
            _authState.value = AuthState.LoggedOut
            _errorMessage.value = "تم التحقق من الحساب لكن لم تكتمل جلسة الدخول. سجّل الدخول مرة أخرى."
        }
    }

    fun resetPassword(emailInput: String, onSuccess: (() -> Unit)? = null) {
        if (_isLoading.value) return
        val trimmed = emailInput.trim()
        val emailErr = RegistrationValidators.validateEmail(trimmed)
        if (emailErr != null) {
            _errorMessage.value = emailErr
            return
        }

        _isLoading.value = true
        _errorMessage.value = null
        _successMessage.value = null

        viewModelScope.launch {
            try {
                authGateway.resetPasswordForEmail(
                    email = trimmed,
                    redirectUrl = "studentmanager://login-callback?type=recovery"
                )
                _pendingPasswordRecoveryEmail.value = trimmed
                _passwordRecoveryCode.value = ""
                _passwordRecoveryVerified.value = false
                _passwordRecoveryOtpFeedbackKind.value = OtpFeedbackKind.NONE
                _passwordRecoveryOtpErrorGeneration.value = 0
                _passwordRecoveryResendAvailableAtMs.value =
                    nowMs() + OtpInputState.RESEND_COOLDOWN_MS
                // Keep the response neutral so the screen does not reveal whether an email exists.
                _successMessage.value = "إذا كان البريد مسجلاً في مدار، فستصلك رسالة برمز من ${OtpInputState.DEFAULT_LENGTH} أرقام لاستعادة كلمة المرور."
                onSuccess?.invoke()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                SafeAuthLogger.logAuthError("AuthViewModel", "resetPassword", e)
                _errorMessage.value = SafeAuthErrorMapper.getArabicErrorMessage(e, AuthActionContext.RESET_PASSWORD)
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun onPasswordRecoveryCodeChange(value: String) {
        if (_passwordRecoveryVerified.value || _isLoading.value) return
        val normalized = OtpInputState.normalize(value, maxLength = OtpInputState.DEFAULT_LENGTH)
        if (normalized != _passwordRecoveryCode.value) {
            _passwordRecoveryCode.value = normalized
            _errorMessage.value = null
            _passwordRecoveryOtpFeedbackKind.value = OtpFeedbackKind.NONE
        }
    }

    fun clearPasswordRecoveryCodeAfterError() {
        if (_passwordRecoveryOtpFeedbackKind.value == OtpFeedbackKind.INVALID_OR_EXPIRED) {
            _passwordRecoveryCode.value = ""
        }
    }

    fun verifyPasswordRecoveryOtp() {
        if (_isLoading.value || _passwordRecoveryVerified.value) return
        val email = _pendingPasswordRecoveryEmail.value?.trim().orEmpty()
        val token = _passwordRecoveryCode.value

        if (email.isBlank()) {
            _errorMessage.value = "انتهت جلسة استعادة كلمة المرور. اطلب رمزًا جديدًا."
            return
        }
        if (!OtpInputState.isComplete(token, OtpInputState.DEFAULT_LENGTH)) {
            _errorMessage.value = "أدخل رمز الاستعادة المكوّن من ${OtpInputState.DEFAULT_LENGTH} أرقام."
            return
        }

        _isLoading.value = true
        _errorMessage.value = null
        _passwordRecoveryOtpFeedbackKind.value = OtpFeedbackKind.NONE
        viewModelScope.launch {
            try {
                // Recovery OTP creates a short-lived recovery session. It must never call
                // activate_teacher_after_email_confirmation or alter teacher subscription state.
                authGateway.verifyPasswordRecoveryOtp(email, token)
                _passwordRecoveryVerified.value = true
                _successMessage.value = "تم التحقق من الرمز. جارٍ فتح شاشة تعيين كلمة المرور الجديدة."
                // Navigate immediately after the recovery session exists, matching the
                // existing deep-link recovery route and avoiding an auth-state redirect race.
                AuthFeedbackBus.emitPasswordRecovery()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                SafeAuthLogger.logAuthError("AuthViewModel", "verifyPasswordRecoveryOtp", e)
                when (OtpInputState.classifyError(e)) {
                    OtpFeedbackKind.OFFLINE -> {
                        _passwordRecoveryOtpFeedbackKind.value = OtpFeedbackKind.OFFLINE
                        _errorMessage.value = "تعذر الاتصال بالإنترنت. تحقق من الشبكة ثم أعد المحاولة."
                    }
                    OtpFeedbackKind.RATE_LIMITED -> {
                        _passwordRecoveryOtpFeedbackKind.value = OtpFeedbackKind.RATE_LIMITED
                        val cooldownUntil = nowMs() + OtpInputState.RESEND_COOLDOWN_MS
                        if (cooldownUntil > _passwordRecoveryResendAvailableAtMs.value) {
                            _passwordRecoveryResendAvailableAtMs.value = cooldownUntil
                        }
                        _errorMessage.value = "تم تجاوز عدد المحاولات. انتظر قليلًا ثم حاول مرة أخرى."
                    }
                    OtpFeedbackKind.INVALID_OR_EXPIRED,
                    OtpFeedbackKind.NONE -> {
                        _passwordRecoveryOtpFeedbackKind.value = OtpFeedbackKind.INVALID_OR_EXPIRED
                        _passwordRecoveryOtpErrorGeneration.value += 1
                        _errorMessage.value = "رمز الاستعادة غير صحيح أو انتهت صلاحيته. راجع البريد أو أرسل رمزًا جديدًا."
                    }
                }
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun resendPasswordRecoveryCode() {
        if (_isLoading.value || _passwordRecoveryVerified.value) return
        if (nowMs() < _passwordRecoveryResendAvailableAtMs.value) return

        val email = _pendingPasswordRecoveryEmail.value?.trim().orEmpty()
        if (email.isBlank()) {
            _errorMessage.value = "لا يوجد بريد ينتظر استعادة كلمة المرور."
            return
        }

        _isLoading.value = true
        _errorMessage.value = null
        _passwordRecoveryOtpFeedbackKind.value = OtpFeedbackKind.NONE
        viewModelScope.launch {
            try {
                // Re-requesting a recovery email issues a fresh recovery OTP when the
                // hosted Reset password template contains {{ .Token }}.
                authGateway.resetPasswordForEmail(
                    email = email,
                    redirectUrl = "studentmanager://login-callback?type=recovery"
                )
                _passwordRecoveryCode.value = ""
                _passwordRecoveryResendAvailableAtMs.value =
                    nowMs() + OtpInputState.RESEND_COOLDOWN_MS
                _successMessage.value = "إذا كان البريد مسجلاً في مدار، فقد أرسلنا رمز استعادة جديدًا."
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                SafeAuthLogger.logAuthError("AuthViewModel", "resendPasswordRecoveryCode", e)
                when (OtpInputState.classifyError(e)) {
                    OtpFeedbackKind.RATE_LIMITED -> {
                        _passwordRecoveryOtpFeedbackKind.value = OtpFeedbackKind.RATE_LIMITED
                        _passwordRecoveryResendAvailableAtMs.value =
                            nowMs() + OtpInputState.RESEND_COOLDOWN_MS
                        _errorMessage.value = "تم تجاوز عدد محاولات الإرسال. انتظر قليلًا ثم حاول مرة أخرى."
                    }
                    OtpFeedbackKind.OFFLINE -> {
                        _passwordRecoveryOtpFeedbackKind.value = OtpFeedbackKind.OFFLINE
                        _errorMessage.value = "تعذر الاتصال بالإنترنت. تحقق من الشبكة ثم أعد المحاولة."
                    }
                    else -> {
                        _errorMessage.value = SafeAuthErrorMapper.getArabicErrorMessage(
                            e,
                            AuthActionContext.RESET_PASSWORD
                        )
                    }
                }
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun clearPasswordRecoveryState() {
        // A verified recovery session belongs to the password update screen. Do not discard
        // it here or let the user accidentally fall back to login with a recovery token.
        if (_passwordRecoveryVerified.value) return
        _pendingPasswordRecoveryEmail.value = null
        _passwordRecoveryCode.value = ""
        _passwordRecoveryOtpFeedbackKind.value = OtpFeedbackKind.NONE
        _passwordRecoveryOtpErrorGeneration.value = 0
        _passwordRecoveryResendAvailableAtMs.value = 0L
    }
}
