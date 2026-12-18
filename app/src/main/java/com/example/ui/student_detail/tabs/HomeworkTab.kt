package com.example.ui.student_detail.tabs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.core.model.HomeworkSubmission
import com.example.ui.theme.DangerRed
import com.example.ui.theme.Dimens
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.PrimaryIndigo
import com.example.ui.theme.WarmAmber

@Composable
fun HomeworkTab(
    homeworks: List<Homework>,
    onAddHomework: () -> Unit,
    onEditHomework: (Homework) -> Unit,
    onDeleteHomework: (Homework) -> Unit,
    submissions: List<HomeworkSubmission> = emptyList(),
    isLoadingSubmissions: Boolean = false,
    submissionsError: String? = null,
    onRefreshSubmissions: () -> Unit = {},
    onOpenSubmission: (String) -> Unit = {},
    onReviewSubmission: (String, String, String, String, Boolean) -> Unit = { _, _, _, _, _ -> },
    onPublishLearningMaterial: (String, String, String, Boolean) -> Unit = { _, _, _, _ -> },
    modifier: Modifier = Modifier
) {
    var selectedSubmission by remember { mutableStateOf<HomeworkSubmission?>(null) }
    var scoreInput by remember { mutableStateOf("") }
    var maxScoreInput by remember { mutableStateOf("") }
    var feedbackInput by remember { mutableStateOf("") }
    var showMaterialDialog by remember { mutableStateOf(false) }
    var materialTitle by remember { mutableStateOf("") }
    var materialContent by remember { mutableStateOf("") }
    var materialUrl by remember { mutableStateOf("") }
    var shareMaterialWithGroup by remember { mutableStateOf(false) }
    val completedCount = homeworks.count { it.status == HomeworkStatus.COMPLETED }
    val notCompletedCount = homeworks.count { it.status == HomeworkStatus.NOT_COMPLETED }
    val pendingCount = homeworks.count { it.status == HomeworkStatus.PENDING }
    val completionRate = if (homeworks.isNotEmpty()) (completedCount * 100 / homeworks.size) else null

    Column(
        verticalArrangement = Arrangement.spacedBy(Dimens.Spacing16),
        modifier = modifier.fillMaxWidth()
    ) {
        // Homework Summary Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("homework_summary_card"),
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
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ملخص الواجبات",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = completionRate?.let { "الإنجاز: $it%" } ?: "غير مسجل",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = when {
                            completionRate == null -> MaterialTheme.colorScheme.onSurfaceVariant
                            completionRate >= 80 -> EmeraldGreen
                            completionRate >= 60 -> WarmAmber
                            else -> DangerRed
                        }
                    )
                }

                LinearProgressIndicator(
                    progress = { (completionRate ?: 0) / 100f },
                    color = when {
                        completionRate == null -> MaterialTheme.colorScheme.onSurfaceVariant
                        completionRate >= 80 -> EmeraldGreen
                        completionRate >= 60 -> WarmAmber
                        else -> DangerRed
                    },
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing8)
                ) {
                    HomeworkStatPill("مكتمل", completedCount, EmeraldGreen, Modifier.weight(1f))
                    HomeworkStatPill("غير مكتمل", notCompletedCount, DangerRed, Modifier.weight(1f))
                    HomeworkStatPill("قيد المتابعة", pendingCount, WarmAmber, Modifier.weight(1f))
                }
            }
        }

        // Section Header + Add Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "سجل الواجبات (${homeworks.size})",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )

            Button(
                onClick = onAddHomework,
                shape = RoundedCornerShape(Dimens.Radius12),
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryIndigo),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.testTag("add_homework_card_button")
            ) {
                Icon(imageVector = Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "إضافة واجب",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                )
            }
        }

        if (homeworks.isEmpty()) {
            Card(
                shape = RoundedCornerShape(Dimens.Radius20),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("homework_empty_state")
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(Dimens.Spacing24)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(PrimaryIndigo.copy(alpha = 0.12f))
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Assignment,
                            contentDescription = null,
                            tint = PrimaryIndigo,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(Dimens.Spacing12))
                    Text(
                        text = "لا توجد واجبات مسجلة لهذا الشهر",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(Dimens.Spacing6))
                    Text(
                        text = "أضف الواجبات المنزلية وتابع التزام الطالب بها",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(Dimens.Spacing16))
                    Button(
                        onClick = onAddHomework,
                        shape = RoundedCornerShape(Dimens.Radius12),
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryIndigo),
                        modifier = Modifier.testTag("empty_add_homework_button")
                    ) {
                        Icon(imageVector = Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("إضافة أول واجب", fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.Spacing10)) {
                homeworks.forEach { item ->
                    HomeworkItemCard(
                        homework = item,
                        onClick = { onEditHomework(item) },
                        onDelete = { onDeleteHomework(item) }
                    )
                }
            }
        }

        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            modifier = Modifier.fillMaxWidth().testTag("teacher_student_learning_materials_card"),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "مكتبة المواد التعليمية",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    "انشر شرحًا أو رابط ملف للطالب، ويمكنك مشاركته مع مجموعته.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                OutlinedButton(
                    onClick = {
                        materialTitle = ""
                        materialContent = ""
                        materialUrl = ""
                        shareMaterialWithGroup = false
                        showMaterialDialog = true
                    },
                    modifier = Modifier.fillMaxWidth().testTag("teacher_publish_learning_material"),
                ) {
                    Text("نشر مادة تعليمية")
                }
            }
        }

        if (submissions.isNotEmpty() || isLoadingSubmissions || submissionsError != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "تسليمات الطالب (" + submissions.size + ")",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                TextButton(onClick = onRefreshSubmissions, enabled = !isLoadingSubmissions) {
                    Text(if (isLoadingSubmissions) "جارٍ التحديث..." else "تحديث")
                }
            }
            submissionsError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = DangerRed)
            }
            submissions.forEach { submission ->
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth().testTag("teacher_homework_submission_" + submission.id),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                when (submission.status.uppercase()) {
                                    "REVIEWED" -> "تم التصحيح"
                                    "RETURNED" -> "مطلوب إعادة التسليم"
                                    else -> "بانتظار التصحيح"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = when (submission.status.uppercase()) {
                                    "REVIEWED" -> EmeraldGreen
                                    "RETURNED" -> DangerRed
                                    else -> WarmAmber
                                },
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                submission.submittedAt.take(16).replace('T', ' '),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(submission.fileName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        if (!submission.note.isNullOrBlank()) {
                            Text("ملاحظة الطالب: " + submission.note, style = MaterialTheme.typography.bodySmall)
                        }
                        if (submission.score != null && submission.maxScore != null) {
                            Text(
                                "الدرجة: " + submission.score + " من " + submission.maxScore,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (!submission.feedback.isNullOrBlank()) {
                            Text("ملاحظات التصحيح: " + submission.feedback, style = MaterialTheme.typography.bodySmall)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onOpenSubmission(submission.id) },
                                modifier = Modifier.weight(1f).testTag("open_homework_submission_" + submission.id),
                            ) {
                                Text("فتح الملف")
                            }
                            Button(
                                onClick = {
                                    selectedSubmission = submission
                                    scoreInput = submission.score?.toString().orEmpty()
                                    maxScoreInput = submission.maxScore?.toString().orEmpty()
                                    feedbackInput = submission.feedback.orEmpty()
                                },
                                modifier = Modifier.weight(1f).testTag("review_homework_submission_" + submission.id),
                            ) {
                                Text(if (submission.status == "REVIEWED") "تعديل التصحيح" else "تصحيح")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMaterialDialog) {
        AlertDialog(
            onDismissRequest = { showMaterialDialog = false },
            title = { Text("نشر مادة تعليمية") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = materialTitle,
                        onValueChange = { materialTitle = it.take(160) },
                        label = { Text("عنوان المادة") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("learning_material_title"),
                    )
                    OutlinedTextField(
                        value = materialContent,
                        onValueChange = { materialContent = it.take(5000) },
                        label = { Text("شرح أو ملخص (اختياري)") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth().testTag("learning_material_content"),
                    )
                    OutlinedTextField(
                        value = materialUrl,
                        onValueChange = { materialUrl = it.take(2000) },
                        label = { Text("رابط ملف HTTPS (اختياري)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("learning_material_url"),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(
                            checked = shareMaterialWithGroup,
                            onCheckedChange = { shareMaterialWithGroup = it },
                            modifier = Modifier.testTag("learning_material_share_group"),
                        )
                        Text("مشاركة المادة مع المجموعة كلها", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onPublishLearningMaterial(
                            materialTitle,
                            materialContent,
                            materialUrl,
                            shareMaterialWithGroup,
                        )
                        showMaterialDialog = false
                    },
                    enabled = materialTitle.isNotBlank() &&
                        (materialContent.isNotBlank() || materialUrl.startsWith("https://", ignoreCase = true)),
                    modifier = Modifier.testTag("learning_material_publish"),
                ) { Text("نشر") }
            },
            dismissButton = {
                TextButton(onClick = { showMaterialDialog = false }) { Text("إلغاء") }
            },
        )
    }

    selectedSubmission?.let { submission ->
        AlertDialog(
            onDismissRequest = { selectedSubmission = null },
            title = { Text("تصحيح واجب الطالب") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(submission.fileName, style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = scoreInput,
                        onValueChange = { scoreInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("درجة الطالب (اختياري)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("homework_review_score"),
                    )
                    OutlinedTextField(
                        value = maxScoreInput,
                        onValueChange = { maxScoreInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("الدرجة النهائية") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("homework_review_max_score"),
                    )
                    OutlinedTextField(
                        value = feedbackInput,
                        onValueChange = { feedbackInput = it.take(2000) },
                        label = { Text("ملاحظات المدرس") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth().testTag("homework_review_feedback"),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onReviewSubmission(submission.id, scoreInput, maxScoreInput, feedbackInput, false)
                        selectedSubmission = null
                    },
                    modifier = Modifier.testTag("homework_review_save"),
                ) { Text("حفظ التصحيح") }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            onReviewSubmission(submission.id, scoreInput, maxScoreInput, feedbackInput, true)
                            selectedSubmission = null
                        },
                        modifier = Modifier.testTag("homework_review_return"),
                    ) { Text("إرجاع للطالب") }
                    TextButton(onClick = { selectedSubmission = null }) { Text("إلغاء") }
                }
            },
        )
    }
}

@Composable
private fun HomeworkStatPill(
    label: String,
    count: Int,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(Dimens.Radius12),
        color = color.copy(alpha = 0.12f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = color
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = color
            )
        }
    }
}

@Composable
fun HomeworkItemCard(
    homework: Homework,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (statusColor, statusIcon) = when (homework.status) {
        HomeworkStatus.COMPLETED -> EmeraldGreen to Icons.Default.Check
        HomeworkStatus.NOT_COMPLETED -> DangerRed to Icons.Default.Close
        HomeworkStatus.PENDING -> WarmAmber to Icons.Default.HourglassEmpty
    }

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("homework_item_${homework.homeworkId}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(Dimens.Spacing14)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(statusColor.copy(alpha = 0.14f))
            ) {
                Icon(
                    imageVector = statusIcon,
                    contentDescription = homework.status.labelAr,
                    tint = statusColor,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(Dimens.Spacing12))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = homework.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = homework.date.take(10),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = statusColor.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = homework.status.labelAr,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = statusColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                if (!homework.note.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = homework.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("delete_homework_${homework.homeworkId}")
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "حذف",
                    tint = DangerRed
                )
            }
        }
    }
}
