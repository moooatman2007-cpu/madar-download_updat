package com.example.ui.students

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FilterListOff
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.Student
import com.example.ui.theme.Dimens
import com.example.ui.theme.PrimaryIndigo
import com.example.ui.theme.PrimaryIndigoLight

object StudentBulkSelectionFilter {
    const val NO_GROUP_FILTER_VALUE = "__NO_GROUP__"

    fun availableGroupsForGrade(groups: List<Group>, gradeFilterId: String?): List<Group> {
        return groups.filter { group ->
            group.active && (gradeFilterId == null || group.gradeId == gradeFilterId)
        }
    }

    fun resolveGroupFilterAfterGradeChange(
        groups: List<Group>,
        newGradeFilterId: String?,
        currentGroupFilterId: String?
    ): String? {
        if (currentGroupFilterId == null || currentGroupFilterId == NO_GROUP_FILTER_VALUE) {
            return currentGroupFilterId
        }
        val group = groups.firstOrNull { it.id == currentGroupFilterId && it.active } ?: return null
        return if (newGradeFilterId == null || group.gradeId == newGradeFilterId) currentGroupFilterId else null
    }

    fun filterStudents(
        allStudents: List<Student>,
        query: String,
        gradeFilterId: String?,
        groupFilterId: String?,
        normalizeText: (String) -> String,
        normalizeDigits: (String) -> String
    ): List<Student> {
        val q = normalizeText(query)
        val queryDigits = normalizeDigits(query)
        return allStudents.filter { student ->
            if (student.deletedAt != null) return@filter false
            val matchesGrade = gradeFilterId == null || student.gradeId == gradeFilterId
            val matchesGroup = when (groupFilterId) {
                null -> true
                NO_GROUP_FILTER_VALUE -> student.groupId.isNullOrBlank()
                else -> student.groupId == groupFilterId
            }
            val matchesPhone = queryDigits.isNotEmpty() &&
                (normalizeDigits(student.parentPhone).contains(queryDigits) ||
                    normalizeDigits(student.alternativePhone.orEmpty()).contains(queryDigits))
            val matchesQuery = q.isEmpty() ||
                normalizeText(student.fullName).contains(q) ||
                normalizeText(student.studentCode).contains(q) ||
                matchesPhone
            matchesGrade && matchesGroup && matchesQuery
        }
    }

    /**
     * Toggles selection for the currently visible results ONLY.
     * Preserves selections belonging to students outside [visibleIds].
     */
    fun toggleSelectVisible(selectedIds: Set<String>, visibleIds: Set<String>): Set<String> {
        if (visibleIds.isEmpty()) return selectedIds
        return if (visibleIds.all { it in selectedIds }) {
            selectedIds - visibleIds
        } else {
            selectedIds + visibleIds
        }
    }
}

private data class SelectionDropdownOption(
    val value: String?,
    val label: String,
    val subtitle: String? = null
)

@Composable
fun StudentBulkFilterBar(
    grades: List<Grade>,
    groups: List<Group>,
    gradeMap: Map<String, String>,
    selectedGradeFilterId: String?,
    selectedGroupFilterId: String?,
    filteredCount: Int,
    totalSelectedCount: Int,
    onGradeFilterSelected: (String?) -> Unit,
    onGroupFilterSelected: (String?) -> Unit,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeGroups = remember(groups, selectedGradeFilterId) {
        StudentBulkSelectionFilter.availableGroupsForGrade(groups, selectedGradeFilterId)
    }
    val gradeOptions = remember(grades) {
        listOf(SelectionDropdownOption(null, "كل الصفوف")) +
            grades.map { SelectionDropdownOption(it.id, it.name) }
    }
    val groupOptions = remember(activeGroups, selectedGradeFilterId, gradeMap) {
        val showGradeSubtitle = selectedGradeFilterId == null
        buildList {
            add(SelectionDropdownOption(null, "كل المجموعات"))
            add(SelectionDropdownOption(StudentBulkSelectionFilter.NO_GROUP_FILTER_VALUE, "بدون مجموعة"))
            activeGroups.forEach { group ->
                add(
                    SelectionDropdownOption(
                        value = group.id,
                        label = group.name,
                        subtitle = if (showGradeSubtitle) gradeMap[group.gradeId] else null
                    )
                )
            }
        }
    }

    val selectedGradeLabel = gradeOptions.firstOrNull { it.value == selectedGradeFilterId }?.label ?: "كل الصفوف"
    val selectedGroupLabel = groupOptions.firstOrNull { it.value == selectedGroupFilterId }?.label ?: "كل المجموعات"
    val hasActiveFilter = selectedGradeFilterId != null || selectedGroupFilterId != null

    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.Spacing20, vertical = 4.dp)
            .testTag("student_bulk_filter_bar")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                BulkFilterDropdown(
                    label = "الصف الدراسي",
                    selectedText = selectedGradeLabel,
                    isActive = selectedGradeFilterId != null,
                    options = gradeOptions,
                    selectedValue = selectedGradeFilterId,
                    onSelected = onGradeFilterSelected,
                    testTag = "bulk_filter_grade_dropdown",
                    modifier = Modifier.weight(1f)
                )
                BulkFilterDropdown(
                    label = "المجموعة",
                    selectedText = selectedGroupLabel,
                    isActive = selectedGroupFilterId != null,
                    options = groupOptions,
                    selectedValue = selectedGroupFilterId,
                    onSelected = onGroupFilterSelected,
                    testTag = "bulk_filter_group_dropdown",
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "النتائج: $filteredCount طالب",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("bulk_filter_results_count")
                    )
                    Text(
                        text = "•",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.outline
                    )
                    Text(
                        text = "المحدد: $totalSelectedCount",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = PrimaryIndigo,
                        modifier = Modifier.testTag("bulk_filter_selected_count")
                    )
                }

                if (hasActiveFilter) {
                    TextButton(
                        onClick = onClearFilters,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("bulk_filter_clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.FilterListOff,
                            contentDescription = null,
                            tint = PrimaryIndigo,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "إزالة الفلاتر",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = PrimaryIndigo
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BulkFilterDropdown(
    label: String,
    selectedText: String,
    isActive: Boolean,
    options: List<SelectionDropdownOption>,
    selectedValue: String?,
    onSelected: (String?) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val borderColor = when {
        expanded || isActive -> PrimaryIndigo
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val containerColor = if (isActive) PrimaryIndigoLight.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)

    Box(modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = containerColor,
            border = BorderStroke(if (expanded || isActive) 1.5.dp else 1.dp, borderColor),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clickable { expanded = true }
                .testTag(testTag)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isActive) PrimaryIndigo else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = selectedText,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                        color = if (isActive) PrimaryIndigo else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = if (expanded || isActive) PrimaryIndigo else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            shadowElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            options.forEach { option ->
                val isSelected = option.value == selectedValue
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (isSelected) PrimaryIndigo else MaterialTheme.colorScheme.onSurface
                            )
                            if (!option.subtitle.isNullOrBlank()) {
                                Text(
                                    text = option.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = PrimaryIndigo,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else null,
                    modifier = Modifier
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .background(
                            color = if (isSelected) PrimaryIndigoLight.copy(alpha = 0.7f) else Color.Transparent,
                            shape = RoundedCornerShape(10.dp)
                        ),
                    onClick = {
                        onSelected(option.value)
                        expanded = false
                    }
                )
            }
        }
    }
}
