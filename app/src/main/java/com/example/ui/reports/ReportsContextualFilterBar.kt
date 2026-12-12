package com.example.ui.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.PrimaryIndigo
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun ReportsContextualFilterBar(
    uiState: ReportsUiState,
    viewModel: ReportsViewModel,
    onShowDatePicker: () -> Unit,
    onShowDateRangePicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("reports_contextual_filter_bar"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when (uiState.selectedSection) {
            ReportsSection.ATTENDANCE -> {
                AttendanceSubTabRow(
                    selectedSubTab = uiState.selectedAttendanceSubTab,
                    onSelectSubTab = viewModel::selectAttendanceSubTab
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (uiState.selectedAttendanceSubTab == AttendanceSubTab.GROUP &&
                        uiState.groupReportMode == GroupReportMode.PERIOD
                    ) {
                        FilterActionChip(
                            icon = Icons.Default.DateRange,
                            label = "${uiState.startDate} → ${uiState.endDate}",
                            onClick = onShowDateRangePicker
                        )
                    } else {
                        FilterActionChip(
                            icon = Icons.Default.CalendarToday,
                            label = if (uiState.selectedDate == LocalDate.now()) "اليوم (${uiState.selectedDate})" else uiState.selectedDate.toString(),
                            onClick = onShowDatePicker
                        )
                    }

                    if (uiState.selectedAttendanceSubTab == AttendanceSubTab.GROUP) {
                        ModeToggleChip(
                            label = if (uiState.groupReportMode == GroupReportMode.PERIOD) "فترة زمنية" else "يومي",
                            isSelected = true,
                            onClick = {
                                val next = if (uiState.groupReportMode == GroupReportMode.PERIOD) {
                                    GroupReportMode.DAILY
                                } else {
                                    GroupReportMode.PERIOD
                                }
                                viewModel.setGroupReportMode(next)
                            }
                        )
                        DropdownSelectorChip(
                            icon = Icons.Default.Groups,
                            placeholder = "اختر مجموعة",
                            selectedLabel = uiState.groups.find { it.id == uiState.selectedGroupId }?.name,
                            options = uiState.groups.map { it.id to it.name },
                            onSelect = viewModel::selectGroup
                        )
                    } else if (uiState.selectedAttendanceSubTab == AttendanceSubTab.GRADE) {
                        DropdownSelectorChip(
                            icon = Icons.Default.School,
                            placeholder = "اختر صفًا",
                            selectedLabel = uiState.grades.find { it.id == uiState.selectedGradeId }?.name,
                            options = uiState.grades.map { it.id to it.name },
                            onSelect = viewModel::selectGrade
                        )
                    }
                }
            }

            ReportsSection.PERFORMANCE -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterActionChip(
                        icon = Icons.Default.DateRange,
                        label = "${uiState.startDate} → ${uiState.endDate}",
                        onClick = onShowDateRangePicker
                    )
                    QuickPresetChip("هذا الشهر") {
                        val ym = YearMonth.now()
                        viewModel.setDateRange(ym.atDay(1), ym.atEndOfMonth())
                    }
                    QuickPresetChip("آخر 30 يومًا") {
                        val today = LocalDate.now()
                        viewModel.setDateRange(today.minusDays(29), today)
                    }
                    QuickPresetChip("هذه السنة") {
                        val today = LocalDate.now()
                        viewModel.setDateRange(LocalDate.of(today.year, 1, 1), today)
                    }
                }
            }

            ReportsSection.STUDENTS -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DropdownSelectorChip(
                        icon = Icons.Default.Person,
                        placeholder = "اختر طالبًا",
                        selectedLabel = uiState.students.find { it.studentId == uiState.selectedStudentId }?.fullName,
                        options = uiState.students.sortedBy { it.fullName }.map { it.studentId to it.fullName },
                        onSelect = viewModel::selectStudent
                    )
                    FilterActionChip(
                        icon = Icons.Default.DateRange,
                        label = "${uiState.startDate} → ${uiState.endDate}",
                        onClick = onShowDateRangePicker
                    )
                }
            }

            ReportsSection.TOP_AND_AT_RISK -> {
                TopRiskSubTabRow(
                    selectedSubTab = uiState.selectedTopRiskSubTab,
                    onSelectSubTab = viewModel::selectTopRiskSubTab
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterActionChip(
                        icon = Icons.Default.DateRange,
                        label = "${uiState.startDate} → ${uiState.endDate}",
                        onClick = onShowDateRangePicker
                    )
                    if (uiState.selectedTopRiskSubTab == TopRiskSubTab.TOP) {
                        ModeToggleChip(
                            label = "حسب الصف",
                            isSelected = uiState.topStudentsMode == TopStudentsMode.CLASS,
                            onClick = { viewModel.setTopStudentsMode(TopStudentsMode.CLASS) }
                        )
                        ModeToggleChip(
                            label = "حسب المجموعة",
                            isSelected = uiState.topStudentsMode == TopStudentsMode.GROUP,
                            onClick = { viewModel.setTopStudentsMode(TopStudentsMode.GROUP) }
                        )
                        if (uiState.topStudentsMode == TopStudentsMode.CLASS) {
                            DropdownSelectorChip(
                                icon = Icons.Default.School,
                                placeholder = "اختر صفًا",
                                selectedLabel = uiState.grades.find { it.id == uiState.selectedGradeId }?.name,
                                options = uiState.grades.map { it.id to it.name },
                                onSelect = viewModel::selectGrade
                            )
                        } else {
                            DropdownSelectorChip(
                                icon = Icons.Default.Groups,
                                placeholder = "اختر مجموعة",
                                selectedLabel = uiState.groups.find { it.id == uiState.selectedGroupId }?.name,
                                options = uiState.groups.map { it.id to it.name },
                                onSelect = viewModel::selectGroup
                            )
                        }
                    }
                }
            }

            ReportsSection.FINANCE -> {
                MonthYearStepperRow(
                    year = uiState.selectedYear,
                    month = uiState.selectedMonth,
                    onSelectMonthYear = viewModel::selectMonthYear
                )
            }

            ReportsSection.MONTHLY_EXPORT -> {
                MonthYearStepperRow(
                    year = uiState.selectedYear,
                    month = uiState.selectedMonth,
                    onSelectMonthYear = viewModel::selectMonthYear
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DropdownSelectorChip(
                        icon = Icons.Default.School,
                        placeholder = "كل الصفوف",
                        selectedLabel = uiState.grades.find { it.id == uiState.monthlyGradeFilterId }?.name,
                        options = listOf("" to "كل الصفوف") + uiState.grades.map { it.id to it.name },
                        onSelect = { id -> viewModel.selectMonthlyGradeFilter(id.takeIf { it.isNotBlank() }) }
                    )
                    DropdownSelectorChip(
                        icon = Icons.Default.Groups,
                        placeholder = "كل المجموعات",
                        selectedLabel = uiState.groups.find { it.id == uiState.monthlyGroupFilterId }?.name,
                        options = listOf("" to "كل المجموعات") + uiState.groups
                            .filter { uiState.monthlyGradeFilterId == null || it.gradeId == uiState.monthlyGradeFilterId }
                            .map { it.id to it.name },
                        onSelect = { id -> viewModel.selectMonthlyGroupFilter(id.takeIf { it.isNotBlank() }) }
                    )
                    DropdownSelectorChip(
                        icon = Icons.Default.Person,
                        placeholder = "اختر طالبًا",
                        selectedLabel = uiState.students.find { it.studentId == uiState.selectedStudentId }?.fullName,
                        options = uiState.monthlyFilteredStudents.map { it.studentId to it.fullName },
                        onSelect = viewModel::selectStudent
                    )
                }
            }
        }
    }
}

