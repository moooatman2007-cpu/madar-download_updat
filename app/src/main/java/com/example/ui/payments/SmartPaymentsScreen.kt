package com.example.ui.payments

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.Group
import com.example.core.model.Grade
import com.example.core.model.SmartPaymentCollectionRow
import com.example.core.model.PaymentReceipt
import com.example.core.model.Student
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.repository.GroupRepository
import com.example.data.repository.GradeRepository
import com.example.data.repository.PaymentRepository
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.SmartPaymentsRepositoryAdapter
import com.example.data.repository.StudentRepository
import com.example.data.security.FinancialAuthorizationGrant
import com.example.data.security.FinancialAuthorizationScope
import com.example.data.security.FinancialPrivacyPinManager
import com.example.data.security.PinAuthorizeChangeResult
import com.example.data.security.PinAuthorizeSetupResult
import com.example.data.security.PinAuthorizeVerifyResult
import com.example.data.security.SupabaseTeacherReauthenticator
import com.example.data.security.TeacherReauthenticator
import com.example.util.PaymentReceiptPdfGenerator
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Calendar
import java.util.Locale

data class SmartPaymentsUiState(
    val students: List<Student> = emptyList(),
    val grades: List<Grade> = emptyList(),
    val groups: List<Group> = emptyList(),
    val rows: List<SmartPaymentCollectionRow> = emptyList(),
    val selectedGradeId: String? = null,
    val selectedGroupId: String? = null,
    val year: Int = Calendar.getInstance().get(Calendar.YEAR),
    val month: Int = Calendar.getInstance().get(Calendar.MONTH) + 1,
    val searchQuery: String = "",
    val overdueOnly: Boolean = false,
    val selectedStudentIds: Set<String> = emptySet(),
    val receipts: List<PaymentReceipt> = emptyList(),
    val receiptsStudentName: String = "",
    val showReceipts: Boolean = false,
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val message: String? = null
)

