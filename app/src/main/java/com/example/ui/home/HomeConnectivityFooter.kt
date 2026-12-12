package com.example.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Sync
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
import com.example.BuildConfig

@Composable
fun HomeConnectivityFooter(
    connectivityState: ConnectivityBadgeState,
    pendingOutboxCount: Int,
    failedOutboxCount: Int,
    palette: HomePalette,
    onRetrySyncClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (icon, label, tint) = when (connectivityState) {
        ConnectivityBadgeState.ONLINE_SYNCED -> Triple(
            Icons.Default.CloudDone,
            "متصل ومزامن",
            palette.successText
        )
        ConnectivityBadgeState.SYNCING -> Triple(
            Icons.Default.Sync,
            "بانتظار مزامنة $pendingOutboxCount عملية",
            palette.gold
        )
        ConnectivityBadgeState.UNSYNCED_FAILED -> Triple(
            Icons.Default.ErrorOutline,
            "تعذر مزامنة $failedOutboxCount عملية — اضغط للمحاولة",
            palette.criticalText
        )
        ConnectivityBadgeState.OFFLINE -> Triple(
            Icons.Default.CloudOff,
            if (pendingOutboxCount > 0) {
                "غير متصل • $pendingOutboxCount بانتظار المزامنة"
            } else {
                "غير متصل بالإنترنت"
            },
            palette.warningText
        )
    }

    val isActionable = connectivityState == ConnectivityBadgeState.UNSYNCED_FAILED ||
        connectivityState == ConnectivityBadgeState.SYNCING

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.surfaceMuted.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, palette.border.copy(alpha = 0.8f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("home_connectivity_footer")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (isActionable) {
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onRetrySyncClick)
                        } else {
                            Modifier
                        }
                    )
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = tint,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = palette.textSecondary
                )
            }

            Text(
                text = "مدار • v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textMuted,
                modifier = Modifier.testTag("home_version_label")
            )
        }
    }
}