@Composable
private fun AttendanceSubTabRow(
    selectedSubTab: AttendanceSubTab,
    onSelectSubTab: (AttendanceSubTab) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AttendanceSubTab.entries.forEach { tab ->
            val selected = selectedSubTab == tab
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelectSubTab(tab) }
                    .testTag("attendance_subtab_${tab.name.lowercase()}"),
                shape = RoundedCornerShape(12.dp),
                color = if (selected) PrimaryIndigo.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    1.dp,
                    if (selected) PrimaryIndigo.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                    Text(
                        text = tab.titleAr,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) PrimaryIndigo else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun TopRiskSubTabRow(
    selectedSubTab: TopRiskSubTab,
    onSelectSubTab: (TopRiskSubTab) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        TopRiskSubTab.entries.forEach { tab ->
            val selected = selectedSubTab == tab
            Surface(
                modifier = Modifier
                    .defaultMinSize(minHeight = 38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelectSubTab(tab) }
                    .testTag("top_risk_subtab_${tab.name.lowercase()}"),
                shape = RoundedCornerShape(12.dp),
                color = if (selected) PrimaryIndigo.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    1.dp,
                    if (selected) PrimaryIndigo.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(
                        text = tab.titleAr,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) PrimaryIndigo else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthYearStepperRow(
    year: Int,
    month: Int,
    onSelectMonthYear: (Int, Int) -> Unit
) {
    val arabicMonths = listOf(
        "يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو",
        "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"
    )
    val ym = YearMonth.of(year, month.coerceIn(1, 12))
    val label = "${arabicMonths.getOrElse(ym.monthValue - 1) { "$month" }} ${ym.year}"

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = {
                    val prev = ym.minusMonths(1)
                    onSelectMonthYear(prev.year, prev.monthValue)
                },
                modifier = Modifier.size(44.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "الشهر السابق")
            }
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            IconButton(
                onClick = {
                    val next = ym.plusMonths(1)
                    onSelectMonthYear(next.year, next.monthValue)
                },
                modifier = Modifier.size(44.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "الشهر التالي")
            }
        }
    }
}

@Composable
private fun FilterActionChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = PrimaryIndigo, modifier = Modifier.size(16.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun QuickPresetChip(
    label: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ModeToggleChip(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) PrimaryIndigo else MaterialTheme.colorScheme.surfaceContainerLow,
        border = if (isSelected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun DropdownSelectorChip(
    icon: ImageVector,
    placeholder: String,
    selectedLabel: String?,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Surface(
            modifier = Modifier
                .defaultMinSize(minHeight = 40.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(enabled = options.isNotEmpty()) { expanded = true },
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(icon, contentDescription = null, tint = PrimaryIndigo, modifier = Modifier.size(16.dp))
                Text(
                    text = selectedLabel ?: placeholder,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(2.dp))
                Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { (id, name) ->
                DropdownMenuItem(
                    text = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        expanded = false
                        onSelect(id)
                    }
                )
            }
        }
    }
}
