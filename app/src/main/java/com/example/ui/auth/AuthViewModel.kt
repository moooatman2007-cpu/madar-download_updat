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
import com.example.data.auth.SafeAuthErrorMapper
import com.example.data.auth.SafeAuthLogger
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.TeacherRepository
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.builtin.Phone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

sealed interface AuthState {
    data object Loading : AuthState
    data object LoggedOut : AuthState
    data class LoggedIn(val userId: String, val email: String?) : AuthState
    data class AccountRestricted(val status: String) : AuthState
}

enum class AuthMode { LOGIN, SIGNUP }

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
    val subject: String
)

data class RegistrationWizardState(
    val currentStep: RegistrationStep = RegistrationStep.PERSONAL_INFO,
    val fullName: String = "",
    val phone: String = "",
    val educationalStage: String = "",
    val selectedSubjectId: String = "",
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
    val isCustomSubjectSelected: Boolean
        get() = selectedSubjectId.trim() == StageSubjectCatalog.CUSTOM_SUBJECT_ID

    val resolvedSubject: String
        get() = StageSubjectCatalog.resolveFinalSubject(selectedSubjectId, customSubject)

    val normalizedPhone: String
        get() = RegistrationValidators.validateAndNormalizeEgyptianPhone(phone).normalizedPhone

    val passwordRequirements: PasswordRequirements
        get() = checkPasswordRequirements(password)

    val isPasswordMatching: Boolean
        get() = confirmPassword.isNotEmpty() && password == confirmPassword
}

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
}

class SupabaseAuthGateway : AuthGateway {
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
            }
        }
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
    private val checkSessionOnInit: Boolean = true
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
            try {
                authGateway.awaitInitialization(3_000)
                val hasSession = authGateway.currentSessionExists()
                val userId = authGateway.currentUserId()
                if (hasSession && userId != null) {
                    onActiveTeacherBound(userId)
                    val teacher = teacherRepository.fetchCurrentTeacher()
                    val status = teacher?.accountStatus ?: "pending"
                    if (status == "active") {
                        _authState.value = AuthState.LoggedIn(userId = userId, email = authGateway.currentUserEmail())
                    } else {
                        _authState.value = AuthState.AccountRestricted(status)
                    }
                } else {
                    _authState.value = AuthState.LoggedOut
                }
            } catch (_: Exception) {
                _authState.value = AuthState.LoggedOut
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
                // Reset subject selection whenever the educational stage changes
                selectedSubjectId = if (stageChanged) "" else state.selectedSubjectId,
                customSubject = if (stageChanged) "" else state.customSubject,
                subjectError = if (stageChanged) null else state.subjectError,
                customSubjectError = if (stageChanged) null else state.customSubjectError
            )
        }
    }

    fun onRegSubjectSelected(subjectId: String) {
        _errorMessage.value = null
        _registrationState.update { state ->
            val clearCustom = subjectId != StageSubjectCatalog.CUSTOM_SUBJECT_ID
            state.copy(
                selectedSubjectId = subjectId,
                customSubject = if (clearCustom) "" else state.customSubject,
                subjectError = null,
                customSubjectError = if (clearCustom) null else state.customSubjectError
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
                        state.educationalStage,
                        state.selectedSubjectId,
                        value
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
                passwordError = if (state.passwordError != null) RegistrationValidators.validatePassword(value) else null,
                confirmPasswordError = if (state.confirmPassword.isNotEmpty() || state.confirmPasswordError != null) {
                    RegistrationValidators.validateConfirmPassword(value, state.confirmPassword)
                } else null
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
                    selectedSubjectId = current.selectedSubjectId,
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
                val confirmErr = RegistrationValidators.validateConfirmPassword(current.password, current.confirmPassword)
                _registrationState.update {
                    it.copy(
                        emailError = emailErr,
                        passwordError = passErr,
                        confirmPasswordError = confirmErr
                    )
                }
                emailErr == null && passErr == null && confirmErr == null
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

    fun signIn(identifier: String, passwordInput: String, onResult: ((Boolean) -> Unit)? = null) {
        if (_isLoading.value) return
        _isLoading.value = true
        _errorMessage.value = null
        _successMessage.value = null

        viewModelScope.launch {
            try {
                val isEmail = identifier.contains("@")
                if (isEmail) {
                    authGateway.signInWithEmail(identifier.trim(), passwordInput)
                } else {
                    try {
                        authGateway.signInWithPhone(identifier.trim(), passwordInput)
                    } catch (e: Exception) {
                        SafeAuthLogger.logAuthError("AuthViewModel", "signInPhone", e)
                        _errorMessage.value = "تسجيل الدخول برقم الهاتف يتطلب تفعيل موفّر SMS في لوحة تحكم Supabase. يرجى استخدام البريد الإلكتروني."
                        onResult?.invoke(false)
                        return@launch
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
                    if (status == "active") {
                        _authState.value = AuthState.LoggedIn(userId = userId, email = authGateway.currentUserEmail())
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

        val trimmedSubject = subject.trim()
        if (trimmedSubject.isBlank()) {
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
                    subject = trimmedSubject
                )

                authGateway.signUpWithEmail(
                    email = trimmedEmail,
                    password = passwordInput,
                    metadata = metadata,
                    redirectUrl = "studentmanager://login-callback"
                )

                try {
                    authGateway.signOut()
                } catch (_: Exception) {
                    // Ignore post-signup cleanup error
                }
                _authState.value = AuthState.LoggedOut
                _successMessage.value = "تم إنشاء الحساب بنجاح. إذا طُلب منك تأكيد البريد يرجى فتح رابط التأكيد، والحساب الآن في انتظار تفعيل الإدارة."
                onSignUpSuccess()
            } catch (e: Exception) {
                SafeAuthLogger.logAuthError("AuthViewModel", "signUp", e)
                _errorMessage.value = SafeAuthErrorMapper.getArabicErrorMessage(e, AuthActionContext.SIGN_UP)
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun resetPassword(emailInput: String) {
        if (_isLoading.value) return
        _isLoading.value = true
        _errorMessage.value = null
        _successMessage.value = null

        viewModelScope.launch {
            try {
                authGateway.resetPasswordForEmail(
                    email = emailInput.trim(),
                    redirectUrl = "studentmanager://login-callback?type=recovery"
                )
                _successMessage.value = "إذا كان هذا البريد مسجلاً في النظام، فستصلك رسالة تحتوي على رابط لإعادة تعيين كلمة المرور."
            } catch (e: Exception) {
                SafeAuthLogger.logAuthError("AuthViewModel", "resetPassword", e)
                _errorMessage.value = SafeAuthErrorMapper.getArabicErrorMessage(e, AuthActionContext.RESET_PASSWORD)
            } finally {
                _isLoading.value = false
            }
        }
    }
}
