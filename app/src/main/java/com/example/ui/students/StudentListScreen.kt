package com.example.ui.students

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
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
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.example.core.model.Group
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

private enum class StudentBulkDialog {
    CHANGE_GRADE,
    ASSIGN_GROUP,
    ARCHIVE
}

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
    val scope = rememberCoroutineScope()
    var selectedStudentIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectionMode by remember { mutableStateOf(false) }
    var activeDialog by remember { mutableStateOf<StudentBulkDialog?>(null) }

    LaunchedEffect(gradeIdArg) {
        viewModel.setInitialGradeId(gradeIdArg)
    }

    LaunchedEffect(uiState.selectedGradeId, uiState.isArchiveMode) {
        selectedStudentIds = emptySet()
        selectionMode = uiState.isArchiveMode
    }

    val selectedGrade = remember(uiState.selectedGradeId, uiState.grades) {
        uiState.grades.find { it.id == uiState.selectedGradeId }
    }
    val gradeMap = remember(uiState.gradeMap, uiState.grades) {
        if (uiState.gradeMap.isNotEmpty()) uiState.gradeMap else uiState.grades.associate { it.id to it.name }
    }
    val isSearching = uiState.searchQuery.isNotBlank()
    val isGradeSelected = selectedGrade != null
    val hasTerminalLoadError = uiState.loadState is OnlineLoadState.Offline || uiState.loadState is OnlineLoadState.Error
    val shownStudents = if (uiState.isArchiveMode) uiState.archivedStudents else uiState.students
    val showStudentRows = uiState.isArchiveMode || selectionMode || isGradeSelected || isSearching

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    val (bytes, name) = withContext(Dispatchers.IO) {
                        readImportFile(context, uri)
                    }
                    viewModel.previewImport(bytes, name)
                    selectionMode = false
                    selectedStudentIds = emptySet()
                } catch (error: Exception) {
                    viewModel.reportImportError(error.message ?: "تعذر فتح الملف.")
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (uiState.isArchiveMode) {
                        Text(
                            text = "أرشيف الطلاب",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = Dimens.Spacing4)
                        )
                    } else if (isGradeSelected) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "طلاب ${selectedGrade.name}",
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${uiState.students.size} طالب",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { viewModel.onGradeSelected(null) },
                                modifier = Modifier.testTag("back_to_grades_button")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "الرجوع للصفوف",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            text = "الطلاب",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = Dimens.Spacing4)
                        )
                    }
                },
                actions = {
                    if (!uiState.isArchiveMode && !isGradeSelected) {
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
                        Spacer(modifier = Modifier.width(Dimens.Spacing4))
                    } else if (uiState.isArchiveMode) {
                        IconButton(onClick = { viewModel.setArchiveMode(false) }) {
                            Icon(Icons.Default.Close, contentDescription = "إغلاق الأرشيف")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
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
            if (!isGradeSelected && !uiState.isArchiveMode) {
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
                    StudentQuickAction(
                        title = "الحضور السريع",
                        icon = { Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        background = ActionAttendanceBg,
                        foreground = ActionAttendanceIcon,
                        modifier = Modifier.weight(1f),
                        testTag = "student_list_fast_attendance_button",
                        onClick = { onNavigateToFastAttendance(null) }
                    )
                    StudentQuickAction(
                        title = "باركود الطلاب",
                        icon = { Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(20.dp)) },
                        background = PrimaryIndigoLight,
                        foreground = PrimaryIndigo,
                        modifier = Modifier.weight(1f),
                        testTag = "student_barcodes_top_button",
                        onClick = onNavigateToBarcodes
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Dimens.Spacing20, vertical = Dimens.Spacing6),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { filePicker.launch(arrayOf("*/*")) },
                    enabled = !uiState.isBulkProcessing && !uiState.isArchiveMode,
                    modifier = Modifier.weight(1f).testTag("students_import_file_button"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp)
                ) {
                    Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("استيراد ملف", maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        selectedStudentIds = emptySet()
                        selectionMode = false
                        viewModel.setArchiveMode(!uiState.isArchiveMode)
                    },
                    enabled = !uiState.isBulkProcessing,
                    modifier = Modifier.weight(1f).testTag("students_archive_button"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (uiState.isArchiveMode) "العودة للطلاب" else "الأرشيف", maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        selectionMode = !selectionMode
                        selectedStudentIds = emptySet()
                    },
                    enabled = !uiState.isBulkProcessing && !uiState.isArchiveMode,
                    modifier = Modifier.weight(1f).testTag("students_select_mode_button"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp)
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (selectionMode) "إلغاء التحديد" else "تحديد", maxLines = 1)
                }
            }

            Box(
                modifier = Modifier.padding(
                    start = Dimens.Spacing20,
                    end = Dimens.Spacing20,
                    top = Dimens.Spacing8,
                    bottom = Dimens.Spacing12
                )
            ) {
                SearchHeader(
                    searchQuery = uiState.searchQuery,
                    onQueryChange = viewModel::onSearchQueryChange,
                    placeholder = "...ابحث باسم الطالب أو الكود"
                )
            }

            if (selectedStudentIds.isNotEmpty() || selectionMode || uiState.isArchiveMode) {
                StudentBulkActionPanel(
                    selectedCount = selectedStudentIds.size,
                    visibleCount = shownStudents.size,
                    archiveMode = uiState.isArchiveMode,
                    processing = uiState.isBulkProcessing,
                    onSelectVisible = {
                        selectedStudentIds = if (shownStudents.isNotEmpty() && shownStudents.all { it.studentId in selectedStudentIds }) {
                            emptySet()
                        } else {
                            shownStudents.map { it.studentId }.toSet()
                        }
                    },
                    onClear = { selectedStudentIds = emptySet() },
                    onChangeGrade = { activeDialog = StudentBulkDialog.CHANGE_GRADE },
                    onAssignGroup = { activeDialog = StudentBulkDialog.ASSIGN_GROUP },
                    onArchive = { activeDialog = StudentBulkDialog.ARCHIVE },
                    onRestore = {
                        viewModel.restoreArchivedStudents(selectedStudentIds)
                        selectedStudentIds = emptySet()
                    }
                )
            }

            if (uiState.isBulkProcessing) {
                androidx.compose.material3.LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = PrimaryIndigo
                )
            }

            uiState.bulkMessage?.let { message ->
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Dimens.Spacing20, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = viewModel::clearBulkMessage, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "إغلاق الرسالة", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            if (hasTerminalLoadError && uiState.students.isNotEmpty() && !uiState.isArchiveMode) {
                OnlineInlineErrorBanner(
                    isOffline = uiState.isOfflineError,
                    message = uiState.errorMessage ?: "تعذر تحديث بيانات الطلاب من السيرفر.",
                    onRetry = viewModel::retry,
                    modifier = Modifier.padding(horizontal = Dimens.Spacing20, vertical = Dimens.Spacing4)
                )
            }

            when {
                uiState.isLoading && uiState.students.isEmpty() && !uiState.isArchiveMode -> {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = PrimaryIndigo, modifier = Modifier.testTag("students_loading_indicator"))
                    }
                }

                hasTerminalLoadError && uiState.students.isEmpty() && !uiState.isArchiveMode -> {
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

                showStudentRows -> {
                    if (shownStudents.isEmpty()) {
                        EmptyStateView(
                            title = when {
                                uiState.isArchiveMode -> "الأرشيف فارغ"
                                isSearching -> "لا توجد نتائج بحث"
                                else -> "لا يوجد طلاب في هذا الصف"
                            },
                            description = when {
                                uiState.isArchiveMode -> "الطلاب الذين تقوم بأرشفتهم سيظهرون هنا ويمكنك استرجاعهم."
                                isSearching -> "لم يتم العثور على طالب يطابق «${uiState.searchQuery}»"
                                else -> "ابدأ بإضافة أول طالب إلى ${selectedGrade?.name ?: "القائمة"}"
                            },
                            buttonText = if (uiState.isArchiveMode) null else "+ إضافة طالب",
                            onButtonClick = { onNavigateToAddStudent(selectedGrade?.id) },
                            modifier = Modifier.weight(1f)
                        )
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
                            items(shownStudents, key = { it.studentId }) { student ->
                                val selected = student.studentId in selectedStudentIds
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (selectionMode || selected || uiState.isArchiveMode) {
                                        Checkbox(
                                            checked = selected,
                                            onCheckedChange = { checked ->
                                                selectedStudentIds = if (checked) selectedStudentIds + student.studentId
                                                else selectedStudentIds - student.studentId
                                            },
                                            enabled = !uiState.isBulkProcessing,
                                            modifier = Modifier.testTag("student_select_${student.studentId}")
                                        )
                                    }
                                    Box(modifier = Modifier.weight(1f)) {
                                        StudentCard(
                                            student = student,
                                            gradeName = gradeMap[student.gradeId] ?: "صف غير محدد",
                                            onClick = {
                                                if (selectionMode || uiState.isArchiveMode) {
                                                    selectedStudentIds = if (selected) selectedStudentIds - student.studentId
                                                    else selectedStudentIds + student.studentId
                                                } else {
                                                    onNavigateToStudentDetail(student.studentId)
                                                }
                                            }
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

    when (activeDialog) {
        StudentBulkDialog.CHANGE_GRADE -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            title = { Text("نقل الطلاب إلى صف آخر") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("سيتم نقل ${selectedStudentIds.size} طالب مع الحفاظ على سجل الحضور والدرجات والمدفوعات.")
                    Divider()
                    uiState.grades.forEach { grade ->
                        TextButton(
                            onClick = {
                                viewModel.bulkChangeGrade(selectedStudentIds, grade.id)
                                selectedStudentIds = emptySet()
                                activeDialog = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(grade.name, modifier = Modifier.weight(1f))
                            Text("نقل", color = PrimaryIndigo)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { activeDialog = null }) { Text("إلغاء") } }
        )

        StudentBulkDialog.ASSIGN_GROUP -> {
            val selected = uiState.students.filter { it.studentId in selectedStudentIds }
            val selectedGrades = selected.map { it.gradeId }.distinct()
            val groups = uiState.groups.filter { selectedGrades.size == 1 && it.gradeId == selectedGrades.firstOrNull() && it.active }
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                title = { Text("تعيين مجموعة للطلاب") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("سيتم تعيين المجموعة لـ${selectedStudentIds.size} طالب.")
                        if (selectedGrades.size > 1) {
                            Text(
                                "الطلاب المحددون ينتمون إلى أكثر من صف. اختر مجموعة بعد تحديد طلاب صف واحد.",
                                color = MaterialTheme.colorScheme.error
                            )
                        } else {
                            TextButton(
                                onClick = {
                                    viewModel.bulkAssignGroup(selectedStudentIds, null)
                                    selectedStudentIds = emptySet()
                                    activeDialog = null
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("فك ارتباط المجموعة") }
                            Divider()
                            groups.forEach { group ->
                                TextButton(
                                    onClick = {
                                        viewModel.bulkAssignGroup(selectedStudentIds, group.id)
                                        selectedStudentIds = emptySet()
                                        activeDialog = null
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(group.name, modifier = Modifier.weight(1f))
                                    Text("تعيين", color = PrimaryIndigo)
                                }
                            }
                            if (groups.isEmpty()) Text("لا توجد مجموعات نشطة لهذا الصف.")
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { activeDialog = null }) { Text("إغلاق") } }
            )
        }

        StudentBulkDialog.ARCHIVE -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            title = { Text("تأكيد أرشفة الطلاب") },
            text = {
                Text(
                    "هل تريد أرشفة ${selectedStudentIds.size} طالب؟ ستختفي أسماؤهم من القوائم النشطة، مع الاحتفاظ بملفاتهم وسجلاتهم، ويمكن استرجاعهم لاحقًا."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.archiveSelectedStudents(selectedStudentIds)
                        selectedStudentIds = emptySet()
                        activeDialog = null
                    }
                ) { Text("أرشفة الطلاب") }
            },
            dismissButton = { TextButton(onClick = { activeDialog = null }) { Text("إلغاء") } }
        )

        null -> Unit
    }

    uiState.importPreview?.let { preview ->
        StudentImportPreviewDialog(
            preview = preview,
            processing = uiState.isBulkProcessing,
            onDismiss = viewModel::dismissImportPreview,
            onConfirm = viewModel::confirmImport
        )
    }
}

@Composable
private fun StudentQuickAction(
    title: String,
    icon: @Composable () -> Unit,
    background: Color,
    foreground: Color,
    modifier: Modifier = Modifier,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = background,
        contentColor = foreground,
        border = BorderStroke(1.dp, foreground.copy(alpha = 0.28f)),
        shadowElevation = 1.dp,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            icon()
            Spacer(Modifier.width(Dimens.Spacing8))
            Text(
                title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StudentBulkActionPanel(
    selectedCount: Int,
    visibleCount: Int,
    archiveMode: Boolean,
    processing: Boolean,
    onSelectVisible: () -> Unit,
    onClear: () -> Unit,
    onChangeGrade: () -> Unit,
    onAssignGroup: () -> Unit,
    onArchive: () -> Unit,
    onRestore: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.Spacing20, vertical = 4.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (archiveMode) "الأرشيف" else "إدارة الطلاب بالجملة",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    if (archiveMode) "$selectedCount محدد" else "$selectedCount من الطلاب محدد",
                    color = PrimaryIndigo,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onSelectVisible,
                    enabled = !processing && visibleCount > 0,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 7.dp)
                ) { Text("تحديد الكل") }
                OutlinedButton(
                    onClick = onClear,
                    enabled = !processing && selectedCount > 0,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 7.dp)
                ) { Text("مسح التحديد") }
            }
            if (selectedCount > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (archiveMode) {
                        Button(
                            onClick = onRestore,
                            enabled = !processing,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("استرجاع المحدد")
                        }
                    } else {
                        OutlinedButton(
                            onClick = onChangeGrade,
                            enabled = !processing,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("نقل صف")
                        }
                        OutlinedButton(
                            onClick = onAssignGroup,
                            enabled = !processing,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.GroupAdd, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("المجموعة")
                        }
                        OutlinedButton(
                            onClick = onArchive,
                            enabled = !processing,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.Archive, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("أرشفة")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudentImportPreviewDialog(
    preview: StudentImportPreview,
    processing: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!processing) onDismiss() },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("مراجعة استيراد الطلاب", style = MaterialTheme.typography.titleLarge)
                Text(
                    preview.fileName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ImportCountPill("جاهز: ${preview.validCount}", MaterialTheme.colorScheme.primaryContainer)
                    ImportCountPill("مكرر: ${preview.duplicateCount}", MaterialTheme.colorScheme.tertiaryContainer)
                    ImportCountPill("خطأ: ${preview.errorCount}", MaterialTheme.colorScheme.errorContainer)
                }
                Text(
                    "لن يتم استيراد المكرر أو الصفوف التي تحتوي على أخطاء. راجع البيانات قبل الاعتماد.",
                    style = MaterialTheme.typography.bodySmall
                )
                Divider()
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(preview.rows, key = { it.sourceRow }) { row ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("#${row.sourceRow}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    row.fullName.ifBlank { "اسم غير محدد" },
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Text(
                                "${row.gradeName} • ${row.parentPhone.ifBlank { "بدون هاتف" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val issue = row.error ?: row.duplicateReason
                            if (issue != null) {
                                Text(
                                    issue,
                                    color = if (row.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            } else {
                                Text(
                                    "جاهز للإضافة${row.groupName?.let { " • $it" }.orEmpty()}",
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Divider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !processing && preview.validCount > 0
            ) {
                if (processing) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                else Text("استيراد ${preview.validCount} طالب")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !processing) { Text("إلغاء") }
        }
    )
}

@Composable
private fun ImportCountPill(label: String, background: Color) {
    Surface(color = background, shape = RoundedCornerShape(20.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
    }
}

private fun readImportFile(context: Context, uri: Uri): Pair<ByteArray, String> {
    val resolver = context.contentResolver
    val displayName = runCatching {
        resolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIndex >= 0 && cursor.moveToFirst()) cursor.getString(nameIndex) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        ?: "ملف الطلاب"

    val mimeType = runCatching { resolver.getType(uri) }.getOrNull()
        ?.substringBefore(';')?.trim()?.lowercase()
    val extension = displayName.substringAfterLast('.', "").lowercase()

    val input = resolver.openInputStream(uri)
        ?: throw IllegalArgumentException("تعذر فتح الملف المحدد.")
    val output = ByteArrayOutputStream()
    input.use { stream ->
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            total += read
            require(total <= 10 * 1024 * 1024) { "حجم الملف أكبر من 10 ميجابايت." }
            output.write(buffer, 0, read)
        }
    }

    val bytes = output.toByteArray()
    require(bytes.isNotEmpty()) { "الملف فارغ." }
    val isZip = bytes.size >= 2 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()
    val legacyXlsSignature = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
        0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
    )
    val isLegacyXls = bytes.size >= legacyXlsSignature.size &&
        legacyXlsSignature.indices.all { index -> bytes[index] == legacyXlsSignature[index] }

    require(extension != "xls" && !isLegacyXls) {
        "الملف بصيغة Excel القديمة XLS. افتحه واحفظه بصيغة XLSX أو CSV ثم أعد الاستيراد."
    }

    val excelMimeTypes = setOf(
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.ms-excel.sheet.macroenabled.12",
        "application/vnd.ms-excel"
    )
    val csvMimeTypes = setOf(
        "text/csv",
        "application/csv",
        "text/comma-separated-values",
        "text/plain",
        "application/vnd.ms-excel",
        "application/octet-stream"
    )

    val openXmlMimeTypes = setOf(
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.ms-excel.sheet.macroenabled.12"
    )
    val isOpenXmlMime = mimeType != null && mimeType in openXmlMimeTypes
    val isExcelMime = mimeType != null && mimeType in excelMimeTypes
    val isCsvMime = mimeType != null && mimeType in csvMimeTypes

    if (extension in setOf("xlsx", "xlsm") || isOpenXmlMime) {
        require(isZip) { "ملف Excel غير مكتمل أو تالف. أعد حفظه بصيغة XLSX." }
    } else if (isZip) {
        require(extension.isBlank() || extension in setOf("xlsx", "xlsm") || isExcelMime) {
            "الملف المضغوط المحدد ليس ملف Excel مدعومًا. اختر XLSX أو CSV."
        }
    } else {
        require(extension.isBlank() || extension == "csv" || isCsvMime) {
            "نوع الملف غير مدعوم. استخدم Excel بصيغة XLSX أو ملف CSV."
        }
    }

    val resolvedName = when {
        extension.isNotBlank() -> displayName
        isZip -> "$displayName.xlsx"
        else -> "$displayName.csv"
    }
    return bytes to resolvedName
}
