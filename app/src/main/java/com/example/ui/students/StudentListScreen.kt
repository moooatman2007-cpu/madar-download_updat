package com.example.ui.students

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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.model.OnlineLoadState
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

    LaunchedEffect(gradeIdArg) {
        viewModel.setInitialGradeId(gradeIdArg)
    }

    val selectedGrade = remember(uiState.selectedGradeId, uiState.grades) {
        uiState.grades.find { it.id == uiState.selectedGradeId }
    }

    val gradeMap = remember(uiState.gradeMap, uiState.grades) {
        if (uiState.gradeMap.isNotEmpty()) {
            uiState.gradeMap
        } else {
            uiState.grades.associate { it.id to it.name }
        }
    }

    val isSearching = uiState.searchQuery.isNotBlank()
    val isGradeSelected = selectedGrade != null
    val hasTerminalLoadError = uiState.loadState is OnlineLoadState.Offline || uiState.loadState is OnlineLoadState.Error

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (isGradeSelected) {
                        // Grade Detail Header (Matching Screenshot 5)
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

                            // Back to Grade Selection Chevron (Matching Screenshot 5)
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
                    if (!isGradeSelected) {
                        // Refresh Students Circular Action Button
                        IconButton(
                            onClick = { viewModel.refresh() },
                            modifier = Modifier.testTag("students_refresh_button")
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant
                                ),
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

                        // Circular Add Student Button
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
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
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
            if (!isGradeSelected) {
                // Quick Actions Strip: Fast Attendance & Student Barcodes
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
                    // Fast Attendance Pill
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ActionAttendanceBg,
                        contentColor = ActionAttendanceIcon,
                        border = BorderStroke(1.dp, ActionAttendanceIcon.copy(alpha = 0.28f)),
                        shadowElevation = 1.dp,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onNavigateToFastAttendance(null) }
                            .testTag("student_list_fast_attendance_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CalendarToday,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(Dimens.Spacing8))
                            Text(
                                text = "الحضور السريع",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Student Barcodes Pill
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = PrimaryIndigoLight,
                        contentColor = PrimaryIndigo,
                        border = BorderStroke(1.dp, PrimaryIndigo.copy(alpha = 0.25f)),
                        shadowElevation = 1.dp,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onNavigateToBarcodes() }
                            .testTag("student_barcodes_top_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.QrCode2,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(Dimens.Spacing8))
                            Text(
                                text = "باركود الطلاب",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Search Input Field (Matching Screenshots 4, 5)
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

            if (hasTerminalLoadError && uiState.students.isNotEmpty()) {
                OnlineInlineErrorBanner(
                    isOffline = uiState.isOfflineError,
                    message = uiState.errorMessage ?: "تعذر تحديث بيانات الطلاب من السيرفر.",
                    onRetry = viewModel::retry,
                    modifier = Modifier.padding(horizontal = Dimens.Spacing20, vertical = Dimens.Spacing4)
                )
            }

            when {
                uiState.isLoading && uiState.students.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = PrimaryIndigo,
                            modifier = Modifier.testTag("students_loading_indicator")
                        )
                    }
                }

                hasTerminalLoadError && uiState.students.isEmpty() -> {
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
                }

                // If user is searching or a specific grade is selected: show students list
                isGradeSelected || isSearching -> {
                    if (uiState.students.isEmpty()) {
                        EmptyStateView(
                            title = if (isSearching) "لا توجد نتائج بحث" else "لا يوجد طلاب في هذا الصف",
                            description = if (isSearching)
                                "لم يتم العثور على طالب يطابق \"${uiState.searchQuery}\""
                            else
                                "ابدأ بإضافة أول طالب إلى ${selectedGrade?.name ?: "القائمة"}",
                            buttonText = "+ إضافة طالب",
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
                            items(uiState.students, key = { it.studentId }) { student ->
                                val gradeName = gradeMap[student.gradeId] ?: "صف غير محدد"
                                StudentCard(
                                    student = student,
                                    gradeName = gradeName,
                                    onClick = { onNavigateToStudentDetail(student.studentId) }
                                )
                            }
                        }
                    }
                }

                else -> {
                    // Otherwise show Grades Selector List (Matching Screenshot 4)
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
}
