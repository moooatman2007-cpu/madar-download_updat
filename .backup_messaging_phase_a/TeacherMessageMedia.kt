package com.example.ui.messaging

import android.media.MediaPlayer
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.graphics.Color
import coil.compose.AsyncImage
import com.example.core.model.TeacherChatMessage
import kotlinx.coroutines.delay

@Composable
internal fun TeacherChatAttachmentPreview(
    message: TeacherChatMessage,
    onOpenAttachment: (String) -> Unit,
    onResolveAttachmentUrl: suspend (String) -> String?,
) {
    val path = message.attachmentPath
    val mime = message.attachmentMimeType.orEmpty().lowercase()
    val isImage = mime.startsWith("image/")
    val isVideo = mime.startsWith("video/")
    val isAudio = mime.startsWith("audio/")

    if (path.isNullOrBlank()) {
        TeacherAttachmentFallback(message.attachmentName.orEmpty(), "جارٍ الإرسال", null)
        return
    }
    if (!isImage && !isVideo && !isAudio) {
        TeacherAttachmentFallback(message.attachmentName.orEmpty(), "اضغط لفتح الملف") { onOpenAttachment(path) }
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
            modifier = Modifier.fillMaxWidth().height(88.dp),
            contentAlignment = Alignment.Center,
        ) { CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp) }
        failed -> TeacherAttachmentFallback(message.attachmentName.orEmpty(), "تعذر تحميل الوسائط. اضغط للفتح") {
            onOpenAttachment(path)
        }
        isImage -> AsyncImage(
            model = signedUrl,
            contentDescription = "صورة مرفقة",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(RoundedCornerShape(14.dp))
                .clickable { onOpenAttachment(path) },
        )
        isVideo -> AndroidView(
            modifier = Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(14.dp)),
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
        isAudio -> TeacherInlineAudioPlayer(url = signedUrl!!)
    }
}

@Composable
private fun TeacherAttachmentFallback(name: String, hint: String, onClick: (() -> Unit)?) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Default.AttachFile, contentDescription = null)
        Column(modifier = Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TeacherInlineAudioPlayer(url: String) {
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
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = {
                    val active = player ?: return@IconButton
                    if (playing) { active.pause(); playing = false } else if (ready) { active.start(); playing = true }
                },
                enabled = ready && !failed,
            ) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = "تشغيل الرسالة الصوتية") }
            Column(Modifier.weight(1f)) {
                Text("رسالة صوتية", style = MaterialTheme.typography.labelMedium)
                Text(
                    when {
                        failed -> "تعذر تشغيل التسجيل"
                        !ready -> "جارٍ تجهيز الصوت..."
                        else -> "${formatTeacherAudioTime(position)} / ${formatTeacherAudioTime(duration)}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!ready && !failed) CircularProgressIndicator(Modifier.size(17.dp), strokeWidth = 2.dp)
        }
    }
}

private fun formatTeacherAudioTime(milliseconds: Int): String {
    val seconds = (milliseconds / 1000).coerceAtLeast(0)
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
