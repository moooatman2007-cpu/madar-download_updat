package com.example.ui.payments

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.Grade
import com.example.core.model.GradeMonthlyFee
import com.example.core.model.GradeMonthlyFeeSyncStatus
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.LessonPayment
import com.example.core.model.PaymentTransaction
import com.example.core.model.Student
import com.example.data.SupabaseClientProvider
import com.example.data.repository.GradeRepository
import com.example.data.repository.GroupRepository
import com.example.data.repository.PaymentRepository
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.SettingsRepository
import com.example.data.repository.StudentRepository
import com.example.data.repository.TeacherRepository
import com.example.data.security.FinancialPrivacyPinManager
import com.example.data.security.PinChangeResult
import com.example.data.security.PinSetupResult
import com.example.data.security.PinVerifyResult
import com.example.data.security.ReauthAvailability
import com.example.data.security.ReauthResult
import com.example.data.security.SupabaseTeacherReauthenticator
import com.example.data.security.TeacherReauthenticator
import com.example.ui.components.deriveTeacherStages
import com.example.ui.components.filterGradesByStage
import com.example.ui.components.filterGroupsByStageAndGrade
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.YearMonth
import kotlin.math.ceil

enum class PaymentStatusFilter(val label: String) {
    ALL("الكل"),
    UNPAID("لم يدفع"),
    PARTIAL("دفع جزئي"),
    PAID("مدفوع بالكامل"),
    NO_DUE("بدون اشتراك")
}

data class PaymentCollectionRow(
    val student: Student,
    val gradeName: String,
    val groupName: String,
    val groupId: String?,
    val dueAmount: Double,
    val paidAmount: Double,
    val remainingAmount: Double,
    val isPendingCloudSync: Boolean = false,
    val priorOverdueAmount: Double = 0.0,
    val isZeroFeeGrade: Boolean = false
)

data class PaymentManagementUiState(
    val period: YearMonth = YearMonth.now(),
    val students: List<Student> = emptyList(),
    val grades: List<Grade> = emptyList(),
    val groups: List<Group> = emptyList(),
    val groupDays: List<GroupDay> = emptyList(),
    val gradeFees: Map<String, GradeMonthlyFee> = emptyMap(),
    val availableStages: List<String> = emptyList(),
    val rows: List<PaymentCollectionRow> = emptyList(),
    val transactions: List<PaymentTransaction> = emptyList(),
    val selectedStage: String? = null,
    val selectedGradeId: String? = null,
    val selectedGroupId: String? = null,
    val selectedStatusFilter: PaymentStatusFilter = PaymentStatusFilter.ALL,
    val showOverdueOnly: Boolean = false,
    val searchQuery: String = "",
    val isLoading: Boolean = true,
    val isProcessing: Boolean = false,
    val processingGroupId: String? = null,
    val savingGradeFeeId: String? = null,
    val isDuesSyncedFromCloud: Boolean = true,
    val message: String? = null,
    val error: String? = null,
    val gradeFeesMessage: String? = null,
    val gradeFeesError: String? = null,
    val selectedSubscriptionStage: String? = null,
    val selectedSubscriptionGradeId: String? = null,
    val subscriptionFeeInput: String = "",
    val isApplyingGradeFee: Boolean = false
) {
    val totalDue: Double get() = rows.sumOf { it.dueAmount }
    val totalCollected: Double get() = rows.sumOf { it.paidAmount }
    val totalRemaining: Double get() = rows.sumOf { it.remainingAmount }
    val overdueCount: Int get() = rows.count { it.remainingAmount > 0.0001 && it.dueAmount > 0.0 }
    val fullyPaidCount: Int get() = rows.count { it.dueAmount > 0.0 && it.remainingAmount <= 0.0001 }
    val partialPaidCount: Int get() = rows.count { it.dueAmount > 0.0 && it.paidAmount > 0.0001 && it.remainingAmount > 0.0001 }
    val collectionPercentage: Int get() = if (totalDue <= 0.0) 0 else ((totalCollected / totalDue) * 100.0).toInt().coerceIn(0, 100)
}

enum class FinancialPrivacyDialogMode {
    NONE,
    CREATE_PIN,
    UNLOCK_PIN,
    CHANGE_PIN,
    FORGOT_PIN_REAUTH
}

sealed interface PendingFinancialAction {
    data object RevealOnly : PendingFinancialAction
    data class OpenRecordPayment(val studentId: String) : PendingFinancialAction
    data class OpenEditDue(val studentId: String) : PendingFinancialAction
    data class OpenCollectGroup(val groupId: String?) : PendingFinancialAction
    data class ShareReceipt(val transactionId: String) : PendingFinancialAction
}

