package com.example.ui.student_detail.tabs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.Attendance
import com.example.core.model.Exam
import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.core.model.LessonPayment
import com.example.core.model.Recitation
import com.example.core.model.Student
import com.example.core.model.StudentMonthlyPerformance
import com.example.ui.student_detail.MonthlyReportEvaluation
import com.example.ui.student_detail.MonthlyReportTier
import com.example.ui.student_detail.StudentRecordAnalyzer
import com.example.ui.theme.DangerRed
import com.example.ui.theme.Dimens
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.PrimaryIndigo
import com.example.ui.theme.WarmAmber
import java.util.Locale

@Composable
fun MonthlyReportTab(
    student: Student,
    monthNameAr: String,
    performance: StudentMonthlyPerformance?,
    teacherNote: String,
    isSavingNote: Boolean,
    attendances: List<Attendance>,
    recitations: List<Recitation>,
    exams: List<Exam>,
    onNavigateMonth: (Int) -> Unit,
    onTeacherNoteChange: (String) -> Unit,
    onSaveReportNote: () -> Unit,
    onPreviewPdf: () -> Unit,
    modifier: Modifier = Modifier,
    homeworks: List<Homework> = emptyList(),
    monthlyPayment: LessonPayment? = null,
    defaultMonthlyFee: Double = 0.0,
    evaluation: MonthlyReportEvaluation = StudentRecordAnalyzer.monthlyReportEvaluation(
        performance = performance,
        attendances = attendances,
        recitations = recitations,
        exams = exams
    )
) {
    val (ratingColor, ratingIcon) = when (evaluation.tier) {
        MonthlyReportTier.EXCELLENT -> EmeraldGreen to Icons.Default.Star
        MonthlyReportTier.VERY_GOOD -> PrimaryIndigo to Icons.Default.Star
        MonthlyReportTier.GOOD -> WarmAmber to Icons.Default.Star
        MonthlyReportTier.NEEDS_FOLLOW_UP -> DangerRed to Icons.Default.Star
        MonthlyReportTier.INSUFFICIENT_DATA -> MaterialTheme.colorScheme.onSurfaceVariant to Icons.AutoMirrored.Filled.HelpOutline
    }

    val homeworkCompleted = homeworks.count { it.status == HomeworkStatus.COMPLETED }
    val homeworkTotal = homeworks.size
    val dueAmount = monthlyPayment?.amount?.takeIf { it > 0.0 } ?: defaultMonthlyFee
    val paidAmount = when {
        monthlyPayment == null -> 0.0
        monthlyPayment.paidAmount > 0.0 -> monthlyPayment.paidAmount
        monthlyPayment.isPaid -> dueAmount
        else -> 0.0
    }
    val remainingAmount = (dueAmount - paidAmount).coerceAtLeast(0.0)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Dimens.Spacing16)
    ) {
        // Month Selector Header Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("report_month_header"),
            shape = RoundedCornerShape(Dimens.Radius20),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Dimens.Spacing12, vertical = Dimens.Spacing8),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = { onNavigateMonth(1) },
                    modifier = Modifier.testTag("report_next_month_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "الشهر القادم",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "التقرير الشهري - $monthNameAr",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = student.fullName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = { onNavigateMonth(-1) },
                    modifier = Modifier.testTag("report_prev_month_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "الشهر السابق",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Overall Performance Card (never falls back to fake 0% / red alert when pillars are missing)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("report_overall_performance_card"),
            shape = RoundedCornerShape(Dimens.Radius20),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, ratingColor.copy(alpha = 0.35f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Dimens.Spacing16),
                verticalArrangement = Arrangement.spacedBy(Dimens.Spacing10)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(ratingColor.copy(alpha = 0.14f))
                        ) {
                            Icon(
                                imageVector = ratingIcon,
                                contentDescription = null,
                                tint = ratingColor,
                                modifier = Modifier.size(26.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(Dimens.Spacing12))

                        Column {
                            Text(
                                text = "التقييم العام للطالب",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = evaluation.ratingText,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                color = ratingColor
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Surface(
                        shape = RoundedCornerShape(Dimens.Radius12),
                        color = ratingColor.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = evaluation.overallScore?.let {
                                "${String.format(Locale.ENGLISH, "%.1f", it)}%"
                            } ?: "—",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = ratingColor,
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag("report_overall_score_badge")
                        )
                    }
                }

                if (!evaluation.statusNote.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = evaluation.statusNote,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        // Pillar 1: Attendance
        val hasAtt = evaluation.attendanceTotal > 0 && evaluation.attendanceRate != null
        ReportPillarCard(
            title = "1. الحضور والغياب",
            icon = Icons.Default.CalendarMonth,
            color = PrimaryIndigo,
            mainStat = if (hasAtt) "${String.format(Locale.ENGLISH, "%.1f", evaluation.attendanceRate)}%" else "—",
            mainStatLabel = if (hasAtt) "نسبة الحضور" else "غير مسجل",
            details = listOf(
                "حاضر: ${evaluation.attendancePresent}",
                "غائب: ${evaluation.attendanceAbsent}",
                "متأخر: ${evaluation.attendanceLate}",
                "بعذر: ${evaluation.attendanceExcused}"
            )
        )

        // Pillar 2: Recitations
        val hasRec = evaluation.recitationCount > 0 && evaluation.recitationAverage != null
        ReportPillarCard(
            title = "2. التسميعات والحفظ",
            icon = Icons.Default.AutoStories,
            color = EmeraldGreen,
            mainStat = if (hasRec) "${String.format(Locale.ENGLISH, "%.1f", evaluation.recitationAverage)}%" else "—",
            mainStatLabel = if (hasRec) "معدل الإتقان" else "غير مسجل",
            details = if (hasRec) {
                listOf(
                    "عدد التسميعات: ${evaluation.recitationCount}",
                    "المتوسط: ${formatReportNum(evaluation.recitationAverageScore)} / ${formatReportNum(evaluation.recitationAverageMaxScore)}"
                )
            } else {
                listOf("لا توجد تسميعات مسجلة في هذا الشهر")
            }
        )

        // Pillar 3: Exams
        val hasExam = evaluation.examCount > 0 && evaluation.examAverage != null
        ReportPillarCard(
            title = "3. الامتحانات والتقييمات",
            icon = Icons.AutoMirrored.Filled.Assignment,
            color = ElectricBlue,
            mainStat = if (hasExam) "${String.format(Locale.ENGLISH, "%.1f", evaluation.examAverage)}%" else "—",
            mainStatLabel = if (hasExam) "متوسط الامتحانات" else "غير مسجل",
            details = if (hasExam) {
                listOf(
                    "الاختبارات: ${evaluation.examCount}",
                    "الأعلى: ${evaluation.examHighest?.let { "${it.toInt()}%" } ?: "—"}",
                    "الأدنى: ${evaluation.examLowest?.let { "${it.toInt()}%" } ?: "—"}"
                )
            } else {
                listOf("لا توجد امتحانات مسجلة في هذا الشهر")
            }
        )

        // Pillar 4: Homework & Financial Context for the Month
        ReportPillarCard(
            title = "4. الواجبات والاشتراك الشهري",
            icon = Icons.Default.AccountBalanceWallet,
            color = WarmAmber,
            mainStat = if (homeworkTotal > 0) "$homeworkCompleted / $homeworkTotal" else "—",
            mainStatLabel = if (homeworkTotal > 0) "واجبات مكتملة" else "لا توجد واجبات",
            details = listOf(
                "المستحق: ${formatMoney(dueAmount)}",
                "المحصل: ${formatMoney(paidAmount)}",
                "المتبقي: ${formatMoney(remainingAmount)}"
            )
        )

        // Teacher's Monthly Note & PDF Export
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("report_teacher_notes_card"),
            shape = RoundedCornerShape(Dimens.Radius20),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Dimens.Spacing16),
                verticalArrangement = Arrangement.spacedBy(Dimens.Spacing12)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.EditNote,
                        contentDescription = null,
                        tint = PrimaryIndigo,
                        modifier = Modifier.size(24.dp)
                    )
                    Text(
                        text = "ملاحظات وتوصيات المدرس للشهر",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Text(
                    text = "اكتب تقييمك الشامل لسلوك ومستوى الطالب وتوصياتك لولي الأمر:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = teacherNote,
                    onValueChange = onTeacherNoteChange,
                    placeholder = { Text("اكتب ملاحظاتك الشهرية هنا...") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("teacher_monthly_note_input"),
                    shape = RoundedCornerShape(Dimens.Radius12)
                )

                Button(
                    onClick = onSaveReportNote,
                    enabled = !isSavingNote,
                    shape = RoundedCornerShape(Dimens.Radius12),
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryIndigo),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("save_report_note_button")
                ) {
                    if (isSavingNote) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("جاري الحفظ...")
                    } else {
                        Icon(imageVector = Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("حفظ التقرير الشهري والملاحظات", fontWeight = FontWeight.Bold)
                    }
                }

                OutlinedButton(
                    onClick = onPreviewPdf,
                    shape = RoundedCornerShape(Dimens.Radius12),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("preview_pdf_button"),
                    border = BorderStroke(1.5.dp, PrimaryIndigo)
                ) {
                    Icon(imageVector = Icons.Default.PictureAsPdf, contentDescription = null, tint = PrimaryIndigo, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("معاينة وتصدير التقرير PDF", fontWeight = FontWeight.Bold, color = PrimaryIndigo)
                }
            }
        }
    }
}

@Composable
fun ReportPillarCard(
    title: String,
    icon: ImageVector,
    color: Color,
    mainStat: String,
    mainStatLabel: String,
    details: List<String>,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Dimens.Radius20),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Dimens.Spacing16)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(color.copy(alpha = 0.12f))
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = color,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    shape = RoundedCornerShape(Dimens.Radius12),
                    color = color.copy(alpha = 0.12f)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = mainStat,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = color
                        )
                        Text(
                            text = mainStatLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = color
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(Dimens.Spacing12))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing8)
            ) {
                details.forEach { detail ->
                    Surface(
                        shape = RoundedCornerShape(Dimens.Radius8),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

private fun formatReportNum(value: Double): String =
    if (!value.isFinite()) "0"
    else if (value % 1.0 == 0.0) value.toLong().toString()
    else String.format(Locale.US, "%.1f", value)

private fun formatMoney(value: Double): String =
    if (value % 1.0 == 0.0) "${value.toLong()} ج.م"
    else String.format(Locale.US, "%.1f ج.م", value)
