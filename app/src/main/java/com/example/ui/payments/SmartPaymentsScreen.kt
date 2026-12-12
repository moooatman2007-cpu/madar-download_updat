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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.Group
import com.example.core.model.Grade
import com.example.core.model.SmartPaymentCollectionRow
import com.example.core.model.PaymentReceipt
import com.example.core.model.Student
import com.example.data.security.FinancialPrivacyPinManager
import com.example.data.security.PinChangeResult
import com.example.data.security.PinSetupResult
import com.example.data.security.PinVerifyResult
import com.example.data.SupabaseClientProvider
import com.example.data.repository.GroupRepository
import com.example.data.repository.GradeRepository
import com.example.data.repository.PaymentRepository
import com.example.data.repository.SmartPaymentsRepositoryAdapter
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.StudentRepository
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
            val teacherId = SupabaseClientProvider.mockTeacherId
                ?: runCatching { SupabaseClientProvider.client.auth.currentUserOrNull()?.id }.getOrNull()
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

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SmartPaymentsScreen(
    onNavigateBack: () -> Unit,
    viewModel: SmartPaymentsViewModel = viewModel()
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var paymentTarget by remember { mutableStateOf<SmartPaymentCollectionRow?>(null) }
    var duesDialog by remember { mutableStateOf(false) }
    var batchConfirm by remember { mutableStateOf(false) }
    var batchPaymentMethod by remember { mutableStateOf("cash") }
    var overdueFilter by remember { mutableStateOf(false) }
    var saveReceipt by remember { mutableStateOf<PaymentReceipt?>(null) }

    // Reuse the same six-digit Keystore-backed PIN that protects the existing payment screen.
    // A missing or unavailable PIN manager deliberately keeps this screen locked (fail closed).
    val pinManager = remember { RepositoryProvider.financialPrivacyPinManager }
    var pinConfigured by remember(pinManager) {
        mutableStateOf(runCatching { pinManager?.isPinConfigured() == true }.getOrDefault(false))
    }
    var totalsUnlocked by remember { mutableStateOf(false) }
    var pinError by remember { mutableStateOf<String?>(null) }
    var lockoutRemainingSeconds by remember(pinManager) {
        mutableStateOf(runCatching { pinManager?.getLockoutStatus()?.remainingSeconds ?: 0L }.getOrDefault(0L))
    }
    var pinFlow by remember(pinManager) {
        mutableStateOf<PinScreenMode?>(if (pinConfigured) PinScreenMode.UNLOCK else PinScreenMode.CREATE)
    }
    val lifecycleOwner = LocalLifecycleOwner.current

    fun refreshPinLockout() {
        val manager = pinManager
        pinConfigured = runCatching { manager?.isPinConfigured() == true }.getOrDefault(false)
        lockoutRemainingSeconds = runCatching {
            manager?.getLockoutStatus()?.remainingSeconds ?: 0L
        }.getOrDefault(0L)
    }

    fun verifyFinancialPin(candidate: String, unlockOnSuccess: Boolean): Boolean {
        val manager = pinManager
        if (manager == null) {
            pinError = "تعذر الوصول إلى وحدة الحماية المحلية. تظل المبالغ مخفية."
            totalsUnlocked = false
            return false
        }
        return when (val result = manager.verifyPin(candidate)) {
            PinVerifyResult.Success -> {
                pinConfigured = true
                pinError = null
                lockoutRemainingSeconds = 0L
                if (unlockOnSuccess) totalsUnlocked = true
                true
            }
            PinVerifyResult.NotConfigured -> {
                pinConfigured = false
                totalsUnlocked = false
                pinError = "لم يتم تعيين رمز الخصوصية. أنشئ رمزًا جديدًا من 6 أرقام."
                lockoutRemainingSeconds = 0L
                false
            }
            is PinVerifyResult.WrongPin -> {
                pinError = "رمز الخصوصية غير صحيح. المحاولات المتبقية: ${result.remainingAttemptsBeforeLockout}"
                lockoutRemainingSeconds = 0L
                false
            }
            is PinVerifyResult.LockedOut -> {
                pinError = "تم قفل المحاولات مؤقتًا. أعد المحاولة بعد ${result.remainingSeconds} ثانية."
                lockoutRemainingSeconds = result.remainingSeconds
                false
            }
            is PinVerifyResult.SecurityStorageError -> {
                pinError = result.messageAr
                totalsUnlocked = false
                false
            }
        }
    }

    fun createFinancialPin(pin: String, confirmPin: String): Boolean {
        val manager = pinManager
        if (manager == null) {
            pinError = "تعذر تهيئة وحدة الحماية المحلية. تظل المبالغ مخفية."
            totalsUnlocked = false
            return false
        }
        return when (val result = manager.createPin(pin, confirmPin)) {
            PinSetupResult.Success -> {
                pinConfigured = true
                totalsUnlocked = true
                pinError = null
                lockoutRemainingSeconds = 0L
                true
            }
            is PinSetupResult.ValidationError -> {
                pinError = result.messageAr
                false
            }
            is PinSetupResult.SecurityStorageError -> {
                pinError = result.messageAr
                totalsUnlocked = false
                false
            }
        }
    }

    fun changeFinancialPin(current: String, next: String, confirm: String): Boolean {
        val manager = pinManager
        if (manager == null) {
            pinError = "تعذر الوصول إلى وحدة الحماية المحلية."
            return false
        }
        return when (val result = manager.changePin(current, next, confirm)) {
            PinChangeResult.Success -> {
                pinConfigured = true
                pinError = null
                lockoutRemainingSeconds = 0L
                true
            }
            PinChangeResult.NotConfigured -> {
                pinConfigured = false
                totalsUnlocked = false
                pinError = "لم يتم تعيين رمز الخصوصية بعد."
                false
            }
            is PinChangeResult.CurrentPinWrong -> {
                pinError = "الرمز الحالي غير صحيح. المحاولات المتبقية: ${result.remainingAttemptsBeforeLockout}"
                false
            }
            is PinChangeResult.LockedOut -> {
                lockoutRemainingSeconds = result.remainingSeconds
                pinError = "تم قفل المحاولات مؤقتًا. أعد المحاولة بعد ${result.remainingSeconds} ثانية."
                false
            }
            is PinChangeResult.NewPinInvalid -> {
                pinError = result.messageAr
                false
            }
            is PinChangeResult.SecurityStorageError -> {
                pinError = result.messageAr
                false
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                // Hide all payment data and close sensitive dialogs whenever the app backgrounds.
                totalsUnlocked = false
                refreshPinLockout()
                pinError = null
                pinFlow = if (pinConfigured) PinScreenMode.UNLOCK else PinScreenMode.CREATE
                paymentTarget = null
                duesDialog = false
                batchConfirm = false
                viewModel.closeReceipts()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.closeReceipts()
        }
    }

    val createDocument = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val receipt = saveReceipt
        saveReceipt = null
        if (uri != null && receipt != null) {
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
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    val visiblePinMode = pinFlow ?: if (!totalsUnlocked) {
        if (pinConfigured) PinScreenMode.UNLOCK else PinScreenMode.CREATE
    } else {
        null
    }
    if (visiblePinMode != null) {
        FinancialPrivacyPinScreen(
            mode = visiblePinMode,
            pinError = pinError,
            lockoutRemainingSeconds = lockoutRemainingSeconds,
            onRefreshLockout = ::refreshPinLockout,
            onClearError = { pinError = null },
            onDismiss = {
                pinError = null
                if (totalsUnlocked) {
                    pinFlow = null
                } else {
                    onNavigateBack()
                }
            },
            onCreatePin = ::createFinancialPin,
            onUnlock = { candidate -> verifyFinancialPin(candidate, unlockOnSuccess = true) },
            onVerifyCurrentPin = { candidate -> verifyFinancialPin(candidate, unlockOnSuccess = false) },
            onChangePin = ::changeFinancialPin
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

    val totalDue = visibleRows.sumOf { it.dueAmount }
    val totalPaid = visibleRows.sumOf { it.paidAmount }
    val totalRemaining = visibleRows.sumOf { it.remainingAmount }
    val selectedCount = visibleRows.count { it.studentId in state.selectedStudentIds && it.remainingAmount > 0.0 }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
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
                            pinFlow = PinScreenMode.CHANGE
                        }
                    ) {
                        Text("تغيير PIN")
                    }
                    IconButton(
                        onClick = {
                            totalsUnlocked = false
                            pinError = null
                            refreshPinLockout()
                            pinFlow = if (pinConfigured) PinScreenMode.UNLOCK else PinScreenMode.CREATE
                            paymentTarget = null
                            duesDialog = false
                            batchConfirm = false
                            viewModel.closeReceipts()
                        }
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

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                MetricCard("المستحق", totalDue, Color(0xFF334155), Modifier.weight(1f))
                MetricCard("المحصل", totalPaid, Color(0xFF047857), Modifier.weight(1f))
                MetricCard("المتبقي", totalRemaining, Color(0xFFB45309), Modifier.weight(1f))
            }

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
                saveReceipt = receipt
                createDocument.launch("${receipt.receiptNumber}.pdf")
            },
            onShare = { receipt ->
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
private fun MetricCard(label: String, value: Double, accent: Color, modifier: Modifier = Modifier) {
    Card(modifier = modifier, shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = moneyText(value),
                style = MaterialTheme.typography.titleMedium,
                color = accent,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text("جنيه", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Column(horizontalAlignment = Alignment.Start) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(selectedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (id, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (row.hasDue) "تسجيل دفعة — ${row.fullName}"
                else "تحديد الاشتراك وتسجيل أول دفعة — ${row.fullName}"
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!row.hasDue) {
                    Text("أدخل قيمة الاشتراك الشهري للطالب، ثم قيمة الدفعة الحالية. يمكن تسجيل الباقي لاحقًا.")
                    OutlinedTextField(
                        value = dueText,
                        onValueChange = {
                            dueText = it.filter { ch -> ch.isDigit() || ch == '.' }
                            amountText = dueText
                        },
                        label = { Text("قيمة الاشتراك الشهري") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        isError = !validDue
                    )
                } else {
                    Text("المتبقي قبل الدفعة: ${moneyText(remaining)} جنيه", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label = { Text("المبلغ المحصل الآن") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = !validAmount
                )
                Text("طريقة الدفع", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PaymentMethodChip("نقدي", "cash", method) { method = it }
                    PaymentMethodChip("تحويل", "bank_transfer", method) { method = it }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PaymentMethodChip("محفظة", "mobile_wallet", method) { method = it }
                    PaymentMethodChip("أخرى", "other", method) { method = it }
                }
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("ملاحظة (اختياري)") }, singleLine = true)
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
                enabled = valid && !saving
            ) {
                Text("حفظ وإصدار الإيصال")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text("إلغاء") } }
    )
}

@Composable
private fun PaymentMethodChip(label: String, value: String, selected: String, onSelect: (String) -> Unit) {
    FilterChip(selected = selected == value, onClick = { onSelect(value) }, label = { Text(label) })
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
        title = { Text("إعداد اشتراك المجموعة") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("سيتم إنشاء أو تحديث المستحق الشهري لكل الطلاب النشطين في المجموعة المحددة. لن يتم تقليل مستحق عن مبلغ تم تحصيله بالفعل.")
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label = { Text("الاشتراك لكل طالب (جنيه)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            }
        },
        confirmButton = {
            Button(onClick = { if (amount != null && amount > 0) onConfirm(amount) }, enabled = amount != null && amount > 0 && !saving) {
                Text("حفظ المستحقات")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text("إلغاء") } }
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
