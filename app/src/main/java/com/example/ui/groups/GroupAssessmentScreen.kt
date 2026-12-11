package com.example.ui.groups

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.Grade
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.core.model.Student

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupAssessmentScreen(
    groupId: String,
    onNavigateBack: () -> Unit,
    viewModel: GroupAssessmentViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(groupId) { viewModel.load(groupId) }
    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(state.group?.name ?: "امتحانات وواجبات المجموعة")
                        Text(
                            "إدارة جماعية لطلاب المجموعة",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack, modifier = Modifier.testTag("group_assessment_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        when {
            state.isLoading -> Column(
                modifier = Modifier.fillMaxSize().padding(padding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) { CircularProgressIndicator() }

            state.error != null && state.group == null -> Column(
                modifier = Modifier.fillMaxSize().padding(24.dp).padding(padding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(state.error ?: "تعذر تحميل المجموعة.", color = MaterialTheme.colorScheme.error)
                TextButton(onClick = onNavigateBack) { Text("رجوع") }
            }

            else -> {
                Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(state.group?.name ?: "المجموعة", fontWeight = FontWeight.Bold)
                                Text(state.group?.let { "${it.startTime} - ${it.endTime}" } ?: "")
                            }
                            Text("${state.students.size} طالب", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = state.mode == GroupAssessmentMode.EXAM,
                            onClick = { viewModel.selectMode(GroupAssessmentMode.EXAM) },
                            label = { Text("الامتحانات") },
                            leadingIcon = { Icon(Icons.Default.Grade, contentDescription = null) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = state.mode == GroupAssessmentMode.HOMEWORK,
                            onClick = { viewModel.selectMode(GroupAssessmentMode.HOMEWORK) },
                            label = { Text("الواجبات") },
                            leadingIcon = { Icon(Icons.Default.Assignment, contentDescription = null) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    state.error?.let {
                        Text(it, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), color = MaterialTheme.colorScheme.error)
                    }
                    if (state.students.isEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text("لا يوجد طلاب نشطون داخل هذه المجموعة.")
                            Text("أضف الطلاب للمجموعة أولًا ثم ارجع إلى هذه الشاشة.")
                        }
                    } else if (state.mode == GroupAssessmentMode.EXAM) {
                        GroupExamContent(state, viewModel)
                    } else {
                        GroupHomeworkContent(state, viewModel)
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupExamContent(state: GroupAssessmentUiState, viewModel: GroupAssessmentViewModel) {
    val summaries = remember(state.exams) { GroupExamAnalytics.summarize(state.exams) }
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("group_exam_content"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("إنشاء امتحان للمجموعة كلها", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("يومي", "أسبوعي", "شهري").forEach { template ->
                    FilterChip(
                        selected = state.examName == when (template) {
                            "يومي" -> "امتحان يومي"
                            "شهري" -> "امتحان شهري"
                            else -> "امتحان أسبوعي"
                        },
                        onClick = { viewModel.applyExamTemplate(template) },
                        label = { Text(template) }
                    )
                }
            }
            OutlinedTextField(
                value = state.examName,
                onValueChange = viewModel::onExamNameChange,
                label = { Text("اسم الامتحان") },
                modifier = Modifier.fillMaxWidth().testTag("group_exam_name")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.examSubject,
                    onValueChange = viewModel::onExamSubjectChange,
                    label = { Text("المادة / الجزء") },
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = state.examDate,
                    onValueChange = viewModel::onExamDateChange,
                    label = { Text("التاريخ YYYY-MM-DD") },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
            }
            OutlinedTextField(
                value = state.examMaxScore,
                onValueChange = viewModel::onExamMaxScoreChange,
                label = { Text("الدرجة النهائية") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "أدخل درجات الطلاب في الجدول. اترك الدرجة فارغة لمن لم يؤدِّ الامتحان. نسبة النجاح الافتراضية 50% وتُحسب تلقائيًا.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("درجات الطلاب", fontWeight = FontWeight.Bold)
                Text("${state.students.size} طالب", color = MaterialTheme.colorScheme.primary)
            }
        }
        items(state.students, key = { it.studentId }) { student ->
            ExamScoreRow(
                student = student,
                score = state.scoreInputs[student.studentId].orEmpty(),
                enabled = !state.isSaving,
                onScoreChange = { viewModel.onScoreChange(student.studentId, it) }
            )
        }
        item {
            Button(
                onClick = viewModel::saveGroupExam,
                enabled = !state.isSaving && state.students.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().testTag("save_group_exam_button")
            ) {
                if (state.isSaving) CircularProgressIndicator()
                else Text("حفظ درجات المجموعة")
            }
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        }
        if (summaries.isNotEmpty()) {
            item {
                Text("سجل امتحانات المجموعة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            items(summaries.take(12), key = { it.key }) { summary ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(summary.name, fontWeight = FontWeight.Bold)
                        Text("${summary.date} • ${summary.studentCount} طالب")
                        Text(
                            "متوسط المجموعة ${"%.1f".format(java.util.Locale.US, summary.averagePercentage)}% • الناجحون ${summary.passedCount}",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall
                        )
                        summary.changeFromPrevious?.let { delta ->
                            val sign = if (delta >= 0) "+" else ""
                            Text("التغير عن الامتحان السابق لنفس الاسم: $sign${"%.1f".format(java.util.Locale.US, delta)} نقطة")
                        }
                        summary.rankedResults.take(3).forEach { ranked ->
                            val name = state.students.firstOrNull { it.studentId == ranked.studentId }?.fullName ?: "طالب"
                            Text("${ranked.rank}. $name — ${"%.1f".format(java.util.Locale.US, ranked.percentage)}%")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExamScoreRow(
    student: Student,
    score: String,
    enabled: Boolean,
    onScoreChange: (String) -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(student.fullName, fontWeight = FontWeight.SemiBold)
                Text(student.studentCode, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedTextField(
                value = score,
                onValueChange = onScoreChange,
                enabled = enabled,
                label = { Text("الدرجة") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.width(112.dp).testTag("group_exam_score_${student.studentId}")
            )
        }
    }
}

private data class HomeworkAssignmentGroup(
    val key: String,
    val title: String,
    val date: String,
    val rows: List<Homework>
)

@Composable
private fun GroupHomeworkContent(state: GroupAssessmentUiState, viewModel: GroupAssessmentViewModel) {
    val assignments = remember(state.homeworks) {
        state.homeworks
            .groupBy { listOf(it.date, it.title, it.note.orEmpty()).joinToString("|") }
            .map { (key, rows) ->
                val first = rows.first()
                HomeworkAssignmentGroup(key, first.title, first.date, rows)
            }
            .sortedByDescending { it.date }
    }
    var selectedKey by remember { mutableStateOf<String?>(null) }
    val selected = assignments.firstOrNull { it.key == selectedKey } ?: assignments.firstOrNull()
    LaunchedEffect(assignments) {
        if (selectedKey == null || assignments.none { it.key == selectedKey }) {
            selectedKey = assignments.firstOrNull()?.key
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("group_homework_content"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("إسناد واجب لكل طلاب المجموعة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = state.homeworkTitle,
                onValueChange = viewModel::onHomeworkTitleChange,
                label = { Text("عنوان الواجب") },
                modifier = Modifier.fillMaxWidth().testTag("group_homework_title")
            )
            OutlinedTextField(
                value = state.homeworkDate,
                onValueChange = viewModel::onHomeworkDateChange,
                label = { Text("تاريخ الواجب YYYY-MM-DD") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            OutlinedTextField(
                value = state.homeworkNote,
                onValueChange = viewModel::onHomeworkNoteChange,
                label = { Text("التعليمات / وصف الواجب") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2
            )
            Button(
                onClick = viewModel::saveGroupHomework,
                enabled = !state.isSaving && state.students.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().testTag("save_group_homework_button")
            ) {
                if (state.isSaving) CircularProgressIndicator()
                else Text(
                    if (state.homeworkRetryStudentIds != null) {
                        "إعادة المحاولة لـ ${state.homeworkRetryStudentIds.size} طالب"
                    } else {
                        "إسناد الواجب إلى ${state.students.size} طالب"
                    }
                )
            }
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        }
        item {
            Text("متابعة الواجبات السابقة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (assignments.isEmpty()) Text("لم يتم إسناد واجبات جماعية لهذه المجموعة بعد.", style = MaterialTheme.typography.bodySmall)
        }
        items(assignments, key = { it.key }) { assignment ->
            FilterChip(
                selected = selected?.key == assignment.key,
                onClick = { selectedKey = assignment.key },
                label = { Text("${assignment.title} • ${assignment.date}") }
            )
        }
        selected?.let { assignment ->
            item(key = "homework_summary_${assignment.key}") {
                val completed = assignment.rows.count { it.status == HomeworkStatus.COMPLETED }
                val pending = assignment.rows.count { it.status == HomeworkStatus.PENDING }
                val missed = assignment.rows.count { it.status == HomeworkStatus.NOT_COMPLETED }
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(assignment.title, fontWeight = FontWeight.Bold)
                        Text("مكتمل: $completed • قيد الانتظار: $pending • لم يحل: $missed")
                    }
                }
            }
            items(
                assignment.rows.sortedBy { row -> state.students.firstOrNull { it.studentId == row.studentId }?.fullName.orEmpty() },
                key = { it.homeworkId }
            ) { homework ->
                val studentName = state.students.firstOrNull { it.studentId == homework.studentId }?.fullName ?: "طالب غير موجود بالمجموعة"
                HomeworkStatusRow(
                    homework = homework,
                    studentName = studentName,
                    enabled = !state.isSaving,
                    onStatusChange = { viewModel.updateHomeworkStatus(homework, it) }
                )
            }
        }
    }
}

@Composable
private fun HomeworkStatusRow(
    homework: Homework,
    studentName: String,
    enabled: Boolean,
    onStatusChange: (HomeworkStatus) -> Unit
) {
    var expanded by remember(homework.homeworkId) { mutableStateOf(false) }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f)) {
                Text(studentName, fontWeight = FontWeight.SemiBold)
                Text(homework.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = { expanded = true }, enabled = enabled) { Text(homework.status.labelAr) }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    HomeworkStatus.entries.forEach { status ->
                        DropdownMenuItem(
                            text = { Text(status.labelAr) },
                            onClick = {
                                expanded = false
                                onStatusChange(status)
                            }
                        )
                    }
                }
            }
        }
    }
}
