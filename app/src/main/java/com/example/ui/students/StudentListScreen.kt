package com.example.ui.students

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.model.OnlineLoadState
import com.example.core.model.Student
import com.example.ui.components.EmptyStateView
import com.example.ui.components.GradeCard
import com.example.ui.components.OnlineInlineErrorBanner
import com.example.ui.components.OnlineStatusStateView
import com.example.ui.components.SearchHeader
import com.example.ui.components.StudentCard
import com.example.ui.theme.ActionAttendanceBg
import com.example.ui.theme.ActionAttendanceIcon
import com.example.ui.theme.Dimens
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.PrimaryIndigo
import com.example.ui.theme.PrimaryIndigoLight
import com.example.ui.theme.VioletPurple
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudentListScreen(
    gradeIdArg: String? = null,
    onNavigateToStudentDetail: (String) -> Unit,
    onNavigateToAddStudent: (String?) -> Unit,
    onNavigateToFastAttendance: (String?) -> Unit = {},
    onNavigateToBarcodes: () -> Unit = {},
    viewModel: StudentListViewModel = viewModel(),
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var isBulkMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showGradePicker by remember { mutableStateOf(false) }
    var showGroupPicker by remember { mutableStateOf(false) }
    var showArchiveConfirmation by remember { mutableStateOf(false) }
    var showRestoreConfirmation by remember { mutableStateOf(false) }
    var fileError by remember { mutableStateOf<String?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                try {
                    val (bytes, fileName) = withContext(Dispatchers.IO) {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                            val output = ByteArrayOutputStream()
                            val buffer = ByteArray(8 * 1024)
                            var total = 0
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                total += read
                                require(total <= 10 * 1024 * 1024) { "حجم الملف أكبر من 10 ميجابايت." }
                                output.write(buffer, 0, read)
                            }
                            output.toByteArray()
                        } ?: throw IllegalStateException("تعذر فتح الملف المحدد.")
                        val name = uri.lastPathSegment?.substringAfterLast('/') ?: "ملف الطلاب"
                        bytes to name
                    }
                    viewModel.previewImport(bytes, fileName)
                } catch (error: Exception) {
                    fileError = error.message ?: "تعذر قراءة الملف المحدد."
                }
            }
        }
    }

    LaunchedEffect(gradeIdArg) {
        viewModel.setInitialGradeId(gradeIdArg)
    }

    val selectedGrade = remember(uiState.selectedGradeId, uiState.grades) {
        uiState.grades.find { it.id == uiState.selectedGradeId }
    }
    val gradeMap = remember(uiState.gradeMap, uiState.grades) {
        if (uiState.gradeMap.isNotEmpty()) uiState.gradeMap
        else uiState.grades.associate { it.id to it.name }
    }

    val isSearching = uiState.searchQuery.isNotBlank()
    val isGradeSelected = selectedGrade != null
    val isArchiveMode = uiState.isArchiveMode
    val visibleStudents = if (isArchiveMode) uiState.archivedStudents else uiState.students
    val hasTerminalLoadError = !isArchiveMode &&
        (uiState.loadState is OnlineLoadState.Offline || uiState.loadState is OnlineLoadState.Error)
    val selectionEnabled = isBulkMode || isArchiveMode

    fun toggleStudentSelection(studentId: String) {
        selectedIds = if (studentId in selectedIds) selectedIds - studentId else selectedIds + studentId
    }

    fun exitBulkMode() {
        isBulkMode = false
        selectedIds = emptySet()
    }

    LaunchedEffect(visibleStudents, isArchiveMode) {
        val availableIds = visibleStudents.map { it.studentId }.toSet()
        selectedIds = selectedIds.intersect(availableIds)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val title = when {
                        isArchiveMode -> "أرشيف الطلاب"
                        isGradeSelected -> "طلاب ${selectedGrade.name}"
                        else -> "الطلاب"
                    }
                    Column(modifier = Modifier.padding(start = Dimens.Spacing4)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isGradeSelected || isArchiveMode) {
                            Text(
                                text = "${visibleStudents.size} طالب",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    if (!isArchiveMode && !isGradeSelected) {
                        IconButton(
                            onClick = { viewModel.refresh() },
                            modifier = Modifier.testTag("students_refresh_button")
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = "تحديث الطلاب",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = { onNavigateToAddStudent(null) },
                            modifier = Modifier.testTag("top_add_student_button")
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = PrimaryIndigo,
                                shadowElevation = 2.dp,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = "إضافة طالب",
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    } else if (!isArchiveMode) {
                        IconButton(
                            onClick = { onNavigateToAddStudent(selectedGrade?.id) },
                            modifier = Modifier.testTag("top_add_student_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "إضافة طالب")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier.testTag("student_list_screen")
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Dimens.Spacing20, vertical = Dimens.Spacing4),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isArchiveMode) {
                    TextButton(
                        onClick = {
                            viewModel.setArchiveMode(false)
                            exitBulkMode()
                        },
                        modifier = Modifier.testTag("students_back_from_archive_button")
                    ) { Text("قائمة الطلاب") }
                } else {
                    TextButton(
                        onClick = {
                            viewModel.setArchiveMode(true)
                            isBulkMode = false
                            selectedIds = emptySet()
                            viewModel.onSearchQueryChange("")
                        },
                        modifier = Modifier.testTag("students_archive_button")
                    ) { Text("الأرشيف (${uiState.archivedStudents.size})") }
                }

                TextButton(
                    onClick = {
                        filePicker.launch(
                            arrayOf(
                                "text/csv",
                                "text/comma-separated-values",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                "application/octet-stream"
                            )
                        )
                    },
                    enabled = !uiState.isBulkProcessing,
                    modifier = Modifier.testTag("students_import_button")
                ) { Text("استيراد Excel / CSV") }
            }

            if (!isGradeSelected && !isArchiveMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = Dimens.Spacing20,
                            end = Dimens.Spacing20,
                            top = Dimens.Spacing4,
                            bottom = Dimens.Spacing8
                        ),
                    horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing10)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ActionAttendanceBg,
                        contentColor = ActionAttendanceIcon,
                        border = BorderStroke(1.dp, ActionAttendanceIcon.copy(alpha = 0.28f)),
                        shadowElevation = 1.dp,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onNavigateToFastAttendance(null) }
                            .testTag("student_list_fast_attendance_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(Dimens.Spacing8))
                            Text(
                                text = "الحضور السريع",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = PrimaryIndigoLight,
                        contentColor = PrimaryIndigo,
                        border = BorderStroke(1.dp, PrimaryIndigo.copy(alpha = 0.25f)),
                        shadowElevation = 1.dp,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onNavigateToBarcodes() }
                            .testTag("student_barcodes_top_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(Dimens.Spacing8))
                            Text(
                                text = "باركود الطلاب",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier.padding(
                    start = Dimens.Spacing20,
                    end = Dimens.Spacing20,
                    top = Dimens.Spacing8,
                    bottom = Dimens.Spacing8
                )
            ) {
                SearchHeader(
                    searchQuery = uiState.searchQuery,
                    onQueryChange = viewModel::onSearchQueryChange,
                    placeholder = if (isArchiveMode) "ابحث في الأرشيف بالاسم أو الكود" else "...ابحث باسم الطالب أو الكود"
                )
            }

            if (!isArchiveMode && (isGradeSelected || isSearching) && uiState.students.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Dimens.Spacing20, vertical = Dimens.Spacing4),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (isBulkMode) "تم تحديد ${selectedIds.size} طالب" else "${uiState.students.size} طالب",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = {
                            if (isBulkMode) exitBulkMode()
                            else {
                                isBulkMode = true
                                selectedIds = emptySet()
                            }
                        },
                        modifier = Modifier.testTag("students_bulk_select_toggle")
                    ) { Text(if (isBulkMode) "إلغاء التحديد" else "تحديد بالجملة") }
                }
            }

            if (selectionEnabled && visibleStudents.isNotEmpty()) {
                BulkStudentToolbar(
                    selectedCount = selectedIds.size,
                    totalCount = visibleStudents.size,
                    isArchiveMode = isArchiveMode,
                    isProcessing = uiState.isBulkProcessing,
                    onSelectAll = { selectedIds = visibleStudents.map { it.studentId }.toSet() },
                    onClear = { selectedIds = emptySet() },
                    onChangeGrade = { showGradePicker = true },
                    onChangeGroup = { showGroupPicker = true },
                    onArchive = { showArchiveConfirmation = true },
                    onRestore = { showRestoreConfirmation = true },
                    modifier = Modifier.padding(horizontal = Dimens.Spacing20, vertical = Dimens.Spacing4)
                )
            }

            if (uiState.isBulkProcessing) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Dimens.Spacing20, vertical = Dimens.Spacing4),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("جارٍ حفظ التعديلات محليًا وتجهيز المزامنة...", style = MaterialTheme.typography.bodySmall)
                }
            }

            uiState.bulkMessage?.let { message ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Dimens.Spacing20, vertical = Dimens.Spacing4)
                        .clickable { viewModel.clearBulkMessage() }
                ) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (hasTerminalLoadError && uiState.students.isNotEmpty()) {
                OnlineInlineErrorBanner(
                    isOffline = uiState.isOfflineError,
                    message = uiState.errorMessage ?: "تعذر تحديث بيانات الطلاب من السيرفر.",
                    onRetry = viewModel::retry,
                    modifier = Modifier.padding(horizontal = Dimens.Spacing20, vertical = Dimens.Spacing4)
                )
            }

            when {
                !isArchiveMode && uiState.isLoading && uiState.students.isEmpty() -> {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = PrimaryIndigo,
                            modifier = Modifier.testTag("students_loading_indicator")
                        )
                    }
                }

                !isArchiveMode && hasTerminalLoadError && uiState.students.isEmpty() -> {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        OnlineStatusStateView(
                            isOffline = uiState.isOfflineError,
                            message = uiState.errorMessage ?: "تعذر الاتصال بالسيرفر، يرجى التحقق من الإنترنت وإعادة المحاولة.",
                            onRetry = viewModel::retry
                        )
                    }
                }

                isArchiveMode || isGradeSelected || isSearching -> {
                    if (visibleStudents.isEmpty()) {
                        if (isArchiveMode) {
                            Box(
                                modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("الأرشيف فارغ", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        "أي طالب تقوم بأرشفته سيظهر هنا، ويمكنك استرجاعه لاحقًا.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            EmptyStateView(
                                title = if (isSearching) "لا توجد نتائج بحث" else "لا يوجد طلاب في هذا الصف",
                                description = if (isSearching)
                                    "لم يتم العثور على طالب يطابق \"${uiState.searchQuery}\""
                                else
                                    "ابدأ بإضافة أول طالب إلى ${selectedGrade?.name ?: "القائمة"}",
                                buttonText = "+ إضافة طالب",
                                onButtonClick = { onNavigateToAddStudent(selectedGrade?.id) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(
                                start = Dimens.Spacing20,
                                end = Dimens.Spacing20,
                                bottom = Dimens.Spacing32,
                                top = Dimens.Spacing4
                            ),
                            verticalArrangement = Arrangement.spacedBy(Dimens.Spacing12)
                        ) {
                            items(visibleStudents, key = { it.studentId }) { student ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(modifier = Modifier.weight(1f)) {
                                        StudentCard(
                                            student = student,
                                            gradeName = gradeMap[student.gradeId] ?: "صف غير محدد",
                                            onClick = {
                                                if (selectionEnabled) toggleStudentSelection(student.studentId)
                                                else onNavigateToStudentDetail(student.studentId)
                                            }
                                        )
                                    }
                                    if (selectionEnabled) {
                                        Checkbox(
                                            checked = student.studentId in selectedIds,
                                            onCheckedChange = { toggleStudentSelection(student.studentId) },
                                            modifier = Modifier.testTag("bulk_student_checkbox_${student.studentId}")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(
                            start = Dimens.Spacing20,
                            end = Dimens.Spacing20,
                            bottom = Dimens.Spacing32,
                            top = Dimens.Spacing4
                        ),
                        verticalArrangement = Arrangement.spacedBy(Dimens.Spacing12)
                    ) {
                        item {
                            Column {
                                Text(
                                    text = "الصفوف الدراسية",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "اختر الصف لعرض قائمة الطلاب",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.height(Dimens.Spacing8))
                        }

                        items(uiState.grades, key = { it.id }) { grade ->
                            val accentColor = when ((grade.displayOrder - 1) % 4) {
                                0 -> PrimaryIndigo
                                1 -> ElectricBlue
                                2 -> EmeraldGreen
                                else -> VioletPurple
                            }
                            GradeCard(
                                grade = grade,
                                accentColor = accentColor,
                                onClick = { viewModel.onGradeSelected(grade.id) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showGradePicker) {
        AlertDialog(
            onDismissRequest = { showGradePicker = false },
            title = { Text("نقل الطلاب إلى صف") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(uiState.grades.sortedBy { it.displayOrder }, key = { it.id }) { grade ->
                        TextButton(
                            onClick = {
                                viewModel.bulkChangeGrade(selectedIds, grade.id)
                                showGradePicker = false
                                exitBulkMode()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(grade.name, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showGradePicker = false }) { Text("إلغاء") } }
        )
    }

    if (showGroupPicker) {
        val selectedGradeIds = visibleStudents
            .filter { it.studentId in selectedIds }
            .map { it.gradeId }
            .distinct()
        val compatibleGroups = if (selectedGradeIds.size == 1) {
            uiState.groups.filter { it.active && it.gradeId == selectedGradeIds.single() }
                .sortedBy { it.name }
        } else emptyList()

        AlertDialog(
            onDismissRequest = { showGroupPicker = false },
            title = { Text("تعيين مجموعة للطلاب") },
            text = {
                Column {
                    TextButton(
                        onClick = {
                            viewModel.bulkAssignGroup(selectedIds, null)
                            showGroupPicker = false
                            exitBulkMode()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("فك ارتباط المجموعة", modifier = Modifier.fillMaxWidth()) }
                    Divider()
                    if (selectedGradeIds.size != 1) {
                        Text(
                            "لتعيين مجموعة، حدد طلابًا من صف دراسي واحد فقط.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    } else if (compatibleGroups.isEmpty()) {
                        Text(
                            "لا توجد مجموعات مرتبطة بهذا الصف.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                            items(compatibleGroups, key = { it.id }) { group ->
                                TextButton(
                                    onClick = {
                                        viewModel.bulkAssignGroup(selectedIds, group.id)
                                        showGroupPicker = false
                                        exitBulkMode()
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(group.name, modifier = Modifier.fillMaxWidth()) }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showGroupPicker = false }) { Text("إغلاق") } }
        )
    }

    if (showArchiveConfirmation) {
        AlertDialog(
            onDismissRequest = { showArchiveConfirmation = false },
            title = { Text("أرشفة الطلاب المحددين؟") },
            text = {
                Text(
                    "سيتم نقل ${selectedIds.size} طالب إلى الأرشيف. لن تُحذف سجلات الحضور أو الدرجات أو المدفوعات نهائيًا، ويمكنك استرجاع الطالب لاحقًا."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.archiveSelectedStudents(selectedIds)
                        showArchiveConfirmation = false
                        exitBulkMode()
                    }
                ) { Text("أرشفة الطلاب") }
            },
            dismissButton = { TextButton(onClick = { showArchiveConfirmation = false }) { Text("إلغاء") } }
        )
    }

    if (showRestoreConfirmation) {
        AlertDialog(
            onDismissRequest = { showRestoreConfirmation = false },
            title = { Text("استرجاع الطلاب؟") },
            text = { Text("سيتم إعادة ${selectedIds.size} طالب إلى قائمة الطلاب النشطة.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.restoreArchivedStudents(selectedIds)
                        showRestoreConfirmation = false
                        selectedIds = emptySet()
                    }
                ) { Text("استرجاع") }
            },
            dismissButton = { TextButton(onClick = { showRestoreConfirmation = false }) { Text("إلغاء") } }
        )
    }

    uiState.importPreview?.let { preview ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissImportPreview() },
            title = { Text("مراجعة استيراد الطلاب") },
            text = {
                Column {
                    Text(preview.fileName, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "جاهز للإضافة: ${preview.validCount}   •   مكرر: ${preview.duplicateCount}   •   أخطاء: ${preview.errorCount}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))
                    Divider()
                    LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                        items(preview.rows, key = { it.sourceRow }) { row ->
                            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                                Text(
                                    "${row.sourceRow}. ${row.fullName.ifBlank { "اسم غير محدد" }}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "${row.gradeName} • ${row.parentPhone.ifBlank { "بدون رقم ولي أمر" }} • ${row.groupName ?: "بدون مجموعة"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val issue = row.error ?: row.duplicateReason
                                if (issue != null) {
                                    Text(
                                        issue,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                } else {
                                    Text(
                                        if (row.canImport) "جاهز للاستيراد" else "لن تتم إضافته",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            Divider()
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.confirmImport() },
                    enabled = preview.validCount > 0 && !uiState.isBulkProcessing
                ) { Text("استيراد ${preview.validCount} طالب") }
            },
            dismissButton = { TextButton(onClick = { viewModel.dismissImportPreview() }) { Text("مراجعة لاحقًا") } }
        )
    }

    fileError?.let { message ->
        AlertDialog(
            onDismissRequest = { fileError = null },
            title = { Text("تعذر فتح الملف") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { fileError = null }) { Text("حسنًا") } }
        )
    }
}

@Composable
private fun BulkStudentToolbar(
    selectedCount: Int,
    totalCount: Int,
    isArchiveMode: Boolean,
    isProcessing: Boolean,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    onChangeGrade: () -> Unit,
    onChangeGroup: () -> Unit,
    onArchive: () -> Unit,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "المحدد $selectedCount من $totalCount",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onSelectAll, enabled = !isProcessing) { Text("تحديد الكل") }
                    TextButton(onClick = onClear, enabled = !isProcessing && selectedCount > 0) { Text("مسح") }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isArchiveMode) {
                    Button(onClick = onRestore, enabled = selectedCount > 0 && !isProcessing, modifier = Modifier.weight(1f)) {
                        Text("استرجاع")
                    }
                } else {
                    TextButton(onClick = onChangeGrade, enabled = selectedCount > 0 && !isProcessing, modifier = Modifier.weight(1f)) {
                        Text("تغيير الصف")
                    }
                    TextButton(onClick = onChangeGroup, enabled = selectedCount > 0 && !isProcessing, modifier = Modifier.weight(1f)) {
                        Text("تغيير المجموعة")
                    }
                    Button(onClick = onArchive, enabled = selectedCount > 0 && !isProcessing, modifier = Modifier.weight(1f)) {
                        Text("أرشفة")
                    }
                }
            }
        }
    }
}
