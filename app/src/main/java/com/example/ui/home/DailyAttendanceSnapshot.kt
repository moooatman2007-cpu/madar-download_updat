package com.example.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp

@Composable
fun DailyAttendanceSnapshotCard(
    totalStudents: Int,
    presentCount: Int,
    absentCount: Int,
    notRecordedCount: Int,
    attendancePercentage: Float,
    palette: HomePalette,
    onViewStudentsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val recordedToday = presentCount + absentCount

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("home_daily_snapshot_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.border),
        elevation = CardDefaults.cardElevation(defaultElevation = if (palette.isDark) 0.dp else 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "ملخص الحضور اليومي",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                        color = palette.textPrimary
                    )
                    Text(
                        text = when {
                            totalStudents == 0 -> "أضف طلابك للبدء في متابعة الحضور"
                            recordedToday == 0 -> "لم يبدأ تسجيل حضور اليوم بعد"
                            else -> "إجمالي المسجلين اليوم: $recordedToday من $totalStudents"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.navySoft,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onViewStudentsClick)
                        .testTag("home_snapshot_students_link")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "الطلاب: $totalStudents",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (palette.isDark) palette.textPrimary else palette.navy
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "عرض الطلاب",
                            tint = if (palette.isDark) palette.gold else palette.navy,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AttendanceMetricTile(
                    label = "حاضر",
                    value = presentCount,
                    color = palette.successText,
                    bg = palette.successBg,
                    modifier = Modifier.weight(1f)
                )
                AttendanceMetricTile(
                    label = "غائب",
                    value = absentCount,
                    color = palette.criticalText,
                    bg = palette.criticalBg,
                    modifier = Modifier.weight(1f)
                )
                AttendanceMetricTile(
                    label = "لم يسجل",
                    value = notRecordedCount,
                    color = palette.neutralText,
                    bg = palette.neutralBg,
                    modifier = Modifier.weight(1f)
                )
            }

            if (totalStudents > 0 && recordedToday > 0) {
                Spacer(modifier = Modifier.height(12.dp))
                val pct = attendancePercentage.toInt().coerceIn(0, 100)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "نسبة التسجيل اليوم",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (pct >= 75) palette.successText else palette.gold
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (attendancePercentage / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(CircleShape),
                    color = if (pct >= 75) palette.successText else palette.gold,
                    trackColor = palette.surfaceMuted,
                    strokeCap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
private fun AttendanceMetricTile(
    label: String,
    value: Int,
    color: Color,
    bg: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bg,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "$value",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black),
                color = color
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = color.copy(alpha = 0.92f),
                maxLines = 1
            )
        }
    }
}
