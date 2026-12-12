package com.example.ui.groups

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.ArabicDateTimeFormatter
import com.example.core.model.AttendanceStatus
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.GroupDayMapper
import com.example.core.model.LessonCalendarEngine
import com.example.core.model.LessonSession
import com.example.core.model.Student
import com.example.ui.components.StudentAvatar
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningDark
import com.example.ui.theme.EmeraldGreen
import java.time.LocalDate
import java.time.ZoneId

enum class GroupDetailTab(val labelAr: String) {
    OVERVIEW("نظرة عامة"),
    STUDENTS("الطلاب"),
    SCHEDULE("جدول الحصص"),
    ATTENDANCE("الحضور"),
    COLLECTIONS("التحصيل")
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun GroupDetailsScreen(
    group: Group,
    uiState: GroupsUiState,
    onNavigateBack: () -> Unit,
    onEditGroup: () -> Unit,
    onStartAttendance: () -> Unit,
    onManageAssessments: () -> Unit,
    onAssignStudentToGroup: (Student, String?) -> Unit,
    onNavigateToStudentDetail: (String) -> Unit = {},
    isTotalsUnlocked: Boolean = false,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember(group.id) { mutableStateOf(GroupDetailTab.OVERVIEW) }
    var showAddStudentSheet by remember { mutableStateOf(false) }
    var transferConfirmStudent by remember { mutableStateOf<Student?>(null) }
    var studentSearchQuery by remember(group.id) { mutableStateOf("") }

    val isDark = MaterialTheme.colorScheme.background.red < 0.2f
    val activeColor = if (isDark) Color(0xFF34D399) else EmeraldGreen
    val warningColor = if (isDark) AmberWarningDark else AmberWarning
    val statusColor = if (group.active) activeColor else MaterialTheme.colorScheme.error

    val gradeName = remember(uiState.grades, group.gradeId) {
        uiState.grades.firstOrNull { it.id == group.gradeId }?.name.orEmpty()
    }
    val days = remember(uiState.groupDays, group.id) {
        uiState.groupDays[group.id].orEmpty()
    }
    val groupStudents = remember(uiState.allTeacherStudents, group.id) {
        uiState.allTeacherStudents.filter { it.groupId == group.id }.sortedBy { it.fullName }
    }
    val candidateStudents = remember(uiState.allTeacherStudents, group.id, group.gradeId) {
        uiState.allTeacherStudents
            .filter { it.gradeId == group.gradeId && it.groupId != group.id }
            .sortedWith(compareBy<Student> { !it.groupId.isNullOrBlank() }.thenBy { it.fullName })
    }
    val formattedTimeRange = remember(group.startTime, group.endTime) {
        ArabicDateTimeFormatter.formatTimeRangeAr(group.startTime, group.endTime)
    }
    val today = remember { LocalDate.now(ZoneId.of("Africa/Cairo")) }
    val groupSessions = remember(group, days, uiState.groupSavedSessions, today) {
        val domainDays = days.mapNotNull { day ->
            GroupDayMapper.toCanonicalEnglishOrNull(day)?.let {
                GroupDay(teacherId = group.teacherId, groupId = group.id, dayOfWeek = it)
            }
        }
        val generated = LessonCalendarEngine.generateRegularSessions(
            teacherId = group.teacherId,
            groups = listOf(group),
            groupDays = domainDays,
            fromDate = today.minusDays(7),
            toDate = today.plusDays(14)
        )
        val saved = uiState.groupSavedSessions.filter { it.groupId == group.id }
        LessonCalendarEngine.applySavedStatuses(generated, saved)
            .sortedWith(compareBy<LessonSession> { it.sessionDate }.thenBy { it.startTime })
    }
    val groupAttendance = remember(uiState.allAttendanceRecords, group.id, groupStudents) {
        val ids = groupStudents.mapTo(mutableSetOf()) { it.studentId }
        uiState.allAttendanceRecords.filter {
            it.groupId == group.id || (it.groupId.isNullOrBlank() && it.studentId in ids)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier.testTag("group_details_screen")
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Top bar + Group Identity
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("group_details_back")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = group.name,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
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
                }
                IconButton(
                    onClick = onEditGroup,
                    modifier = Modifier.testTag("group_details_edit_button")
                ) {
                    Icon(Icons.Default.Edit, contentDescription = "تعديل المجموعة", tint = MaterialTheme.colorScheme.primary)
                }
            }

            // Summary Header Card
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = statusColor.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = if (group.active) "نشطة" else "متوقفة",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = statusColor,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (groupStudents.isEmpty()) warningColor.copy(alpha = 0.14f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                        ) {
                            Text(
                                text = if (groupStudents.isEmpty()) "لا يوجد طلاب بعد" else "${groupStudents.size} طالب",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (groupStudents.isEmpty()) warningColor else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (days.isNotEmpty()) {
                            DetailMetaChip(Icons.Default.CalendarToday, days.joinToString(" • "))
                        }
                        if (formattedTimeRange.isNotBlank()) {
                            DetailMetaChip(Icons.Default.AccessTime, formattedTimeRange)
                        }
                        if (!group.location.isNullOrBlank()) {
                            DetailMetaChip(Icons.Default.LocationOn, group.location)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onStartAttendance,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp)
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "تسجيل الحضور",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onManageAssessments,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp)
                        ) {
                            Icon(Icons.Default.Assignment, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "التقييمات",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Organized Internal Tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GroupDetailTab.entries.forEach { tab ->
                    val isSelected = selectedTab == tab
                    Surface(
                        onClick = { selectedTab = tab },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)
                        ),
                        modifier = Modifier.testTag("group_detail_tab_${tab.name.lowercase()}")
                    ) {
                        Text(
                            text = tab.labelAr,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            when (selectedTab) {
                GroupDetailTab.OVERVIEW -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            val capacityLabel = group.capacity?.let { "${groupStudents.size} / $it" } ?: "${groupStudents.size}"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                DetailKpiCard(
                                    title = "الطلاب المسجلون",
                                    value = capacityLabel,
                                    subtitle = if (group.capacity != null) "من السعة القصوى" else "إجمالي طلاب المجموعة",
                                    modifier = Modifier.weight(1f)
                                )
                                DetailKpiCard(
                                    title = "الحصص القادمة",
                                    value = groupSessions.count { it.status == LessonSession.STATUS_SCHEDULED && it.sessionDate >= today.toString() }.toString(),
                                    subtitle = "خلال الأسبوعين القادمين",
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        item {
                            val totalAtt = groupAttendance.size
                            val presentAtt = groupAttendance.count { it.status == AttendanceStatus.PRESENT }
                            val rateText = if (totalAtt > 0) "${(presentAtt * 100 / totalAtt)}%" else "—"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                DetailKpiCard(
                                    title = "نسبة الحضور",
                                    value = rateText,
                                    subtitle = if (totalAtt > 0) "من $totalAtt سجل حضور" else "لا توجد سجلات بعد",
                                    modifier = Modifier.weight(1f)
                                )
                                DetailKpiCard(
                                    title = "أيام الانعقاد",
                                    value = "${days.size} أيام",
                                    subtitle = formattedTimeRange.ifBlank { "غير محدد" },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                GroupDetailTab.STUDENTS -> {
                    val filteredRoster = remember(groupStudents, studentSearchQuery) {
                        val q = studentSearchQuery.trim()
                        if (q.isEmpty()) groupStudents
                        else groupStudents.filter { it.fullName.contains(q) || it.studentCode.contains(q, ignoreCase = true) }
                    }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = studentSearchQuery,
                                    onValueChange = { studentSearchQuery = it },
                                    placeholder = { Text("ابحث داخل طلاب المجموعة") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = { showAddStudentSheet = true },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .height(52.dp)
                                        .testTag("group_add_student_button")
                                ) {
                                    Icon(Icons.Default.PersonAdd, contentDescription = "إضافة طالب", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        if (filteredRoster.isEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Default.People, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                                        Text("لا يوجد طلاب في هذه المجموعة", fontWeight = FontWeight.Bold)
                                        Text(
                                            text = "أضف طلابًا من نفس الصف الدراسي مع الحفاظ الكامل على سجلاتهم.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Button(onClick = { showAddStudentSheet = true }) {
                                            Text("إضافة طالب للمجموعة")
                                        }
                                    }
                                }
                            }
                        } else {
                            items(filteredRoster, key = { it.studentId }) { student ->
                                Surface(
                                    onClick = { onNavigateToStudentDetail(student.studentId) },
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            StudentAvatar(fullName = student.fullName, size = 40.dp, fontSize = 14)
                                            Spacer(Modifier.width(10.dp))
                                            Column {
                                                Text(student.fullName, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${student.studentCode} • ${student.parentPhone}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                        IconButton(
                                            onClick = { onAssignStudentToGroup(student, null) },
                                            enabled = !uiState.isAssigningStudent
                                        ) {
                                            Icon(
                                                Icons.Default.DeleteOutline,
                                                contentDescription = "إزالة من المجموعة",
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                GroupDetailTab.SCHEDULE -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (groupSessions.isEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "لا توجد حصص مجدولة لهذه المجموعة. أضف أيامًا من تعديل المجموعة.",
                                        modifier = Modifier.padding(20.dp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            items(groupSessions, key = { it.id }) { session ->
                                val dateStr = runCatching {
                                    ArabicDateTimeFormatter.formatDateHeaderAr(LocalDate.parse(session.sessionDate))
                                }.getOrDefault(session.sessionDate)
                                val timeStr = ArabicDateTimeFormatter.formatTimeRangeAr(session.startTime, session.endTime)
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(dateStr, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                            Text(timeStr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        val statusLabel = when (session.status) {
                                            LessonSession.STATUS_COMPLETED -> "تمت"
                                            LessonSession.STATUS_CANCELLED -> "ملغاة"
                                            LessonSession.STATUS_POSTPONED -> "مؤجلة"
                                            else -> "مجدولة"
                                        }
                                        Text(
                                            text = statusLabel,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                GroupDetailTab.ATTENDANCE -> {
                    val byDate = remember(groupAttendance) {
                        groupAttendance.groupBy { it.date }.entries.sortedByDescending { it.key }
                    }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (byDate.isEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("لا توجد سجلات حضور مسجلة لهذه المجموعة بعد.", fontWeight = FontWeight.SemiBold)
                                        Button(onClick = onStartAttendance) { Text("بدء تسجيل الحضور") }
                                    }
                                }
                            }
                        } else {
                            items(byDate, key = { it.key }) { (date, records) ->
                                val present = records.count { it.status == AttendanceStatus.PRESENT }
                                val absent = records.count { it.status == AttendanceStatus.ABSENT }
                                val late = records.count { it.status == AttendanceStatus.LATE }
                                val dateFormatted = runCatching {
                                    ArabicDateTimeFormatter.formatDateHeaderAr(LocalDate.parse(date))
                                }.getOrDefault(date)
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(dateFormatted, fontWeight = FontWeight.Bold)
                                        Text(
                                            text = "حاضر: $present • غائب: $absent • متأخر: $late",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                GroupDetailTab.COLLECTIONS -> {
                    val paymentByStudent = remember(uiState.currentMonthPayments) {
                        uiState.currentMonthPayments.associateBy { it.studentId }
                    }
                    val totalDue = groupStudents.sumOf { paymentByStudent[it.studentId]?.amount ?: 0.0 }
                    val totalPaid = groupStudents.sumOf { paymentByStudent[it.studentId]?.paidAmount ?: 0.0 }
                    val totalRemaining = (totalDue - totalPaid).coerceAtLeast(0.0)

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isTotalsUnlocked) Icons.Default.AccountBalanceWallet else Icons.Default.Lock,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = "ملخص تحصيل الشهر الحالي للمجموعة",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CollectionMaskTile(
                                            label = "المستحق",
                                            value = if (isTotalsUnlocked) "${totalDue.toInt()} ج" else "••••",
                                            modifier = Modifier.weight(1f)
                                        )
                                        CollectionMaskTile(
                                            label = "المدفوع",
                                            value = if (isTotalsUnlocked) "${totalPaid.toInt()} ج" else "••••",
                                            modifier = Modifier.weight(1f)
                                        )
                                        CollectionMaskTile(
                                            label = "المتبقي",
                                            value = if (isTotalsUnlocked) "${totalRemaining.toInt()} ج" else "••••",
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (!isTotalsUnlocked) {
                                        Text(
                                            text = "الإجماليات المالية محمية برمز الخصوصية. افتح القفل من تبويب التحصيلات لعرض المبالغ الإجمالية.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        items(groupStudents, key = { it.studentId }) { student ->
                            val pay = paymentByStudent[student.studentId]
                            val paid = pay?.paidAmount ?: 0.0
                            val due = pay?.amount ?: 0.0
                            val statusText = when {
                                pay == null || due <= 0.0 -> "لم يُنشأ مستحق"
                                pay.isPaid || paid >= due -> "مسدد"
                                paid > 0.0 -> "سداد جزئي (${paid.toInt()}/${due.toInt()} ج)"
                                else -> "متبقي ${due.toInt()} ج"
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(student.fullName, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (pay?.isPaid == true) activeColor else MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddStudentSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val groupNameById = remember(uiState.groups) { uiState.groups.associate { it.id to it.name } }
        ModalBottomSheet(
            onDismissRequest = { showAddStudentSheet = false },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            dragHandle = { BottomSheetDefaults.DragHandle() }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "إضافة طالب إلى ${group.name}",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = "يظهر طلاب نفس الصف الدراسي فقط. لن تتأثر سجلات الحضور أو التحصيل عند الإضافة أو النقل.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (candidateStudents.isEmpty()) {
                    Text(
                        text = "جميع طلاب هذا الصف مسجلون بالفعل داخل هذه المجموعة.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(candidateStudents, key = { it.studentId }) { student ->
                            val currentGroupName = student.groupId?.let { groupNameById[it] }
                            Surface(
                                onClick = {
                                    if (!student.groupId.isNullOrBlank()) {
                                        transferConfirmStudent = student
                                    } else {
                                        onAssignStudentToGroup(student, group.id)
                                        showAddStudentSheet = false
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        StudentAvatar(fullName = student.fullName, size = 36.dp, fontSize = 13)
                                        Spacer(Modifier.width(10.dp))
                                        Column {
                                            Text(student.fullName, fontWeight = FontWeight.Bold)
                                            Text(
                                                text = if (currentGroupName != null) "حاليًا في: $currentGroupName" else "غير مسجل في مجموعة",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (currentGroupName != null) warningColor else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Icon(
                                        imageVector = if (currentGroupName != null) Icons.Default.SwapHoriz else Icons.Default.PersonAdd,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    transferConfirmStudent?.let { student ->
        val fromGroupName = uiState.groups.firstOrNull { it.id == student.groupId }?.name ?: "مجموعة أخرى"
        AlertDialog(
            onDismissRequest = { transferConfirmStudent = null },
            title = { Text("تأكيد نقل الطالب", fontWeight = FontWeight.Bold) },
            text = {
                Text("الطالب \"${student.fullName}\" مسجل حاليًا في \"$fromGroupName\". هل تريد نقله إلى \"${group.name}\" مع الاحتفاظ بجميع سجلات الحضور والتحصيل السابقة؟")
            },
            confirmButton = {
                Button(onClick = {
                    onAssignStudentToGroup(student, group.id)
                    transferConfirmStudent = null
                    showAddStudentSheet = false
                }) { Text("نقل الطالب") }
            },
            dismissButton = {
                TextButton(onClick = { transferConfirmStudent = null }) { Text("إلغاء") }
            }
        )
    }
}

@Composable
private fun DetailMetaChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DetailKpiCard(
    title: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun CollectionMaskTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface)
        }
    }
}