class SmartPaymentsViewModel(
    private val studentRepository: StudentRepository = RepositoryProvider.studentRepository,
    private val gradeRepository: GradeRepository = RepositoryProvider.gradeRepository,
    private val groupRepository: GroupRepository = RepositoryProvider.groupRepository,
    private val paymentRepository: PaymentRepository = RepositoryProvider.paymentRepository
) : ViewModel() {
    private val paymentAdapter = SmartPaymentsRepositoryAdapter(paymentRepository)
    private val mutableState = MutableStateFlow(SmartPaymentsUiState())
    val state: StateFlow<SmartPaymentsUiState> = mutableState.asStateFlow()
    private var refreshJob: Job? = null
    private var loaded = false

    fun load() {
        if (loaded) {
            refreshRows()
            return
        }
        loaded = true
        viewModelScope.launch {
            studentRepository.getStudents().collectLatest { students ->
                mutableState.value = mutableState.value.copy(students = students)
                refreshRows()
            }
        }
        viewModelScope.launch {
            gradeRepository.getGrades().collectLatest { grades ->
                mutableState.value = mutableState.value.copy(grades = grades)
            }
        }
        viewModelScope.launch {
            val teacherId = AccountSessionManager.getActiveTeacherId()
            if (!teacherId.isNullOrBlank()) {
                groupRepository.observeGroups(teacherId).collectLatest { groups ->
                    mutableState.value = mutableState.value.copy(groups = groups)
                }
            }
        }
    }

    fun refreshRows() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val snapshot = mutableState.value
            mutableState.value = snapshot.copy(isLoading = true)
            val rows = runCatching {
                paymentAdapter.getCollectionDetails(snapshot.students, snapshot.grades, snapshot.groups, snapshot.year, snapshot.month)
            }.getOrElse { emptyList() }
            mutableState.value = mutableState.value.copy(
                rows = rows,
                isLoading = false,
                selectedStudentIds = emptySet()
            )
        }
    }

    fun shiftMonth(delta: Int) {
        val calendar = Calendar.getInstance().apply {
            set(Calendar.YEAR, mutableState.value.year)
            set(Calendar.MONTH, mutableState.value.month - 1)
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, delta)
        }
        mutableState.value = mutableState.value.copy(
            year = calendar.get(Calendar.YEAR),
            month = calendar.get(Calendar.MONTH) + 1,
            selectedStudentIds = emptySet()
        )
        refreshRows()
    }

    fun selectGrade(id: String?) {
        mutableState.value = mutableState.value.copy(selectedGradeId = id, selectedGroupId = null)
    }

    fun selectGroup(id: String?) {
        val group = mutableState.value.groups.firstOrNull { it.id == id }
        mutableState.value = mutableState.value.copy(
            selectedGroupId = id,
            selectedGradeId = group?.gradeId ?: mutableState.value.selectedGradeId,
            selectedStudentIds = emptySet()
        )
    }

    fun setSearch(value: String) {
        mutableState.value = mutableState.value.copy(searchQuery = value)
    }

    fun setOverdueOnly(value: Boolean) {
        mutableState.value = mutableState.value.copy(overdueOnly = value)
    }

    fun toggleStudentSelection(studentId: String) {
        val current = mutableState.value.selectedStudentIds
        mutableState.value = mutableState.value.copy(
            selectedStudentIds = if (studentId in current) current - studentId else current + studentId
        )
    }

    fun selectAll(rows: List<SmartPaymentCollectionRow>) {
        mutableState.value = mutableState.value.copy(
            selectedStudentIds = rows.filter { it.remainingAmount > 0.0 }.map { it.studentId }.toSet()
        )
    }

    fun clearSelection() {
        mutableState.value = mutableState.value.copy(selectedStudentIds = emptySet())
    }

    fun recordPayment(
        row: SmartPaymentCollectionRow,
        dueAmount: Double,
        amount: Double,
        method: String,
        note: String?
    ) {
        if (mutableState.value.isSaving) return
        if (!dueAmount.isFinite() || dueAmount <= 0.0 || !amount.isFinite() || amount <= 0.0) {
            mutableState.value = mutableState.value.copy(message = "أدخل قيمة اشتراك ومبلغ تحصيل صحيحين أكبر من صفر.")
            return
        }
        if (row.hasDue && kotlin.math.abs(dueAmount - row.dueAmount) > 0.001) {
            mutableState.value = mutableState.value.copy(message = "لا يمكن تغيير المستحق من نافذة التحصيل بعد إعداده.")
            return
        }

        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(isSaving = true, message = null)
            val result = runCatching {
                var targetRow = row
                if (!row.hasDue) {
                    val duePayment = paymentRepository.setPaymentStatus(
                        studentId = row.studentId,
                        year = row.year,
                        month = row.month,
                        isPaid = false,
                        amount = dueAmount
                    ).getOrThrow()
                    targetRow = paymentAdapter.getCollectionDetails(
                        mutableState.value.students,
                        mutableState.value.grades,
                        mutableState.value.groups,
                        row.year,
                        row.month
                    ).firstOrNull { it.studentId == row.studentId }
                        ?: row.copy(
                            monthlyPaymentId = duePayment.paymentId,
                            dueAmount = dueAmount,
                            paidAmount = duePayment.paidAmount,
                            remainingAmount = (dueAmount - duePayment.paidAmount).coerceAtLeast(0.0),
                            paymentStatus = if (duePayment.paidAmount > 0.0) "PARTIAL" else "UNPAID"
                        )
                }
                paymentAdapter.recordPayment(targetRow, amount, method, note).getOrThrow()
            }
            mutableState.value = mutableState.value.copy(
                isSaving = false,
                message = result.fold(
                    { "تم حفظ الدفعة وإصدار الإيصال. ستتم المزامنة تلقائيًا عند توفر الإنترنت." },
                    { it.localizedMessage ?: "تعذر تسجيل الدفعة." }
                )
            )
            if (result.isSuccess) refreshRows()
        }
    }

    fun recordSelected(rows: List<SmartPaymentCollectionRow>, paymentMethod: String) {
        if (mutableState.value.isSaving) return
        val selected = mutableState.value.selectedStudentIds
        val chosen = rows.filter { it.studentId in selected && it.remainingAmount > 0.0 }
        if (chosen.isEmpty()) {
            mutableState.value = mutableState.value.copy(message = "حدد طالبًا واحدًا على الأقل لديه متبقٍ.")
            return
        }
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(isSaving = true, message = null)
            val result = paymentAdapter.recordGroupPayments(chosen, paymentMethod)
            mutableState.value = mutableState.value.copy(
                isSaving = false,
                message = "تم تسجيل التحصيل لـ ${result.successCount} طالب، وتعذر لـ ${result.failedCount}. كل دفعة تُحفظ منفردة وتتم مزامنتها تلقائيًا عند توفر الإنترنت.",
                selectedStudentIds = emptySet()
            )
            if (result.successCount > 0) refreshRows()
        }
    }

    fun setGroupDues(dueAmount: Double) {
        val snapshot = mutableState.value
        val groupId = snapshot.selectedGroupId
        if (groupId.isNullOrBlank()) {
            mutableState.value = snapshot.copy(message = "اختر مجموعة أولًا لإعداد مستحقاتها.")
            return
        }
        val group = snapshot.groups.firstOrNull { it.id == groupId }
        val students = snapshot.students.filter {
            it.deletedAt == null &&
                it.groupId == groupId &&
                (snapshot.selectedGradeId == null || it.gradeId == snapshot.selectedGradeId)
        }
        if (students.isEmpty()) {
            mutableState.value = snapshot.copy(message = "لا يوجد طلاب نشطون في المجموعة المحددة.")
            return
        }
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(isSaving = true, message = null)
            val gradeName = snapshot.grades.firstOrNull { it.id == group?.gradeId }?.name.orEmpty()
            val result = paymentAdapter.setGroupDues(students, snapshot.year, snapshot.month, dueAmount)
            mutableState.value = mutableState.value.copy(
                isSaving = false,
                message = "تم إعداد المستحقات لـ ${result.successCount} طالب، وتعذر لـ ${result.failedCount}. ستتم مزامنة العمليات المحفوظة محليًا عند توفر الإنترنت."
            )
            if (result.successCount > 0) refreshRows()
        }
    }

    fun loadReceipts(row: SmartPaymentCollectionRow) {
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(
                isLoading = true,
                receiptsStudentName = row.fullName,
                showReceipts = true
            )
            val result = runCatching { paymentAdapter.getReceipts(row) }
            mutableState.value = mutableState.value.copy(
                receipts = result.getOrDefault(emptyList()),
                isLoading = false,
                message = result.exceptionOrNull()?.localizedMessage
                    ?: mutableState.value.message
            )
        }
    }

    fun closeReceipts() {
        mutableState.value = mutableState.value.copy(showReceipts = false, receipts = emptyList())
    }

    fun clearMessage() {
        mutableState.value = mutableState.value.copy(message = null)
    }
}

