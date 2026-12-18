package com.example.ui.messaging

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.model.TeacherMessageThread
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TeacherMessagingListScreen(
    onOpenThread: (String) -> Unit,
    onBack: () -> Unit,
    onOpenGroups: () -> Unit = {},
    viewModel: TeacherMessagingViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showBroadcastSheet by rememberSaveable { mutableStateOf(false) }
    var broadcastDraft by rememberSaveable { mutableStateOf("") }
    var lastAppliedTemplate by rememberSaveable { mutableStateOf<String?>(null) }
    var awaitingBroadcastCompletion by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.isBroadcasting, awaitingBroadcastCompletion) {
        if (awaitingBroadcastCompletion && !state.isBroadcasting) {
            awaitingBroadcastCompletion = false
            broadcastDraft = ""
            lastAppliedTemplate = null
            showBroadcastSheet = false
        }
    }

    val visibleOpenIds = remember(state.visibleThreads) {
        TeacherMessagingBulkSelection.openThreadIds(state.visibleThreads)
    }
    val selectedVisibleCount = remember(state.selectedThreadIds, visibleOpenIds) {
        state.selectedThreadIds.intersect(visibleOpenIds).size
    }
    val allVisibleOpenSelected = remember(visibleOpenIds, state.selectedThreadIds) {
        visibleOpenIds.isNotEmpty() && visibleOpenIds.all { it in state.selectedThreadIds }
    }
    val selectedRecipients = remember(state.visibleThreads, state.selectedThreadIds) {
        state.visibleThreads.filter {
            it.id in state.selectedThreadIds && it.canSendReply && !it.isStudentConversation
        }
    }

    LaunchedEffect(Unit) {
        viewModel.loadInbox()
    }

    // Pause periodic auto-refresh while an active broadcast is running to prevent race conditions.
    LaunchedEffect(state.isBroadcasting) {
        if (!state.isBroadcasting) {
            while (true) {
                delay(30_000)
                viewModel.loadInbox()
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                title = {
                    Column {
                        Text(
                            text = "محادثات الطلاب والأسر",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "قناتان منفصلتان لكل طالب · محادثات فردية وجماعية",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(
                        onClick = viewModel::refreshInbox,
                        enabled = !state.isBroadcasting,
                        modifier = Modifier.testTag("teacher_messages_refresh"),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "تحديث المحادثات")
                    }
                },
            )
        },
        bottomBar = {
            AnimatedVisibility(
                visible = selectedVisibleCount > 0 || state.isBroadcasting,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                BulkSelectionBottomBar(
                    selectedCount = selectedVisibleCount,
                    isBroadcasting = state.isBroadcasting,
                    broadcastProgress = state.broadcastProgress,
                    broadcastTotal = state.broadcastTotal,
                    onCancel = viewModel::clearThreadSelection,
                    onSendClick = { showBroadcastSheet = true },
                )
            }
        },
        modifier = Modifier.testTag("teacher_messaging_inbox"),
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Surface(
                onClick = onOpenGroups,
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("teacher_messages_open_groups"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Filled.Group, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                    Column(Modifier.weight(1f)) {
                        Text("مجموعات مدار", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        Text("أنشئ محادثة مشتركة وضم طلابك", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                    Text("فتح", color = MaterialTheme.colorScheme.onSecondaryContainer, fontWeight = FontWeight.SemiBold)
                }
            }

            // 2. Single-line search bar
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::onSearchQueryChange,
                enabled = !state.isBroadcasting,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("teacher_messages_search"),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = null)
                },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { viewModel.onSearchQueryChange("") },
                            enabled = !state.isBroadcasting,
                            modifier = Modifier.testTag("teacher_messages_search_clear"),
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "مسح البحث")
                        }
                    }
                },
                placeholder = {
                    Text(
                        text = "ابحث باسم الطالب أو الصف أو المجموعة",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )

            // 3. Filter bar: الكل | الصف | المجموعة (groups filtered by selected grade)
            MessagingFilterSection(
                state = state,
                onModeSelected = viewModel::onFilterModeSelected,
                onGradeSelected = viewModel::onGradeSelected,
                onGroupSelected = viewModel::onGroupSelected,
            )

            // 4. Select All (N) row
            if (state.threads.isNotEmpty()) {
                SelectAllRow(
                    visibleOpenCount = visibleOpenIds.size,
                    selectedCount = selectedVisibleCount,
                    allSelected = allVisibleOpenSelected,
                    enabled = visibleOpenIds.isNotEmpty() && !state.isBroadcasting,
                    onToggleSelectAll = viewModel::toggleSelectAllOpenThreads,
                )
            }

            state.broadcastSummary?.let { summary ->
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("teacher_messages_broadcast_summary"),
                ) {
                    Text(
                        text = summary,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            state.errorMessage?.let { error ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("teacher_messages_error_banner"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = error,
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        IconButton(onClick = viewModel::dismissError) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "إغلاق التنبيه",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            }

            // 5. Compact thread cards list
            when {
                state.isLoading && state.threads.isEmpty() -> {
                    MessagingLoadingPlaceholder(text = "جارٍ تحميل المحادثات...")
                }
                state.threads.isEmpty() -> {
                    EmptyInboxState()
                }
                state.visibleThreads.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "لا توجد محادثات تطابق الفلتر أو البحث الحالي.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("teacher_messages_empty_filtered"),
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("teacher_messages_list"),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(state.visibleThreads, key = { it.id }) { thread ->
                            val isSelected = thread.id in state.selectedThreadIds
                            CompactMessageThreadCard(
                                thread = thread,
                                isSelected = isSelected,
                                selectionEnabled = thread.canSendReply && !thread.isStudentConversation && !state.isBroadcasting,
                                onOpenThread = { onOpenThread(thread.id) },
                                onToggleSelect = { viewModel.toggleThreadSelection(thread.id) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showBroadcastSheet) {
        BroadcastConfirmationBottomSheet(
            state = state,
            selectedCount = selectedVisibleCount,
            selectedRecipients = selectedRecipients,
            draft = broadcastDraft,
            lastAppliedTemplate = lastAppliedTemplate,
            onDraftChange = { newText ->
                broadcastDraft = newText
                if (newText != lastAppliedTemplate) {
                    lastAppliedTemplate = null
                }
            },
            onApplyTemplate = { templateBody ->
                broadcastDraft = templateBody
                lastAppliedTemplate = templateBody
            },
            onDismiss = {
                if (!state.isBroadcasting) {
                    showBroadcastSheet = false
                }
            },
            onConfirmSend = {
                if (!state.isBroadcasting && broadcastDraft.isNotBlank() && selectedVisibleCount > 0) {
                    awaitingBroadcastCompletion = true
                    viewModel.sendBroadcast(broadcastDraft)
                }
            },
        )
    }
}

@Composable
private fun MessagingFilterSection(
    state: TeacherMessagingUiState,
    onModeSelected: (MessagingFilterMode) -> Unit,
    onGradeSelected: (String?) -> Unit,
    onGroupSelected: (String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterSegmentButton(
                    label = "الكل",
                    selected = state.filterMode == MessagingFilterMode.ALL,
                    enabled = !state.isBroadcasting,
                    onClick = { onModeSelected(MessagingFilterMode.ALL) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("teacher_messages_filter_all"),
                )
                FilterSegmentButton(
                    label = "الصف",
                    selected = state.filterMode == MessagingFilterMode.GRADE,
                    enabled = !state.isBroadcasting,
                    onClick = { onModeSelected(MessagingFilterMode.GRADE) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("teacher_messages_filter_grade"),
                )
                FilterSegmentButton(
                    label = "المجموعة",
                    selected = state.filterMode == MessagingFilterMode.GROUP,
                    enabled = !state.isBroadcasting,
                    onClick = { onModeSelected(MessagingFilterMode.GROUP) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("teacher_messages_filter_group"),
                )
            }
        }

        when (state.filterMode) {
            MessagingFilterMode.ALL -> Unit
            MessagingFilterMode.GRADE -> {
                if (state.grades.isEmpty()) {
                    Text(
                        text = "لا توجد صفوف دراسية متاحة",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    )
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(state.grades, key = { it.id }) { grade ->
                            FilterChip(
                                selected = state.selectedGradeId == grade.id,
                                onClick = { onGradeSelected(grade.id) },
                                enabled = !state.isBroadcasting,
                                label = {
                                    Text(
                                        text = grade.name,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .heightIn(min = 48.dp)
                                    .testTag("teacher_messages_grade_${grade.id}"),
                            )
                        }
                    }
                }
            }
            MessagingFilterMode.GROUP -> {
                if (state.grades.isNotEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item(key = "all_grades_for_groups") {
                            FilterChip(
                                selected = state.selectedGradeId == null,
                                onClick = { onGradeSelected(null) },
                                enabled = !state.isBroadcasting,
                                label = {
                                    Text(
                                        text = "كل الصفوف",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .heightIn(min = 48.dp)
                                    .testTag("teacher_messages_group_grade_all"),
                            )
                        }
                        items(state.grades, key = { "group_grade_${it.id}" }) { grade ->
                            FilterChip(
                                selected = state.selectedGradeId == grade.id,
                                onClick = { onGradeSelected(grade.id) },
                                enabled = !state.isBroadcasting,
                                label = {
                                    Text(
                                        text = grade.name,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .heightIn(min = 48.dp)
                                    .testTag("teacher_messages_group_grade_${grade.id}"),
                            )
                        }
                    }
                }

                if (state.filteredGroups.isEmpty()) {
                    Text(
                        text = "لا توجد مجموعات لهذا الصف",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    )
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(state.filteredGroups, key = { it.id }) { group ->
                            FilterChip(
                                selected = state.selectedGroupId == group.id,
                                onClick = { onGroupSelected(group.id) },
                                enabled = !state.isBroadcasting,
                                label = {
                                    Text(
                                        text = group.name,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .heightIn(min = 48.dp)
                                    .testTag("teacher_messages_group_${group.id}"),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterSegmentButton(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0f),
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SelectAllRow(
    visibleOpenCount: Int,
    selectedCount: Int,
    allSelected: Boolean,
    enabled: Boolean,
    onToggleSelectAll: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .minimumInteractiveComponentSize()
            .clickable(enabled = enabled, onClick = onToggleSelectAll),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(
            checked = allSelected,
            onCheckedChange = { onToggleSelectAll() },
            enabled = enabled,
            modifier = Modifier.testTag("teacher_messages_select_all"),
        )
        Text(
            text = "تحديد الكل ($visibleOpenCount)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selectedCount > 0) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Text(
                    text = "$selectedCount محدد",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompactMessageThreadCard(
    thread: TeacherMessageThread,
    isSelected: Boolean,
    selectionEnabled: Boolean,
    onOpenThread: () -> Unit,
    onToggleSelect: () -> Unit,
) {
    val avatarLetter = remember(thread.studentName) {
        TeacherMessagingBulkSelection.avatarInitial(thread.studentName)
    }
    val gradeGroupChipText = remember(thread.isLinkedToLocalStudent, thread.gradeName, thread.groupName) {
        if (!thread.isLinkedToLocalStudent) {
            null
        } else {
            val grade = thread.gradeName?.takeIf { it.isNotBlank() }
            val group = thread.groupName?.takeIf { it.isNotBlank() } ?: TeacherMessageThread.UNGROUPED_LABEL
            when {
                grade != null -> "$grade • $group"
                else -> group
            }
        }
    }

    Card(
        onClick = onOpenThread,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("teacher_message_thread_${thread.id}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onToggleSelect() },
                enabled = selectionEnabled,
                modifier = Modifier.testTag("teacher_message_select_${thread.id}"),
            )

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(42.dp),
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = avatarLetter,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = thread.studentName,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (thread.lastMessageAt.isNotBlank()) {
                        Text(
                            text = thread.lastMessageAt,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (thread.isStudentConversation) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        },
                        contentColor = if (thread.isStudentConversation) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                    ) {
                        Text(
                            text = thread.recipientLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }

                    if (gradeGroupChipText != null) {
                        val isUngrouped = thread.groupName == TeacherMessageThread.UNGROUPED_LABEL
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isUngrouped) {
                                MaterialTheme.colorScheme.surfaceVariant
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                            contentColor = if (isUngrouped) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                        ) {
                            Text(
                                text = gradeGroupChipText,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }

                    if (!thread.isOpen) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ) {
                            Text(
                                text = "مغلقة",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                Text(
                    text = thread.lastMessagePreview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (thread.isOpen && thread.unavailableReason != null) {
                    Text(
                        text = thread.unavailableReason!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun BulkSelectionBottomBar(
    selectedCount: Int,
    isBroadcasting: Boolean,
    broadcastProgress: Int,
    broadcastTotal: Int,
    onCancel: () -> Unit,
    onSendClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 4.dp,
        shadowElevation = 8.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("teacher_messages_bulk_bar"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (isBroadcasting && broadcastTotal > 0) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LinearProgressIndicator(
                        progress = { broadcastProgress.toFloat() / broadcastTotal.toFloat() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "جاري الإرسال: $broadcastProgress من $broadcastTotal",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "$selectedCount محدد",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("teacher_messages_selected_count"),
                    )
                    OutlinedButton(
                        onClick = onCancel,
                        enabled = !isBroadcasting,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("teacher_messages_clear_selection"),
                    ) {
                        Text("إلغاء", maxLines = 1)
                    }
                    Button(
                        onClick = onSendClick,
                        enabled = selectedCount > 0 && !isBroadcasting,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("teacher_messages_broadcast"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("إرسال", maxLines = 1)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BroadcastConfirmationBottomSheet(
    state: TeacherMessagingUiState,
    selectedCount: Int,
    selectedRecipients: List<TeacherMessageThread>,
    draft: String,
    lastAppliedTemplate: String?,
    onDraftChange: (String) -> Unit,
    onApplyTemplate: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirmSend: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var recipientsExpanded by rememberSaveable { mutableStateOf(false) }
    var pendingTemplateBody by rememberSaveable { mutableStateOf<String?>(null) }

    val isScopedFilter = state.filterMode == MessagingFilterMode.GRADE || state.filterMode == MessagingFilterMode.GROUP
    val targetScopeLabel = when (state.filterMode) {
        MessagingFilterMode.ALL -> "كل المحادثات"
        MessagingFilterMode.GRADE, MessagingFilterMode.GROUP -> state.activeFilterLabel
    }
    val totalStudents = state.activeFilterTotalStudents
    val missingCount = (totalStudents - selectedCount).coerceAtLeast(0)

    val noLessonTemplate =
        "السلام عليكم، لا توجد حصة اليوم. سنبلغكم بموعد الحصة القادمة بإذن الله. شكرًا لتفهمكم."
    val homeworkTemplate =
        "السلام عليكم، نذكّركم بمتابعة الواجب المطلوب قبل الحصة القادمة. شكرًا لكم."

    val handleQuickTemplateClick: (String) -> Unit = { templateBody ->
        if (!state.isBroadcasting) {
            val hasManualText = draft.isNotBlank() && draft != lastAppliedTemplate
            if (hasManualText) {
                pendingTemplateBody = templateBody
            } else {
                onApplyTemplate(templateBody)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!state.isBroadcasting) onDismiss() },
        sheetState = sheetState,
        sheetMaxWidth = Dp.Unspecified,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                width = 36.dp,
                height = 4.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        },
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !state.isBroadcasting),
        modifier = Modifier.testTag("teacher_broadcast_sheet"),
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp),
            ) {
                // 1. Header: title "رسالة جماعية" + X close button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "رسالة جماعية",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onDismiss,
                        enabled = !state.isBroadcasting,
                        modifier = Modifier.testTag("teacher_broadcast_close"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "إغلاق",
                        )
                    }
                }

                // Scrollable middle area so text field & send button stay visible above keyboard and on 320dp/large font
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // 2. Compact recipients row (expandable to show student names + grade + group)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .heightIn(min = 48.dp)
                                    .clickable { recipientsExpanded = !recipientsExpanded }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .testTag("teacher_broadcast_recipients_row"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Group,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "إلى: $targetScopeLabel · ${formatRecipientsCount(selectedCount)}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = if (recipientsExpanded) {
                                        Icons.Default.KeyboardArrowUp
                                    } else {
                                        Icons.Default.KeyboardArrowDown
                                    },
                                    contentDescription = if (recipientsExpanded) "إخفاء أسماء المستلمين" else "عرض أسماء المستلمين",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            AnimatedVisibility(visible = recipientsExpanded) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
                                        .heightIn(max = 180.dp)
                                        .verticalScroll(rememberScrollState())
                                        .testTag("teacher_broadcast_recipients_list"),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    selectedRecipients.forEach { recipient ->
                                        val metaText = if (recipient.isLinkedToLocalStudent) {
                                            listOfNotNull(
                                                recipient.gradeName?.takeIf { it.isNotBlank() },
                                                recipient.groupName?.takeIf { it.isNotBlank() }
                                                    ?: TeacherMessageThread.UNGROUPED_LABEL,
                                            ).joinToString(" • ")
                                        } else {
                                            "غير مرتبط محليًا"
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                text = recipient.studentName,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                text = metaText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Warning directly under recipients row when grade/group filter is active
                    if (isScopedFilter) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("teacher_broadcast_coverage_warning"),
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "$selectedCount طالب هتوصلهم من أصل $totalStudents",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = if (missingCount > 0) {
                                            "الباقي ($missingCount) لن تصلهم الرسالة لعدم وجود محادثة مفتوحة أو لعدم تحديدهم."
                                        } else {
                                            "سيتم الإرسال للمحددين ذوي المحادثات المفتوحة فقط."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }

                    // 3. Quick replies as compact chips side-by-side in a horizontal row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AssistChip(
                            onClick = { handleQuickTemplateClick(noLessonTemplate) },
                            enabled = !state.isBroadcasting,
                            label = { Text("لا توجد حصة", maxLines = 1) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .heightIn(min = 48.dp)
                                .testTag("teacher_broadcast_no_lesson_template"),
                        )
                        AssistChip(
                            onClick = { handleQuickTemplateClick(homeworkTemplate) },
                            enabled = !state.isBroadcasting,
                            label = { Text("تذكير بالواجب", maxLines = 1) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .heightIn(min = 48.dp)
                                .testTag("teacher_broadcast_homework_template"),
                        )
                    }

                    // 4. Large text input (4..7 lines) with small character counter
                    OutlinedTextField(
                        value = draft,
                        onValueChange = onDraftChange,
                        enabled = !state.isBroadcasting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("teacher_broadcast_draft"),
                        shape = RoundedCornerShape(16.dp),
                        label = { Text("نص الرسالة") },
                        placeholder = { Text("اكتب الرسالة التي ستصل للمحادثات المحددة...") },
                        minLines = 4,
                        maxLines = 7,
                        supportingText = {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                Text(
                                    text = "${draft.length} حرف",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag("teacher_broadcast_char_count"),
                                )
                            }
                        },
                    )
                }

                Spacer(Modifier.height(10.dp))

                // 5. Full-width primary send button with send icon (or progress spinner while sending); no Cancel button
                val canSend = draft.isNotBlank() && selectedCount > 0 && !state.isBroadcasting
                Button(
                    onClick = onConfirmSend,
                    enabled = canSend,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("teacher_broadcast_send_confirm"),
                ) {
                    if (state.isBroadcasting) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .size(18.dp)
                                .testTag("teacher_broadcast_sending_indicator"),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(8.dp))
                        val progressLabel = if (state.broadcastTotal > 0) {
                            "جاري الإرسال (${state.broadcastProgress}/${state.broadcastTotal})..."
                        } else {
                            "جاري الإرسال..."
                        }
                        Text(progressLabel, maxLines = 1)
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("إرسال إلى $selectedCount", maxLines = 1)
                    }
                }

                Spacer(Modifier.height(14.dp))
            }
        }
    }

    pendingTemplateBody?.let { templateToApply ->
        AlertDialog(
            onDismissRequest = { pendingTemplateBody = null },
            modifier = Modifier.testTag("teacher_broadcast_replace_confirm_dialog"),
            title = {
                Text(
                    text = "استبدال النص الحالي؟",
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = "يوجد نص مكتوب في الرسالة. هل تريد استبداله بالرسالة السريعة؟",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onApplyTemplate(templateToApply)
                        pendingTemplateBody = null
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("teacher_broadcast_replace_confirm"),
                ) {
                    Text("استبدال")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingTemplateBody = null },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("teacher_broadcast_replace_cancel"),
                ) {
                    Text("إبقاء النص")
                }
            },
        )
    }
}

private fun formatRecipientsCount(count: Int): String = when (count) {
    1 -> "1 مستلم"
    2 -> "مستلمان"
    in 3..10 -> "$count مستلمين"
    else -> "$count مستلم"
}

@Composable
private fun EmptyInboxState() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Default.ChatBubbleOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "لا توجد محادثات بعد",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "عندما يفتح ولي الأمر قناة تواصل معك من مدار فاملي ستظهر هنا، ويمكن للطالب المشاركة إذا سمح ولي الأمر بذلك.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun MessagingLoadingPlaceholder(
    text: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(22.dp),
            strokeWidth = 2.dp,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
