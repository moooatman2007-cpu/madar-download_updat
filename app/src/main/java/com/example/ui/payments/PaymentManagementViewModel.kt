package com.example.ui.payments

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
import com.example.data.auth.AccountSessionManager
import com.example.data.repository.GradeRepository
import com.example.data.repository.GroupRepository
import com.example.data.repository.PaymentRepository
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.SettingsRepository
import com.example.data.repository.StudentRepository
import com.example.data.repository.TeacherRepository
import com.example.data.security.FinancialAuthorizationGrant
import com.example.data.security.FinancialAuthorizationScope
import com.example.data.security.FinancialPrivacyPinManager
import com.example.data.security.PinAuthorizeChangeResult
import com.example.data.security.PinAuthorizeSetupResult
import com.example.data.security.PinAuthorizeVerifyResult
import com.example.data.security.PinVerifyResult
import com.example.ui.components.deriveTeacherStages
import com.example.ui.components.filterGradesByStage
import com.example.ui.components.filterGroupsByStageAndGrade
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.YearMonth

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
    val isApplyingGradeFee: Boolean = false,
    val isTotalsUnlocked: Boolean = false,
    val isPinConfigured: Boolean = false,
    val pinError: String? = null,
    val pinLockoutRemainingSeconds: Long = 0L
) {
    val totalDue: Double get() = if (isTotalsUnlocked) rows.sumOf { it.dueAmount } else 0.0
    val totalCollected: Double get() = if (isTotalsUnlocked) rows.sumOf { it.paidAmount } else 0.0
    val totalRemaining: Double get() = if (isTotalsUnlocked) rows.sumOf { it.remainingAmount } else 0.0
    val overdueCount: Int get() = rows.count { it.remainingAmount > 0.0001 && it.dueAmount > 0.0 }
    val fullyPaidCount: Int get() = rows.count { it.dueAmount > 0.0 && it.remainingAmount <= 0.0001 }
    val partialPaidCount: Int get() = rows.count { it.dueAmount > 0.0 && it.paidAmount > 0.0001 && it.remainingAmount > 0.0001 }
    val collectionPercentage: Int get() = if (!isTotalsUnlocked || totalDue <= 0.0) 0 else ((totalCollected / totalDue) * 100.0).toInt().coerceIn(0, 100)
}