private enum class SmartPinRequestTarget {
    COLLECTIONS_ENTRY,
    TOTAL_COLLECTIONS,
    CHANGE_PIN
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SmartPaymentsScreen(
    onNavigateBack: () -> Unit,
    viewModel: SmartPaymentsViewModel = viewModel(),
    pinManager: FinancialPrivacyPinManager? = null,
    reauthenticator: TeacherReauthenticator? = null
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var paymentTarget by remember { mutableStateOf<SmartPaymentCollectionRow?>(null) }
    var duesDialog by remember { mutableStateOf(false) }
    var batchConfirm by remember { mutableStateOf(false) }
    var batchPaymentMethod by remember { mutableStateOf("cash") }
    var saveReceipt by remember { mutableStateOf<PaymentReceipt?>(null) }

    // Unified 6-digit Keystore-backed PIN manager protecting two independent lock areas:
    // 1) Area 1: Full collections list (collectionsUnlocked)
    // 2) Area 2: Total collections summary amounts (totalsUnlocked)
    val resolvedPinManager = remember(pinManager, context) {
        pinManager
            ?: RepositoryProvider.financialPrivacyPinManager
            ?: FinancialPrivacyPinManager(context.applicationContext)
    }
    val resolvedReauthenticator = remember(reauthenticator) {
        reauthenticator ?: SupabaseTeacherReauthenticator()
    }

    val observedSessionEpoch by AccountSessionManager.sessionEpochFlow.collectAsState()
    var trackedTeacherId by remember { mutableStateOf(AccountSessionManager.getActiveTeacherId()) }
    var trackedSessionEpoch by remember { mutableLongStateOf(observedSessionEpoch) }
    var pinConfigured by remember(resolvedPinManager, trackedTeacherId) {
        mutableStateOf(runCatching { resolvedPinManager.isPinConfigured() }.getOrDefault(false))
    }
    var collectionsGrant by remember { mutableStateOf<FinancialAuthorizationGrant?>(null) }
    var totalsGrant by remember { mutableStateOf<FinancialAuthorizationGrant?>(null) }
    var collectionsUnlocked by remember { mutableStateOf(false) }
    var totalsUnlocked by remember { mutableStateOf(false) }
    var activePinTarget by remember { mutableStateOf<SmartPinRequestTarget?>(null) }
    var pinError by remember { mutableStateOf<String?>(null) }
    var lockoutRemainingSeconds by remember(resolvedPinManager, trackedTeacherId) {
        mutableLongStateOf(runCatching { resolvedPinManager.getLockoutStatus().remainingSeconds }.getOrDefault(0L))
    }
    val lifecycleOwner = LocalLifecycleOwner.current

    fun revokeGrantsAndRelockUi() {
        resolvedPinManager.revokeAuthorization(collectionsGrant)
        resolvedPinManager.revokeAuthorization(totalsGrant)
        collectionsGrant = null
        totalsGrant = null
        collectionsUnlocked = false
        totalsUnlocked = false
        activePinTarget = null
        pinError = null
        paymentTarget = null
        duesDialog = false
        batchConfirm = false
        saveReceipt = null
        viewModel.closeReceipts()
    }

    fun refreshPinLockout() {
        val currentTeacherId = AccountSessionManager.getActiveTeacherId()
        val currentEpoch = AccountSessionManager.currentSessionEpoch()
        if (currentTeacherId != trackedTeacherId || currentEpoch != trackedSessionEpoch) {
            trackedTeacherId = currentTeacherId
            trackedSessionEpoch = currentEpoch
            revokeGrantsAndRelockUi()
        } else {
            if (collectionsUnlocked && !resolvedPinManager.validateAuthorization(collectionsGrant, FinancialAuthorizationScope.COLLECTIONS_LIST)) {
                collectionsGrant = null
                collectionsUnlocked = false
            }
            if (totalsUnlocked && !resolvedPinManager.validateAuthorization(totalsGrant, FinancialAuthorizationScope.FINANCIAL_TOTALS)) {
                totalsGrant = null
                totalsUnlocked = false
            }
        }
        pinConfigured = runCatching { resolvedPinManager.isPinConfigured() }.getOrDefault(false)
        lockoutRemainingSeconds = runCatching {
            resolvedPinManager.getLockoutStatus().remainingSeconds
        }.getOrDefault(0L)
    }

    fun lockAllFinancialAreas() {
        revokeGrantsAndRelockUi()
        refreshPinLockout()
    }

    fun verifyFinancialPinForTarget(
        candidate: String,
        target: SmartPinRequestTarget,
        applyUnlock: Boolean
    ): Boolean {
        val requiredScope = when (target) {
            SmartPinRequestTarget.COLLECTIONS_ENTRY -> FinancialAuthorizationScope.COLLECTIONS_LIST
            SmartPinRequestTarget.TOTAL_COLLECTIONS -> FinancialAuthorizationScope.FINANCIAL_TOTALS
            SmartPinRequestTarget.CHANGE_PIN -> FinancialAuthorizationScope.COLLECTIONS_LIST
        }
        return when (val result = resolvedPinManager.verifyPinAndAuthorize(candidate, requiredScope)) {
            is PinAuthorizeVerifyResult.Success -> {
                pinConfigured = true
                pinError = null
                lockoutRemainingSeconds = 0L
                if (applyUnlock) {
                    when (target) {
                        // Unlocking Area 1 (collections list) MUST NOT unlock Area 2 (total collections).
                        SmartPinRequestTarget.COLLECTIONS_ENTRY -> {
                            collectionsGrant = result.grant
                            collectionsUnlocked = true
                            resolvedPinManager.revokeAuthorization(totalsGrant)
                            totalsGrant = null
                            totalsUnlocked = false
                        }
                        // Unlocking Area 2 reveals total collections only.
                        SmartPinRequestTarget.TOTAL_COLLECTIONS -> {
                            totalsGrant = result.grant
                            totalsUnlocked = true
                        }
                        SmartPinRequestTarget.CHANGE_PIN -> {
                            resolvedPinManager.revokeAuthorization(result.grant)
                        }
                    }
                    activePinTarget = null
                } else {
                    resolvedPinManager.revokeAuthorization(result.grant)
                }
                true
            }
            PinAuthorizeVerifyResult.NotConfigured -> {
                pinConfigured = false
                revokeGrantsAndRelockUi()
                pinError = "لم يتم تعيين رمز الخصوصية. أنشئ رمزًا جديدًا من 6 أرقام."
                lockoutRemainingSeconds = 0L
                false
            }
            is PinAuthorizeVerifyResult.WrongPin -> {
                pinError = "رمز الخصوصية غير صحيح. المحاولات المتبقية: ${result.remainingAttemptsBeforeLockout}"
                lockoutRemainingSeconds = 0L
                false
            }
            is PinAuthorizeVerifyResult.LockedOut -> {
                pinError = "تم قفل المحاولات مؤقتًا. أعد المحاولة بعد ${result.remainingSeconds} ثانية."
                lockoutRemainingSeconds = result.remainingSeconds
                false
            }
            is PinAuthorizeVerifyResult.SecurityStorageError -> {
                pinError = result.messageAr
                if (target == SmartPinRequestTarget.COLLECTIONS_ENTRY) {
                    resolvedPinManager.revokeAuthorization(collectionsGrant)
                    collectionsGrant = null
                    collectionsUnlocked = false
                }
                resolvedPinManager.revokeAuthorization(totalsGrant)
                totalsGrant = null
                totalsUnlocked = false
                false
            }
        }
    }

    fun createFinancialPinForTarget(
        pin: String,
        confirmPin: String,
        target: SmartPinRequestTarget
    ): Boolean {
        val requiredScope = when (target) {
            SmartPinRequestTarget.COLLECTIONS_ENTRY -> FinancialAuthorizationScope.COLLECTIONS_LIST
            SmartPinRequestTarget.TOTAL_COLLECTIONS -> FinancialAuthorizationScope.FINANCIAL_TOTALS
            SmartPinRequestTarget.CHANGE_PIN -> FinancialAuthorizationScope.COLLECTIONS_LIST
        }
        return when (val result = resolvedPinManager.createPinAndAuthorize(pin, confirmPin, requiredScope)) {
            is PinAuthorizeSetupResult.Success -> {
                pinConfigured = true
                pinError = null
                lockoutRemainingSeconds = 0L
                when (target) {
                    // Creating PIN on screen entry opens Area 1 only; Area 2 remains locked until explicitly unlocked.
                    SmartPinRequestTarget.COLLECTIONS_ENTRY -> {
                        collectionsGrant = result.grant
                        collectionsUnlocked = true
                        resolvedPinManager.revokeAuthorization(totalsGrant)
                        totalsGrant = null
                        totalsUnlocked = false
                    }
                    SmartPinRequestTarget.TOTAL_COLLECTIONS -> {
                        totalsGrant = result.grant
                        totalsUnlocked = true
                    }
                    SmartPinRequestTarget.CHANGE_PIN -> {
                        resolvedPinManager.revokeAuthorization(result.grant)
                    }
                }
                activePinTarget = null
                scope.launch {
                    snackbar.showSnackbar("تم حفظ رمز الخصوصية بنجاح.")
                }
                true
            }
            is PinAuthorizeSetupResult.ValidationError -> {
                pinError = result.messageAr
                false
            }
            is PinAuthorizeSetupResult.SecurityStorageError -> {
                pinError = result.messageAr
                revokeGrantsAndRelockUi()
                false
            }
        }
    }

    fun changeFinancialPin(current: String, next: String, confirm: String): Boolean {
        val targetScope = if (collectionsUnlocked) {
            FinancialAuthorizationScope.COLLECTIONS_LIST
        } else {
            FinancialAuthorizationScope.FINANCIAL_TOTALS
        }
        return when (val result = resolvedPinManager.changePinAndAuthorize(current, next, confirm, targetScope)) {
            is PinAuthorizeChangeResult.Success -> {
                pinConfigured = true
                pinError = null
                lockoutRemainingSeconds = 0L
                if (collectionsUnlocked) {
                    collectionsGrant = result.grant
                } else {
                    resolvedPinManager.revokeAuthorization(result.grant)
                }
                totalsGrant = null
                totalsUnlocked = false
                activePinTarget = null
                scope.launch {
                    snackbar.showSnackbar("تم تغيير رمز الخصوصية بنجاح وتحديثه لجميع الأقسام المحمية.")
                }
                true
            }
            PinAuthorizeChangeResult.NotConfigured -> {
                pinConfigured = false
                revokeGrantsAndRelockUi()
                pinError = "لم يتم تعيين رمز الخصوصية بعد."
                false
            }
            is PinAuthorizeChangeResult.CurrentPinWrong -> {
                pinError = "الرمز الحالي غير صحيح. المحاولات المتبقية: ${result.remainingAttemptsBeforeLockout}"
                false
            }
            is PinAuthorizeChangeResult.LockedOut -> {
                lockoutRemainingSeconds = result.remainingSeconds
                pinError = "تم قفل المحاولات مؤقتًا. أعد المحاولة بعد ${result.remainingSeconds} ثانية."
                false
            }
            is PinAuthorizeChangeResult.NewPinInvalid -> {
                pinError = result.messageAr
                false
            }
            is PinAuthorizeChangeResult.SecurityStorageError -> {
                pinError = result.messageAr
                false
            }
        }
    }

    fun resetPinAfterVerifiedReauth() {
        resolvedPinManager.resetPinAfterVerifiedReauth()
        pinConfigured = false
        revokeGrantsAndRelockUi()
        lockoutRemainingSeconds = 0L
        activePinTarget = SmartPinRequestTarget.COLLECTIONS_ENTRY
        scope.launch {
            snackbar.showSnackbar("تم التحقق من الحساب. أنشئ رمز خصوصية جديدًا الآن.")
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> refreshPinLockout()
                Lifecycle.Event.ON_STOP -> {
                    // Lock both Area 1 (collections list) and Area 2 (total collections) on backgrounding.
                    lockAllFinancialAreas()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            revokeGrantsAndRelockUi()
        }
    }

    val createDocument = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val receipt = saveReceipt
        saveReceipt = null
        val authorized = collectionsUnlocked &&
            resolvedPinManager.validateAuthorization(collectionsGrant, FinancialAuthorizationScope.COLLECTIONS_LIST)
        if (uri != null && receipt != null && authorized) {
            runCatching {
                context.contentResolver.openOutputStream(uri, "w")?.use {
                    PaymentReceiptPdfGenerator.writeTo(it, receipt)
                } ?: throw IllegalStateException("تعذر فتح ملف الحفظ.")
            }.onSuccess {
                scope.launch { snackbar.showSnackbar("تم حفظ الإيصال بصيغة PDF.") }
            }.onFailure {
                scope.launch { snackbar.showSnackbar(it.localizedMessage ?: "تعذر حفظ الإيصال.") }
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshPinLockout()
        viewModel.load()
    }
    LaunchedEffect(observedSessionEpoch) {
        refreshPinLockout()
    }
    LaunchedEffect(state.groups, state.students) {
        refreshPinLockout()
    }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    val effectiveCollectionsAuthorized = collectionsUnlocked &&
        resolvedPinManager.validateAuthorization(collectionsGrant, FinancialAuthorizationScope.COLLECTIONS_LIST)

    val effectivePinTarget = activePinTarget ?: if (!effectiveCollectionsAuthorized) {
        SmartPinRequestTarget.COLLECTIONS_ENTRY
    } else {
        null
    }
    val visiblePinMode = when (effectivePinTarget) {
        null -> null
        SmartPinRequestTarget.CHANGE_PIN -> if (pinConfigured) PinScreenMode.CHANGE else PinScreenMode.CREATE
        SmartPinRequestTarget.COLLECTIONS_ENTRY,
        SmartPinRequestTarget.TOTAL_COLLECTIONS -> if (pinConfigured) PinScreenMode.UNLOCK else PinScreenMode.CREATE
    }
    if (visiblePinMode != null && effectivePinTarget != null) {
        val contextLabel = when (effectivePinTarget) {
            SmartPinRequestTarget.COLLECTIONS_ENTRY -> "قائمة التحصيلات"
            SmartPinRequestTarget.TOTAL_COLLECTIONS -> "المجموع الكلي للتحصيلات"
            SmartPinRequestTarget.CHANGE_PIN -> null
        }
        FinancialPrivacyPinScreen(
            mode = visiblePinMode,
            pinError = pinError,
            lockoutRemainingSeconds = lockoutRemainingSeconds,
            onRefreshLockout = ::refreshPinLockout,
            onClearError = { pinError = null },
            onDismiss = {
                pinError = null
                when (effectivePinTarget) {
                    SmartPinRequestTarget.COLLECTIONS_ENTRY -> {
                        if (collectionsUnlocked) {
                            activePinTarget = null
                        } else {
                            onNavigateBack()
                        }
                    }
                    SmartPinRequestTarget.TOTAL_COLLECTIONS,
                    SmartPinRequestTarget.CHANGE_PIN -> {
                        activePinTarget = null
                    }
                }
            },
            onCreatePin = { pin, confirmPin ->
                createFinancialPinForTarget(pin, confirmPin, effectivePinTarget)
            },
            onUnlock = { candidate ->
                verifyFinancialPinForTarget(candidate, effectivePinTarget, applyUnlock = true)
            },
            onVerifyCurrentPin = { candidate ->
                verifyFinancialPinForTarget(candidate, effectivePinTarget, applyUnlock = false)
            },
            onChangePin = ::changeFinancialPin,
            contextLabel = contextLabel,
            reauthenticator = resolvedReauthenticator,
            onResetPinWithVerifiedReauth = ::resetPinAfterVerifiedReauth
        )
        return
    }

    val groupsById = state.groups.associateBy { it.id }
    val gradesById = state.grades.associateBy { it.id }
    val rowByStudent = state.rows.associateBy { it.studentId }
    val visibleRows = state.students
        .asSequence()
        .filter { it.deletedAt == null }
        .filter { it.fullName.contains(state.searchQuery, ignoreCase = true) || it.studentCode.contains(state.searchQuery, ignoreCase = true) }
        .map { student ->
            rowByStudent[student.studentId] ?: SmartPaymentCollectionRow(
                teacherId = student.teacherId.orEmpty(),
                studentId = student.studentId,
                fullName = student.fullName,
                studentCode = student.studentCode,
                gradeId = student.gradeId,
                gradeName = gradesById[student.gradeId]?.name.orEmpty(),
                groupId = student.groupId,
                groupName = student.groupId?.let { groupsById[it]?.name },
                year = state.year,
                month = state.month
            )
        }
        // Prefer the grade/group snapshot captured with the monthly obligation.
        // This keeps old collection statements visible after a student transfers groups.
        .filter { state.selectedGradeId == null || it.gradeId == state.selectedGradeId }
        .filter { state.selectedGroupId == null || it.groupId == state.selectedGroupId }
        .filter { !state.overdueOnly || it.isOverdue }
        .sortedBy { it.fullName }
        .toList()

    val effectiveTotalsAuthorized = effectiveCollectionsAuthorized &&
        totalsUnlocked &&
        resolvedPinManager.validateAuthorization(totalsGrant, FinancialAuthorizationScope.FINANCIAL_TOTALS)

    // Compute total collection figures ONLY after Area 2 PIN verification succeeds with valid grant.
    val totalDue = if (effectiveTotalsAuthorized) visibleRows.sumOf { it.dueAmount } else null
    val totalPaid = if (effectiveTotalsAuthorized) visibleRows.sumOf { it.paidAmount } else null
    val totalRemaining = if (effectiveTotalsAuthorized) visibleRows.sumOf { it.remainingAmount } else null
    val selectedCount = visibleRows.count { it.studentId in state.selectedStudentIds && it.remainingAmount > 0.0 }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        modifier = Modifier.testTag("smart_payments_screen"),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("إدارة التحصيل", fontWeight = FontWeight.Bold)
                        Text("متابعة الاشتراكات والإيصالات", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            refreshPinLockout()
                            pinError = null
                            activePinTarget = SmartPinRequestTarget.CHANGE_PIN
                        },
                        modifier = Modifier.testTag("smart_payments_change_pin_btn")
                    ) {
                        Text("تغيير PIN")
                    }
                    IconButton(
                        onClick = { lockAllFinancialAreas() },
                        modifier = Modifier.testTag("smart_payments_lock_all_btn")
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = "قفل المبالغ")
                    }
                    IconButton(onClick = { viewModel.refreshRows() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "تحديث")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PeriodSelector(
                year = state.year,
                month = state.month,
                onPrevious = { viewModel.shiftMonth(-1) },
                onNext = { viewModel.shiftMonth(1) }
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                SimpleDropdown(
                    modifier = Modifier.weight(1f),
                    label = "الصف",
                    selectedText = state.selectedGradeId?.let { gradesById[it]?.name } ?: "كل الصفوف",
                    options = listOf(null to "كل الصفوف") + state.grades.map { it.id to it.name },
                    onSelected = viewModel::selectGrade
                )
                SimpleDropdown(
                    modifier = Modifier.weight(1f),
                    label = "المجموعة",
                    selectedText = state.selectedGroupId?.let { groupsById[it]?.name } ?: "كل المجموعات",
                    options = listOf(null to "كل المجموعات") + state.groups
                        .filter { state.selectedGradeId == null || it.gradeId == state.selectedGradeId }
                        .map { it.id to it.name },
                    onSelected = viewModel::selectGroup
                )
            }

            // Area 2: Independent PIN-protected Total Collections summary
            TotalCollectionsPrivacySection(
                isUnlocked = effectiveTotalsAuthorized,
                totalDue = totalDue,
                totalPaid = totalPaid,
                totalRemaining = totalRemaining,
                onUnlockClick = {
                    refreshPinLockout()
                    pinError = null
                    activePinTarget = SmartPinRequestTarget.TOTAL_COLLECTIONS
                },
                onHideClick = {
                    resolvedPinManager.revokeAuthorization(totalsGrant)
                    totalsGrant = null
                    totalsUnlocked = false
                }
            )

            if (!state.selectedGroupId.isNullOrBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { duesDialog = true },
                        modifier = Modifier.weight(1f),
                        enabled = !state.isSaving
                    ) {
                        Text("إعداد اشتراك المجموعة")
                    }
                    Button(
                        onClick = { batchConfirm = true },
                        modifier = Modifier.weight(1f),
                        enabled = selectedCount > 0 && !state.isSaving
                    ) {
                        Icon(Icons.Default.AccountBalanceWallet, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("تحصيل المحددين ($selectedCount)")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { viewModel.selectAll(visibleRows) }) {
                        Icon(Icons.Default.SelectAll, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("تحديد كل من عليه متبقٍ")
                    }
                    TextButton(onClick = viewModel::clearSelection) { Text("إلغاء التحديد") }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::setSearch,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("ابحث باسم الطالب أو الكود") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) }
                )
                FilterChip(
                    selected = state.overdueOnly,
                    onClick = { viewModel.setOverdueOnly(!state.overdueOnly) },
                    label = { Text("المتأخرون") },
                    leadingIcon = { Icon(Icons.Default.WarningAmber, contentDescription = null, modifier = Modifier.size(17.dp)) }
                )
            }

