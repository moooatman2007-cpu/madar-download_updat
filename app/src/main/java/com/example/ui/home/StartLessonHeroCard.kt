package com.example.ui.home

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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun StartLessonHeroCard(
    todayGroupsCount: Int,
    palette: HomePalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = palette.navy,
        border = BorderStroke(1.dp, palette.goldBorder.copy(alpha = 0.55f)),
        shadowElevation = if (palette.isDark) 0.dp else 3.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("home_primary_start_lesson_btn")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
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
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(palette.goldSoft.copy(alpha = if (palette.isDark) 0.95f else 0.18f))
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = if (palette.isDark) palette.gold else palette.goldBorder,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column {
                    Text(
                        text = "ابدأ الحصة الآن",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black),
                        color = palette.navyTextOnSolid
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (todayGroupsCount > 0) {
                            "تسجيل الحضور والتسميع والاختبارات • $todayGroupsCount حصص اليوم"
                        } else {
                            "تسجيل الحضور والتسميع والاختبارات الفورية"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.navyTextOnSolid.copy(alpha = 0.82f)
                    )
                }
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = "ابدأ الحصة",
                tint = palette.goldBorder,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
