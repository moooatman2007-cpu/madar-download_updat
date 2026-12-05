package com.example.ui.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.core.model.Student
import com.example.ui.theme.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun DetailedReportsSectionHeaderAndTabs(
    uiState: ReportsUiState,
    viewModel: ReportsViewModel,
    onShowDatePicker: () -> Unit,
    onShowDateRangePicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedTabIndex = when {
        uiState.isMonthlyReportMode -> 3
        uiState.selectedTab == ReportsTab.GROUP_DAILY -> 0
        uiState.selectedTab == ReportsTab.GRADE_DAILY -> 1
        uiState.selectedTab == ReportsTab.STUDENT -> 2
        uiState.selectedTab == ReportsTab.TEACHER_DAILY -> 4
        uiState.selectedTab == ReportsTab.TOP_STUDENTS -> 5
        else -> 0
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("detailed_reports_section"),
        verticalArrangement = Arrangement.spacedBy(Dimens.Spacing10)
    ) {
        Text(
            text = "التقارير التفصيلية",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black),
            color = MaterialTheme.colorScheme.onSurface
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(Dimens.Radius16),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                ScrollableTabRow(
                    selectedTabIndex = selectedTabIndex,
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = PrimaryIndigo,
                    edgePadding = 8.dp
                ) {
                    Tab(
                        selected = uiState.selectedTab == ReportsTab.GROUP_DAILY && !uiState.isMonthlyReportMode,
                        onClick = {
                            viewModel.setMonthlyReportMode(false)
                            viewModel.selectTab(ReportsTab.GROUP_DAILY)
                        },
                        text = { Text("المجموعات", fontWeight = FontWeight.Bold) },
                        modifier = Modifier.testTag("tab_groups")
                    )
                    Tab(
                        selected = uiState.selectedTab == ReportsTab.GRADE_DAILY && !uiState.isMonthlyReportMode,
                        onClick = {
                            viewModel.setMonthlyReportMode(false)
                            viewModel.selectTab(ReportsTab.GRADE_DAILY)
                        },
                        text = { Text("الصفوف", fontWeight = FontWeight.Bold) },
                        modifier = Modifier.testTag("tab_grades")
                    )
                    Tab(
                        selected = uiState.selectedTab == ReportsTab.STUDENT && !uiState.isMonthlyReportMode,
                        onClick = {
                            viewModel.setMonthlyReportMode(false)
                            viewModel.selectTab(ReportsTab.STUDENT)
                        },
                        text = { Text("الطلاب", fontWeight = FontWeight.Bold) },
                        modifier = Modifier.testTag("tab_students")
                    )
                    Tab(
                        selected = uiState.isMonthlyReportMode,
                        onClick = { viewModel.setMonthlyReportMode(true) },
                        text = { Text("التقرير الشهري", fontWeight = FontWeight.Bold) },
                        modifier = Modifier.testTag("tab_monthly")
                    )
                    Tab(
                        selected = uiState.selectedTab == ReportsTab.TEACHER_DAILY && !uiState.isMonthlyReportMode,
                        onClick = {
                            viewModel.setMonthlyReportMode(false)
                            viewModel.selectTab(ReportsTab.TEACHER_DAILY)
                        },
                        text = { Text("يوم المعلم", fontWeight = FontWeight.Bold) },
                        modifier = Modifier.testTag("tab_teacher_day")
                    )
                    Tab(
                        selected = uiState.selectedTab == ReportsTab.TOP_STUDENTS && !uiState.isMonthlyReportMode,
                        onClick = {
                            viewModel.setMonthlyReportMode(false)
                            viewModel.selectTab(ReportsTab.TOP_STUDENTS)
                        },
                        text = { Text("الأوائل والإحصائيات", fontWeight = FontWeight.Bold) },
                        modifier = Modifier.testTag("tab_top_students")
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                // Strictly Contextual Filters: ONLY controls needed by the active tab
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(Dimens.Spacing12),
                    verticalArrangement = Arrangement.spacedBy(Dimens.Spacing8)
                ) {
                    when {
                        uiState.isMonthlyReportMode -> {
                            MonthlySelectionFiltersBlock(uiState = uiState, viewModel = viewModel)
                        }
                        uiState.selectedTab == ReportsTab.GROUP_DAILY -> {
                            GroupSelectionDropdown(uiState = uiState, viewModel = viewModel)
                            GroupModeAndDateRow(
                                uiState = uiState,
                                viewModel = viewModel,
                                onPickDate = onShowDatePicker
                            )
                        }
                        uiState.selectedTab == ReportsTab.GRADE_DAILY -> {
                            GradeSelectionDropdown(uiState = uiState, viewModel = viewModel)
                            CompactDateBar(
                                selectedDate = uiState.selectedDate,
                                onPrevious = viewModel::previousDay,
                                onNext = viewModel::nextDay,
                                onPickDate = onShowDatePicker,
                                onTodayClick = { viewModel.setSelectedDate(LocalDate.now()) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        uiState.selectedTab == ReportsTab.STUDENT -> {
                            StudentSelectionDropdown(
                                students = uiState.students,
                                selectedStudentId = uiState.selectedStudentId,
                                onSelectStudent = viewModel::selectStudent
                            )
                            PeriodRangeBar(
                                startDate = uiState.startDate,
                                endDate = uiState.endDate,
                                onPickRange = onShowDateRangePicker
                            )
                        }
                        uiState.selectedTab == ReportsTab.TEACHER_DAILY -> {
                            CompactDateBar(
                                selectedDate = uiState.selectedDate,
                                onPrevious = viewModel::previousDay,
                                onNext = viewModel::nextDay,
                                onPickDate = onShowDatePicker,
                                onTodayClick = { viewModel.setSelectedDate(LocalDate.now()) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        uiState.selectedTab == ReportsTab.TOP_STUDENTS -> {
                            TopStudentsContextualFilters(
                                uiState = uiState,
                                viewModel = viewModel,
                                onPickRange = onShowDateRangePicker
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthlySelectionFiltersBlock(
    uiState: ReportsUiState,
    viewModel: ReportsViewModel
) {
    var gradeExpanded by remember { mutableStateOf(false) }
    var groupExpanded by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                .padding(horizontal = 6.dp, vertical = 4.dp)
                .testTag("monthly_month_year_bar"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = {
                    val prev = LocalDate.of(uiState.selectedYear, uiState.selectedMonth, 1).minusMonths(1)
                    viewModel.selectMonthYear(prev.year, prev.monthValue)
                },
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "الشهر السابق")
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.CalendarMonth, null, tint = VioletPurple, modifier = Modifier.size(18.dp))
                Text(
                    text = "شهر ${uiState.selectedMonth} / ${uiState.selectedYear}",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                )
            }

            IconButton(
                onClick = {
                    val next = LocalDate.of(uiState.selectedYear, uiState.selectedMonth, 1).plusMonths(1)
                    viewModel.selectMonthYear(next.year, next.monthValue)
                },
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "الشهر التالي")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val selectedGradeName = uiState.grades.find { it.id == uiState.monthlyGradeFilterId }?.name ?: "كل الصفوف"
            ExposedDropdownMenuBox(
                expanded = gradeExpanded,
                onExpandedChange = { gradeExpanded = it },
                modifier = Modifier.weight(1f)
            ) {
                OutlinedTextField(
                    value = selectedGradeName,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("الصف") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = gradeExpanded) },
                    modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true).fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    singleLine = true
                )
                ExposedDropdownMenu(expanded = gradeExpanded, onDismissRequest = { gradeExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("كل الصفوف") },
                        onClick = { viewModel.selectMonthlyGradeFilter(null); gradeExpanded = false }
                    )
                    uiState.grades.forEach { grade ->
                        DropdownMenuItem(
                            text = { Text(grade.name) },
                            onClick = { viewModel.selectMonthlyGradeFilter(grade.id); gradeExpanded = false }
                        )
                    }
                }
            }

            val availableGroups = remember(uiState.groups, uiState.monthlyGradeFilterId) {
                if (uiState.monthlyGradeFilterId == null) uiState.groups
                else uiState.groups.filter { it.gradeId == uiState.monthlyGradeFilterId }
            }
            val selectedGroupName = availableGroups.find { it.id == uiState.monthlyGroupFilterId }?.name ?: "كل المجموعات"

            ExposedDropdownMenuBox(
                expanded = groupExpanded,
                onExpandedChange = { groupExpanded = it },
                modifier = Modifier.weight(1f)
            ) {
                OutlinedTextField(
                    value = selectedGroupName,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("المجموعة") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = groupExpanded) },
                    modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true).fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    singleLine = true
                )
                ExposedDropdownMenu(expanded = groupExpanded, onDismissRequest = { groupExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("كل المجموعات") },
                        onClick = { viewModel.selectMonthlyGroupFilter(null); groupExpanded = false }
                    )
                    availableGroups.forEach { group ->
                        DropdownMenuItem(
                            text = { Text(group.name) },
                            onClick = { viewModel.selectMonthlyGroupFilter(group.id); groupExpanded = false }
                        )
                    }
                }
            }
        }

        StudentSelectionDropdown(
            students = uiState.monthlyFilteredStudents,
            selectedStudentId = uiState.selectedStudentId,
            onSelectStudent = viewModel::selectStudent
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroupSelectionDropdown(uiState: ReportsUiState, viewModel: ReportsViewModel) {
    var expanded by remember { mutableStateOf(false) }
    val currentGroup = uiState.groups.find { it.id == uiState.selectedGroupId }
    val groupGradeName = uiState.grades.find { it.id == currentGroup?.gradeId }?.name ?: ""
    val displayText = if (currentGroup != null) "${currentGroup.name} ($groupGradeName)" else "اختر المجموعة"

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = Modifier.testTag("filter_group_dropdown")
    ) {
        OutlinedTextField(
            value = displayText,
            onValueChange = {},
            readOnly = true,
            label = { Text("المجموعة") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true).fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            singleLine = true
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            uiState.groups.forEach { group ->
                val gradeName = uiState.grades.find { it.id == group.gradeId }?.name ?: ""
                DropdownMenuItem(
                    text = { Text("${group.name} - $gradeName") },
                    onClick = { viewModel.selectGroup(group.id); expanded = false }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GradeSelectionDropdown(uiState: ReportsUiState, viewModel: ReportsViewModel) {
    var expanded by remember { mutableStateOf(false) }
    val currentGrade = uiState.grades.find { it.id == uiState.selectedGradeId }
    val displayText = currentGrade?.name ?: "اختر الصف الدراسي"

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = Modifier.testTag("filter_grade_dropdown")
    ) {
        OutlinedTextField(
            value = displayText,
            onValueChange = {},
            readOnly = true,
            label = { Text("الصف الدراسي") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true).fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            singleLine = true
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            uiState.grades.forEach { grade ->
                DropdownMenuItem(
                    text = { Text(grade.name) },
                    onClick = { viewModel.selectGrade(grade.id); expanded = false }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudentSelectionDropdown(
    students: List<Student>,
    selectedStudentId: String?,
    onSelectStudent: (String?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val currentStudent = students.find { it.studentId == selectedStudentId }
    val displayText = currentStudent?.fullName ?: if (students.isEmpty()) "لا يوجد طلاب ضمن الفلتر" else "اختر الطالب"

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (students.isNotEmpty()) expanded = it },
        modifier = Modifier.testTag("filter_student_dropdown")
    ) {
        OutlinedTextField(
            value = displayText,
            onValueChange = {},
            readOnly = true,
            label = { Text("الطالب") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true).fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            singleLine = true
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            students.forEach { student ->
                DropdownMenuItem(
                    text = { Text(student.fullName) },
                    onClick = { onSelectStudent(student.studentId); expanded = false }
                )
            }
        }
    }
}

@Composable
private fun GroupModeAndDateRow(
    uiState: ReportsUiState,
    viewModel: ReportsViewModel,
    onPickDate: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(GroupReportMode.PERIOD, GroupReportMode.DAILY).forEach { mode ->
                val isSelected = uiState.groupReportMode == mode
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isSelected) PrimaryIndigo else Color.Transparent,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { viewModel.setGroupReportMode(mode) }
                ) {
                    Text(
                        text = mode.labelAr,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
        }

        if (uiState.groupReportMode == GroupReportMode.PERIOD) {
            PeriodQuickChipsRow(uiState = uiState, viewModel = viewModel)
        } else {
            CompactDateBar(
                selectedDate = uiState.selectedDate,
                onPrevious = viewModel::previousDay,
                onNext = viewModel::nextDay,
                onPickDate = onPickDate,
                onTodayClick = { viewModel.setSelectedDate(LocalDate.now()) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun TopStudentsContextualFilters(
    uiState: ReportsUiState,
    viewModel: ReportsViewModel,
    onPickRange: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(
                TopStudentsMode.CLASS to "أوائل الصف",
                TopStudentsMode.GROUP to "أوائل المجموعة"
            ).forEach { (mode, label) ->
                val isSelected = uiState.topStudentsMode == mode
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isSelected) PrimaryIndigo else Color.Transparent,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { viewModel.setTopStudentsMode(mode) }
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
        }

        if (uiState.topStudentsMode == TopStudentsMode.CLASS) {
            GradeSelectionDropdown(uiState = uiState, viewModel = viewModel)
        } else {
            GroupSelectionDropdown(uiState = uiState, viewModel = viewModel)
        }

        PeriodRangeBar(startDate = uiState.startDate, endDate = uiState.endDate, onPickRange = onPickRange)
    }
}

@Composable
private fun PeriodQuickChipsRow(uiState: ReportsUiState, viewModel: ReportsViewModel) {
    val today = LocalDate.now()
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = uiState.startDate == today.minusDays(30),
            onClick = { viewModel.setDateRange(today.minusDays(30), today) },
            label = { Text("30 يوم", style = MaterialTheme.typography.labelSmall) }
        )
        FilterChip(
            selected = uiState.startDate == today.minusDays(7),
            onClick = { viewModel.setDateRange(today.minusDays(7), today) },
            label = { Text("7 أيام", style = MaterialTheme.typography.labelSmall) }
        )
        FilterChip(
            selected = uiState.startDate == today.withDayOfMonth(1),
            onClick = { viewModel.setDateRange(today.withDayOfMonth(1), today) },
            label = { Text("هذا الشهر", style = MaterialTheme.typography.labelSmall) }
        )
    }
}

@Composable
private fun PeriodRangeBar(
    startDate: LocalDate,
    endDate: LocalDate,
    onPickRange: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPickRange)
            .testTag("filter_period_range_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.DateRange, null, modifier = Modifier.size(16.dp), tint = PrimaryIndigo)
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = "الفترة: $startDate — $endDate", style = MaterialTheme.typography.labelMedium)
            }
            Text(text = "تغيير الفترة", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = PrimaryIndigo)
        }
    }
}

@Composable
fun CompactDateBar(
    selectedDate: LocalDate,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onPickDate: () -> Unit,
    onTodayClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isToday = selectedDate == LocalDate.now()
    val formattedDate = remember(selectedDate) {
        val formatter = DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.forLanguageTag("ar"))
        selectedDate.format(formatter)
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .testTag("filter_daily_date_bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = onNext, modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "اليوم التالي", modifier = Modifier.size(18.dp))
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onPickDate)
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(14.dp), tint = PrimaryIndigo)
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = formattedDate, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface)
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!isToday) {
                Text(
                    text = "اليوم",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = PrimaryIndigo,
                    modifier = Modifier.clickable(onClick = onTodayClick).padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
            IconButton(onClick = onPrevious, modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "اليوم السابق", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun HeaderMetric(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black), color = color)
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f))
    }
}

@Composable
fun PillMetric(label: String, count: Int, color: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.1f),
        border = BorderStroke(0.5.dp, color.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = color)
            Text("$count", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = color)
        }
    }
}

@Composable
fun ReportMetricCard(
    title: String,
    value: String,
    subtitle: String,
    color: Color,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(32.dp).clip(CircleShape).background(color.copy(alpha = 0.1f))
            ) {
                Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Black), color = color)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
fun DetailItem(
    title: String,
    subtitle: String? = null,
    value: String,
    color: Color
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold))
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(text = value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = color)
        }
    }
}

@Composable
fun EmptyState(message: String, icon: ImageVector) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(Dimens.Spacing32),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(12.dp))
        Text(text = message, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.outline)
    }
}