            if (state.isLoading && visibleRows.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (visibleRows.isEmpty()) {
                EmptyPaymentsState(state.selectedGroupId != null)
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(visibleRows, key = { it.studentId }) { row ->
                        StudentPaymentCard(
                            row = row,
                            selected = row.studentId in state.selectedStudentIds,
                            onSelect = { viewModel.toggleStudentSelection(row.studentId) },
                            onCollect = { paymentTarget = row },
                            onReceipts = { viewModel.loadReceipts(row) }
                        )
                    }
                    item { Spacer(Modifier.height(12.dp)) }
                }
            }
        }
    }

    if (paymentTarget != null) {
        RecordPaymentDialog(
            row = paymentTarget!!,
            saving = state.isSaving,
            onDismiss = { paymentTarget = null },
            onConfirm = { dueAmount, amount, method, note ->
                viewModel.recordPayment(paymentTarget!!, dueAmount, amount, method, note)
                paymentTarget = null
            }
        )
    }

    if (duesDialog) {
        SetGroupDuesDialog(
            saving = state.isSaving,
            onDismiss = { duesDialog = false },
            onConfirm = { amount ->
                viewModel.setGroupDues(amount)
                duesDialog = false
            }
        )
    }

    if (batchConfirm) {
        AlertDialog(
            onDismissRequest = { batchConfirm = false },
            title = { Text("تأكيد التحصيل الجماعي") },
            text = {
                Text("سيتم تسجيل سداد كامل المتبقي لـ $selectedCount طالبًا محددًا فقط. الطلاب غير المحددين لن تتغير حالتهم.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.recordSelected(visibleRows, batchPaymentMethod)
                        batchConfirm = false
                    },
                    enabled = !state.isSaving
                ) { Text("تأكيد التحصيل") }
            },
            dismissButton = { TextButton(onClick = { batchConfirm = false }) { Text("إلغاء") } }
        )
    }

    if (state.showReceipts) {
        ReceiptsDialog(
            studentName = state.receiptsStudentName,
            receipts = state.receipts,
            loading = state.isLoading,
            onDismiss = viewModel::closeReceipts,
            onSave = { receipt ->
                if (!effectiveCollectionsAuthorized) {
                    lockAllFinancialAreas()
                } else {
                    saveReceipt = receipt
                    createDocument.launch("${receipt.receiptNumber}.pdf")
                }
            },
            onShare = { receipt ->
                if (!effectiveCollectionsAuthorized) {
                    lockAllFinancialAreas()
                } else {
                    runCatching {
                        val file = PaymentReceiptPdfGenerator.createCacheFile(context, receipt)
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/pdf"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            clipData = android.content.ClipData.newUri(context.contentResolver, receipt.receiptNumber, uri)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "مشاركة إيصال التحصيل"))
                    }.onFailure {
                        scope.launch { snackbar.showSnackbar(it.localizedMessage ?: "تعذرت مشاركة الإيصال.") }
                    }
                }
            }
        )
    }
}