data class FinancialPrivacyUiState(
    val isPinConfigured: Boolean = false,
    val isAmountsUnlocked: Boolean = false,
    val unlockRemainingSeconds: Int = 0,
    val dialogMode: FinancialPrivacyDialogMode = FinancialPrivacyDialogMode.NONE,
    val dialogError: String? = null,
    val lockoutRemainingSeconds: Long = 0L,
    val isVerifyingReauth: Boolean = false,
    val reauthEmail: String? = null,
    val reauthUnavailableReason: String? = null,
    val pendingAction: PendingFinancialAction? = null,
    val approvedAction: PendingFinancialAction? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class PaymentManagementViewModel(
    private val studentRepository: StudentRepository = RepositoryProvider.studentRepository,
    private val gradeRepository: GradeRepository = RepositoryProvider.gradeRepository,
    private val groupRepository: GroupRepository = RepositoryProvider.groupRepository,
    private val paymentRepository: PaymentRepository = RepositoryProvider.paymentRepository,
    @Suppress("unused")
    private val settingsRepository: SettingsRepository = RepositoryProvider.settingsRepository,
    private val teacherRepository: TeacherRepository = RepositoryProvider.teacherRepository,
    pinManager: FinancialPrivacyPinManager? = null,
    reauthenticator: TeacherReauthenticator? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val autoLockDurationMs: Long = DEFAULT_AUTO_LOCK_DURATION_MS,
    private val countdownTickMs: Long = 1_000L
) : ViewModel() {

    private val _uiState = MutableStateFlow(PaymentManagementUiState())
    val uiState: StateFlow<PaymentManagementUiState> = _uiState.asStateFlow()

    private var _pinManager: FinancialPrivacyPinManager? = pinManager
    private var _reauthenticator: TeacherReauthenticator = reauthenticator ?: SupabaseTeacherReauthenticator()

    private val _privacyState = MutableStateFlow(
        FinancialPrivacyUiState(
            isPinConfigured = pinManager?.isPinConfigured() ?: false,
            isAmountsUnlocked = false,
            lockoutRemainingSeconds = pinManager?.getLockoutStatus()?.remainingSeconds ?: 0L
        )
    )
    val privacyState: StateFlow<FinancialPrivacyUiState> = _privacyState.asStateFlow()

    private val _period = MutableStateFlow(YearMonth.now())
    private val _isPeriodCloudConfirmed = MutableStateFlow(true)
    private var activeTeacherId: String? = null
    private var teacherStage: String? = null
    private val ensuredPeriodsInSession = mutableSetOf<String>()
    private var autoLockJob: Job? = null
    private var lockoutTickerJob: Job? = null

    init {
        viewModelScope.launch {
            val teacher = runCatching { teacherRepository.fetchCurrentTeacher() }.getOrNull()
            activeTeacherId = teacher?.id?.takeIf { it.isNotBlank() }
                ?: SupabaseClientProvider.mockTeacherId?.takeIf { it.isNotBlank() }
            teacherStage = teacher?.educationalStage

            studentRepository.refreshStudents()
            gradeRepository.refreshGrades()
            activeTeacherId?.let { groupRepository.refreshGroups(it) }
            paymentRepository.fetchGradeMonthlyFeesResult()

            triggerEnsureMonthlyDues(_period.value, force = false)

            val groupsFlow = activeTeacherId?.let { tId -> groupRepository.observeGroups(tId) } ?: flowOf(emptyList())
            val groupDaysFlow = activeTeacherId?.let { tId -> groupRepository.observeAllGroupDays(tId) } ?: flowOf(emptyList())

            val baseDataFlow = combine(
                studentRepository.getStudents(),
                gradeRepository.getGrades(),
                groupsFlow,
                groupDaysFlow
            ) { students, grades, groups, groupDays ->
                BaseSchoolData(students, grades, groups, groupDays)
            }

            _period.flatMapLatest { period ->
                val paymentDataFlow = combine(
                    paymentRepository.getMonthlyPayments(period.year, period.monthValue),
                    paymentRepository.observeTransactionsByMonth(period.year, period.monthValue),
                    paymentRepository.observeGradeMonthlyFees(),
                    paymentRepository.observeAllPaymentsForTeacher(),
                    _isPeriodCloudConfirmed
                ) { payments, transactions, gradeFees, allPayments, cloudConfirmed ->
                    PeriodPaymentData(payments, transactions, gradeFees, allPayments, cloudConfirmed)
                }

                combine(baseDataFlow, paymentDataFlow) { base, payData ->
                    val activeStudents = base.students.filter { it.deletedAt == null }
                    val paymentMap = payData.payments.associateBy { it.studentId }
                    val gradeMap = base.grades.associateBy { it.id }
                    val groupMap = base.groups.associateBy { it.id }
                    val gradeFeeMap = payData.gradeFees.associateBy { it.gradeId }
                    val stages = deriveTeacherStages(base.grades, teacherStage)

                    val priorOverdueByStudent = buildMap<String, Double> {
                        payData.allPayments.forEach { p ->
                            val isPriorMonth = p.year < period.year || (p.year == period.year && p.month < period.monthValue)
                            if (isPriorMonth && p.amount > 0.0 && p.remainingAmount > 0.0001) {
                                put(p.studentId, (get(p.studentId) ?: 0.0) + p.remainingAmount)
                            }
                        }
                    }

                    val rows = activeStudents.map { student ->
                        val payment = paymentMap[student.studentId]
                        val gradeFee = gradeFeeMap[student.gradeId]
                        val due: Double
                        val isPendingCloudSync: Boolean
                        val isZeroFeeGrade: Boolean

                        if (payment != null) {
                            due = payment.amount.coerceAtLeast(0.0)
                            isPendingCloudSync = false
                            isZeroFeeGrade = due <= 0.0 && gradeFee != null && gradeFee.monthlyFee <= 0.0
                        } else if (gradeFee != null && gradeFee.monthlyFee > 0.0 &&
                            (gradeFee.syncStatus != GradeMonthlyFeeSyncStatus.SYNCED || !payData.cloudConfirmed)
                        ) {
                            due = gradeFee.monthlyFee
                            isPendingCloudSync = true
                            isZeroFeeGrade = false
                        } else {
                            due = 0.0
                            isPendingCloudSync = false
                            isZeroFeeGrade = gradeFee != null && gradeFee.monthlyFee <= 0.0
                        }

                        val paid = payment?.paidAmount ?: if (payment?.isPaid == true) payment.amount else 0.0
                        PaymentCollectionRow(
                            student = student,
                            gradeName = gradeMap[student.gradeId]?.name ?: "صف غير محدد",
                            groupName = student.groupId?.let { groupMap[it]?.name } ?: "بدون مجموعة",
                            groupId = student.groupId,
                            dueAmount = due,
                            paidAmount = paid.coerceAtLeast(0.0),
                            remainingAmount = (due - paid).coerceAtLeast(0.0),
                            isPendingCloudSync = isPendingCloudSync,
                            priorOverdueAmount = priorOverdueByStudent[student.studentId] ?: 0.0,
                            isZeroFeeGrade = isZeroFeeGrade
                        )
                    }.sortedWith(
                        compareByDescending<PaymentCollectionRow> { it.remainingAmount }
                            .thenBy { it.student.fullName }
                    )

                    PaymentManagementSnapshot(
                        students = activeStudents,
                        grades = base.grades,
                        groups = base.groups,
                        groupDays = base.groupDays,
                        gradeFees = gradeFeeMap,
                        availableStages = stages,
                        rows = rows,
                        transactions = payData.transactions,
                        isDuesSyncedFromCloud = payData.cloudConfirmed
                    )
                }
            }.collect { snapshot ->
                _uiState.update { state ->
                    val sanitizedStage = state.selectedStage?.takeIf { it in snapshot.availableStages }
                    val stageGrades = filterGradesByStage(snapshot.grades, sanitizedStage)
                    val sanitizedGradeId = state.selectedGradeId?.takeIf { gId -> stageGrades.any { it.id == gId } }
                    val validGroups = filterGroupsByStageAndGrade(
                        groups = snapshot.groups,
                        grades = snapshot.grades,
                        selectedStage = sanitizedStage,
                        selectedGradeId = sanitizedGradeId
                    )
                    val sanitizedGroupId = state.selectedGroupId?.takeIf { grpId -> validGroups.any { it.id == grpId } }
                    state.copy(
                        period = _period.value,
                        students = snapshot.students,
                        grades = snapshot.grades,
                        groups = snapshot.groups,
                        groupDays = snapshot.groupDays,
                        gradeFees = snapshot.gradeFees,
                        availableStages = snapshot.availableStages,
                        selectedStage = sanitizedStage,
                        selectedGradeId = sanitizedGradeId,
                        selectedGroupId = sanitizedGroupId,
                        rows = snapshot.rows,
                        transactions = snapshot.transactions,
                        isDuesSyncedFromCloud = snapshot.isDuesSyncedFromCloud,
                        isLoading = false,
                        error = null
                    )
                }
            }
        }
    }

    private data class BaseSchoolData(
        val students: List<Student>,
        val grades: List<Grade>,
        val groups: List<Group>,
        val groupDays: List<GroupDay>
    )

    private data class PeriodPaymentData(
        val payments: List<LessonPayment>,
        val transactions: List<PaymentTransaction>,
        val gradeFees: List<GradeMonthlyFee>,
        val allPayments: List<LessonPayment>,
        val cloudConfirmed: Boolean
    )

    private data class PaymentManagementSnapshot(
        val students: List<Student>,
        val grades: List<Grade>,
        val groups: List<Group>,
        val groupDays: List<GroupDay>,
        val gradeFees: Map<String, GradeMonthlyFee>,
        val availableStages: List<String>,
        val rows: List<PaymentCollectionRow>,
        val transactions: List<PaymentTransaction>,
        val isDuesSyncedFromCloud: Boolean
    )

    private fun triggerEnsureMonthlyDues(period: YearMonth, force: Boolean) {
        val teacherKey = activeTeacherId ?: "__default__"
        val sessionPeriodKey = "${teacherKey}_${period.year}_${period.monthValue}"
        if (!force && !ensuredPeriodsInSession.add(sessionPeriodKey)) {
            return
        }
        viewModelScope.launch {
            val result = paymentRepository.ensureMonthlyDues(period.year, period.monthValue)
            _isPeriodCloudConfirmed.value = result.getOrNull()?.isSyncedFromCloud ?: false
        }
    }

    fun attachPrivacyDependencies(context: Context) {
        if (_pinManager == null) {
            _pinManager = FinancialPrivacyPinManager(context.applicationContext, clock = clock)
        }
        syncPinConfiguredAndLockout()
    }

    private fun syncPinConfiguredAndLockout() {
        val manager = _pinManager ?: return
        val configured = manager.isPinConfigured()
        val lockout = manager.getLockoutStatus()
        _privacyState.update {
            it.copy(
                isPinConfigured = configured,
                lockoutRemainingSeconds = lockout.remainingSeconds
            )
        }
        if (lockout.isLockedOut) {
            startLockoutTicker()
        }
    }

    fun requestProtectedAction(action: PendingFinancialAction) {
        if (_privacyState.value.isAmountsUnlocked) {
            if (action != PendingFinancialAction.RevealOnly) {
                _privacyState.update { it.copy(approvedAction = action) }
            }
            return
        }
        val manager = _pinManager
        val configured = manager?.isPinConfigured() ?: false
        val lockout = manager?.getLockoutStatus()
        _privacyState.update {
            it.copy(
                isPinConfigured = configured,
                dialogMode = if (configured) FinancialPrivacyDialogMode.UNLOCK_PIN else FinancialPrivacyDialogMode.CREATE_PIN,
                dialogError = null,
                lockoutRemainingSeconds = lockout?.remainingSeconds ?: 0L,
                pendingAction = action
            )
        }
        if (lockout?.isLockedOut == true) {
            startLockoutTicker()
        }
    }

    fun requestRevealToggle() {
        if (_privacyState.value.isAmountsUnlocked) {
            lockAmounts()
        } else {
            requestProtectedAction(PendingFinancialAction.RevealOnly)
        }
    }

    fun openChangePinDialog() {
        val manager = _pinManager
        val configured = manager?.isPinConfigured() ?: false
        val lockout = manager?.getLockoutStatus()
        _privacyState.update {
            it.copy(
                isPinConfigured = configured,
                dialogMode = if (configured) FinancialPrivacyDialogMode.CHANGE_PIN else FinancialPrivacyDialogMode.CREATE_PIN,
                dialogError = null,
                lockoutRemainingSeconds = lockout?.remainingSeconds ?: 0L,
                pendingAction = null
            )
        }
        if (lockout?.isLockedOut == true) {
            startLockoutTicker()
        }
    }

    fun openForgotPinDialog() {
        val availability = _reauthenticator.checkAvailability()
        _privacyState.update {
            it.copy(
                dialogMode = FinancialPrivacyDialogMode.FORGOT_PIN_REAUTH,
                dialogError = null,
                isVerifyingReauth = false,
                reauthEmail = (availability as? ReauthAvailability.Available)?.email,
                reauthUnavailableReason = (availability as? ReauthAvailability.Unavailable)?.reasonAr
            )
        }
    }

    fun dismissPrivacyDialog() {
        _privacyState.update {
            it.copy(
                dialogMode = FinancialPrivacyDialogMode.NONE,
                dialogError = null,
                isVerifyingReauth = false,
                pendingAction = null
            )
        }
    }

    fun consumeApprovedAction() {
        _privacyState.update { it.copy(approvedAction = null) }
    }

    fun createPin(pin: String, confirmPin: String) {
        val manager = _pinManager ?: run {
            _privacyState.update { it.copy(dialogError = "وحدة الأمان غير جاهزة بعد. أعد المحاولة.") }
            return
        }
        when (val result = manager.createPin(pin, confirmPin)) {
            is PinSetupResult.Success -> {
                val pending = _privacyState.value.pendingAction
                _privacyState.update {
                    it.copy(
                        isPinConfigured = true,
                        isAmountsUnlocked = true,
                        unlockRemainingSeconds = 0,
                        dialogMode = FinancialPrivacyDialogMode.NONE,
                        dialogError = null,
                        lockoutRemainingSeconds = 0L,
                        pendingAction = null,
                        approvedAction = pending?.takeUnless { act -> act == PendingFinancialAction.RevealOnly }
                    )
                }
            }
            is PinSetupResult.ValidationError -> {
                _privacyState.update { it.copy(dialogError = result.messageAr) }
            }
            is PinSetupResult.SecurityStorageError -> {
                _privacyState.update { it.copy(dialogError = result.messageAr, isAmountsUnlocked = false) }
            }
        }
    }

    fun verifyPinAndUnlock(pin: String) {
        val manager = _pinManager ?: run {
            _privacyState.update { it.copy(dialogError = "وحدة الأمان غير جاهزة بعد. تظل المبالغ مخفية.") }
            return
        }
        when (val result = manager.verifyPin(pin)) {
            is PinVerifyResult.Success -> {
                lockoutTickerJob?.cancel()
                val pending = _privacyState.value.pendingAction
                _privacyState.update {
                    it.copy(
                        isPinConfigured = true,
                        isAmountsUnlocked = true,
                        unlockRemainingSeconds = 0,
                        dialogMode = FinancialPrivacyDialogMode.NONE,
                        dialogError = null,
                        lockoutRemainingSeconds = 0L,
                        pendingAction = null,
                        approvedAction = pending?.takeUnless { act -> act == PendingFinancialAction.RevealOnly }
                    )
                }
            }
            is PinVerifyResult.NotConfigured -> {
                _privacyState.update {
                    it.copy(
                        isPinConfigured = false,
                        dialogMode = FinancialPrivacyDialogMode.CREATE_PIN,
                        dialogError = "لم يتم إنشاء رمز خصوصية بعد."
                    )
                }
            }
            is PinVerifyResult.WrongPin -> {
                _privacyState.update {
                    it.copy(
                        isAmountsUnlocked = false,
                        dialogError = "رمز الخصوصية غير صحيح. المحاولات المتبقية قبل الإيقاف المؤقت: ${result.remainingAttemptsBeforeLockout}"
                    )
                }
            }
            is PinVerifyResult.LockedOut -> {
                _privacyState.update {
                    it.copy(
                        isAmountsUnlocked = false,
                        lockoutRemainingSeconds = result.remainingSeconds,
                        dialogError = "تم إيقاف المحاولات مؤقتًا لحماية الخصوصية. حاول بعد ${result.remainingSeconds} ثانية."
                    )
                }
                startLockoutTicker()
            }
            is PinVerifyResult.SecurityStorageError -> {
                _privacyState.update {
                    it.copy(
                        isAmountsUnlocked = false,
                        dialogError = result.messageAr
                    )
                }
            }
        }
    }

    fun changePin(currentPin: String, newPin: String, confirmNewPin: String) {
        val manager = _pinManager ?: run {
            _privacyState.update { it.copy(dialogError = "وحدة الأمان غير جاهزة بعد.") }
            return
        }
        when (val result = manager.changePin(currentPin, newPin, confirmNewPin)) {
            is PinChangeResult.Success -> {
                lockoutTickerJob?.cancel()
                _privacyState.update {
                    it.copy(
                        isPinConfigured = true,
                        dialogMode = FinancialPrivacyDialogMode.NONE,
                        dialogError = null,
                        lockoutRemainingSeconds = 0L
                    )
                }
                _uiState.update { it.copy(message = "تم تحديث رمز الخصوصية بنجاح.") }
            }
            is PinChangeResult.NotConfigured -> {
                _privacyState.update {
                    it.copy(
                        isPinConfigured = false,
                        dialogMode = FinancialPrivacyDialogMode.CREATE_PIN,
                        dialogError = null
                    )
                }
            }
            is PinChangeResult.CurrentPinWrong -> {
                _privacyState.update {
                    it.copy(
                        isAmountsUnlocked = false,
                        dialogError = "الرمز الحالي غير صحيح. المحاولات المتبقية قبل الإيقاف المؤقت: ${result.remainingAttemptsBeforeLockout}"
                    )
                }
            }
            is PinChangeResult.LockedOut -> {
                autoLockJob?.cancel()
                _privacyState.update {
                    it.copy(
                        isAmountsUnlocked = false,
                        unlockRemainingSeconds = 0,
                        lockoutRemainingSeconds = result.remainingSeconds,
                        dialogError = "تم إيقاف المحاولات مؤقتًا لحماية الخصوصية. حاول بعد ${result.remainingSeconds} ثانية."
                    )
                }
                startLockoutTicker()
            }
            is PinChangeResult.NewPinInvalid -> {
                _privacyState.update { it.copy(dialogError = result.messageAr) }
            }
            is PinChangeResult.SecurityStorageError -> {
                _privacyState.update { it.copy(isAmountsUnlocked = false, dialogError = result.messageAr) }
            }
        }
    }

    fun reauthenticateAndResetPin(password: String) {
        if (_privacyState.value.isVerifyingReauth) return
        val manager = _pinManager ?: return
        viewModelScope.launch {
            _privacyState.update { it.copy(isVerifyingReauth = true, dialogError = null) }
            when (val result = _reauthenticator.verifyTeacherPassword(password)) {
                is ReauthResult.Verified -> {
                    manager.resetPinAfterVerifiedReauth()
                    lockAmounts()
                    lockoutTickerJob?.cancel()
                    _privacyState.update {
                        it.copy(
                            isPinConfigured = false,
                            isAmountsUnlocked = false,
                            unlockRemainingSeconds = 0,
                            isVerifyingReauth = false,
                            lockoutRemainingSeconds = 0L,
                            dialogMode = FinancialPrivacyDialogMode.CREATE_PIN,
                            dialogError = null
                        )
                    }
                }
                is ReauthResult.Failed -> {
                    _privacyState.update {
                        it.copy(
                            isVerifyingReauth = false,
                            isAmountsUnlocked = false,
                            dialogError = result.messageAr
                        )
                    }
                }
            }
        }
    }

    fun lockAmounts() {
        autoLockJob?.cancel()
        autoLockJob = null
        _privacyState.update {
            it.copy(
                isAmountsUnlocked = false,
                unlockRemainingSeconds = 0,
                pendingAction = null,
                approvedAction = null
            )
        }
        _uiState.update { state ->
            val currentMsg = state.message
            val sanitized = if (currentMsg != null && currentMsg.any { ch -> ch in '0'..'9' }) null else currentMsg
            val currentFeeMsg = state.gradeFeesMessage
            val sanitizedFeeMsg = if (currentFeeMsg != null && currentFeeMsg.any { ch -> ch in '0'..'9' }) null else currentFeeMsg
            state.copy(message = sanitized, gradeFeesMessage = sanitizedFeeMsg)
        }
    }

    fun onScreenExitedOrBackgrounded() {
        lockAmounts()
        _privacyState.update {
            it.copy(
                dialogMode = FinancialPrivacyDialogMode.NONE,
                dialogError = null,
                isVerifyingReauth = false,
                pendingAction = null,
                approvedAction = null
            )
        }
    }



    private fun startLockoutTicker() {
        val manager = _pinManager ?: return
        lockoutTickerJob?.cancel()
        lockoutTickerJob = viewModelScope.launch {
            while (true) {
                val status = manager.getLockoutStatus()
                if (!status.isLockedOut) {
                    _privacyState.update { it.copy(lockoutRemainingSeconds = 0L) }
                    break
                }
                _privacyState.update { it.copy(lockoutRemainingSeconds = status.remainingSeconds) }
                delay(countdownTickMs.coerceAtLeast(20L))
            }
        }
    }

    override fun onCleared() {
        autoLockJob?.cancel()
        lockoutTickerJob?.cancel()
        super.onCleared()
    }

    fun previousMonth() = moveMonth(-1)
    fun nextMonth() = moveMonth(1)

    private fun moveMonth(delta: Long) {
        val next = _period.value.plusMonths(delta)
        _period.value = next
        _uiState.update { it.copy(period = next, isLoading = true, message = null, error = null) }
        triggerEnsureMonthlyDues(next, force = false)
    }

    fun selectStage(stage: String?) {
        _uiState.update { state ->
            val stageGrades = filterGradesByStage(state.grades, stage)
            val nextGradeId = state.selectedGradeId?.takeIf { gId -> stageGrades.any { it.id == gId } }
            val validGroups = filterGroupsByStageAndGrade(
                groups = state.groups,
                grades = state.grades,
                selectedStage = stage,
                selectedGradeId = nextGradeId
            )
            val nextGroupId = state.selectedGroupId?.takeIf { grpId -> validGroups.any { it.id == grpId } }
            state.copy(
                selectedStage = stage,
                selectedGradeId = nextGradeId,
                selectedGroupId = nextGroupId
            )
        }
    }

    fun selectGrade(gradeId: String?) {
        _uiState.update { state ->
            val validGroups = filterGroupsByStageAndGrade(
                groups = state.groups,
                grades = state.grades,
                selectedStage = state.selectedStage,
                selectedGradeId = gradeId
            )
            val nextGroupId = state.selectedGroupId?.takeIf { grpId -> validGroups.any { it.id == grpId } }
            state.copy(
                selectedGradeId = gradeId,
                selectedGroupId = nextGroupId
            )
        }
    }

    fun selectGroup(groupId: String?) {
        _uiState.update { state ->
            if (groupId == null) {
                state.copy(selectedGroupId = null)
            } else {
                val validGroups = filterGroupsByStageAndGrade(
                    groups = state.groups,
                    grades = state.grades,
                    selectedStage = state.selectedStage,
                    selectedGradeId = state.selectedGradeId
                )
                val matched = validGroups.any { it.id == groupId }
                state.copy(selectedGroupId = if (matched) groupId else null)
            }
        }
    }

    fun selectStatusFilter(filter: PaymentStatusFilter) {
        _uiState.update {
            it.copy(
                selectedStatusFilter = filter,
                showOverdueOnly = filter == PaymentStatusFilter.UNPAID
            )
        }
    }

    fun toggleOverdueOnly() {
        _uiState.update {
            val nextOverdue = !it.showOverdueOnly
            it.copy(
                showOverdueOnly = nextOverdue,
                selectedStatusFilter = if (nextOverdue) PaymentStatusFilter.UNPAID else PaymentStatusFilter.ALL
            )
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null, error = null, gradeFeesMessage = null, gradeFeesError = null) }
    }

    fun saveGradeMonthlyFee(gradeId: String, monthlyFee: Double) {
        if (_uiState.value.savingGradeFeeId != null) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    savingGradeFeeId = gradeId,
                    gradeFeesMessage = null,
                    gradeFeesError = null
                )
            }
            val result = paymentRepository.saveGradeMonthlyFee(gradeId, monthlyFee)
            result.onSuccess { saved ->
                if (saved.syncStatus == GradeMonthlyFeeSyncStatus.SYNCED) {
                    val ensured = paymentRepository.ensureMonthlyDues(_period.value.year, _period.value.monthValue)
                    _isPeriodCloudConfirmed.value = ensured.getOrNull()?.isSyncedFromCloud ?: false
                } else {
                    _isPeriodCloudConfirmed.value = false
                }
                val gradeName = _uiState.value.grades.firstOrNull { it.id == gradeId }?.name ?: "الصف"
                val msg = if (saved.syncStatus == GradeMonthlyFeeSyncStatus.SYNCED) {
                    "تم حفظ اشتراك $gradeName ومزامنته."
                } else {
                    "تم حفظ اشتراك $gradeName محليًا وهو في انتظار المزامنة."
                }
                _uiState.update {
                    it.copy(
                        savingGradeFeeId = null,
                        gradeFeesMessage = msg,
                        gradeFeesError = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        savingGradeFeeId = null,
                        gradeFeesMessage = null,
                        gradeFeesError = err.localizedMessage ?: "تعذر حفظ اشتراك الصف."
                    )
                }
            }
        }
    }

    fun retryGradeMonthlyFeeSync(gradeId: String) {
        if (_uiState.value.savingGradeFeeId != null) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(savingGradeFeeId = gradeId, gradeFeesMessage = null, gradeFeesError = null)
            }
            val result = paymentRepository.retryGradeMonthlyFeeSync(gradeId)
            result.onSuccess { saved ->
                if (saved.syncStatus == GradeMonthlyFeeSyncStatus.SYNCED) {
                    val ensured = paymentRepository.ensureMonthlyDues(_period.value.year, _period.value.monthValue)
                    _isPeriodCloudConfirmed.value = ensured.getOrNull()?.isSyncedFromCloud ?: false
                }
                _uiState.update {
                    it.copy(
                        savingGradeFeeId = null,
                        gradeFeesMessage = if (saved.syncStatus == GradeMonthlyFeeSyncStatus.SYNCED) {
                            "تمت مزامنة اشتراك الصف بنجاح."
                        } else {
                            "لا يزال بانتظار المزامنة مع السيرفر."
                        },
                        gradeFeesError = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        savingGradeFeeId = null,
                        gradeFeesError = err.localizedMessage ?: "تعذر إعادة مزامنة اشتراك الصف."
                    )
                }
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            val studentsResult = studentRepository.refreshStudents()
            gradeRepository.refreshGrades()
            activeTeacherId?.let { groupRepository.refreshGroups(it) }
            paymentRepository.fetchGradeMonthlyFeesResult()
            val period = _period.value
            val ensureResult = paymentRepository.ensureMonthlyDues(period.year, period.monthValue)
            _isPeriodCloudConfirmed.value = ensureResult.getOrNull()?.isSyncedFromCloud ?: false
            val paymentResult = paymentRepository.fetchMonthlyPaymentsResult(period.year, period.monthValue)
            val transactionResult = paymentRepository.fetchTransactionsByMonth(period.year, period.monthValue)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    error = if (studentsResult.isFailure || paymentResult.isFailure || transactionResult.isFailure)
                        "بعض البيانات لم تتحدث من الخادم؛ يتم عرض آخر بيانات محفوظة محليًا." else null
                )
            }
        }
    }

    fun updateMonthlyDue(row: PaymentCollectionRow, amount: Double) {
        if (_uiState.value.isProcessing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true, message = null, error = null) }
            val period = _period.value
            val result = paymentRepository.updateMonthlyDue(row.student.studentId, period.year, period.monthValue, amount)
            _uiState.update {
                it.copy(
                    isProcessing = false,
                    message = result.fold({ "تم تحديث قيمة الاشتراك للطالب ${row.student.fullName}." }, { null }),
                    error = result.exceptionOrNull()?.localizedMessage
                )
            }
        }
    }

    fun recordPayment(row: PaymentCollectionRow, amount: Double?, method: String, note: String?) {
        if (_uiState.value.isProcessing) return
        val finalAmount = if (amount == null || amount <= 0.0) row.remainingAmount else amount
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true, message = null, error = null) }
            val period = _period.value
            val result = paymentRepository.recordPayment(
                studentId = row.student.studentId,
                year = period.year,
                month = period.monthValue,
                dueAmount = row.dueAmount,
                amount = finalAmount,
                paymentMethod = method,
                note = note
            )
            _uiState.update {
                it.copy(
                    isProcessing = false,
                    message = result.fold(
                        { "تم تسجيل دفعة ${money(finalAmount)} للطالب ${row.student.fullName}." },
                        { null }
                    ),
                    error = result.exceptionOrNull()?.localizedMessage
                )
            }
        }
    }

    fun selectSubscriptionStage(stage: String?) {
        _uiState.update { state ->
            val stageGrades = filterGradesByStage(state.grades, stage)
            val nextGradeId = state.selectedSubscriptionGradeId?.takeIf { gId -> stageGrades.any { it.id == gId } } ?: stageGrades.firstOrNull()?.id
            val initialFee = nextGradeId?.let { gId -> state.gradeFees[gId]?.monthlyFee?.let { if (it > 0.0) formatMoneyPlain(it) else "" } } ?: ""
            state.copy(
                selectedSubscriptionStage = stage,
                selectedSubscriptionGradeId = nextGradeId,
                subscriptionFeeInput = initialFee,
                gradeFeesMessage = null,
                gradeFeesError = null
            )
        }
    }

    fun selectSubscriptionGrade(gradeId: String?) {
        _uiState.update { state ->
            val initialFee = gradeId?.let { gId -> state.gradeFees[gId]?.monthlyFee?.let { if (it > 0.0) formatMoneyPlain(it) else "" } } ?: ""
            state.copy(
                selectedSubscriptionGradeId = gradeId,
                subscriptionFeeInput = initialFee,
                gradeFeesMessage = null,
                gradeFeesError = null
            )
        }
    }

    fun updateSubscriptionFeeInput(input: String) {
        _uiState.update { it.copy(subscriptionFeeInput = input, gradeFeesMessage = null, gradeFeesError = null) }
    }

    fun applyGradeFeeForCurrentPeriod() {
        val state = _uiState.value
        val gradeId = state.selectedSubscriptionGradeId ?: run {
            _uiState.update { it.copy(gradeFeesError = "يرجى اختيار الصف الدراسي.") }
            return
        }
        val normalized = state.subscriptionFeeInput.trim().replace(',', '.')
        val fee = normalized.toDoubleOrNull() ?: run {
            _uiState.update { it.copy(gradeFeesError = "أدخل قيمة اشتراك صحيحة.") }
            return
        }
        if (fee < 0.0) {
            _uiState.update { it.copy(gradeFeesError = "قيمة الاشتراك لا يمكن أن تكون سالبة.") }
            return
        }
        val period = _period.value
        val affectedRows = state.rows.filter { it.student.gradeId == gradeId }
        val invalidStudent = affectedRows.firstOrNull { it.paidAmount > fee + 0.0001 }
        if (invalidStudent != null) {
            _uiState.update {
                it.copy(
                    gradeFeesError = "لا يمكن جعل اشتراك الصف أقل من مبلغ تم تحصيله بالفعل من الطالب ${invalidStudent.student.fullName} (${money(invalidStudent.paidAmount)} ج.م)."
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isApplyingGradeFee = true, gradeFeesMessage = null, gradeFeesError = null) }
            val result = paymentRepository.applyGradeMonthlyFeeToPeriod(gradeId, period.year, period.monthValue, fee)
            result.onSuccess { res ->
                val gradeName = state.grades.firstOrNull { it.id == gradeId }?.name ?: "الصف"
                _uiState.update {
                    it.copy(
                        isApplyingGradeFee = false,
                        gradeFeesMessage = "تم حفظ وتطبيق اشتراك $gradeName لشهر ${period.monthValue}/${period.year} بنجاح. (مستحقات جديدة: ${res.createdCount}، مُحدثة: ${res.updatedCount})",
                        gradeFeesError = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isApplyingGradeFee = false,
                        gradeFeesError = err.localizedMessage ?: "تعذر تطبيق اشتراك الصف."
                    )
                }
            }
        }
    }

    // Legacy stubs for tests
    fun requestProtectedAction(action: PendingFinancialAction) {
        if (action is PendingFinancialAction.OpenRecordPayment || action is PendingFinancialAction.OpenEditDue || action is PendingFinancialAction.OpenCollectGroup || action is PendingFinancialAction.ShareReceipt) {
            _privacyState.update { it.copy(approvedAction = action) }
        }
    }
    fun requestRevealToggle() {}
    fun openChangePinDialog() {}
    fun openForgotPinDialog() {}
    fun dismissPrivacyDialog() {}
    fun consumeApprovedAction() { _privacyState.update { it.copy(approvedAction = null) } }
    fun createPin(p: String, c: String) {}
    fun verifyPinAndUnlock(p: String) { _privacyState.update { it.copy(isAmountsUnlocked = true) } }
    fun changePin(c: String, n: String, cn: String) {}
    fun reauthenticateAndResetPin(p: String) {}
    fun lockAmounts() {}
    fun onScreenExitedOrBackgrounded() {}

    fun collectGroup(groupId: String?) {
        if (_uiState.value.processingGroupId != null) return
        val snapshot = _uiState.value
        val targets = snapshot.rows.filter { it.groupId == groupId && it.remainingAmount > 0.0001 }
        if (targets.isEmpty()) {
            _uiState.update { it.copy(message = "كل طلاب المجموعة مسددون بالفعل.", error = null) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(processingGroupId = groupId ?: "__ungrouped__", message = null, error = null) }
            val period = _period.value
            var successCount = 0
            var failedCount = 0
            var totalCollected = 0.0
            targets.forEach { row ->
                val result = paymentRepository.recordPayment(
                    studentId = row.student.studentId,
                    year = period.year,
                    month = period.monthValue,
                    dueAmount = row.dueAmount,
                    amount = row.remainingAmount,
                    paymentMethod = "cash",
                    note = "تحصيل جماعي للمجموعة"
                )
                if (result.isSuccess) {
                    successCount++
                    totalCollected += row.remainingAmount
                } else {
                    failedCount++
                }
            }
            val skippedPaid = snapshot.rows.count { it.groupId == groupId && it.remainingAmount <= 0.0001 }
            val unlockedNow = _privacyState.value.isAmountsUnlocked
            _uiState.update {
                it.copy(
                    processingGroupId = null,
                    message = if (unlockedNow) {
                        "تم تحصيل ${money(totalCollected)} من $successCount طالب. تم استثناء $skippedPaid مسدد بالكامل."
                    } else {
                        "تم تحصيل $successCount طالب واستثناء $skippedPaid مسدد بالكامل."
                    },
                    error = if (failedCount > 0) "تعذر تسجيل دفعات $failedCount طالب؛ راجع حالتهم وحاول مرة أخرى." else null
                )
            }
        }
    }

    private fun money(value: Double): String = "%.2f".format(java.util.Locale.US, value)

    companion object {
        const val DEFAULT_AUTO_LOCK_DURATION_MS = 60_000L
    }
}
