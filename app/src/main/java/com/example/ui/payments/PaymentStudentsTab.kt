package com.example.ui.payments

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.components.EducationalStagePickerField
import com.example.ui.components.GroupPickerOption
import com.example.ui.components.SearchableGroupPickerField
import com.example.ui.components.filterGradesByStage
import com.example.ui.components.filterGroupsByStageAndGrade
import com.example.ui.components.formatGroupSchedule
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningLight
import com.example.ui.theme.DangerRed
import com.example.ui.theme.DangerRedLight
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.EmeraldGreenLight

@Composable
internal fun PaymentStudentsTab(
    state: PaymentManagementUiState,
    onSearchChange: (String) -> Unit,
    onSelectStage: (String?) -> Unit,
    onSelectGrade: (String?) -> Unit,
    onSelectGroup: (String?) -> Unit,
    onSelectStatusFilter: (PaymentStatusFilter) -> Unit,
    onToggleOverdueOnly: () -> Unit,
    onRequestRecordPayment: (PaymentCollectionRow) -> Unit,
    onSelectSubscriptionStage: (String?) -> Unit,
    onSelectSubscriptionGrade: (String?) -> Unit,
    onSubscriptionFeeChange: (String) -> Unit,
    onApplyGradeFee: () -> Unit,
    modifier: Modifier = Modifier
) {
    var gradeMenu by remember { mutableStateOf(false) }

    val availableGrades = remember(state.grades, state.selectedStage) {
        filterGradesByStage(state.grades, state.selectedStage)
    }
    val stageGradeIds = remember(availableGrades) { availableGrades.map { it.id }.toSet() }
    val availableGroups = remember(state.groups, state.grades, state.selectedStage, state.selectedGradeId) {
        filterGroupsByStageAndGrade(
            groups = state.groups,
            grades = state.grades,
            selectedStage = state.selectedStage,
            selectedGradeId = state.selectedGradeId
        )
    }
    val gradeNameMap = remember(state.grades) { state.grades.associate { it.id to it.name } }
    val studentCountByGroup = remember(state.students) {
        state.students.filter { it.groupId != null }.groupingBy { it.groupId!! }.eachCount()
    }
    val groupPickerOptions = remember(availableGroups, gradeNameMap, studentCountByGroup, state.groupDays) {
        availableGroups
            .sortedWith(compareBy<com.example.core.model.Group> { gradeNameMap[it.gradeId].orEmpty() }.thenBy { it.name })
            .map { group ->
                GroupPickerOption(
                    group = group,
                    gradeName = gradeNameMap[group.gradeId] ?: "صف غير محدد",
                    studentCount = studentCountByGroup[group.id] ?: 0,
                    scheduleText = formatGroupSchedule(group, state.groupDays)
                )
            }
    }

    val query = state.searchQuery.trim()
    val filteredRows = remember(
        state.rows,
        state.selectedStage,
        stageGradeIds,
        state.selectedGradeId,
        state.selectedGroupId,
        state.selectedStatusFilter,
        state.showOverdueOnly,
        query
    ) {
        state.rows.filter { row ->
            val matchesStage = state.selectedStage == null || row.student.gradeId in stageGradeIds
            val matchesGrade = state.selectedGradeId == null || row.student.gradeId == state.selectedGradeId
            val matchesGroup = state.selectedGroupId == null || row.groupId == state.selectedGroupId
            val rowStatus = classifyStudentPayment(row)
            val matchesOverdue = !state.showOverdueOnly || (row.dueAmount > 0.0 && row.remainingAmount > 0.0001)
            val matchesStatus = when (state.selectedStatusFilter) {
                PaymentStatusFilter.ALL -> true
                PaymentStatusFilter.UNPAID -> rowStatus == StudentPaymentStatus.UNPAID
                PaymentStatusFilter.PARTIAL -> rowStatus == StudentPaymentStatus.PARTIAL
                PaymentStatusFilter.PAID -> rowStatus == StudentPaymentStatus.PAID
                PaymentStatusFilter.NO_DUE -> rowStatus == StudentPaymentStatus.NO_DUE || rowStatus == StudentPaymentStatus.ZERO_SUBSCRIPTION
            }
            val matchesSearch = query.isBlank() ||
                row.student.fullName.contains(query, ignoreCase = true) ||
                row.gradeName.contains(query, ignoreCase = true) ||
                row.groupName.contains(query, ignoreCase = true)
            matchesStage && matchesGrade && matchesGroup && matchesOverdue && matchesStatus && matchesSearch
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("payments_students_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "grade_monthly_subscription_section") {
            GradeSubscriptionSection(
                state = state,
                onSelectStage = onSelectSubscriptionStage,
                onSelectGrade = onSelectSubscriptionGrade,
                onFeeChange = onSubscriptionFeeChange,
                onApply = onApplyGradeFee
            )
        }

        item(key = "students_search_and_filters") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("ابحث باسم الطالب...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { onSearchChange("") },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "مسح البحث")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("payments_student_search")
                )


                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { gradeMenu = true },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("payments_grade_filter")
                    ) {
                        Text(
                            text = availableGrades.firstOrNull { it.id == state.selectedGradeId }?.name ?: "كل الصفوف",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(Icons.Default.ArrowDropDown, contentDescription = "اختيار الصف")
                    }
                    DropdownMenu(expanded = gradeMenu, onDismissRequest = { gradeMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("كل الصفوف") },
                            onClick = { onSelectGrade(null); gradeMenu = false }
                        )
                        availableGrades.forEach { grade ->
                            DropdownMenuItem(
                                text = { Text(grade.name) },
                                onClick = { onSelectGrade(grade.id); gradeMenu = false }
                            )
                        }
                    }
                }

                SearchableGroupPickerField(
                    options = groupPickerOptions,
                    selectedGroupId = state.selectedGroupId,
                    onSelectGroup = onSelectGroup,
                    allowNoneOption = true,
                    noneOptionLabel = "كل المجموعات",
                    label = "المجموعة",
                    fieldTestTag = "payments_group_filter",
                    searchTestTag = "payments_group_search_input"
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = state.showOverdueOnly,
                        onClick = onToggleOverdueOnly,
                        label = { Text("المتأخرين فقط") },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("payments_overdue_filter")
                    )
                    PaymentStatusFilter.entries.forEach { statusFilter ->
                        val selected = !state.showOverdueOnly && state.selectedStatusFilter == statusFilter
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectStatusFilter(statusFilter) },
                            label = { Text(statusFilter.label) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("payments_status_filter_${statusFilter.name.lowercase()}")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${filteredRows.size} طالب",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!state.isDuesSyncedFromCloud) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudQueue,
                                contentDescription = null,
                                tint = AmberWarning,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "بعض المستحقات بانتظار المزامنة",
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberWarning
                            )
                        }
                    }
                }
            }
        }

        if (!state.isLoading && filteredRows.isEmpty()) {
            item(key = "students_empty") {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("لا توجد نتائج مطابقة", fontWeight = FontWeight.Bold)
                        Text(
                            "جرّب تغيير البحث أو إزالة الفلاتر لعرض جميع الطلاب.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filteredRows, key = { it.student.studentId }) { row ->
                StudentPaymentCard(
                    row = row,
                    busy = state.isProcessing,
                    onPayment = { onRequestRecordPayment(row) }
                )
            }
        }
    }
}

