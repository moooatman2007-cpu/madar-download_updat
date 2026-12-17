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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.model.TeacherChatMessage
import com.example.core.model.TeacherChatTimeFormatter
import com.example.core.model.TeacherMessageAttachment
import kotlinx.coroutines.delay
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeacherMessagingListScreen(
    onOpenThread: (String) -> Unit,
    onBack: () -> Unit,
    viewModel: TeacherMessagingViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var searchQuery by remember { mutableStateOf("") }
    var showBroadcastDialog by remember { mutableStateOf(false) }
    var broadcastDraft by remember { mutableStateOf("") }

    val openThreadIds = state.threads.filter { it.isOpen }.map { it.id }.toSet()
    val selectedCount = state.selectedThreadIds.intersect(openThreadIds).size
    val allOpenSelected = openThreadIds.isNotEmpty() && openThreadIds.all { it in state.selectedThreadIds }
    val visibleThreads = remember(state.threads, searchQuery) {
        TeacherMessagingBulkSelection.filter(state.threads, searchQuery)
    }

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
                        Text("محادثات الطالب وولي الأمر", fontWeight = FontWeight.Bold)
                        Text(
                            "قناتان منفصلتان لكل طالب — من غير خلط للرسائل",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(
                        onClick = viewModel::loadInbox,
                        enabled = !state.isBroadcasting,
                        modifier = Modifier.testTag("teacher_messages_refresh")
                    ) {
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
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("teacher_messages_search"),
                singleLine = true,
                label = { Text("بحث سريع") },
                placeholder = { Text("اسم الطالب أو المادة أو آخر رسالة") },
            )

            if (state.threads.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = allOpenSelected,
                                    onCheckedChange = { viewModel.toggleSelectAllOpenThreads() },
                                    enabled = openThreadIds.isNotEmpty() && !state.isBroadcasting,
                                    modifier = Modifier.testTag("teacher_messages_select_all"),
                                )
                                Column {
                                    Text("تحديد كل المحادثات المفتوحة", fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "$selectedCount محددة من أصل ${openThreadIds.size} محادثة مفتوحة",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (selectedCount > 0) {
                                TextButton(
                                    onClick = viewModel::clearThreadSelection,
                                    enabled = !state.isBroadcasting,
                                ) { Text("إلغاء التحديد") }
                            }
                        }
                        Button(
                            onClick = {
                                broadcastDraft = ""
                                showBroadcastDialog = true
                            },
                            enabled = selectedCount > 0 && !state.isBroadcasting,
                            modifier = Modifier.fillMaxWidth().testTag("teacher_messages_broadcast"),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("إرسال رسالة جماعية إلى $selectedCount")
                        }
                        if (state.isBroadcasting && state.broadcastTotal > 0) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = state.broadcastProgress.toFloat() / state.broadcastTotal.toFloat(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                "جاري الإرسال: ${state.broadcastProgress} من ${state.broadcastTotal}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            state.broadcastSummary?.let { summary ->
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Text(summary, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                }
            }

            state.errorMessage?.let { error ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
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
                            "ستظهر هنا قنوات مستقلة للطالب وولي الأمر. القناة غير المرتبطة أو المغلقة أو الموقوفة لأسباب تتعلق بالسلامة تكون للعرض فقط.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                visibleThreads.isEmpty() -> {
                    BoxPlaceholder("لا توجد محادثات تطابق البحث.")
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(visibleThreads, key = { it.id }) { thread ->
                            val selected = thread.id in state.selectedThreadIds
                            Card(
                                onClick = { onOpenThread(thread.id) },
                                modifier = Modifier.fillMaxWidth().testTag("teacher_message_thread_${thread.id}"),
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    }
                                ),
                                border = BorderStroke(
                                    if (selected) 1.5.dp else 1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = selected,
                                        onCheckedChange = { viewModel.toggleThreadSelection(thread.id) },
                                        enabled = thread.canSendReply && !thread.isStudentConversation && !state.isBroadcasting,
                                        modifier = Modifier.testTag("teacher_message_select_${thread.id}"),
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(15.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.size(46.dp),
                                    ) {
                                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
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
                                        Surface(shape = RoundedCornerShape(50), color = if (thread.isStudentConversation) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer) {
                                            Text(thread.recipientLabel, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                        }
                                        Spacer(Modifier.height(5.dp))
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
                                        if (thread.unavailableReason != null) {
                                            Text(
                                                thread.unavailableReason!!,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error,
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
    }

    if (showBroadcastDialog) {
        AlertDialog(
            onDismissRequest = { if (!state.isBroadcasting) showBroadcastDialog = false },
            title = { Text("رسالة جماعية للأهالي", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "ستُرسل رسالة مستقلة إلى $selectedCount محادثة مفتوحة. المحادثات المغلقة مستبعدة، والرسائل التي يتعذر إرسالها الآن تُحفظ مشفّرة للإرسال عند رجوع الإنترنت.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("رسائل سريعة", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
                    TextButton(
                        onClick = {
                            broadcastDraft = "السلام عليكم، لا توجد حصة اليوم. سنبلغكم بموعد الحصة القادمة بإذن الله. شكرًا لتفهمكم."
                        },
                        modifier = Modifier.testTag("teacher_broadcast_no_lesson_template"),
                    ) {
                        Text("لا توجد حصة اليوم")
                    }
                    TextButton(
                        onClick = {
                            broadcastDraft = "السلام عليكم، نذكّركم بمتابعة الواجب المطلوب قبل الحصة القادمة. شكرًا لكم."
                        },
                    ) {
                        Text("تذكير بالواجب")
                    }
                    OutlinedTextField(
                        value = broadcastDraft,
                        onValueChange = { broadcastDraft = it },
                        modifier = Modifier.fillMaxWidth().testTag("teacher_broadcast_draft"),
                        label = { Text("نص الرسالة") },
                        placeholder = { Text("اكتب الرسالة التي ستصل لكل المحادثات المحددة...") },
                        minLines = 3,
                        maxLines = 6,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.sendBroadcast(broadcastDraft)
                        showBroadcastDialog = false
                    },
                    enabled = broadcastDraft.isNotBlank() && selectedCount > 0 && !state.isBroadcasting,
                    modifier = Modifier.testTag("teacher_broadcast_send_confirm"),
                ) {
                    Text("إرسال إلى $selectedCount")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showBroadcastDialog = false },
                    enabled = !state.isBroadcasting,
                ) { Text("إلغاء") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeacherMessageThreadScreen(
    threadId: String,
    onBack: () -> Unit,
    viewModel: TeacherMessagingViewModel = viewModel(),
) {
    var activeReactionMessageId by remember(threadId) { mutableStateOf<String?>(null) }
    BackHandler(enabled = activeReactionMessageId != null) { activeReactionMessageId = null }
    BackHandler(enabled = activeReactionMessageId == null, onBack = onBack)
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
                        Text(thread?.recipientLabel ?: "محادثة مستقلة", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                        Text(
                            thread?.subjectName ?: "رسائل خاصة بالطالب",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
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
                            onClick = { picker.launch(arrayOf("image/jpeg", "image/png", "image/webp", "application/pdf", "audio/*", "video/mp4", "video/webm")) },
                            enabled = !state.isSending && thread?.canSendReply == true,
                            modifier = Modifier.testTag("teacher_message_attachment"),
                        ) {
                            Icon(Icons.Default.AttachFile, contentDescription = "إرفاق صورة أو ملف")
                        }
                        IconButton(
                            onClick = toggleVoiceRecording,
                            enabled = !state.isSending && thread?.canSendReply == true,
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
                            placeholder = { Text(if (thread?.isStudentConversation == true) "اكتب رسالة للطالب..." else "اكتب رسالة لولي الأمر...") },
                            enabled = !state.isSending && thread?.canSendReply == true,
                            maxLines = 4,
                        )
                        IconButton(
                            onClick = { viewModel.sendReply(draft) },
                            enabled = !state.isSending && !isRecording && thread?.canSendReply == true &&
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
                    if (thread.unavailableReason != null && thread.isOpen) {
                        Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), shape = RoundedCornerShape(10.dp)) {
                            Text(thread.unavailableReason!!, color = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall)
                        }
                    }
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
                                if (thread.isStudentConversation) "لا توجد رسائل حتى الآن. ابدأ محادثة الطالب." else "لا توجد رسائل حتى الآن. ابدأ محادثة ولي الأمر.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    } else {
                        val chatItems = remember(thread.messages) { buildChatListItems(thread.messages) }
                        val listState = rememberLazyListState()
                        LaunchedEffect(thread.messages.size) {
                            if (chatItems.isNotEmpty()) {
                                listState.scrollToItem(chatItems.lastIndex)
                            }
                        }
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                val maxBubbleWidth = maxWidth * 0.8f
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                ) {
                                    items(
                                        items = chatItems,
                                        key = { item -> item.key },
                                    ) { item ->
                                        when (item) {
                                            is ChatListItem.DateSeparator -> {
                                                DateSeparatorPill(
                                                    label = item.label,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(vertical = 8.dp),
                                                )
                                            }
                                            is ChatListItem.MessageItem -> {
                                                if (item.topSpacing > 0.dp) {
                                                    Spacer(Modifier.height(item.topSpacing))
                                                }
                                                TeacherMessageBubble(
                                                    message = item.message,
                                                    maxBubbleWidth = maxBubbleWidth,
                                                    isFirstInGroup = item.isFirstInGroup,
                                                    showSenderName = item.showSenderName,
                                                    onOpenAttachment = viewModel::openAttachment,
                                                    onResolveAttachmentUrl = viewModel::resolveAttachmentUrl,
                                                    onLongPress = { activeReactionMessageId = item.message.id },
                                                    onToggleReaction = { emoji ->
                                                        viewModel.toggleReaction(threadId, item.message.id, emoji)
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            val reactingMessage = activeReactionMessageId?.let { targetId ->
                                thread.messages.firstOrNull { it.id == targetId }
                            }
                            if (reactingMessage != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.25f))
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = { activeReactionMessageId = null },
                                        )
                                        .testTag("teacher_reaction_picker_backdrop"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    ReactionPickerBar(
                                        message = reactingMessage,
                                        onSelectEmoji = { emoji ->
                                            viewModel.toggleReaction(threadId, reactingMessage.id, emoji)
                                            activeReactionMessageId = null
                                        },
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

private sealed class ChatListItem(val key: String) {
    data class DateSeparator(
        val date: LocalDate,
        val label: String,
    ) : ChatListItem("date_${date}")

    data class MessageItem(
        val message: TeacherChatMessage,
        val isFirstInGroup: Boolean,
        val showSenderName: Boolean,
        val topSpacing: Dp,
    ) : ChatListItem("msg_${message.id}")
}

private fun buildChatListItems(messages: List<TeacherChatMessage>): List<ChatListItem> {
    if (messages.isEmpty()) return emptyList()
    val distinctNonTeacherRoles = messages
        .asSequence()
        .filterNot { it.isFromTeacher }
        .map { it.senderRole.uppercase() }
        .toSet()
    val isBinaryConversation = distinctNonTeacherRoles.size <= 1
    val today = LocalDate.now()

    val result = mutableListOf<ChatListItem>()
    var previousMessage: TeacherChatMessage? = null
    var previousDate: LocalDate? = null

    for (message in messages) {
        val currentDate = TeacherChatTimeFormatter.localDateOf(message.createdAtEpochMillis)
        val dateChanged = currentDate != null && currentDate != previousDate
        if (dateChanged && currentDate != null) {
            result += ChatListItem.DateSeparator(
                date = currentDate,
                label = TeacherChatTimeFormatter.formatDateSeparator(currentDate, today),
            )
        }

        val prev = previousMessage
        val withinTwoMinutes = prev != null &&
            prev.createdAtEpochMillis != null &&
            message.createdAtEpochMillis != null &&
            abs(message.createdAtEpochMillis - prev.createdAtEpochMillis) <= TeacherChatMessage.GROUP_WINDOW_MILLIS
        val sameSender = prev != null && prev.senderRole.equals(message.senderRole, ignoreCase = true)
        val isFirstInGroup = prev == null || dateChanged || !sameSender || !withinTwoMinutes
        val topSpacing = when {
            prev == null || dateChanged -> 0.dp
            isFirstInGroup -> 8.dp
            else -> 2.dp
        }
        val showSenderName = !isBinaryConversation && !message.isFromTeacher && isFirstInGroup

        result += ChatListItem.MessageItem(
            message = message,
            isFirstInGroup = isFirstInGroup,
            showSenderName = showSenderName,
            topSpacing = topSpacing,
        )
        previousMessage = message
        if (currentDate != null) previousDate = currentDate
    }
    return result
}

@Composable
private fun DateSeparatorPill(
    label: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
            shape = RoundedCornerShape(50),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun ReactionPickerBar(
    message: TeacherChatMessage,
    onSelectEmoji: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .testTag("teacher_reaction_picker_bar"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TeacherChatMessage.REACTION_EMOJIS.forEach { emoji ->
                val active = message.reactions.any { it.emoji == emoji && it.reactedByMe }
                Surface(
                    onClick = { onSelectEmoji(emoji) },
                    shape = RoundedCornerShape(50),
                    color = if (active) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    modifier = Modifier.testTag("teacher_reaction_option_$emoji"),
                ) {
                    Text(
                        text = emoji,
                        fontSize = 22.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TeacherMessageBubble(
    message: TeacherChatMessage,
    maxBubbleWidth: Dp,
    isFirstInGroup: Boolean,
    showSenderName: Boolean,
    onOpenAttachment: (String) -> Unit,
    onResolveAttachmentUrl: suspend (String) -> String?,
    onLongPress: () -> Unit,
    onToggleReaction: (String) -> Unit,
) {
    val bubbleShape = if (isFirstInGroup) {
        RoundedCornerShape(
            topStart = if (message.isFromTeacher) 16.dp else 4.dp,
            topEnd = if (message.isFromTeacher) 4.dp else 16.dp,
            bottomStart = 16.dp,
            bottomEnd = 16.dp,
        )
    } else {
        RoundedCornerShape(16.dp)
    }
    val displayBody = message.displayBody
    val showAttachment = message.hasAttachment

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.isFromTeacher) Alignment.End else Alignment.Start,
    ) {
        Surface(
            color = if (message.isFromTeacher) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            },
            shape = bubbleShape,
            border = if (message.isFromTeacher) {
                null
            } else {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            },
            modifier = Modifier
                .widthIn(max = maxBubbleWidth)
                .combinedClickable(
                    onClick = {},
                    onLongClick = onLongPress,
                )
                .testTag("teacher_message_bubble_${message.id}"),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                if (showSenderName) {
                    Text(
                        text = when (message.senderRole) {
                            "STUDENT" -> "الطالب"
                            else -> "ولي الأمر"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(2.dp))
                }
                if (showAttachment) {
                    TeacherChatAttachmentPreview(
                        message = message,
                        onOpenAttachment = onOpenAttachment,
                        onResolveAttachmentUrl = onResolveAttachmentUrl,
                        onLongClick = onLongPress,
                    )
                    if (displayBody.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                    }
                }
                if (displayBody.isNotEmpty()) {
                    Text(
                        text = displayBody,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (message.isFromTeacher) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = message.createdAt,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = if (message.isFromTeacher) {
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    if (message.isFromTeacher) {
                        val (statusIcon, statusDesc, statusTint) = when {
                            message.isPending -> Triple(
                                Icons.Default.Schedule,
                                "جارٍ الإرسال",
                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f),
                            )
                            message.isRead -> Triple(
                                Icons.Default.DoneAll,
                                "مقروءة",
                                MaterialTheme.colorScheme.primary,
                            )
                            else -> Triple(
                                Icons.Default.Done,
                                "تم الإرسال",
                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f),
                            )
                        }
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = statusDesc,
                            tint = statusTint,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }
        }
        if (message.reactions.isNotEmpty()) {
            Row(
                modifier = Modifier.padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                message.reactions.forEach { reaction ->
                    Surface(
                        onClick = { onToggleReaction(reaction.emoji) },
                        shape = RoundedCornerShape(50),
                        color = if (reaction.reactedByMe) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.testTag("teacher_reaction_capsule_${message.id}_${reaction.emoji}"),
                    ) {
                        Text(
                            text = if (reaction.count > 1) "${reaction.emoji} ${reaction.count}" else reaction.emoji,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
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
