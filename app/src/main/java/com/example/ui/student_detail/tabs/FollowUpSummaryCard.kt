package com.example.ui.student_detail.tabs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.student_detail.FollowUpSeverity
import com.example.ui.student_detail.FollowUpSummary
import com.example.ui.student_detail.StudentDetailTab
import com.example.ui.theme.DangerRed
import com.example.ui.theme.EmeraldGreen

@Composable
internal fun HistoryStatusText(isRefreshing: Boolean, isIncomplete: Boolean) {
    val text = when {
        isRefreshing -> "جارٍ تحديث سجل الطالب من السيرفر..."
        isIncomplete -> "تعذر تحديث السجل كاملًا. المعروض من البيانات المحفوظة على الجهاز وقد يكون ناقصًا."
        else -> return
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = if (isRefreshing) MaterialTheme.colorScheme.onSurfaceVariant else DangerRed
    )
}

@Composable
fun FollowUpSummaryCard(
    summary: FollowUpSummary,
    isRefreshing: Boolean,
    isIncomplete: Boolean,
    onSelectTab: (StudentDetailTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth().testTag("student_follow_up_card"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "الطالب محتاج متابعة في إيه؟",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            HistoryStatusText(isRefreshing, isIncomplete)
            if (summary.items.isEmpty()) {
                val reliable = summary.hasData && !isRefreshing && !isIncomplete
                Text(
                    text = when {
                        reliable -> "لا توجد ملاحظات تستدعي المتابعة حاليًا."
                        summary.hasData -> "لم يظهر ما يستدعي المتابعة في البيانات المتاحة."
                        else -> "لا توجد بيانات كافية للتقييم حتى الآن."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (reliable) EmeraldGreen else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            summary.items.forEach { item ->
                Column(modifier = Modifier.fillMaxWidth().clickable { onSelectTab(item.tab) }) {
                    Text(
                        text = (if (item.severity == FollowUpSeverity.HIGH) "● مهم: " else "● تنبيه: ") + item.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (item.severity == FollowUpSeverity.HIGH) DangerRed else MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = item.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
