package com.example.ui.home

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
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.SystemMonitoringAlert

@Composable
fun HomeSystemAlertsBanner(
    alerts: List<SystemMonitoringAlert>,
    failedOutboxCount: Int,
    palette: HomePalette,
    onRetry: () -> Unit,
    onOpenDetails: () -> Unit = onRetry,
    modifier: Modifier = Modifier
) {
    if (alerts.isEmpty() && failedOutboxCount <= 0) return

    val totalAlerts = alerts.size
    val hasOnlyOutboxFailures = alerts.isEmpty() && failedOutboxCount > 0
    val latestAlert = alerts.firstOrNull()
    val titleText = when {
        totalAlerts > 1 -> "تنبيهات بالنظام ($totalAlerts)"
        totalAlerts == 1 -> "تنبيه بالنظام"
        else -> "عمليات متوقفة عن المزامنة ($failedOutboxCount)"
    }
    val detailText = when {
        latestAlert != null && latestAlert.message.isNotBlank() -> latestAlert.message
        failedOutboxCount > 0 -> "توجد $failedOutboxCount عمليات لم تكتمل مزامنتها مع الخادم. اضغط لعرض التفاصيل."
        else -> "يوجد تنبيه متعلق بخدمات النظام أو رسائل واتساب يتطلب متابعتك."
    }

    Card(
        onClick = onOpenDetails,
        modifier = modifier
            .fillMaxWidth()
            .testTag("system_monitoring_banner"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = palette.criticalBg),
        border = BorderStroke(1.dp, palette.criticalBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(palette.criticalText.copy(alpha = 0.14f))
            ) {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = "تنبيه بالنظام",
                    tint = palette.criticalText,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.criticalText
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = detailText,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val failures = latestAlert?.failureCount ?: 0
                if (failures > 0) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "حالات الفشل المسجلة: $failures",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.criticalText
                    )
                }
            }

            OutlinedButton(
                onClick = if (hasOnlyOutboxFailures) onOpenDetails else onRetry,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, palette.criticalBorder),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.criticalText),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.testTag("home_system_alert_retry_btn")
            ) {
                if (!hasOnlyOutboxFailures) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Text(
                    text = if (hasOnlyOutboxFailures) "التفاصيل" else "تحديث",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}