@Composable
private fun GradeSubscriptionSection(
    state: PaymentManagementUiState,
    onSelectStage: (String?) -> Unit,
    onSelectGrade: (String?) -> Unit,
    onFeeChange: (String) -> Unit,
    onApply: () -> Unit
) {
    var subscriptionGradeMenu by remember { mutableStateOf(false) }
    val availableStages = state.availableStages
    val subGrades = filterGradesByStage(state.grades, state.selectedSubscriptionStage)
    val currentFeeObj = state.selectedSubscriptionGradeId?.let { state.gradeFees[it] }
    val activeCount = state.selectedSubscriptionGradeId?.let { gId ->
        state.students.filter { it.gradeId == gId && it.deletedAt == null }.size
    } ?: 0

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("grade_subscription_section")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "اشتراك الصف لهذا الشهر",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                val periodName = state.period.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.forLanguageTag("ar")) + " " + state.period.year
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = periodName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            EducationalStagePickerField(
                stages = availableStages,
                selectedStage = state.selectedSubscriptionStage,
                onSelectStage = onSelectStage,
                label = "المرحلة التعليمية",
                fieldTestTag = "sub_stage_picker"
            )

            Box(modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { subscriptionGradeMenu = true },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("sub_grade_picker")
                ) {
                    Text(
                        text = subGrades.firstOrNull { it.id == state.selectedSubscriptionGradeId }?.name ?: "اختر الصف الدراسي",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                }
                DropdownMenu(expanded = subscriptionGradeMenu, onDismissRequest = { subscriptionGradeMenu = false }) {
                    subGrades.forEach { grade ->
                        DropdownMenuItem(
                            text = { Text(grade.name) },
                            onClick = { onSelectGrade(grade.id); subscriptionGradeMenu = false }
                        )
                    }
                }
            }

            if (state.selectedSubscriptionGradeId != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "الطلاب النشطون: $activeCount طالب",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    currentFeeObj?.let {
                        Text(
                            text = "المسجل حالياً: ${formatMoneyPlain(it.monthlyFee)} ج.م",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = state.subscriptionFeeInput,
                    onValueChange = onFeeChange,
                    label = { Text("قيمة الاشتراك الشهري (ج.م)") },
                    placeholder = { Text("0 = بدون اشتراك") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sub_fee_input")
                )

                Button(
                    onClick = onApply,
                    enabled = !state.isApplyingGradeFee && state.selectedSubscriptionGradeId != null,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 52.dp)
                        .testTag("sub_save_apply_btn")
                ) {
                    if (state.isApplyingGradeFee) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Text("حفظ وتطبيق", fontWeight = FontWeight.Bold)
                    }
                }
            }

            state.gradeFeesMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldGreen,
                    fontWeight = FontWeight.Bold
                )
            }
            state.gradeFeesError?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.labelSmall,
                    color = DangerRed,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun StudentPaymentCard(
    row: PaymentCollectionRow,
    busy: Boolean,
    onPayment: () -> Unit
) {
    val avatar = remember(row.student.fullName) { studentAvatarStyle(row.student.fullName) }
    val status = classifyStudentPayment(row)
    val (statusBg, statusFg) = when (status) {
        StudentPaymentStatus.PAID -> EmeraldGreenLight to EmeraldGreen
        StudentPaymentStatus.PARTIAL -> AmberWarningLight to AmberWarning
        StudentPaymentStatus.UNPAID -> DangerRedLight to DangerRed
        StudentPaymentStatus.NO_DUE,
        StudentPaymentStatus.ZERO_SUBSCRIPTION -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.testTag("student_payment_card_" + row.student.studentId)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(avatar.background),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = avatar.initials,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = avatar.content
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = row.student.fullName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${row.gradeName} • ${row.groupName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = statusBg
                ) {
                    Text(
                        text = status.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = statusFg,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            if (row.isPendingCloudSync || row.priorOverdueAmount > 0.0001) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (row.isPendingCloudSync) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = AmberWarningLight
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.CloudQueue, contentDescription = null, tint = AmberWarning, modifier = Modifier.size(13.dp))
                                Text(
                                    text = "محلي • بانتظار المزامنة",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmberWarning,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    if (row.priorOverdueAmount > 0.0001) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = DangerRedLight
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.WarningAmber, contentDescription = null, tint = DangerRed, modifier = Modifier.size(13.dp))
                                Text(
                                    text = "متأخرات أشهر سابقة: ${formatMoneyPlain(row.priorOverdueAmount)} ج.م",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = DangerRed,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StudentAmountTile(
                    label = "المستحق",
                    value = formatMoneyPlain(row.dueAmount),
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                StudentAmountTile(
                    label = "المدفوع",
                    value = formatMoneyPlain(row.paidAmount),
                    valueColor = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
                StudentAmountTile(
                    label = "المتبقي",
                    value = formatMoneyPlain(row.remainingAmount),
                    valueColor = if (row.remainingAmount > 0.0001) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
            }

            Button(
                onClick = onPayment,
                enabled = !busy && row.remainingAmount > 0.0001,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("record_payment_btn_" + row.student.studentId)
            ) {
                Icon(
                    imageVector = Icons.Default.Payments,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("تسجيل دفع", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun StudentAmountTile(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StudentAmountTile(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
