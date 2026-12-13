package com.example.ui.messaging

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.model.TeacherMessageAttachment
import kotlinx.coroutines.delay
import java.io.ByteArrayOutputStream

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeacherMessagingListScreen(
    onOpenThread: (String) -> Unit,
    onBack: () -> Unit,
    viewModel: TeacherMessagingViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.loadInbox()
        while (true) {
            delay(30_000)
            viewModel.loadInbox()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("محادثات الطلاب والأسر", fontWeight = FontWeight.Bold)
                        Text(
                            "تواصل مباشر مع ولي الأمر والطالب المصرّح له",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::loadInbox, modifier = Modifier.testTag("teacher_messages_refresh")) {
                        Icon(Icons.Default.Refresh, contentDescription = "تحديث المحادثات")
                    }
                },
            )
        },
        modifier = Modifier.testTag("teacher_messaging_inbox"),
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            state.errorMessage?.let { error ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        error,
                        modifier = Modifier.padding(12.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            when {
                state.isLoading && state.threads.isEmpty() -> {
                    BoxPlaceholder(text = "جارٍ تحميل المحادثات...")
                }
                state.threads.isEmpty() -> {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(28.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Default.ChatBubbleOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text("لا توجد محادثات بعد", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "عندما يفتح ولي الأمر قناة تواصل معك من مدار فاملي ستظهر هنا، ويمكن للطالب المشاركة إذا سمح ولي الأمر بذلك.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(state.threads, key = { it.id }) { thread ->
                            Card(
                                onClick = { onOpenThread(thread.id) },
                                modifier = Modifier.fillMaxWidth().testTag("teacher_message_thread_${thread.id}"),
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(15.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.size(48.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                thread.studentName.take(1).ifBlank { "ط" },
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                thread.studentName,
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                thread.lastMessageAt,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            thread.subjectName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            thread.lastMessagePreview,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    state.errorMessage?.let { error ->
        // Inline errors remain visible; no modal that blocks the inbox.
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeacherMessageThreadScreen(
    threadId: String,
    onBack: () -> Unit,
    viewModel: TeacherMessagingViewModel = viewModel(),
) {
    BackHandler(onBack = onBack)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var draft by remember(threadId) { mutableStateOf("") }
    val recorder = remember(context) { TeacherVoiceRecorder(context) }
    var isRecording by remember(threadId) { mutableStateOf(false) }
    val recordPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            runCatching { recorder.start(); isRecording = true }
                .onFailure { Toast.makeText(context, "تعذر بدء التسجيل الصوتي.", Toast.LENGTH_SHORT).show() }
        } else {
            Toast.makeText(context, "اسمح باستخدام الميكروفون لتسجيل رسالة صوتية.", Toast.LENGTH_SHORT).show()
        }
    }
    val toggleVoiceRecording: () -> Unit = {
        if (isRecording) {
            val voiceNote = recorder.stop()
            isRecording = false
            if (voiceNote != null) viewModel.selectAttachment(voiceNote)
            else Toast.makeText(context, "التسجيل قصير جدًا أو تعذر حفظه.", Toast.LENGTH_SHORT).show()
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            runCatching { recorder.start(); isRecording = true }
                .onFailure { Toast.makeText(context, "تعذر بدء التسجيل الصوتي.", Toast.LENGTH_SHORT).show() }
        } else {
            recordPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    DisposableEffect(recorder) { onDispose { recorder.cancel() } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val resolver = context.contentResolver
            val mime = resolver.getType(uri).orEmpty().lowercase()
            val meta = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    (if (nameIndex >= 0) cursor.getString(nameIndex) else "attachment") to
                        (if (sizeIndex >= 0) cursor.getLong(sizeIndex) else -1L)
                } else null
            }
            val name = meta?.first ?: "attachment"
            val size = meta?.second ?: -1L
            if (size > TeacherMessageAttachment.MAX_BYTES) {
                viewModel.selectAttachment(TeacherMessageAttachment(name, mime, ByteArray(TeacherMessageAttachment.MAX_BYTES + 1)))
            } else {
                val bytes = resolver.openInputStream(uri)?.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > TeacherMessageAttachment.MAX_BYTES) break
                        output.write(buffer, 0, count)
                    }
                    if (total > TeacherMessageAttachment.MAX_BYTES) ByteArray(TeacherMessageAttachment.MAX_BYTES + 1) else output.toByteArray()
                }
                if (bytes != null) viewModel.selectAttachment(TeacherMessageAttachment(name, mime, bytes))
            }
        }
    }

    LaunchedEffect(state.lastSentMessageId) {
        if (state.lastSentMessageId != null) draft = ""
    }

    LaunchedEffect(threadId) {
        viewModel.openThread(threadId)
        viewModel.startRealtimeThread(threadId)
        while (true) {
            delay(30_000)
            viewModel.refreshThread(threadId)
        }
    }
    DisposableEffect(threadId) {
        onDispose { viewModel.stopRealtimeThread(threadId) }
    }

    LaunchedEffect(state.attachmentUrlToOpen) {
        state.attachmentUrlToOpen?.let { url ->
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            viewModel.clearAttachmentUrl()
        }
    }

    val thread = state.selectedThread?.takeIf { it.id == threadId }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(thread?.studentName ?: "محادثة ولي الأمر", fontWeight = FontWeight.Bold)
                        Text(
                            thread?.subjectName ?: "رسائل خاصة بالطالب",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "رجوع")
                    }
                },
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                tonalElevation = 2.dp,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    if (isRecording) {
                        Text(
                            "جارٍ تسجيل الرسالة الصوتية… اضغط الميكروفون لإنهاء التسجيل",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    state.selectedAttachment?.let { file ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "مرفق: ${file.fileName} (${file.byteSize / 1024} ك.ب)",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { viewModel.selectAttachment(null) }) { Text("إزالة") }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconButton(
                            onClick = { picker.launch(arrayOf("image/jpeg", "image/png", "image/webp", "application/pdf", "audio/*")) },
                            enabled = !state.isSending && thread?.isOpen == true,
                            modifier = Modifier.testTag("teacher_message_attachment"),
                        ) {
                            Icon(Icons.Default.AttachFile, contentDescription = "إرفاق صورة أو ملف")
                        }
                        IconButton(
                            onClick = toggleVoiceRecording,
                            enabled = !state.isSending && thread?.isOpen == true,
                            modifier = Modifier.testTag("teacher_message_voice"),
                        ) {
                            Icon(
                                if (isRecording) Icons.Default.MicOff else Icons.Default.Mic,
                                contentDescription = if (isRecording) "إنهاء التسجيل الصوتي" else "تسجيل رسالة صوتية",
                                tint = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            )
                        }
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            modifier = Modifier.weight(1f).testTag("teacher_message_draft"),
                            placeholder = { Text("اكتب ردك للأسرة أو الطالب...") },
                            enabled = !state.isSending && thread?.isOpen == true,
                            maxLines = 4,
                        )
                        IconButton(
                            onClick = { viewModel.sendReply(draft) },
                            enabled = !state.isSending && !isRecording && thread?.isOpen == true &&
                                (draft.isNotBlank() || state.selectedAttachment != null),
                            modifier = Modifier.testTag("teacher_message_send"),
                        ) {
                            if (state.isSending) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            else Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "إرسال الرد")
                        }
                    }
                }
            }
        },
        modifier = Modifier.testTag("teacher_message_thread_screen"),
    ) { padding ->
        when {
            state.isLoading && thread == null -> BoxPlaceholder("جارٍ فتح المحادثة...", Modifier.padding(padding))
            thread == null -> BoxPlaceholder(
                state.errorMessage ?: "هذه المحادثة غير متاحة لهذا المدرس.",
                Modifier.padding(padding),
            )
            else -> {
                Column(Modifier.fillMaxSize().padding(padding)) {
                    if (!thread.isOpen) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(
                                "هذه المحادثة مغلقة. يمكنك قراءة الرسائل السابقة فقط.",
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    state.errorMessage?.let { error ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(error, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(10.dp))
                        }
                    }
                    if (thread.messages.isEmpty()) {
                        Box(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "لا توجد رسائل حتى الآن. اكتب أول رد للأسرة.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(thread.messages, key = { it.id }) { message ->
                                TeacherMessageBubble(
                                    message = message,
                                    onOpenAttachment = viewModel::openAttachment,
                                    onToggleReaction = { emoji -> viewModel.toggleReaction(threadId, message.id, emoji) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TeacherMessageBubble(
    message: com.example.core.model.TeacherChatMessage,
    onOpenAttachment: (String) -> Unit,
    onToggleReaction: (String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.isFromTeacher) Alignment.End else Alignment.Start,
    ) {
        Surface(
            color = if (message.isFromTeacher) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = if (message.isFromTeacher) 4.dp else 18.dp,
                bottomStart = 18.dp,
                bottomEnd = 18.dp,
            ),
            border = if (message.isFromTeacher) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Column(Modifier.padding(14.dp)) {
                Text(
                    when (message.senderRole) {
                        "TEACHER" -> "أنت • المدرس"
                        "STUDENT" -> "الطالب"
                        else -> "ولي الأمر"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(4.dp))
                Text(message.body, style = MaterialTheme.typography.bodyMedium)
                message.attachmentName?.let { name ->
                    val isVoice = message.attachmentMimeType?.startsWith("audio/") == true
                    val isImage = message.attachmentMimeType?.startsWith("image/") == true
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        onClick = { message.attachmentPath?.let(onOpenAttachment) },
                        enabled = !message.attachmentPath.isNullOrBlank(),
                        shape = RoundedCornerShape(14.dp),
                        color = if (message.isFromTeacher) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                            else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                if (isVoice) Icons.Default.PlayCircle else Icons.Default.AttachFile,
                                contentDescription = if (isVoice) "تشغيل التسجيل الصوتي" else if (isImage) "فتح الصورة" else "فتح المرفق",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    when { isVoice -> "رسالة صوتية"; isImage -> "صورة"; else -> name },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    if (message.attachmentPath.isNullOrBlank()) "جارٍ الإرسال" else if (isVoice) "اضغط للاستماع" else name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                if (message.reactions.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        message.reactions.forEach { reaction ->
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (reaction.reactedByMe) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Text(
                                    "${reaction.emoji} ${reaction.count}",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("👍", "❤️", "😂", "😮", "😢", "👏").forEach { emoji ->
                        val active = message.reactions.firstOrNull { it.emoji == emoji }?.reactedByMe == true
                        Surface(
                            onClick = { onToggleReaction(emoji) },
                            shape = RoundedCornerShape(50),
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(emoji, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
                        }
                    }
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    buildString {
                        append(message.createdAt)
                        if (message.isRead) append(" • مقروءة")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun BoxPlaceholder(
    text: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(22.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(22.dp),
            strokeWidth = 2.dp,
        )
        Spacer(Modifier.height(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