@OptIn(ExperimentalCoroutinesApi::class)
class PaymentManagementViewModel(
    private val studentRepository: StudentRepository = RepositoryProvider.studentRepository,
    private val gradeRepository: GradeRepository = RepositoryProvider.gradeRepository,
    private val groupRepository: GroupRepository = RepositoryProvider.groupRepository,
    private val paymentRepository: PaymentRepository = RepositoryProvider.paymentRepository,
    @Suppress("unused")
    private val settingsRepository: SettingsRepository = RepositoryProvider.settingsRepository,
    private val teacherRepository: TeacherRepository = RepositoryProvider.teacherRepository,
    private val pinManager: FinancialPrivacyPinManager? = RepositoryProvider.financialPrivacyPinManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(PaymentManagementUiState())
    val uiState: StateFlow<PaymentManagementUiState> = _uiState.asStateFlow()

    private val _period = MutableStateFlow(YearMonth.now())
    private val _isPeriodCloudConfirmed = MutableStateFlow(true)
    private var activeTeacherId: String? = null
    private var teacherStage: String? = null
    private val ensuredPeriodsInSession = mutableSetOf<String>()
    private var isSubscriptionFeeDirty: Boolean = false
    @Volatile
    private var currentTotalsAuthorization: FinancialAuthorizationGrant? = null
    @Volatile
    private var lastKnownSessionEpoch: Long = AccountSessionManager.currentSessionEpoch()

    init {
        refreshPinState()
        viewModelScope.launch {
            AccountSessionManager.sessionEpochFlow.collect { epoch ->
                if (epoch != lastKnownSessionEpoch) {
                    lastKnownSessionEpoch = epoch
                    lockTotals()
                    refreshPinState()
                }
            }
        }
        viewModelScope.launch {
            val teacher = runCatching { teacherRepository.fetchCurrentTeacher() }.getOrNull()
            val resolvedTeacherId = teacher?.id?.takeIf { it.isNotBlank() }
                ?: SupabaseClientProvider.mockTeacherId?.takeIf { it.isNotBlank() }
            if (resolvedTeacherId != activeTeacherId) {
                lockTotals()
            }
            activeTeacherId = resolvedTeacherId
            teacherStage = teacher?.educationalStage
            refreshPinState()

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
                    val activeStudents = base.students
                        .filter { it.deletedAt == null }
                        .distinctBy { it.studentId }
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
                        val resolvedGroup = student.groupId?.let { groupMap[it] }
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
                            groupName = resolvedGroup?.name ?: "بدون مجموعة",
                            groupId = resolvedGroup?.id,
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
                    val sanitizedSubStage = state.selectedSubscriptionStage?.takeIf { it in snapshot.availableStages }
                    val subStageGrades = filterGradesByStage(snapshot.grades, sanitizedSubStage).ifEmpty { snapshot.grades }
                    val sanitizedSubGradeId = state.selectedSubscriptionGradeId?.takeIf { gId -> subStageGrades.any { it.id == gId } }
                        ?: subStageGrades.firstOrNull()?.id
                    val subGradeChanged = sanitizedSubGradeId != state.selectedSubscriptionGradeId
                    val nextFeeInput = if (subGradeChanged || !isSubscriptionFeeDirty) {
                        isSubscriptionFeeDirty = false
                        formatFeeInput(sanitizedSubGradeId?.let { snapshot.gradeFees[it]?.monthlyFee })
                    } else {
                        state.subscriptionFeeInput
                    }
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
                        selectedSubscriptionStage = sanitizedSubStage,
                        selectedSubscriptionGradeId = sanitizedSubGradeId,
                        subscriptionFeeInput = nextFeeInput,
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

    fun hasValidTotalsAuthorization(): Boolean {
        val manager = pinManager ?: return false
        val valid = manager.validateAuthorization(
            currentTotalsAuthorization,
            FinancialAuthorizationScope.FINANCIAL_TOTALS
        )
        if (!valid && _uiState.value.isTotalsUnlocked) {
            currentTotalsAuthorization = null
            _uiState.update { it.copy(isTotalsUnlocked = false) }
        }
        return valid
    }

    private fun revokeTotalsAuthorization() {
        val grant = currentTotalsAuthorization
        currentTotalsAuthorization = null
        if (grant != null) {
            pinManager?.revokeAuthorization(grant)
        }
    }

    fun refreshPinState() {
        val epoch = AccountSessionManager.currentSessionEpoch()
        if (epoch != lastKnownSessionEpoch) {
            lastKnownSessionEpoch = epoch
            revokeTotalsAuthorization()
        }
        val configured = pinManager?.isPinConfigured() ?: false
        val lockout = pinManager?.getLockoutStatus()
        val grantValid = configured &&
            lockout?.isLockedOut != true &&
            currentTotalsAuthorization != null &&
            pinManager?.validateAuthorization(
                currentTotalsAuthorization,
                FinancialAuthorizationScope.FINANCIAL_TOTALS
            ) == true
        if (!grantValid) {
            currentTotalsAuthorization = null
        }
        _uiState.update {
            it.copy(
                isPinConfigured = configured,
                isTotalsUnlocked = it.isTotalsUnlocked && grantValid,
                pinLockoutRemainingSeconds = if (lockout?.isLockedOut == true) lockout.remainingSeconds else 0L
            )
        }
    }

    fun lockTotals() {
        revokeTotalsAuthorization()
        _uiState.update { it.copy(isTotalsUnlocked = false, pinError = null) }
    }

    fun clearPinError() {
        _uiState.update { it.copy(pinError = null) }
    }

    fun resetTotalsPinAfterReauth() {
        revokeTotalsAuthorization()
        pinManager?.resetPinAfterVerifiedReauth()
        _uiState.update {
            it.copy(
                isPinConfigured = false,
                isTotalsUnlocked = false,
                pinError = null,
                pinLockoutRemainingSeconds = 0L,
                message = "تم التحقق من الحساب. أنشئ رمز خصوصية جديدًا الآن."
            )
        }
    }

    fun setupTotalsPin(pin: String, confirmPin: String): Boolean {
        val manager = pinManager ?: run {
            revokeTotalsAuthorization()
            _uiState.update {
                it.copy(isTotalsUnlocked = false, pinError = "تعذر تهيئة وحدة الحماية المحلية.")
            }
            return false
        }
        return when (
            val result = manager.createPinAndAuthorize(
                pin,
                confirmPin,
                FinancialAuthorizationScope.FINANCIAL_TOTALS
            )
        ) {
            is PinAuthorizeSetupResult.Success -> {
                revokeTotalsAuthorization()
                currentTotalsAuthorization = result.grant
                lastKnownSessionEpoch = AccountSessionManager.currentSessionEpoch()
                _uiState.update {
                    it.copy(
                        isPinConfigured = true,
                        isTotalsUnlocked = true,
                        pinError = null,
                        pinLockoutRemainingSeconds = 0L,
                        message = "تم حفظ رمز الخصوصية بنجاح."
                    )
                }
                true
            }
            is PinAuthorizeSetupResult.ValidationError -> {
                _uiState.update { it.copy(isTotalsUnlocked = false, pinError = result.messageAr) }
                false
            }
            is PinAuthorizeSetupResult.SecurityStorageError -> {
                _uiState.update { it.copy(isTotalsUnlocked = false, pinError = result.messageAr) }
                false
            }
        }
    }

    fun unlockTotalsWithPin(pin: String): Boolean {
        val manager = pinManager ?: run {
            revokeTotalsAuthorization()
            _uiState.update {
                it.copy(
                    isTotalsUnlocked = false,
                    pinError = "تعذر التحقق من وحدة الأمان المحلية. تظل الإجماليات مخفية لحمايتك."
                )
            }
            return false
        }
        return when (
            val result = manager.verifyPinAndAuthorize(
                pin,
                FinancialAuthorizationScope.FINANCIAL_TOTALS
            )
        ) {
            is PinAuthorizeVerifyResult.Success -> {
                revokeTotalsAuthorization()
                currentTotalsAuthorization = result.grant
                lastKnownSessionEpoch = AccountSessionManager.currentSessionEpoch()
                _uiState.update {
                    it.copy(
                        isPinConfigured = true,
                        isTotalsUnlocked = true,
                        pinError = null,
                        pinLockoutRemainingSeconds = 0L
                    )
                }
                true
            }
            is PinAuthorizeVerifyResult.NotConfigured -> {
                revokeTotalsAuthorization()
                _uiState.update {
                    it.copy(
                        isPinConfigured = false,
                        isTotalsUnlocked = false,
                        pinError = "يرجى تعيين رمز PIN مكون من 6 أرقام أولًا."
                    )
                }
                false
            }
            is PinAuthorizeVerifyResult.WrongPin -> {
                revokeTotalsAuthorization()
                _uiState.update {
                    it.copy(
                        isTotalsUnlocked = false,
                        pinLockoutRemainingSeconds = 0L,
                        pinError = "رمز PIN غير صحيح. المحاولات المتبقية قبل الحظر المؤقت: ${result.remainingAttemptsBeforeLockout}"
                    )
                }
                false
            }
            is PinAuthorizeVerifyResult.LockedOut -> {
                revokeTotalsAuthorization()
                _uiState.update {
                    it.copy(
                        isTotalsUnlocked = false,
                        pinLockoutRemainingSeconds = result.remainingSeconds,
                        pinError = "تم قفل المحاولات مؤقتًا. أعد المحاولة بعد ${result.remainingSeconds} ثانية."
                    )
                }
                false
            }
            is PinAuthorizeVerifyResult.SecurityStorageError -> {
                revokeTotalsAuthorization()
                _uiState.update { it.copy(isTotalsUnlocked = false, pinError = result.messageAr) }
                false
            }
        }
    }

    fun verifyCurrentPinForChange(currentPin: String): Boolean {
        val manager = pinManager ?: run {
            _uiState.update { it.copy(pinError = "تعذر الوصول لوحدة الحماية المحلية.") }
            return false
        }
        return when (val result = manager.verifyPin(currentPin)) {
            is PinVerifyResult.Success -> {
                _uiState.update {
                    it.copy(pinError = null, pinLockoutRemainingSeconds = 0L)
                }
                true
            }
            is PinVerifyResult.NotConfigured -> {
                revokeTotalsAuthorization()
                _uiState.update {
                    it.copy(isPinConfigured = false, isTotalsUnlocked = false, pinError = "لم يتم تعيين رمز الخصوصية بعد.")
                }
                false
            }
            is PinVerifyResult.WrongPin -> {
                _uiState.update {
                    it.copy(
                        pinLockoutRemainingSeconds = 0L,
                        pinError = "الرمز الحالي غير صحيح. المحاولات المتبقية: ${result.remainingAttemptsBeforeLockout}"
                    )
                }
                false
            }
            is PinVerifyResult.LockedOut -> {
                revokeTotalsAuthorization()
                _uiState.update {
                    it.copy(
                        isTotalsUnlocked = false,
                        pinLockoutRemainingSeconds = result.remainingSeconds,
                        pinError = "تم قفل المحاولات مؤقتًا. أعد المحاولة بعد ${result.remainingSeconds} ثانية."
                    )
                }
                false
            }
            is PinVerifyResult.SecurityStorageError -> {
                _uiState.update { it.copy(pinError = result.messageAr) }
                false
            }
        }
    }

    fun changeTotalsPin(currentPin: String, newPin: String, confirmNewPin: String): Boolean {
        val manager = pinManager ?: run {
            _uiState.update { it.copy(pinError = "تعذر الوصول لوحدة الحماية المحلية.") }
            return false
        }
        val wasUnlocked = _uiState.value.isTotalsUnlocked
        return when (
            val result = manager.changePinAndAuthorize(
                currentPin,
                newPin,
                confirmNewPin,
                FinancialAuthorizationScope.FINANCIAL_TOTALS
            )
        ) {
            is PinAuthorizeChangeResult.Success -> {
                revokeTotalsAuthorization()
                if (wasUnlocked) {
                    currentTotalsAuthorization = result.grant
                    lastKnownSessionEpoch = AccountSessionManager.currentSessionEpoch()
                } else {
                    manager.revokeAuthorization(result.grant)
                }
                _uiState.update {
                    it.copy(
                        isPinConfigured = true,
                        isTotalsUnlocked = wasUnlocked,
                        pinError = null,
                        pinLockoutRemainingSeconds = 0L,
                        message = "تم تغيير رمز PIN للإجماليات بنجاح."
                    )
                }
                true
            }
            is PinAuthorizeChangeResult.NotConfigured -> {
                revokeTotalsAuthorization()
                _uiState.update {
                    it.copy(isPinConfigured = false, isTotalsUnlocked = false, pinError = "لم يتم تعيين رمز PIN بعد.")
                }
                false
            }
            is PinAuthorizeChangeResult.CurrentPinWrong -> {
                _uiState.update {
                    it.copy(
                        pinError = "الرمز الحالي غير صحيح. المحاولات المتبقية: ${result.remainingAttemptsBeforeLockout}"
                    )
                }
                false
            }
            is PinAuthorizeChangeResult.LockedOut -> {
                revokeTotalsAuthorization()
                _uiState.update {
                    it.copy(
                        isTotalsUnlocked = false,
                        pinLockoutRemainingSeconds = result.remainingSeconds,
                        pinError = "تم قفل المحاولات مؤقتًا. أعد المحاولة بعد ${result.remainingSeconds} ثانية."
                    )
                }
                false
            }
            is PinAuthorizeChangeResult.NewPinInvalid -> {
                _uiState.update { it.copy(pinError = result.messageAr) }
                false
            }
            is PinAuthorizeChangeResult.SecurityStorageError -> {
                _uiState.update { it.copy(pinError = result.messageAr) }
                false
            }
        }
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
        if (row.remainingAmount <= 0.0001) {
            _uiState.update { it.copy(message = null, error = "الطالب ${row.student.fullName} مسدد بالكامل بالفعل.") }
            return
        }
        val finalAmount = amount ?: row.remainingAmount
        if (!finalAmount.isFinite() || finalAmount <= 0.0) {
            _uiState.update { it.copy(message = null, error = "يجب إدخال مبلغ أكبر من صفر.") }
            return
        }
        if (finalAmount > row.remainingAmount + 0.0001) {
            _uiState.update {
                it.copy(
                    message = null,
                    error = "المبلغ المدخل (${money(finalAmount)} ج.م) أكبر من المتبقي (${money(row.remainingAmount)} ج.م)."
                )
            }
            return
        }
        _uiState.update { it.copy(isProcessing = true, message = null, error = null) }
        viewModelScope.launch {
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
                        { "تم تسجيل دفعة ${money(finalAmount)} ج.م للطالب ${row.student.fullName}." },
                        { null }
                    ),
                    error = result.exceptionOrNull()?.localizedMessage
                )
            }
        }
    }

    fun selectSubscriptionStage(stage: String?) {
        isSubscriptionFeeDirty = false
        _uiState.update { state ->
            val stageGrades = filterGradesByStage(state.grades, stage).ifEmpty { state.grades }
            val nextGradeId = state.selectedSubscriptionGradeId?.takeIf { gId -> stageGrades.any { it.id == gId } }
                ?: stageGrades.firstOrNull()?.id
            val initialFee = formatFeeInput(nextGradeId?.let { gId -> state.gradeFees[gId]?.monthlyFee })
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
        isSubscriptionFeeDirty = false
        _uiState.update { state ->
            val initialFee = formatFeeInput(gradeId?.let { gId -> state.gradeFees[gId]?.monthlyFee })
            state.copy(
                selectedSubscriptionGradeId = gradeId,
                subscriptionFeeInput = initialFee,
                gradeFeesMessage = null,
                gradeFeesError = null
            )
        }
    }

    fun updateSubscriptionFeeInput(input: String) {
        isSubscriptionFeeDirty = true
        _uiState.update { it.copy(subscriptionFeeInput = input, gradeFeesMessage = null, gradeFeesError = null) }
    }

    fun refreshGradeMonthlyFees() {
        viewModelScope.launch {
            _uiState.update { it.copy(gradeFeesError = null) }
            gradeRepository.refreshGrades()
            paymentRepository.fetchGradeMonthlyFeesResult()
        }
    }

    fun applyGradeFeeForGradeAndPeriod(gradeId: String, fee: Double) {
        val state = _uiState.value
        if (state.isApplyingGradeFee || state.savingGradeFeeId != null) return
        if (!fee.isFinite() || fee < 0.0) {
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

        _uiState.update {
            it.copy(
                savingGradeFeeId = gradeId,
                isApplyingGradeFee = true,
                gradeFeesMessage = null,
                gradeFeesError = null
            )
        }
        viewModelScope.launch {
            val result = paymentRepository.applyGradeMonthlyFeeToPeriod(gradeId, period.year, period.monthValue, fee)
            result.onSuccess { res ->
                _isPeriodCloudConfirmed.value = res.isSyncedFromCloud
                isSubscriptionFeeDirty = false
                val gradeName = _uiState.value.grades.firstOrNull { it.id == gradeId }?.name ?: "الصف"
                val msg = if (res.isSyncedFromCloud) {
                    "تم حفظ وتطبيق اشتراك $gradeName لشهر ${period.monthValue}/${period.year}. (جديد: ${res.createdCount}، محدث: ${res.updatedCount})"
                } else {
                    "تم حفظ وتطبيق اشتراك $gradeName محليًا لشهر ${period.monthValue}/${period.year} (بانتظار المزامنة مع السيرفر)."
                }
                _uiState.update {
                    it.copy(
                        savingGradeFeeId = null,
                        isApplyingGradeFee = false,
                        gradeFeesMessage = msg,
                        gradeFeesError = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        savingGradeFeeId = null,
                        isApplyingGradeFee = false,
                        gradeFeesError = err.localizedMessage ?: "تعذر حفظ وتطبيق اشتراك الصف."
                    )
                }
            }
        }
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
        applyGradeFeeForGradeAndPeriod(gradeId, fee)
    }

    fun collectGroup(groupId: String?) {
        if (_uiState.value.processingGroupId != null) return
        if (!_uiState.value.isTotalsUnlocked || !hasValidTotalsAuthorization()) {
            _uiState.update {
                it.copy(
                    isTotalsUnlocked = false,
                    message = null,
                    error = "يرجى التحقق من رمز الخصوصية أولًا قبل تأكيد تحصيل المجموعة."
                )
            }
            return
        }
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
            _uiState.update {
                it.copy(
                    processingGroupId = null,
                    message = "تم تحصيل ${money(totalCollected)} ج.م من $successCount طالب. تم استثناء $skippedPaid مسدد بالكامل.",
                    error = if (failedCount > 0) "تعذر تسجيل دفعات $failedCount طالب؛ راجع حالتهم وحاول مرة أخرى." else null
                )
            }
        }
    }

    override fun onCleared() {
        revokeTotalsAuthorization()
        super.onCleared()
    }

    private fun formatFeeInput(fee: Double?): String = fee?.let { formatMoneyPlain(it) } ?: ""

    private fun money(value: Double): String = "%.2f".format(java.util.Locale.US, value)
}
