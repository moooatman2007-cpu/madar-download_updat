package com.example.ui.students

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun StudentImportErrorDialog(
    message: String,
    onRetryDocumentPicker: () -> Unit,
    onRetryContentPicker: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("student_import_error_dialog"),
        title = {
            Text(
                text = "تعذر استيراد الملف",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
                Text(
                    text = "الصيغ المدعومة: Excel (.xlsx) و CSV (UTF-8 أو UTF-16 أو Windows-1256). تأكد من وجود عمود «اسم الطالب» و«الصف».",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onRetryDocumentPicker,
                modifier = Modifier.testTag("student_import_error_retry_button")
            ) {
                Text("اختيار ملف آخر")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = onRetryContentPicker,
                    modifier = Modifier.testTag("student_import_error_alt_picker_button")
                ) {
                    Text("تصفح بديل")
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("student_import_error_dismiss_button")
                ) {
                    Text("إغلاق")
                }
            }
        }
    )
}

@Composable
internal fun StudentImportLoadingDialog(
    processing: Boolean,
    loadingMessage: String? = null,
    errorMessage: String?,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!processing) onDismiss() },
        modifier = Modifier.testTag("student_import_loading_dialog"),
        title = {
            Text(
                text = "معاينة استيراد الطلاب",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (processing) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("student_import_loading_spinner")
                    )
                    Text(
                        text = loadingMessage?.takeIf { it.isNotBlank() } ?: "جارٍ فتح الملف وتجهيز معاينة الطلاب...",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "لم يتم حفظ أو إضافة أي طالب حتى الآن.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = errorMessage ?: "تعذر تجهيز معاينة الملف.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = "لم يتم حفظ أي بيانات. يمكنك اختيار ملف آخر بصيغة XLSX أو CSV.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = if (processing) onDismiss else onRetry,
                enabled = !processing,
                modifier = Modifier.testTag("student_import_loading_retry_button")
            ) {
                Text(if (processing) "جارٍ الفتح..." else "اختيار ملف آخر")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !processing,
                modifier = Modifier.testTag("student_import_loading_close_button")
            ) {
                Text("إغلاق")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudentImportPreviewDialog(
    preview: StudentImportPreview,
    processing: Boolean,
    errorMessage: String? = null,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!processing) onDismiss() },
        modifier = Modifier.testTag("student_import_preview_dialog"),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("مراجعة استيراد الطلاب", style = MaterialTheme.typography.titleLarge)
                Text(
                    preview.fileName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ImportCountPill(
                        label = "الإجمالي: ${preview.totalCount}",
                        background = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        testTag = "import_pill_total"
                    )
                    ImportCountPill(
                        label = "جاهز: ${preview.validCount}",
                        background = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        testTag = "import_pill_valid"
                    )
                    ImportCountPill(
                        label = "مكرر: ${preview.duplicateCount}",
                        background = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        testTag = "import_pill_duplicate"
                    )
                    ImportCountPill(
                        label = "خطأ: ${preview.errorCount}",
                        background = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        testTag = "import_pill_error"
                    )
                }

                if (!errorMessage.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("student_import_preview_error")
                    ) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }

                Text(
                    "لن يتم استيراد المكرر أو الصفوف التي تحتوي على أخطاء. راجع البيانات قبل الاعتماد.",
                    style = MaterialTheme.typography.bodySmall
                )
                HorizontalDivider()
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .testTag("student_import_preview_list"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(preview.rows, key = { it.sourceRow }) { row ->
                        Column(
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.testTag("student_import_row_${row.sourceRow}")
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "#${row.sourceRow}",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelSmall
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    row.fullName.ifBlank { "اسم غير محدد" },
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            val details = buildString {
                                append(row.gradeName.ifBlank { "بدون صف" })
                                append(" • ")
                                append(row.parentPhone.ifBlank { "بدون هاتف" })
                                if (!row.groupName.isNullOrBlank()) {
                                    append(" • ")
                                    append(row.groupName)
                                }
                            }
                            Text(
                                text = details,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val issue = row.error ?: row.duplicateReason
                            if (issue != null) {
                                Text(
                                    text = issue,
                                    color = if (row.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            } else {
                                Text(
                                    text = "جاهز للإضافة",
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !processing && preview.validCount > 0,
                modifier = Modifier.testTag("student_import_confirm_button")
            ) {
                if (processing) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text("استيراد ${preview.validCount} طالب")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !processing,
                modifier = Modifier.testTag("student_import_cancel_button")
            ) {
                Text("إلغاء")
            }
        }
    )
}

@Composable
private fun ImportCountPill(
    label: String,
    background: Color,
    contentColor: Color,
    testTag: String
) {
    Surface(
        color = background,
        contentColor = contentColor,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.testTag(testTag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
        )
    }
}