@Composable
private fun PeriodSelector(year: Int, month: Int, onPrevious: () -> Unit, onNext: () -> Unit) {
    val monthName = listOf("يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو", "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر").getOrElse(month - 1) { "الشهر" }
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onPrevious) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "الشهر السابق") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CalendarMonth, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(8.dp))
                Text("$monthName $year", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            }
            IconButton(onClick = onNext) { Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "الشهر التالي") }
        }
    }
}

@Composable
private fun TotalCollectionsPrivacySection(
    isUnlocked: Boolean,
    totalDue: Double?,
    totalPaid: Double?,
    totalRemaining: Double?,
    onUnlockClick: () -> Unit,
    onHideClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (!isUnlocked) Modifier.clickable(onClick = onUnlockClick) else Modifier)
            .testTag("smart_payments_totals_section"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(
            width = 1.dp,
            color = if (isUnlocked) MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            else Color(0xFFD97706).copy(alpha = 0.45f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (isUnlocked) Icons.Default.LockOpen else Icons.Default.Lock,
                        contentDescription = null,
                        tint = if (isUnlocked) Color(0xFF047857) else Color(0xFFD97706),
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "المجموع الكلي للتحصيلات",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (isUnlocked) {
                    TextButton(
                        onClick = onHideClick,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("smart_payments_hide_totals_btn")
                    ) {
                        Icon(Icons.Default.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إخفاء المجموع", style = MaterialTheme.typography.labelMedium)
                    }
                } else {
                    TextButton(
                        onClick = onUnlockClick,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("smart_payments_unlock_totals_btn")
                    ) {
                        Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إظهار برمز PIN", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                MetricCard(
                    label = "المستحق",
                    value = totalDue,
                    accent = Color(0xFF334155),
                    modifier = Modifier.weight(1f),
                    valueTestTag = "smart_totals_due"
                )
                MetricCard(
                    label = "المحصل",
                    value = totalPaid,
                    accent = Color(0xFF047857),
                    modifier = Modifier.weight(1f),
                    valueTestTag = "smart_totals_paid"
                )
                MetricCard(
                    label = "المتبقي",
                    value = totalRemaining,
                    accent = Color(0xFFB45309),
                    modifier = Modifier.weight(1f),
                    valueTestTag = "smart_totals_remaining"
                )
            }
        }
    }
}

@Composable
private fun MetricCard(
    label: String,
    value: Double?,
    accent: Color,
    modifier: Modifier = Modifier,
    valueTestTag: String? = null
) {
    Card(modifier = modifier, shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = if (value != null) "${moneyText(value)} ج.م" else MASKED_AMOUNT,
                style = MaterialTheme.typography.titleMedium,
                color = if (value != null) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (valueTestTag != null) Modifier.testTag(valueTestTag) else Modifier
            )
            Text(
                text = if (value != null) "جنيه" else "محمي بـ PIN",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SimpleDropdown(
    modifier: Modifier = Modifier,
    label: String,
    selectedText: String,
    options: List<Pair<String?, String>>,
    onSelected: (String?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                width = if (expanded) 1.5.dp else 1.dp,
                color = if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clickable { expanded = true }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        selectedText,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            shadowElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.padding(vertical = 2.dp)
        ) {
            options.forEach { (id, text) ->
                val isSelected = text == selectedText
                DropdownMenuItem(
                    text = {
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else null,
                    modifier = Modifier
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .background(
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f) else Color.Transparent,
                            shape = RoundedCornerShape(10.dp)
                        ),
                    onClick = {
                        onSelected(id)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun StudentPaymentCard(
    row: SmartPaymentCollectionRow,
    selected: Boolean,
    onSelect: () -> Unit,
    onCollect: () -> Unit,
    onReceipts: () -> Unit
) {
    val status = when {
        !row.hasDue -> "لم يحدد الاشتراك"
        row.remainingAmount <= 0.0 -> "مدفوع بالكامل"
        row.paidAmount > 0.0 -> "دفع جزئي"
        else -> "غير مدفوع"
    }
    val statusColor = when {
        !row.hasDue -> MaterialTheme.colorScheme.onSurfaceVariant
        row.remainingAmount <= 0.0 -> Color(0xFF047857)
        row.paidAmount > 0.0 -> Color(0xFFB45309)
        else -> Color(0xFFB91C1C)
    }
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = selected, onCheckedChange = { onSelect() }, enabled = row.remainingAmount > 0.0)
                Column(Modifier.weight(1f)) {
                    Text(row.fullName, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOf(row.gradeName, row.groupName, row.studentCode.takeIf { it.isNotBlank() }?.let { "كود $it" })
                            .filterNotNull().filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "بيانات الطالب" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(shape = CircleShape, color = statusColor.copy(alpha = 0.12f)) {
                    Text(status, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp), color = statusColor, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
            }
            Divider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                AmountColumn("الاشتراك", row.dueAmount)
                AmountColumn("المدفوع", row.paidAmount)
                AmountColumn("المتبقي", row.remainingAmount, emphasize = true)
            }
            if (row.hasLedgerMismatch || row.hasLegacyStatusMismatch) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = Color(0xFFB45309), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(5.dp))
                    Text("توجد بيانات مالية قديمة تحتاج مراجعة", color = Color(0xFFB45309), style = MaterialTheme.typography.labelSmall)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onCollect,
                    enabled = !row.hasDue || row.remainingAmount > 0.0,
                    modifier = Modifier.weight(1f),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 7.dp)
                ) { Text(if (row.hasDue) "تسجيل دفعة" else "تحديد الاشتراك") }
                OutlinedButton(
                    onClick = onReceipts,
                    enabled = row.transactionCount > 0,
                    modifier = Modifier.weight(1f),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 7.dp)
                ) {
                    Icon(Icons.Default.ReceiptLong, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.size(5.dp))
                    Text("الإيصالات ${row.transactionCount}")
                }
            }
        }
    }
}

@Composable
private fun AmountColumn(label: String, value: Double, emphasize: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(moneyText(value), fontWeight = if (emphasize) FontWeight.Bold else FontWeight.Medium, color = if (emphasize) Color(0xFFB45309) else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun RecordPaymentDialog(
    row: SmartPaymentCollectionRow,
    saving: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Double, Double, String, String?) -> Unit
) {
    var dueText by remember(row.studentId, row.dueAmount) {
        mutableStateOf(if (row.hasDue) String.format(Locale.US, "%.2f", row.dueAmount) else "")
    }
    var amountText by remember(row.studentId, row.dueAmount, row.paidAmount) {
        mutableStateOf(if (row.hasDue) String.format(Locale.US, "%.2f", row.remainingAmount) else "")
    }
    var method by remember(row.studentId) { mutableStateOf("cash") }
    var note by remember(row.studentId) { mutableStateOf("") }
    val dueAmount = if (row.hasDue) row.dueAmount else dueText.toDoubleOrNull()
    val remaining = dueAmount?.let { (it - row.paidAmount).coerceAtLeast(0.0) } ?: 0.0
    val amount = amountText.toDoubleOrNull()
    val validDue = dueAmount != null && dueAmount.isFinite() && dueAmount > 0.0 && dueAmount + 0.001 >= row.paidAmount
    val validAmount = amount != null && amount.isFinite() && amount > 0.0 && amount <= remaining + 0.001
    val valid = validDue && validAmount
    val fieldShape = RoundedCornerShape(14.dp)
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surface,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                if (row.hasDue) "تسجيل دفعة — ${row.fullName}"
                else "تحديد الاشتراك وتسجيل أول دفعة — ${row.fullName}",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                if (!row.hasDue) {
                    Text(
                        "أدخل قيمة الاشتراك الشهري للطالب، ثم قيمة الدفعة الحالية. يمكن تسجيل الباقي لاحقًا.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = dueText,
                        onValueChange = {
                            dueText = it.filter { ch -> ch.isDigit() || ch == '.' }
                            amountText = dueText
                        },
                        label = { Text("قيمة الاشتراك الشهري") },
                        singleLine = true,
                        shape = fieldShape,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        isError = !validDue
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "المتبقي قبل الدفعة",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "${moneyText(remaining)} جنيه",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label = { Text("المبلغ المحصل الآن") },
                    singleLine = true,
                    shape = fieldShape,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = !validAmount
                )
                Text(
                    "طريقة الدفع",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        PaymentMethodChip("نقدي", "cash", method, Modifier.weight(1f)) { method = it }
                        PaymentMethodChip("تحويل", "bank_transfer", method, Modifier.weight(1f)) { method = it }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        PaymentMethodChip("محفظة", "mobile_wallet", method, Modifier.weight(1f)) { method = it }
                        PaymentMethodChip("أخرى", "other", method, Modifier.weight(1f)) { method = it }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("ملاحظة (اختياري)") },
                    singleLine = true,
                    shape = fieldShape,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!valid) {
                    Text(
                        if (!validDue) "أدخل اشتراكًا شهريًا صحيحًا لا يقل عن المبالغ المحصلة سابقًا."
                        else "أدخل مبلغًا أكبر من صفر ولا يتجاوز المتبقي.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (valid) onConfirm(dueAmount!!, amount!!, method, note.takeIf { it.isNotBlank() })
                },
                enabled = valid && !saving,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("حفظ وإصدار الإيصال", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !saving,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("إلغاء")
            }
        }
    )
}

@Composable
private fun PaymentMethodChip(
    label: String,
    value: String,
    selected: String,
    modifier: Modifier = Modifier,
    onSelect: (String) -> Unit
) {
    val isSelected = selected == value
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable { onSelect(value) }
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SetGroupDuesDialog(
    saving: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit
) {
    var amountText by remember { mutableStateOf("") }
    val amount = amountText.toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(24.dp),
        title = { Text("إعداد اشتراك المجموعة", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "سيتم إنشاء أو تحديث المستحق الشهري لكل الطلاب النشطين في المجموعة المحددة. لن يتم تقليل مستحق عن مبلغ تم تحصيله بالفعل.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label = { Text("الاشتراك لكل طالب (جنيه)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (amount != null && amount > 0) onConfirm(amount) },
                enabled = amount != null && amount > 0 && !saving,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("حفظ المستحقات", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("إلغاء")
            }
        }
    )
}

@Composable
private fun ReceiptsDialog(
    studentName: String,
    receipts: List<PaymentReceipt>,
    loading: Boolean,
    onDismiss: () -> Unit,
    onSave: (PaymentReceipt) -> Unit,
    onShare: (PaymentReceipt) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("إيصالات التحصيل")
                Text(studentName, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        text = {
            if (loading) {
                Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (receipts.isEmpty()) {
                Text("لا توجد إيصالات مسجلة لهذا الشهر.")
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.heightIn(max = 440.dp)) {
                    items(receipts, key = { it.transactionId }) { receipt ->
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))) {
                            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(receipt.receiptNumber, fontWeight = FontWeight.Bold)
                                Text("${moneyText(receipt.transactionAmount)} جنيه • ${paymentMethodName(receipt.paymentMethod)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("المتبقي بعد الدفعة: ${moneyText(receipt.balanceAfter)} جنيه", style = MaterialTheme.typography.labelSmall)
                                if (receipt.isPendingSync) Text("بانتظار المزامنة", color = Color(0xFFB45309), style = MaterialTheme.typography.labelSmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(onClick = { onSave(receipt) }) { Text("حفظ PDF") }
                                    TextButton(onClick = { onShare(receipt) }) { Text("مشاركة") }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )
}

@Composable
private fun EmptyPaymentsState(hasGroup: Boolean) {
    Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.AccountBalanceWallet, contentDescription = null, modifier = Modifier.size(42.dp), tint = MaterialTheme.colorScheme.primary)
            Text(if (hasGroup) "لا يوجد طلاب في هذا الاختيار." else "اختر صفًا أو مجموعة لعرض التحصيل.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun moneyText(value: Double): String =
    NumberFormat.getNumberInstance(Locale("ar", "EG")).format(value)

private fun paymentMethodName(value: String): String = when (value) {
    "cash" -> "نقدي"
    "bank_transfer" -> "تحويل بنكي"
    "mobile_wallet" -> "محفظة إلكترونية"
    else -> "أخرى"
}
