package com.example.ui.messaging

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.core.content.FileProvider
import java.io.File
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.example.core.model.TeacherMessageDeliveryStatus
import com.example.core.model.TeacherMessageThread
import com.example.ui.theme.CairoFontFamily
import com.example.ui.theme.TeacherChatColorTokens
import com.example.ui.theme.TeacherChatDimensionTokens
import com.example.ui.theme.TeacherChatTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun TeacherMessageThreadScreen(
    threadId: String,
    onBack: () -> Unit,
    viewModel: TeacherMessagingViewModel = viewModel(),
) {
    val chatColors = TeacherChatTokens.colors()
    val dims = TeacherChatTokens.Dimensions
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var activeReactionMessageId by remember(threadId) { mutableStateOf<String?>(null) }
    BackHandler(enabled = activeReactionMessageId != null) { activeReactionMessageId = null }
    BackHandler(enabled = activeReactionMessageId == null, onBack = onBack)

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
            runCatching {
                val parsed = Uri.parse(url)
                val shareable = if (parsed.scheme.equals("file", ignoreCase = true)) {
                    val file = File(requireNotNull(parsed.path))
                    FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file,
                    )
                } else parsed
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, shareable)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                )
            }
            viewModel.clearAttachmentUrl()
        }
    }

    val thread = state.selectedThread?.takeIf { it.id == threadId }

    Scaffold(
        containerColor = chatColors.chatBackground,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            ChatThreadHeader(
                thread = thread,
                onBack = onBack,
                chatColors = chatColors,
                dims = dims,
            )
        },
        bottomBar = {
            ChatComposerBar(
                draft = draft,
                onDraftChange = { draft = it },
                thread = thread,
                isSending = state.isSending,
                isRecording = isRecording,
                selectedAttachment = state.selectedAttachment,
                onPickAttachment = {
                    picker.launch(
                        arrayOf(
                            "image/jpeg",
                            "image/png",
                            "image/webp",
                            "application/pdf",
                            "audio/*",
                            "video/mp4",
                            "video/webm",
                        )
                    )
                },
                onToggleVoice = toggleVoiceRecording,
                onClearAttachment = { viewModel.selectAttachment(null) },
                onSend = { viewModel.sendReply(draft) },
                chatColors = chatColors,
                dims = dims,
            )
        },
        modifier = Modifier.testTag("teacher_message_thread_screen"),
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .drawBehind {
                    val step = 28.dp.toPx()
                    val radius = 1.2.dp.toPx()
                    var y = step / 2f
                    var rowIdx = 0
                    while (y < size.height) {
                        var x = if (rowIdx % 2 == 0) step / 2f else step
                        while (x < size.width) {
                            drawCircle(
                                color = chatColors.chatPatternDot,
                                radius = radius,
                                center = Offset(x, y),
                            )
                            x += step
                        }
                        y += step
                        rowIdx++
                    }
                },
        ) {
            when {
                state.isLoading && thread == null -> {
                    BoxPlaceholder(
                        text = "جارٍ فتح المحادثة...",
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                thread == null -> {
                    BoxPlaceholder(
                        text = state.errorMessage ?: "هذه المحادثة غير متاحة لهذا المدرس.",
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                else -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        ThreadStatusBanners(
                            thread = thread,
                            errorMessage = state.errorMessage,
                            onDismissError = viewModel::dismissError,
                            chatColors = chatColors,
                        )

                        if (thread.messages.isEmpty()) {
                            EmptyThreadState(
                                thread = thread,
                                onSuggestionClick = { suggestion ->
                                    if (thread.canSendReply) {
                                        draft = suggestion
                                    }
                                },
                                chatColors = chatColors,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            )
                        } else {
                            val sections = remember(thread.messages) { buildChatSections(thread.messages) }
                            val totalLazyItems = remember(sections) {
                                sections.sumOf { section ->
                                    (if (section.label != null) 1 else 0) + section.items.size
                                }
                            }
                            val listState = rememberLazyListState()
                            val showScrollToBottom by remember {
                                derivedStateOf { listState.canScrollForward }
                            }
                            val seenIds = remember(threadId) { mutableSetOf<String>() }
                            var initialLoaded by remember(threadId) { mutableStateOf(false) }

                            LaunchedEffect(thread.messages.size) {
                                if (totalLazyItems > 0) {
                                    if (!initialLoaded) {
                                        thread.messages.forEach { seenIds += it.id }
                                        initialLoaded = true
                                        listState.scrollToItem(totalLazyItems - 1)
                                    } else {
                                        listState.animateScrollToItem(totalLazyItems - 1)
                                    }
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            ) {
                                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                    val maxBubbleWidth = maxWidth * dims.bubbleMaxWidthFraction
                                    LazyColumn(
                                        state = listState,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .testTag("teacher_chat_messages_list"),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                                    ) {
                                        sections.forEach { section ->
                                            if (section.label != null && section.date != null) {
                                                stickyHeader(key = "header_${section.date}") {
                                                    StickyDateHeader(
                                                        label = section.label,
                                                        chatColors = chatColors,
                                                        dims = dims,
                                                    )
                                                }
                                            }
                                            items(
                                                items = section.items,
                                                key = { item -> item.key },
                                            ) { item ->
                                                val shouldAnimateEntrance = remember(item.message.id) {
                                                    initialLoaded && seenIds.add(item.message.id)
                                                }
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .animateItem(),
                                                ) {
                                                    if (item.topSpacing > 0.dp) {
                                                        Spacer(Modifier.height(item.topSpacing))
                                                    }
                                                    TeacherMessageBubble(
                                                        message = item.message,
                                                        maxBubbleWidth = maxBubbleWidth,
                                                        isFirstInGroup = item.isFirstInGroup,
                                                        showSenderName = item.showSenderName,
                                                        animateEntrance = shouldAnimateEntrance,
                                                        chatColors = chatColors,
                                                        dims = dims,
                                                        onOpenAttachment = viewModel::openAttachment,
                                                        onResolveAttachmentUrl = viewModel::resolveAttachmentUrl,
                                                        onLongPress = { activeReactionMessageId = item.message.id },
                                                        onToggleReaction = { emoji ->
                                                            viewModel.toggleReaction(threadId, item.message.id, emoji)
                                                        },
                                                        onRetry = {
                                                            viewModel.retryMessage(threadId, item.message)
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                androidx.compose.animation.AnimatedVisibility(
                                    visible = showScrollToBottom,
                                    enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.85f),
                                    exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.85f),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(14.dp),
                                ) {
                                    Surface(
                                        onClick = {
                                            if (totalLazyItems > 0) {
                                                coroutineScope.launch {
                                                    listState.animateScrollToItem(totalLazyItems - 1)
                                                }
                                            }
                                        },
                                        shape = CircleShape,
                                        color = chatColors.scrollToBottomBackground,
                                        contentColor = chatColors.scrollToBottomContent,
                                        border = BorderStroke(1.dp, chatColors.scrollToBottomBorder),
                                        shadowElevation = 4.dp,
                                        modifier = Modifier
                                            .size(dims.minTouchTarget)
                                            .testTag("teacher_chat_scroll_to_bottom"),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Default.KeyboardArrowDown,
                                                contentDescription = "انزل لآخر رسالة",
                                            )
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
                                            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.30f))
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                onClick = { activeReactionMessageId = null },
                                            )
                                            .testTag("teacher_reaction_picker_backdrop"),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                        ) {
                                            ReactionPickerBar(
                                                message = reactingMessage,
                                                chatColors = chatColors,
                                                onSelectEmoji = { emoji ->
                                                    viewModel.toggleReaction(threadId, reactingMessage.id, emoji)
                                                    activeReactionMessageId = null
                                                },
                                            )
                                            val copyText = reactingMessage.displayBody
                                            if (copyText.isNotBlank()) {
                                                Surface(
                                                    onClick = {
                                                        copyTextToClipboard(context, copyText)
                                                        activeReactionMessageId = null
                                                    },
                                                    shape = RoundedCornerShape(50),
                                                    color = chatColors.headerBackground,
                                                    contentColor = chatColors.headerTitle,
                                                    shadowElevation = 6.dp,
                                                    border = BorderStroke(1.dp, chatColors.headerBorder),
                                                    modifier = Modifier
                                                        .heightIn(min = dims.minTouchTarget)
                                                        .testTag("teacher_message_copy_action"),
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.ContentCopy,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(18.dp),
                                                        )
                                                        Text(
                                                            text = "نسخ الرسالة",
                                                            style = MaterialTheme.typography.labelLarge,
                                                            fontFamily = CairoFontFamily,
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
            }
        }
    }
}

@Composable
private fun ChatThreadHeader(
    thread: TeacherMessageThread?,
    onBack: () -> Unit,
    chatColors: TeacherChatColorTokens,
    dims: TeacherChatDimensionTokens,
) {
    val studentName = thread?.studentName?.takeIf { it.isNotBlank() } ?: "محادثة ولي الأمر"
    val avatarInitial = remember(studentName) {
        TeacherMessagingBulkSelection.avatarInitial(studentName)
    }
    val subtitleText = when {
        thread == null -> "التواصل مع الأسرة"
        thread.isStudentConversation -> "التواصل مع الطالب"
        else -> "التواصل مع الأسرة"
    }

    Surface(
        color = chatColors.headerBackground,
        shadowElevation = dims.headerElevation,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("teacher_chat_header"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("teacher_chat_back"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "رجوع",
                        tint = chatColors.headerTitle,
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = chatColors.avatarBackground,
                    modifier = Modifier.size(dims.headerAvatarSize),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = avatarInitial,
                            color = chatColors.avatarText,
                            fontFamily = CairoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = studentName,
                        color = chatColors.headerTitle,
                        fontFamily = CairoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = dims.headerTitleSize,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitleText,
                        color = chatColors.headerSubtitle,
                        fontFamily = CairoFontFamily,
                        fontSize = dims.headerSubtitleSize,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            HorizontalDivider(color = chatColors.headerBorder, thickness = 1.dp)
        }
    }
}

@Composable
private fun ThreadStatusBanners(
    thread: TeacherMessageThread,
    errorMessage: String?,
    onDismissError: () -> Unit,
    chatColors: TeacherChatColorTokens,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (thread.unavailableReason != null && thread.isOpen) {
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = thread.unavailableReason!!,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    fontFamily = CairoFontFamily,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
        if (!thread.isOpen) {
            Surface(
                color = chatColors.failedContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "هذه المحادثة مغلقة. يمكنك قراءة الرسائل السابقة فقط.",
                    color = chatColors.failedOnContainer,
                    fontFamily = CairoFontFamily,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
        errorMessage?.let { error ->
            Surface(
                color = chatColors.failedContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .testTag("teacher_chat_error_banner"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = error,
                        color = chatColors.failedOnContainer,
                        fontFamily = CairoFontFamily,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onDismissError,
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "إغلاق التنبيه",
                            tint = chatColors.failedOnContainer,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyThreadState(
    thread: TeacherMessageThread,
    onSuggestionClick: (String) -> Unit,
    chatColors: TeacherChatColorTokens,
    modifier: Modifier = Modifier,
) {
    val headline = if (thread.isStudentConversation) {
        "ابدأ المحادثة مع الطالب"
    } else {
        "ابدأ المحادثة مع ولي الأمر"
    }
    val suggestions = if (thread.isStudentConversation) {
        listOf("السلام عليكم", "يرجى متابعة الواجب", "أحسنت في الحصة اليوم")
    } else {
        listOf("السلام عليكم", "الطالب غائب اليوم", "يرجى متابعة الواجب")
    }

    Column(
        modifier = modifier
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .testTag("teacher_chat_empty_state"),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = CircleShape,
            color = chatColors.avatarBackground,
            modifier = Modifier.size(72.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.ChatBubbleOutline,
                    contentDescription = null,
                    tint = chatColors.avatarText,
                    modifier = Modifier.size(34.dp),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = headline,
            fontFamily = CairoFontFamily,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleMedium,
            color = chatColors.headerTitle,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "اختر رسالة سريعة أو اكتب رسالتك بالأسفل للتواصل المباشر.",
            fontFamily = CairoFontFamily,
            style = MaterialTheme.typography.bodySmall,
            color = chatColors.headerSubtitle,
            textAlign = TextAlign.Center,
        )
        if (thread.canSendReply) {
            Spacer(Modifier.height(18.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                suggestions.forEachIndexed { index, suggestion ->
                    SuggestionChip(
                        onClick = { onSuggestionClick(suggestion) },
                        label = {
                            Text(
                                text = suggestion,
                                fontFamily = CairoFontFamily,
                                style = MaterialTheme.typography.labelLarge,
                                color = chatColors.quickChipText,
                            )
                        },
                        colors = SuggestionChipDefaults.suggestionChipColors(
                            containerColor = chatColors.quickChipBackground,
                        ),
                        border = BorderStroke(1.dp, chatColors.quickChipBorder),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("teacher_chat_suggestion_$index"),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatComposerBar(
    draft: String,
    onDraftChange: (String) -> Unit,
    thread: TeacherMessageThread?,
    isSending: Boolean,
    isRecording: Boolean,
    selectedAttachment: TeacherMessageAttachment?,
    onPickAttachment: () -> Unit,
    onToggleVoice: () -> Unit,
    onClearAttachment: () -> Unit,
    onSend: () -> Unit,
    chatColors: TeacherChatColorTokens,
    dims: TeacherChatDimensionTokens,
) {
    val canInteract = thread?.canSendReply == true
    val showSendButton = !isRecording && (draft.isNotBlank() || selectedAttachment != null)

    Surface(
        color = chatColors.inputBarBackground,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            HorizontalDivider(color = chatColors.inputBarBorder, thickness = 1.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isRecording) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(chatColors.recordingTint, CircleShape),
                        )
                        Text(
                            text = "جارٍ تسجيل الرسالة الصوتية… اضغط الميكروفون لإنهاء التسجيل",
                            fontFamily = CairoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = chatColors.recordingTint,
                        )
                    }
                }
                selectedAttachment?.let { file ->
                    Surface(
                        color = chatColors.inputPillBackground,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, chatColors.inputPillBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "مرفق: ${file.fileName} (${file.byteSize / 1024} ك.ب)",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontFamily = CairoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = chatColors.inputText,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = onClearAttachment,
                                modifier = Modifier.heightIn(min = dims.minTouchTarget),
                            ) {
                                Text("إزالة", fontFamily = CairoFontFamily)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(dims.inputPillCornerRadius),
                        color = chatColors.inputPillBackground,
                        border = BorderStroke(1.dp, chatColors.inputPillBorder),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = dims.actionButtonSize),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 4.dp, end = 14.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            IconButton(
                                onClick = onPickAttachment,
                                enabled = !isSending && canInteract && !isRecording,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("teacher_message_attachment"),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AttachFile,
                                    contentDescription = "إرفاق صورة أو ملف",
                                    tint = chatColors.headerSubtitle,
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (draft.isEmpty()) {
                                    Text(
                                        text = if (thread?.isStudentConversation == true) {
                                            "اكتب رسالة للطالب..."
                                        } else {
                                            "اكتب رسالة لولي الأمر..."
                                        },
                                        fontFamily = CairoFontFamily,
                                        fontSize = dims.messageBodySize,
                                        color = chatColors.inputPlaceholder,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                BasicTextField(
                                    value = draft,
                                    onValueChange = onDraftChange,
                                    enabled = !isSending && canInteract && !isRecording,
                                    minLines = dims.inputMinLines,
                                    maxLines = dims.inputMaxLines,
                                    textStyle = TextStyle(
                                        fontFamily = CairoFontFamily,
                                        fontSize = dims.messageBodySize,
                                        lineHeight = dims.messageBodyLineHeight,
                                        color = chatColors.inputText,
                                    ),
                                    cursorBrush = SolidColor(chatColors.sendButtonBackground),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("teacher_message_draft"),
                                )
                            }
                        }
                    }

                    if (showSendButton) {
                        val sendEnabled = !isSending && canInteract
                        Surface(
                            onClick = onSend,
                            enabled = sendEnabled,
                            shape = CircleShape,
                            color = if (sendEnabled) {
                                chatColors.sendButtonBackground
                            } else {
                                chatColors.sendButtonDisabledBackground
                            },
                            contentColor = if (sendEnabled) {
                                chatColors.sendButtonContent
                            } else {
                                chatColors.sendButtonDisabledContent
                            },
                            modifier = Modifier
                                .size(dims.actionButtonSize)
                                .testTag("teacher_message_send"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (isSending) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = chatColors.sendButtonContent,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "إرسال الرد",
                                    )
                                }
                            }
                        }
                    } else {
                        val voiceEnabled = !isSending && canInteract
                        Surface(
                            onClick = onToggleVoice,
                            enabled = voiceEnabled,
                            shape = CircleShape,
                            color = when {
                                isRecording -> chatColors.recordingTint
                                voiceEnabled -> chatColors.sendButtonBackground
                                else -> chatColors.sendButtonDisabledBackground
                            },
                            contentColor = if (voiceEnabled || isRecording) {
                                chatColors.sendButtonContent
                            } else {
                                chatColors.sendButtonDisabledContent
                            },
                            modifier = Modifier
                                .size(dims.actionButtonSize)
                                .testTag("teacher_message_voice"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isRecording) Icons.Default.MicOff else Icons.Default.Mic,
                                    contentDescription = if (isRecording) {
                                        "إنهاء التسجيل الصوتي"
                                    } else {
                                        "تسجيل رسالة صوتية"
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

private data class ChatDateSection(
    val date: LocalDate?,
    val label: String?,
    val items: List<ChatListItem.MessageItem>,
)

private sealed class ChatListItem(val key: String) {
    data class MessageItem(
        val message: TeacherChatMessage,
        val isFirstInGroup: Boolean,
        val showSenderName: Boolean,
        val topSpacing: Dp,
    ) : ChatListItem("msg_${message.id}")
}

private fun buildChatSections(messages: List<TeacherChatMessage>): List<ChatDateSection> {
    if (messages.isEmpty()) return emptyList()
    val dims = TeacherChatTokens.Dimensions
    val distinctNonTeacherRoles = messages
        .asSequence()
        .filterNot { it.isFromTeacher }
        .map { it.senderRole.uppercase() }
        .toSet()
    val isBinaryConversation = distinctNonTeacherRoles.size <= 1
    val today = LocalDate.now(TeacherChatTimeFormatter.CAIRO_ZONE)

    val sections = mutableListOf<ChatDateSection>()
    var currentDate: LocalDate? = null
    var currentLabel: String? = null
    var currentItems = mutableListOf<ChatListItem.MessageItem>()
    var previousMessage: TeacherChatMessage? = null
    var hasStarted = false

    for (message in messages) {
        val msgDate = TeacherChatTimeFormatter.localDateOf(message.createdAtEpochMillis)
        val dateChanged = !hasStarted || (msgDate != null && msgDate != currentDate)
        if (dateChanged) {
            if (currentItems.isNotEmpty()) {
                sections += ChatDateSection(currentDate, currentLabel, currentItems)
                currentItems = mutableListOf()
            }
            currentDate = msgDate
            currentLabel = msgDate?.let { TeacherChatTimeFormatter.formatDateSeparator(it, today) }
            hasStarted = true
        }

        val prev = previousMessage
        val withinGroupWindow = prev != null &&
            prev.createdAtEpochMillis != null &&
            message.createdAtEpochMillis != null &&
            abs(message.createdAtEpochMillis - prev.createdAtEpochMillis) <= TeacherChatMessage.GROUP_WINDOW_MILLIS
        val sameSender = prev != null && prev.senderRole.equals(message.senderRole, ignoreCase = true)
        val isFirstInGroup = prev == null || dateChanged || !sameSender || !withinGroupWindow
        val topSpacing = when {
            prev == null || dateChanged -> 0.dp
            sameSender && !isFirstInGroup -> dims.sameSenderSpacing
            else -> dims.differentSenderSpacing
        }
        val showSenderName = !isBinaryConversation && !message.isFromTeacher && isFirstInGroup

        currentItems += ChatListItem.MessageItem(
            message = message,
            isFirstInGroup = isFirstInGroup,
            showSenderName = showSenderName,
            topSpacing = topSpacing,
        )
        previousMessage = message
    }
    if (currentItems.isNotEmpty()) {
        sections += ChatDateSection(currentDate, currentLabel, currentItems)
    }
    return sections
}

@Composable
private fun StickyDateHeader(
    label: String,
    chatColors: TeacherChatColorTokens,
    dims: TeacherChatDimensionTokens,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = dims.dateHeaderVerticalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            color = chatColors.dateHeaderBackground,
            contentColor = chatColors.dateHeaderText,
            shape = RoundedCornerShape(50),
            border = BorderStroke(1.dp, chatColors.dateHeaderBorder),
            shadowElevation = 2.dp,
            modifier = Modifier.testTag("teacher_chat_sticky_date_$label"),
        ) {
            Text(
                text = label,
                fontFamily = CairoFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = dims.dateHeaderSize,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
private fun ReactionPickerBar(
    message: TeacherChatMessage,
    chatColors: TeacherChatColorTokens,
    onSelectEmoji: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = chatColors.headerBackground,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, chatColors.headerBorder),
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
                        chatColors.reactionActiveContainer
                    } else {
                        chatColors.headerBackground
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("teacher_reaction_option_$emoji"),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = emoji,
                            fontSize = 22.sp,
                        )
                    }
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
    animateEntrance: Boolean,
    chatColors: TeacherChatColorTokens,
    dims: TeacherChatDimensionTokens,
    onOpenAttachment: (String) -> Unit,
    onResolveAttachmentUrl: suspend (String) -> String?,
    onLongPress: () -> Unit,
    onToggleReaction: (String) -> Unit,
    onRetry: () -> Unit,
) {
    val entranceProgress = remember(message.id) {
        Animatable(if (animateEntrance) 0f else 1f)
    }
    LaunchedEffect(message.id, animateEntrance) {
        if (animateEntrance) {
            entranceProgress.animateTo(1f, animationSpec = tween(durationMillis = 220))
        }
    }

    val bubbleShape = if (isFirstInGroup) {
        RoundedCornerShape(
            topStart = if (message.isFromTeacher) dims.bubbleCornerRadius else dims.bubbleTailCornerRadius,
            topEnd = if (message.isFromTeacher) dims.bubbleTailCornerRadius else dims.bubbleCornerRadius,
            bottomStart = dims.bubbleCornerRadius,
            bottomEnd = dims.bubbleCornerRadius,
        )
    } else {
        RoundedCornerShape(dims.bubbleCornerRadius)
    }
    val displayBody = message.displayBody
    val showAttachment = message.hasAttachment
    val deliveryStatus = message.resolvedDeliveryStatus
    val isTeacher = message.isFromTeacher

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = entranceProgress.value
                translationY = (1f - entranceProgress.value) * 18f
            },
        horizontalAlignment = if (isTeacher) Alignment.End else Alignment.Start,
    ) {
        Surface(
            color = if (isTeacher) chatColors.sentBubbleBackground else chatColors.receivedBubbleBackground,
            shape = bubbleShape,
            shadowElevation = if (isTeacher) dims.sentBubbleElevation else dims.receivedBubbleElevation,
            border = if (isTeacher) null else BorderStroke(1.dp, chatColors.receivedBubbleBorder),
            modifier = Modifier
                .widthIn(max = maxBubbleWidth)
                .combinedClickable(
                    onClick = {},
                    onLongClick = onLongPress,
                )
                .testTag("teacher_message_bubble_${message.id}"),
        ) {
            Column(
                modifier = Modifier.padding(
                    horizontal = dims.bubbleHorizontalPadding,
                    vertical = dims.bubbleVerticalPadding,
                ),
            ) {
                if (showSenderName) {
                    Text(
                        text = when (message.senderRole) {
                            "STUDENT" -> "الطالب"
                            else -> "ولي الأمر"
                        },
                        fontFamily = CairoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(2.dp))
                }
                if (showAttachment) {
                    TeacherChatAttachmentPreview(
                        message = message,
                        isFromTeacher = isTeacher,
                        onOpenAttachment = onOpenAttachment,
                        onResolveAttachmentUrl = onResolveAttachmentUrl,
                        onLongClick = onLongPress,
                    )
                    if (displayBody.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                    }
                }
                if (displayBody.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = displayBody,
                            fontFamily = CairoFontFamily,
                            fontSize = dims.messageBodySize,
                            lineHeight = dims.messageBodyLineHeight,
                            color = if (isTeacher) chatColors.sentBubbleText else chatColors.receivedBubbleText,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(bottom = 1.dp),
                        ) {
                            Text(
                                text = message.displayTime,
                                fontFamily = CairoFontFamily,
                                fontSize = dims.messageTimeSize,
                                color = if (isTeacher) chatColors.sentBubbleMeta else chatColors.receivedBubbleMeta,
                                modifier = Modifier.testTag("teacher_message_time_${message.id}"),
                            )
                            if (isTeacher) {
                                val (statusIcon, statusDesc, statusTint) = when (deliveryStatus) {
                                    TeacherMessageDeliveryStatus.PENDING -> Triple(
                                        Icons.Default.Schedule,
                                        "قيد الإرسال",
                                        chatColors.checkPendingTint,
                                    )
                                    TeacherMessageDeliveryStatus.SENT -> Triple(
                                        Icons.Default.Done,
                                        "تم الإرسال",
                                        chatColors.checkSentTint,
                                    )
                                    TeacherMessageDeliveryStatus.DELIVERED -> Triple(
                                        Icons.Default.DoneAll,
                                        "تم التسليم",
                                        chatColors.checkDeliveredTint,
                                    )
                                    TeacherMessageDeliveryStatus.READ -> Triple(
                                        Icons.Default.DoneAll,
                                        "تمت القراءة",
                                        chatColors.checkReadTint,
                                    )
                                    TeacherMessageDeliveryStatus.FAILED -> Triple(
                                        Icons.Default.ErrorOutline,
                                        "فشل الإرسال",
                                        chatColors.failedTint,
                                    )
                                }
                                Icon(
                                    imageVector = statusIcon,
                                    contentDescription = statusDesc,
                                    tint = statusTint,
                                    modifier = Modifier
                                        .size(dims.statusIconSize)
                                        .testTag("teacher_message_status_${message.id}"),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isTeacher && deliveryStatus == TeacherMessageDeliveryStatus.FAILED) {
            Row(
                modifier = Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = null,
                    tint = chatColors.failedTint,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "فشل الإرسال",
                    fontFamily = CairoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = chatColors.failedTint,
                )
                Surface(
                    onClick = onRetry,
                    shape = RoundedCornerShape(50),
                    color = chatColors.failedContainer,
                    contentColor = chatColors.failedOnContainer,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("teacher_message_retry_${message.id}"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "إعادة المحاولة",
                            fontFamily = CairoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        if (message.reactions.isNotEmpty()) {
            Row(
                modifier = Modifier.padding(top = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                message.reactions.forEach { reaction ->
                    Surface(
                        onClick = { onToggleReaction(reaction.emoji) },
                        shape = RoundedCornerShape(50),
                        color = if (reaction.reactedByMe) {
                            chatColors.reactionActiveContainer
                        } else {
                            chatColors.reactionInactiveContainer
                        },
                        border = BorderStroke(1.dp, chatColors.receivedBubbleBorder),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("teacher_reaction_capsule_${message.id}_${reaction.emoji}"),
                    ) {
                        Text(
                            text = if (reaction.count > 1) "${reaction.emoji} ${reaction.count}" else reaction.emoji,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}

private fun copyTextToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText("MadarChatMessage", text))
    Toast.makeText(context, "تم نسخ الرسالة", Toast.LENGTH_SHORT).show()
}

@Composable
private fun BoxPlaceholder(
    text: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(22.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(24.dp),
            strokeWidth = 2.dp,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = text,
            fontFamily = CairoFontFamily,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
