package com.example.ui.groups

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.model.ArabicDateTimeFormatter
import com.example.core.model.EducationalStages
import com.example.core.model.Group
import com.example.core.model.GroupDayMapper
import com.example.core.model.OnlineLoadState
import com.example.ui.components.EmptyStateView
import com.example.ui.components.OnlineInlineErrorBanner
import com.example.ui.components.OnlineStatusStateView
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningDark
import com.example.ui.theme.DangerRed
import com.example.ui.theme.Dimens
import com.example.ui.theme.EmeraldGreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupsScreen(
    onNavigateBack: () -> Unit,
    onStartAttendance: (String, String) -> Unit,
    viewModel: GroupsViewModel = viewModel(),
    modifier: Modifier = Modifier,
    onManageAssessments: (String) -> Unit = {},
    onNavigateToStudentDetail: (String) -> Unit = {},
    initialGroupIdForDetails: String? = null
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(initialGroupIdForDetails) {
        if (!initialGroupIdForDetails.isNullOrBlank() && uiState.selectedDetailGroupId == null) {
            viewModel.openGroupDetails(initialGroupIdForDetails)
        }
    }

    val detailGroup = uiState.selectedDetailGroupId?.let { id ->
        uiState.groups.firstOrNull { it.id == id }
    }

    if (detailGroup != null) {
        BackHandler {
            if (initialGroupIdForDetails != null) onNavigateBack() else viewModel.closeGroupDetails()
        }
        GroupDetailsScreen(
            group = detailGroup,
            uiState = uiState,
            onNavigateBack = {
                if (initialGroupIdForDetails != null) onNavigateBack() else viewModel.closeGroupDetails()
            },
            onEditGroup = { viewModel.openEditDialog(detailGroup) },
            onStartAttendance = { onStartAttendance(detailGroup.id, detailGroup.name) },
            onManageAssessments = { onManageAssessments(detailGroup.id) },
            onAssignStudentToGroup = { student, targetId -> viewModel.assignStudentToGroup(student, targetId) },
            onNavigateToStudentDetail = onNavigateToStudentDetail,
            modifier = modifier
        )

        if (uiState.showAddEditDialog) {
            AddEditGroupDialog(uiState = uiState, viewModel = viewModel)
        }
        return
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val hasTerminalLoadError = uiState.loadState is OnlineLoadState.Offline || uiState.loadState is OnlineLoadState.Error

    LaunchedEffect(uiState.actionMessage) {
        uiState.actionMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearActionMessage()
        }
    }

    LaunchedEffect(uiState.errorMessage) {
        if (uiState.groups.isNotEmpty() || uiState.loadState is OnlineLoadState.Success) {
            uiState.errorMessage?.let { err ->
                snackbarHostState.showSnackbar(err)
                viewModel.clearErrorMessage()
            }
        }
    }

    val hasActiveFilters = uiState.selectedStage != null ||
        uiState.selectedGradeId != null ||
        uiState.selectedDayFilter != null ||
        uiState.selectedStatusFilter != GroupStatusFilter.ALL ||
        uiState.searchQuery.isNotBlank()

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier.testTag("groups_screen")
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Clean Premium Header (NO overlapping FAB)
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val isCompactWidth = maxWidth < 360.dp
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (isCompactWidth) 6.dp else 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(
                            onClick = onNavigateBack,
                            modifier = Modifier.testTag("groups_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "رجوع",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "المجموعات الدراسية",
                                style = (if (isCompactWidth) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge).copy(
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "إدارة طلابك ومواعيد حصصك في مكان واحد.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(
                            onClick = { viewModel.refresh() },
                            modifier = Modifier.testTag("groups_refresh_button")
                        ) {
                            if (uiState.isRefreshing) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "تحديث",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        Button(
                            onClick = { viewModel.openAddDialog() },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(
                                horizontal = if (isCompactWidth) 9.dp else 12.dp,
                                vertical = 6.dp
                            ),
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .testTag("add_group_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = "إضافة",
                                style = (if (isCompactWidth) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge).copy(
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            if (hasTerminalLoadError && uiState.groups.isNotEmpty()) {
                OnlineInlineErrorBanner(
                    isOffline = uiState.isOfflineError,
                    message = uiState.errorMessage ?: "تعذر تحديث المجموعات من السيرفر.",
                    onRetry = viewModel::retry,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            if (uiState.isLoading && uiState.groups.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("groups_loading_indicator")
                    )
                }
            } else if (hasTerminalLoadError && uiState.groups.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    OnlineStatusStateView(
                        isOffline = uiState.isOfflineError,
                        message = uiState.errorMessage ?: "تعذر الاتصال بالسيرفر، يرجى التحقق من الإنترنت وإعادة المحاولة.",
                        onRetry = viewModel::retry
                    )
                }
            } else if (uiState.groups.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyStateView(
                        title = "لا توجد مجموعات حتى الآن",
                        description = "أضف أول مجموعة لبدء تنظيم مواعيد الحصص ومتابعة حضور طلابك.",
                        buttonText = "+ إضافة مجموعة جديدة",
                        onButtonClick = { viewModel.openAddDialog() }
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "groups_summary_strip") {
                        GroupsSummaryStrip(uiState = uiState)
                    }

                    item(key = "groups_search_and_filters") {
                        GroupsSearchAndFilterPanel(
                            uiState = uiState,
                            hasActiveFilters = hasActiveFilters,
                            onSearchChange = viewModel::onSearchQueryChange,
                            onSelectStage = viewModel::selectStage,
                            onSelectGrade = viewModel::selectGrade,
                            onSelectDay = viewModel::selectDayFilter,
                            onSelectStatus = viewModel::selectStatusFilter,
                            onClearFilters = viewModel::clearAllFilters
                        )
                    }

                    if (uiState.filteredGroups.isEmpty()) {
                        item(key = "groups_filtered_empty") {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("groups_filtered_empty_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "لا توجد مجموعات مطابقة للبحث",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                    )
                                    Text(
                                        text = "جرّب تعديل كلمات البحث أو إزالة الفلاتر لعرض جميع المجموعات.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                    OutlinedButton(onClick = viewModel::clearAllFilters) {
                                        Text("إعادة ضبط الفلاتر")
                                    }
                                }
                            }
                        }
                    } else {
                        items(uiState.filteredGroups, key = { it.id }) { group ->
                            val studentCount = uiState.groupStudentCounts[group.id] ?: 0
                            val gradeName = uiState.grades.find { it.id == group.gradeId }?.name ?: ""
                            val days = uiState.groupDays[group.id] ?: emptyList()
                            val hasSessionToday = group.id in uiState.todayGroupIds
                            GroupCard(
                                group = group,
                                days = days,
                                studentCount = studentCount,
                                gradeName = gradeName,
                                hasSessionToday = hasSessionToday,
                                onViewDetails = { viewModel.openGroupDetails(group.id) },
                                onEdit = { viewModel.openEditDialog(group) },
                                onDelete = { viewModel.requestDeleteGroup(group) },
                                onToggleActive = { viewModel.toggleGroupActive(group) },
                                onStartAttendance = { onStartAttendance(group.id, group.name) },
                                onManageAssessments = { onManageAssessments(group.id) }
                            )
                        }
                    }

                    item(key = "groups_bottom_spacer") {
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }

        if (uiState.showAddEditDialog) {
            AddEditGroupDialog(
                uiState = uiState,
                viewModel = viewModel
            )
        }

        if (uiState.groupToDelete != null) {
            val group = uiState.groupToDelete!!
            AlertDialog(
                onDismissRequest = { if (!uiState.isDeleting) viewModel.dismissDeleteGroup() },
                icon = {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = DangerRed)
                },
                title = {
                    Text(
                        text = "حذف المجموعة",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        textAlign = TextAlign.Center
                    )
                },
                text = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "هل أنت متأكد من حذف مجموعة \"${group.name}\"؟",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "ملاحظة: إذا كانت المجموعة مرتبطة بطلاب مسجلين أو سجلات حضور سابقة، فسيمنع النظام حذفها للحفاظ على سلامة البيانات ويمكنك إلغاء تفعيلها بدلاً من حذفها.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { viewModel.confirmDeleteGroup() },
                        enabled = !uiState.isDeleting,
                        colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (uiState.isDeleting) {
                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(16.dp))
                        } else {
                            Text("تأكيد الحذف", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { viewModel.dismissDeleteGroup() },
                        enabled = !uiState.isDeleting
                    ) {
                        Text("إلغاء")
                    }
                }
            )
        }

        if (uiState.groupBlockedToDeactivate != null) {
            val blockedGroup = uiState.groupBlockedToDeactivate!!
            AlertDialog(
                onDismissRequest = { if (!uiState.isDeleting) viewModel.dismissDeactivateBlockedGroup() },
                icon = {
                    Icon(Icons.Default.PauseCircle, contentDescription = null, tint = AmberWarning)
                },
                title = {
                    Text(
                        text = "تعذر حذف المجموعة",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        textAlign = TextAlign.Center
                    )
                },
                text = {
                    Text(
                        text = "المجموعة \"${blockedGroup.name}\" مرتبطة بطلاب مسجلين أو سجلات حضور سابقة، وللحفاظ على سلامة البيانات لا يمكن حذفها. هل تريد تعطيلها بدلاً من حذفها؟",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { viewModel.confirmDeactivateBlockedGroup() },
                        enabled = !uiState.isDeleting,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("confirm_deactivate_blocked_group_button")
                    ) {
                        if (uiState.isDeleting) {
                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(16.dp))
                        } else {
                            Text("تعطيل المجموعة", fontWeight = FontWeight.Bold)
                        }
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { viewModel.dismissDeactivateBlockedGroup() },
                        enabled = !uiState.isDeleting
                    ) {
                        Text("إلغاء")
                    }
                }
            )
        }
    }
}

@Composable
private fun GroupsSummaryStrip(uiState: GroupsUiState) {
    val isDark = MaterialTheme.colorScheme.background.red < 0.2f
    val green = if (isDark) Color(0xFF34D399) else EmeraldGreen
    val amber = if (isDark) AmberWarningDark else AmberWarning

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        GroupSummaryPill(
            label = "مجموعات نشطة",
            value = uiState.activeGroupsCount,
            accent = green
        )
        GroupSummaryPill(
            label = "طالب مسجل",
            value = uiState.totalEnrolledStudentsCount,
            accent = MaterialTheme.colorScheme.primary
        )
        GroupSummaryPill(
            label = "حصص اليوم",
            value = uiState.todayScheduledGroupsCount,
            accent = MaterialTheme.colorScheme.tertiary
        )
        if (uiState.groupsWithoutScheduleCount > 0) {
            GroupSummaryPill(
                label = "بدون مواعيد",
                value = uiState.groupsWithoutScheduleCount,
                accent = amber,
                highlighted = true
            )
        }
    }
}

