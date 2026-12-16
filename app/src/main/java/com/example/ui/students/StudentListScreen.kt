package com.example.ui.students

import android.net.Uri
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.model.OnlineLoadState
import com.example.ui.components.EmptyStateView
import com.example.ui.components.GradeCard
import com.example.ui.components.OnlineInlineErrorBanner
import com.example.ui.components.OnlineStatusStateView
import com.example.ui.components.SearchHeader
import com.example.ui.components.StudentCard
import com.example.ui.components.formatGroupSchedule
import com.example.ui.theme.ActionAttendanceBg
import com.example.ui.theme.ActionAttendanceIcon
import com.example.ui.theme.Dimens
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.PrimaryIndigo
import com.example.ui.theme.PrimaryIndigoLight
import com.example.ui.theme.VioletPurple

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
    var selectedStudentIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectionMode by remember { mutableStateOf(false) }
    var activeDialog by remember { mutableStateOf<StudentBulkDialog?>(null) }

    LaunchedEffect(gradeIdArg) {
        viewModel.setInitialGradeId(gradeIdArg)
    }

    LaunchedEffect(uiState.selectedGradeId, uiState.isArchiveMode) {
        selectedStudentIds = emptySet()
        selectionMode = uiState.isArchiveMode
        if (!uiState.isArchiveMode) {
            viewModel.clearSelectionFilters()
        }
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
    val isBulkSelectionActive = selectionMode && !uiState.isArchiveMode
    val selectionSource = remember(uiState.allActiveStudents, uiState.students) {
        uiState.allActiveStudents.ifEmpty { uiState.students }
    }
    val shownStudents = remember(
        uiState.isArchiveMode,
        isBulkSelectionActive,
        uiState.archivedStudents,
        uiState.students,
        selectionSource,
        uiState.searchQuery,
        uiState.selectionGradeFilterId,
        uiState.selectionGroupFilterId
    ) {
        when {
            uiState.isArchiveMode -> uiState.archivedStudents
            isBulkSelectionActive -> viewModel.filterStudentsForSelection(
                source = selectionSource,
                query = uiState.searchQuery,
                gradeFilterId = uiState.selectionGradeFilterId,
                groupFilterId = uiState.selectionGroupFilterId
            )
            else -> uiState.students
        }
    }
    val showStudentRows = uiState.isArchiveMode || selectionMode || isGradeSelected || isSearching
    val allVisibleSelected = remember(shownStudents, selectedStudentIds) {
        shownStudents.isNotEmpty() && shownStudents.all { it.studentId in selectedStudentIds }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            selectionMode = false
            selectedStudentIds = emptySet()
            // The selected URI is read immediately by the ViewModel on Dispatchers.IO.
            // Do not make synchronous ContentResolver permission calls from this UI callback.
            viewModel.importFromUri(context, uri)
        }
    }

    val getContentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            selectionMode = false
            selectedStudentIds = emptySet()
            // The selected URI is read immediately by the ViewModel on Dispatchers.IO.
            // Do not make synchronous ContentResolver permission calls from this UI callback.
            viewModel.importFromUri(context, uri)
        }
    }

    val launchDocumentPicker = {
        try {
            openDocumentLauncher.launch(arrayOf("*/*"))
        } catch (_: Throwable) {
            viewModel.reportImportError(
                "تعذر فتح مدير الملفات لاختيار ملف. تأكد من وجود تطبيق لإدارة الملفات على الجهاز أو جرّب «تصفح بديل»."
            )
        }
    }

    val launchContentPicker = {
        try {
            getContentLauncher.launch("*/*")
        } catch (_: Throwable) {
            viewModel.reportImportError(
                "تعذر فتح متصفح الملفات البديل على هذا الجهاز. أعد المحاولة بعد التأكد من وجود تطبيق للملفات."
            )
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
                    } else if (isBulkSelectionActive) {
                        Column(modifier = Modifier.padding(start = Dimens.Spacing4)) {
                            Text(
                                text = "تحديد الطلاب",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (selectedStudentIds.isEmpty()) {
                                    "اختر الصف أو المجموعة لتحديد الطلاب"
                                } else {
                                    "${selectedStudentIds.size} طالب محدد"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selectedStudentIds.isEmpty()) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    PrimaryIndigo
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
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
                    .padding(horizontal = Dimens.Spacing20, vertical = Dimens.Spacing4),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val secondaryShape = RoundedCornerShape(12.dp)
                OutlinedButton(
                    onClick = launchDocumentPicker,
                    enabled = !uiState.isBulkProcessing && !uiState.isArchiveMode,
                    shape = secondaryShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("students_import_file_button"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    if (uiState.isBulkProcessing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            Icons.Default.FileUpload,
                            contentDescription = null,
                            tint = PrimaryIndigo,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "استيراد ملف",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = {
                        selectedStudentIds = emptySet()
                        selectionMode = false
                        viewModel.setArchiveMode(!uiState.isArchiveMode)
                    },
                    enabled = !uiState.isBulkProcessing,
                    shape = secondaryShape,
                    border = BorderStroke(
                        1.dp,
                        if (uiState.isArchiveMode) PrimaryIndigo else MaterialTheme.colorScheme.outlineVariant
                    ),
                    colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                        containerColor = if (uiState.isArchiveMode) PrimaryIndigoLight else MaterialTheme.colorScheme.surface,
                        contentColor = if (uiState.isArchiveMode) PrimaryIndigo else MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("students_archive_button"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(
                        Icons.Default.FolderOpen,
                        contentDescription = null,
                        tint = if (uiState.isArchiveMode) PrimaryIndigo else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        if (uiState.isArchiveMode) "الطلاب" else "الأرشيف",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = {
                        val entering = !selectionMode
                        selectionMode = entering
                        if (entering) {
                            viewModel.onSelectionGradeFilterChanged(uiState.selectedGradeId)
                        } else {
                            selectedStudentIds = emptySet()
                            viewModel.clearSelectionFilters()
                        }
                    },
                    enabled = !uiState.isBulkProcessing && !uiState.isArchiveMode,
                    shape = secondaryShape,
                    border = BorderStroke(
                        1.dp,
                        if (selectionMode) PrimaryIndigo else MaterialTheme.colorScheme.outlineVariant
                    ),
                    colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                        containerColor = if (selectionMode) PrimaryIndigoLight else MaterialTheme.colorScheme.surface,
                        contentColor = if (selectionMode) PrimaryIndigo else MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("students_select_mode_button"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = null,
                        tint = if (selectionMode) PrimaryIndigo else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        if (selectionMode) "إلغاء" else "تحديد",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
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

            if (isBulkSelectionActive) {
                StudentBulkFilterBar(
                    grades = uiState.grades,
                    groups = uiState.groups,
                    gradeMap = gradeMap,
                    selectedGradeFilterId = uiState.selectionGradeFilterId,
                    selectedGroupFilterId = uiState.selectionGroupFilterId,
                    filteredCount = shownStudents.size,
                    totalSelectedCount = selectedStudentIds.size,
                    onGradeFilterSelected = viewModel::onSelectionGradeFilterChanged,
                    onGroupFilterSelected = viewModel::onSelectionGroupFilterChanged,
                    onClearFilters = viewModel::clearSelectionFilters
                )
            }

            if (selectedStudentIds.isNotEmpty() || selectionMode || uiState.isArchiveMode) {
                StudentBulkActionPanel(
                    selectedCount = selectedStudentIds.size,
                    visibleCount = shownStudents.size,
                    allVisibleSelected = allVisibleSelected,
                    archiveMode = uiState.isArchiveMode,
                    processing = uiState.isBulkProcessing,
                    onSelectVisible = {
                        selectedStudentIds = StudentBulkSelectionFilter.toggleSelectVisible(
                            selectedIds = selectedStudentIds,
                            visibleIds = shownStudents.map { it.studentId }.toSet()
                        )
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("students_bulk_loading_indicator"),
                    color = PrimaryIndigo
                )
            }

            uiState.bulkMessage?.let { message ->
                Surface(
                    color = if (uiState.isBulkError) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    contentColor = if (uiState.isBulkError) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Dimens.Spacing20, vertical = 4.dp)
                        .testTag("students_bulk_message_banner")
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
            val selected = selectionSource.filter { it.studentId in selectedStudentIds }
            val selectedGrades = selected.map { it.gradeId }.distinct()
            val groups = uiState.groups.filter { selectedGrades.size == 1 && it.gradeId == selectedGrades.firstOrNull() && it.active }
            var groupQuery by remember(selectedGrades) { mutableStateOf("") }
            val filteredGroups = remember(groups, groupQuery) {
                val q = groupQuery.trim()
                if (q.isBlank()) groups else groups.filter { it.name.contains(q, ignoreCase = true) }
            }
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                properties = DialogProperties(usePlatformDefaultWidth = false),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .widthIn(max = 460.dp),
                title = { Text("تعيين مجموعة للطلاب", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("سيتم تعيين المجموعة لـ${selectedStudentIds.size} طالب.")
                        if (selectedGrades.size > 1) {
                            Text(
                                "الطلاب المحددون ينتمون إلى أكثر من صف. اختر مجموعة بعد تحديد طلاب صف واحد.",
                                color = MaterialTheme.colorScheme.error
                            )
                        } else {
                            OutlinedButton(
                                onClick = {
                                    viewModel.bulkAssignGroup(selectedStudentIds, null)
                                    selectedStudentIds = emptySet()
                                    activeDialog = null
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) { Text("فك ارتباط المجموعة") }
                            if (groups.size > 3) {
                                androidx.compose.material3.OutlinedTextField(
                                    value = groupQuery,
                                    onValueChange = { groupQuery = it },
                                    placeholder = { Text("ابحث باسم المجموعة...") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            androidx.compose.material3.HorizontalDivider()
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                filteredGroups.forEach { group ->
                                    val count = uiState.studentCountsByGroup[group.id] ?: 0
                                    val schedule = formatGroupSchedule(group, uiState.groupDays)
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                viewModel.bulkAssignGroup(selectedStudentIds, group.id)
                                                selectedStudentIds = emptySet()
                                                activeDialog = null
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(group.name, fontWeight = FontWeight.Bold)
                                                Text(
                                                    "$count طالب • $schedule",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Text("تعيين", color = PrimaryIndigo, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                            if (filteredGroups.isEmpty()) Text("لا توجد مجموعات نشطة مطابقة لهذا الصف.")
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = { activeDialog = null },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("إغلاق") }
                }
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

    if (uiState.isImportDialogVisible) {
        val preview = uiState.importPreview
        if (preview != null) {
            StudentImportPreviewDialog(
                preview = preview,
                processing = uiState.isBulkProcessing,
                errorMessage = if (uiState.isBulkError) uiState.bulkMessage else null,
                onDismiss = viewModel::dismissImportPreview,
                onConfirm = viewModel::confirmImport
            )
        } else {
            StudentImportLoadingDialog(
                processing = uiState.isBulkProcessing,
                loadingMessage = uiState.bulkMessage,
                errorMessage = uiState.importErrorMessage,
                onRetry = {
                    viewModel.dismissImportError()
                    launchDocumentPicker()
                },
                onDismiss = viewModel::dismissImportError
            )
        }
    } else {
        uiState.importErrorMessage?.let { errorMsg ->
            StudentImportErrorDialog(
                message = errorMsg,
                onRetryDocumentPicker = {
                    viewModel.dismissImportError()
                    launchDocumentPicker()
                },
                onRetryContentPicker = {
                    viewModel.dismissImportError()
                    launchContentPicker()
                },
                onDismiss = viewModel::dismissImportError
            )
        }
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
    allVisibleSelected: Boolean,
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
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("bulk_select_visible_button"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = if (allVisibleSelected) "إلغاء تحديد الظاهر" else "تحديد الكل ($visibleCount)",
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onClear,
                    enabled = !processing && selectedCount > 0,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("bulk_clear_selection_button"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = "مسح التحديد",
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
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
