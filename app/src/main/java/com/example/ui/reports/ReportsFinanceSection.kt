package com.example.ui.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.DangerRed
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.PrimaryIndigo

internal fun LazyListScope.financeSectionContent(
    uiState: ReportsUiState,
    onUnlockClick: () -> Unit,
    onLockClick: () -> Unit,
    onChangePinClick: () -> Unit,
    onNavigateToStudentDetail: (String) -> Unit
) {
    val privacy = uiState.financialPrivacy
    val finance = uiState.financeSummary

    if (!privacy.isUnlocked) {
        item(key = "finance_privacy_locked_card") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("finance_privacy_locked_card"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = AmberWarning.copy(alpha = 0.14f),
                        modifier = Modifier.size(56.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Lock, contentDescription = null, tint = AmberWarning, modifier = Modifier.size(28.dp))
                        }
                    }
                    Text(
                        text = "الإجماليات المالية محمية",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Black,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = if (privacy.isPinConfigured) {
                            "أدخل رمز الخصوصية المكون من 6 أرقام لعرض التحصيل والمتبقي وتفاصيل المجموعات."
                        } else {
                            "أنشئ رمز خصوصية من 6 أرقام لحماية إجماليات التحصيل والمتبقي قبل عرضها."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = onUnlockClick,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AmberWarning, contentColor = Color.Black),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("finance_unlock_button")
                    ) {
                        Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (privacy.isPinConfigured) "إدخال رمز الخصوصية" else "إنشاء رمز الخصوصية",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
        return
    }

    // Unlocked controls bar
    item(key = "finance_unlocked_controls") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onLockClick,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 42.dp)
                    .testTag("finance_lock_button")
            ) {
                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("إخفاء الأرقام", style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = onChangePinClick,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 42.dp)
            ) {
                Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("تغيير الرمز", style = MaterialTheme.typography.labelMedium)
            }
        }
    }

    uiState.financeLoadError?.let { err ->
        item(key = "finance_refresh_error") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = DangerRed.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.3f))
            ) {
                Text(
                    text = "تعذر تحديث بيانات المدفوعات من الخادم (يتم عرض البيانات المحفوظة محليًا): $err",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }

    if (!finance.hasRecordsForMonth) {
        item(key = "finance_empty_month") {
            ReportsEmptyStateCard(
                icon = Icons.Default.AccountBalanceWallet,
                title = "لا توجد سجلات دفع لهذا الشهر",
                subtitle = "لم يتم تسجيل مستحقات أو دفعات في شهر ${finance.month}/${finance.year}. الطلاب بلا سجل لا يُعدّون مديونين."
            )
        }
    } else {
        item(key = "finance_summary_card") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("finance_summary_card"),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "ملخص شهر ${finance.month}/${finance.year}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Black
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = EmeraldGreen.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = "تحصيل ${finance.collectionRate.toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = EmeraldGreen,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    LinearProgressIndicator(
                        progress = { (finance.collectionRate / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp)),
                        color = EmeraldGreen,
                        trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        strokeCap = StrokeCap.Round
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FinanceAmountBox("المستحق المسجل", "${formatCurrencyCompact(finance.totalDue)} ج.م", PrimaryIndigo, Modifier.weight(1f))
                        FinanceAmountBox("المحصّل", "${formatCurrencyCompact(finance.totalCollected)} ج.م", EmeraldGreen, Modifier.weight(1f))
                        FinanceAmountBox("المتبقي", "${formatCurrencyCompact(finance.totalRemaining)} ج.م", DangerRed, Modifier.weight(1f))
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        FinanceCountPill("مسدد بالكامل", finance.paidCount, EmeraldGreen)
                        FinanceCountPill("سداد جزئي", finance.partialCount, AmberWarning)
                        FinanceCountPill("متأخر", finance.unpaidCount, DangerRed)
                    }

                    if (finance.studentsWithoutRecordCount > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                            Text(
                                text = "${finance.studentsWithoutRecordCount} طالب بدون سجل مالي لهذا الشهر (لا يُحسب كمبلغ متأخر مؤكد).",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (finance.byMonth.any { it.recordCount > 0 }) {
        item(key = "finance_by_month_card") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("التحصيل حسب الأشهر", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    ReportsMiniBarChart(
                        items = finance.byMonth.filter { it.recordCount > 0 }.map { row ->
                            Triple(
                                "${row.labelAr} (${formatCurrencyCompact(row.totalCollected)}/${formatCurrencyCompact(row.totalDue)})",
                                row.collectionRate,
                                EmeraldGreen
                            )
                        }
                    )
                }
            }
        }
    }

    if (finance.byGroup.any { it.totalDue > 0.0 }) {
        item(key = "finance_by_group_header") {
            Text("التحصيل حسب المجموعة", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
        items(finance.byGroup.filter { it.totalDue > 0.0 }, key = { "fin_group_${it.groupId}" }) { g ->
            FinanceBreakdownRowCard(
                title = g.groupName,
                totalDue = g.totalDue,
                totalCollected = g.totalCollected,
                totalRemaining = g.totalRemaining,
                rate = g.collectionRate,
                unrecorded = g.studentsWithoutRecordCount
            )
        }
    }

    if (finance.byGrade.any { it.totalDue > 0.0 }) {
        item(key = "finance_by_grade_header") {
            Text("التحصيل حسب الصف", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
        items(finance.byGrade.filter { it.totalDue > 0.0 }, key = { "fin_grade_${it.gradeId}" }) { g ->
            FinanceBreakdownRowCard(
                title = g.gradeName,
                totalDue = g.totalDue,
                totalCollected = g.totalCollected,
                totalRemaining = g.totalRemaining,
                rate = g.collectionRate,
                unrecorded = g.studentsWithoutRecordCount
            )
        }
    }

    if (finance.studentsWithRemaining.isNotEmpty()) {
        item(key = "finance_remaining_header") {
            Text("طلاب عليهم مبالغ متبقية", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
        items(finance.studentsWithRemaining, key = { "fin_rem_${it.student.studentId}" }) { item ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onNavigateToStudentDetail(item.student.studentId) },
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = item.student.fullName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${item.gradeName} • ${item.groupName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "مدفوع: ${formatCurrencyCompact(item.paidAmount)} من ${formatCurrencyCompact(item.amountDue)} ج.م",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = (if (item.isPartiallyPaid) AmberWarning else DangerRed).copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = "متبقي ${formatCurrencyCompact(item.remainingAmount)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (item.isPartiallyPaid) AmberWarning else DangerRed,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "فتح ملف الطالب", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun FinanceAmountBox(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = color.copy(alpha = 0.08f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Black, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun FinanceCountPill(label: String, count: Int, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(count.toString(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Black, color = color)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FinanceBreakdownRowCard(
    title: String,
    totalDue: Double,
    totalCollected: Double,
    totalRemaining: Double,
    rate: Float,
    unrecorded: Int
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("${rate.toInt()}%", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Black, color = EmeraldGreen)
            }
            LinearProgressIndicator(
                progress = { (rate / 100f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
                color = EmeraldGreen,
                trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            )
            Text(
                text = "محصّل: ${formatCurrencyCompact(totalCollected)} • متبقي: ${formatCurrencyCompact(totalRemaining)} • مستحق: ${formatCurrencyCompact(totalDue)} ج.م",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (unrecorded > 0) {
                Text(
                    text = "بدون سجل لهذا الشهر: $unrecorded طالب",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }
    }
}