@Composable
private fun GroupSummaryPill(
    label: String,
    value: Int,
    accent: Color,
    highlighted: Boolean = false
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (highlighted) accent.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (highlighted) accent.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun GroupsSearchAndFilterPanel(
    uiState: GroupsUiState,
    hasActiveFilters: Boolean,
    onSearchChange: (String) -> Unit,
    onSelectStage: (String?) -> Unit,
    onSelectGrade: (String?) -> Unit,
    onSelectDay: (String?) -> Unit,
    onSelectStatus: (GroupStatusFilter) -> Unit,
    onClearFilters: () -> Unit
) {
    var isStageExpanded by remember { mutableStateOf(false) }
    var isGradeExpanded by remember { mutableStateOf(false) }
    var isDayExpanded by remember { mutableStateOf(false) }

    val availableGrades = remember(uiState.grades, uiState.selectedStage) {
        if (uiState.selectedStage == null) uiState.grades
        else uiState.grades.filter { EducationalStages.isGradeMatchingStage(it.name, uiState.selectedStage) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = uiState.searchQuery,
            onValueChange = onSearchChange,
            placeholder = {
                Text(
                    text = "ابحث باسم المجموعة أو الصف...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            },
            leadingIcon = {
                Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            },
            trailingIcon = {
                if (uiState.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Default.Clear, contentDescription = "مسح البحث")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("groups_search_input")
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Stage Filter
            Box {
                CompactFilterChip(
                    label = uiState.selectedStage ?: "المرحلة",
                    selected = uiState.selectedStage != null,
                    hasDropdown = true,
                    onClick = { isStageExpanded = true },
                    modifier = Modifier.testTag("filter_stage_button")
                )
                DropdownMenu(
                    expanded = isStageExpanded,
                    onDismissRequest = { isStageExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("كل المراحل") },
                        onClick = {
                            onSelectStage(null)
                            isStageExpanded = false
                        }
                    )
                    EducationalStages.ALL_STAGES.forEach { stage ->
                        DropdownMenuItem(
                            text = { Text(stage) },
                            onClick = {
                                onSelectStage(stage)
                                isStageExpanded = false
                            }
                        )
                    }
                }
            }

            // Grade Filter
            Box {
                val gradeName = uiState.grades.find { it.id == uiState.selectedGradeId }?.name ?: "الصف"
                CompactFilterChip(
                    label = gradeName,
                    selected = uiState.selectedGradeId != null,
                    hasDropdown = true,
                    onClick = { isGradeExpanded = true },
                    modifier = Modifier.testTag("filter_grade_button")
                )
                DropdownMenu(
                    expanded = isGradeExpanded,
                    onDismissRequest = { isGradeExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("كل الصفوف") },
                        onClick = {
                            onSelectGrade(null)
                            isGradeExpanded = false
                        }
                    )
                    availableGrades.forEach { grade ->
                        DropdownMenuItem(
                            text = { Text(grade.name) },
                            onClick = {
                                onSelectGrade(grade.id)
                                isGradeExpanded = false
                            }
                        )
                    }
                }
            }

            // Day Filter
            Box {
                CompactFilterChip(
                    label = uiState.selectedDayFilter ?: "اليوم",
                    selected = uiState.selectedDayFilter != null,
                    hasDropdown = true,
                    onClick = { isDayExpanded = true },
                    modifier = Modifier.testTag("filter_day_button")
                )
                DropdownMenu(
                    expanded = isDayExpanded,
                    onDismissRequest = { isDayExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("كل الأيام") },
                        onClick = {
                            onSelectDay(null)
                            isDayExpanded = false
                        }
                    )
                    GroupDayMapper.ARABIC_WEEKDAYS.forEach { day ->
                        DropdownMenuItem(
                            text = { Text(day) },
                            onClick = {
                                onSelectDay(day)
                                isDayExpanded = false
                            }
                        )
                    }
                }
            }

            // Active Status Filter Toggle
            GroupStatusFilter.entries.forEach { status ->
                if (status != GroupStatusFilter.ALL) {
                    val isSelected = uiState.selectedStatusFilter == status
                    CompactFilterChip(
                        label = status.labelAr,
                        selected = isSelected,
                        hasDropdown = false,
                        onClick = {
                            onSelectStatus(if (isSelected) GroupStatusFilter.ALL else status)
                        },
                        modifier = Modifier.testTag("filter_status_${status.name.lowercase()}")
                    )
                }
            }

            if (hasActiveFilters) {
                TextButton(
                    onClick = onClearFilters,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text("إلغاء الكل", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun CompactFilterChip(
    label: String,
    selected: Boolean,
    hasDropdown: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        ),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false
            )
            if (hasDropdown) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GroupCard(
    group: Group,
    days: List<String>,
    studentCount: Int,
    gradeName: String,
    hasSessionToday: Boolean = false,
    onViewDetails: () -> Unit = {},
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleActive: () -> Unit,
    onStartAttendance: () -> Unit,
    onManageAssessments: () -> Unit = {}
) {
    val isDark = MaterialTheme.colorScheme.background.red < 0.2f
    val activeColor = if (isDark) Color(0xFF34D399) else EmeraldGreen
    val warningColor = if (isDark) AmberWarningDark else AmberWarning
    val statusColor = if (group.active) activeColor else MaterialTheme.colorScheme.error
    val timeFormatted = remember(group.startTime, group.endTime) {
        ArabicDateTimeFormatter.formatTimeRangeAr(group.startTime, group.endTime)
    }
    var showOverflowMenu by remember(group.id) { mutableStateOf(false) }

    Card(
        onClick = onViewDetails,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("group_card_${group.id}"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header: Group Name + Grade Name + Status + Student Count Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = group.name,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            shape = RoundedCornerShape(7.dp),
                            color = statusColor.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = if (group.active) "نشطة" else "متوقفة",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = statusColor,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (gradeName.isNotBlank()) {
                        Text(
                            text = gradeName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (studentCount == 0) warningColor.copy(alpha = 0.12f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                ) {
                    Text(
                        text = if (studentCount == 0) "لا يوجد طلاب بعد" else "$studentCount طالب",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (studentCount == 0) warningColor else MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Schedule section (unique weekday chips + formatted 12h time + optional location)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (days.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        days.distinct().forEach { day ->
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                            ) {
                                Text(
                                    text = day,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        if (hasSessionToday) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = "اليوم",
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = "لم تُحدد أيام أسبوعية بعد",
                        style = MaterialTheme.typography.labelSmall,
                        color = warningColor
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (timeFormatted.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.AccessTime,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = timeFormatted,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    if (!group.location.isNullOrBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = group.location,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))

            // Clean Action Row: View Group + Record Attendance + More Overflow
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val compactButtons = maxWidth < 285.dp
                val buttonTextStyle = if (compactButtons) {
                    MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp)
                } else {
                    MaterialTheme.typography.labelMedium
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(if (compactButtons) 6.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onViewDetails,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = if (compactButtons) 6.dp else 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 38.dp)
                            .testTag("view_group_btn_${group.id}")
                    ) {
                        Icon(
                            Icons.Default.Visibility,
                            contentDescription = null,
                            modifier = Modifier.size(if (compactButtons) 14.dp else 15.dp)
                        )
                        Spacer(Modifier.width(if (compactButtons) 3.dp else 4.dp))
                        Text(
                            text = "عرض المجموعة",
                            style = buttonTextStyle.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Button(
                        onClick = onStartAttendance,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = if (compactButtons) 6.dp else 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 38.dp)
                            .testTag("attendance_group_btn_${group.id}")
                    ) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(if (compactButtons) 14.dp else 15.dp)
                        )
                        Spacer(Modifier.width(if (compactButtons) 3.dp else 4.dp))
                        Text(
                            text = "تسجيل الحضور",
                            style = buttonTextStyle.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier
                                .size(38.dp)
                                .testTag("group_more_btn_${group.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "المزيد",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("تعديل المجموعة") },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                onEdit()
                            },
                            modifier = Modifier.testTag("edit_group_btn_${group.id}")
                        )
                        DropdownMenuItem(
                            text = { Text("الامتحانات والواجبات") },
                            leadingIcon = { Icon(Icons.Default.Assignment, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                onManageAssessments()
                            },
                            modifier = Modifier.testTag("group_assessments_btn_${group.id}")
                        )
                        DropdownMenuItem(
                            text = { Text(if (group.active) "تعطيل المجموعة" else "تفعيل المجموعة") },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (group.active) Icons.Default.PauseCircleOutline else Icons.Default.PlayCircleOutline,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                onToggleActive()
                            },
                            modifier = Modifier.testTag("toggle_group_active_btn_${group.id}")
                        )
                        DropdownMenuItem(
                            text = { Text("حذف المجموعة", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            },
                            onClick = {
                                showOverflowMenu = false
                                onDelete()
                            },
                            modifier = Modifier.testTag("delete_group_btn_${group.id}")
                        )
                    }
                }
                }
            }
        }
    }
}
