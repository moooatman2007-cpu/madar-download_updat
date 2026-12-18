package com.example.ui.messaging

import android.media.MediaPlayer
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.graphics.Color
import coil.compose.AsyncImage
import com.example.core.model.TeacherChatMessage
import com.example.ui.theme.TeacherChatTokens
import kotlinx.coroutines.delay

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TeacherChatAttachmentPreview(
    message: TeacherChatMessage,
    isFromTeacher: Boolean = message.isFromTeacher,
    onOpenAttachment: (String) -> Unit,
    onResolveAttachmentUrl: suspend (String) -> String?,
    onLongClick: () -> Unit = {},
) {
    val path = message.attachmentPath
    val mime = message.attachmentMimeType.orEmpty().lowercase()
    val isImage = mime.startsWith("image/")
    val isVideo = mime.startsWith("video/")
    val isAudio = mime.startsWith("audio/")

    if (path.isNullOrBlank()) {
        TeacherAttachmentFallback(
            name = message.attachmentName.orEmpty(),
            hint = if (message.isFailed) "فشل الإرسال" else "قيد الإرسال",
            isFromTeacher = isFromTeacher,
            onClick = null,
            onLongClick = onLongClick,
        )
        return
    }
    if (!isImage && !isVideo && !isAudio) {
        TeacherAttachmentFallback(
            name = message.attachmentName.orEmpty(),
            hint = "اضغط لفتح الملف",
            isFromTeacher = isFromTeacher,
            onClick = { onOpenAttachment(path) },
            onLongClick = onLongClick,
        )
        return
    }

    var signedUrl by remember(path) { mutableStateOf<String?>(null) }
    var failed by remember(path) { mutableStateOf(false) }
    LaunchedEffect(path) {
        signedUrl = onResolveAttachmentUrl(path)
        failed = signedUrl.isNullOrBlank()
    }

    when {
        signedUrl.isNullOrBlank() && !failed -> Box(
            modifier = Modifier
                .widthIn(min = 180.dp)
                .fillMaxWidth()
                .height(88.dp)
                .combinedClickable(onClick = {}, onLongClick = onLongClick),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = if (isFromTeacher) Color.White else MaterialTheme.colorScheme.primary,
            )
        }
        failed -> TeacherAttachmentFallback(
            name = message.attachmentName.orEmpty(),
            hint = "تعذر تحميل الوسائط. اضغط للفتح",
            isFromTeacher = isFromTeacher,
            onClick = { onOpenAttachment(path) },
            onLongClick = onLongClick,
        )
        isImage -> AsyncImage(
            model = signedUrl,
            contentDescription = "صورة مرفقة",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 260.dp)
                .clip(RoundedCornerShape(12.dp))
                .combinedClickable(
                    onClick = { onOpenAttachment(path) },
                    onLongClick = onLongClick,
                ),
        )
        isVideo -> AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .clip(RoundedCornerShape(12.dp))
                .combinedClickable(onClick = {}, onLongClick = onLongClick),
            factory = { context ->
                VideoView(context).apply {
                    val video = this
                    setMediaController(MediaController(context).apply { setAnchorView(video) })
                    tag = signedUrl
                    setVideoURI(Uri.parse(signedUrl))
                }
            },
            update = { video ->
                if (video.tag != signedUrl) {
                    video.tag = signedUrl
                    video.setVideoURI(Uri.parse(signedUrl))
                }
            },
        )
        isAudio -> TeacherInlineAudioPlayer(
            url = signedUrl!!,
            isFromTeacher = isFromTeacher,
            onLongClick = onLongClick,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TeacherAttachmentFallback(
    name: String,
    hint: String,
    isFromTeacher: Boolean,
    onClick: (() -> Unit)?,
    onLongClick: () -> Unit = {},
) {
    val chatColors = TeacherChatTokens.colors()
    val containerColor = if (isFromTeacher) chatColors.sentAttachmentContainer else chatColors.receivedAttachmentContainer
    val titleColor = if (isFromTeacher) chatColors.sentAttachmentText else chatColors.receivedAttachmentText
    val subtextColor = if (isFromTeacher) chatColors.sentAttachmentSubtext else chatColors.receivedAttachmentSubtext

    Row(
        modifier = Modifier
            .widthIn(min = 180.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(containerColor)
            .combinedClickable(
                onClick = { onClick?.invoke() },
                onLongClick = onLongClick,
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Default.AttachFile,
            contentDescription = "مرفق",
            tint = titleColor,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.labelMedium,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = subtextColor,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TeacherInlineAudioPlayer(
    url: String,
    isFromTeacher: Boolean,
    onLongClick: () -> Unit = {},
) {
    val chatColors = TeacherChatTokens.colors()
    val containerColor = if (isFromTeacher) chatColors.sentAttachmentContainer else chatColors.receivedAttachmentContainer
    val textColor = if (isFromTeacher) chatColors.sentAttachmentText else chatColors.receivedAttachmentText
    val subtextColor = if (isFromTeacher) chatColors.sentAttachmentSubtext else chatColors.receivedAttachmentSubtext

    var player by remember(url) { mutableStateOf<MediaPlayer?>(null) }
    var ready by remember(url) { mutableStateOf(false) }
    var failed by remember(url) { mutableStateOf(false) }
    var playing by remember(url) { mutableStateOf(false) }
    var duration by remember(url) { mutableStateOf(0) }
    var position by remember(url) { mutableStateOf(0) }

    DisposableEffect(url) {
        val mediaPlayer = MediaPlayer()
        player = mediaPlayer
        mediaPlayer.setOnPreparedListener { duration = it.duration.coerceAtLeast(0); ready = true }
        mediaPlayer.setOnCompletionListener { playing = false; position = 0 }
        mediaPlayer.setOnErrorListener { _, _, _ -> failed = true; playing = false; true }
        try { mediaPlayer.setDataSource(url); mediaPlayer.prepareAsync() } catch (_: Throwable) { failed = true }
        onDispose {
            runCatching { mediaPlayer.stop() }
            runCatching { mediaPlayer.release() }
            if (player === mediaPlayer) player = null
        }
    }
    LaunchedEffect(playing, url) {
        while (playing) {
            position = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0)
            delay(250)
        }
    }
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .widthIn(min = 190.dp)
            .fillMaxWidth()
            .combinedClickable(onClick = {}, onLongClick = onLongClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                onClick = {
                    val active = player ?: return@IconButton
                    if (playing) { active.pause(); playing = false } else if (ready) { active.start(); playing = true }
                },
                enabled = ready && !failed,
                modifier = Modifier.minimumInteractiveComponentSize(),
            ) {
                Icon(
                    imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (playing) "إيقاف مؤقت" else "تشغيل التسجيل الصوتي",
                    tint = textColor,
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                when {
                    failed -> Text(
                        "تعذر تشغيل التسجيل",
                        style = MaterialTheme.typography.labelSmall,
                        color = chatColors.failedTint,
                    )
                    !ready -> Text(
                        "جارٍ تجهيز الصوت...",
                        style = MaterialTheme.typography.labelSmall,
                        color = subtextColor,
                    )
                    else -> CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            "${formatTeacherAudioTime(position)} / ${formatTeacherAudioTime(duration)}",
                            style = MaterialTheme.typography.labelMedium.copy(
                                textDirection = TextDirection.Ltr,
                            ),
                            color = textColor,
                        )
                    }
                }
            }
            if (!ready && !failed) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(16.dp),
                    strokeWidth = 2.dp,
                    color = textColor,
                )
            }
        }
    }
}

private fun formatTeacherAudioTime(milliseconds: Int): String {
    val seconds = (milliseconds / 1000).coerceAtLeast(0)
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
