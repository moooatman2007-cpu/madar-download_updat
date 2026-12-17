package com.example.ui.messaging

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.TeacherMessageAttachment
import com.example.core.model.TeacherChatMessage
import com.example.core.model.TeacherChatTimeFormatter
import com.example.core.model.TeacherMessageThread
import com.example.data.SupabaseClientProvider
import com.example.data.TeacherChatRealtimeObserver
import com.example.data.repository.TeacherMessagingRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.util.UUID

data class TeacherMessagingUiState(
    val threads: List<TeacherMessageThread> = emptyList(),
    val selectedThread: TeacherMessageThread? = null,
    val isLoading: Boolean = false,
    val isSending: Boolean = false,
    val selectedAttachment: TeacherMessageAttachment? = null,
    val errorMessage: String? = null,
    val attachmentUrlToOpen: String? = null,
    val lastSentMessageId: String? = null,
    val selectedThreadIds: Set<String> = emptySet(),
    val isBroadcasting: Boolean = false,
    val broadcastProgress: Int = 0,
    val broadcastTotal: Int = 0,
    val broadcastSummary: String? = null,
)

class TeacherMessagingViewModel(
    private val repository: TeacherMessagingRepository = TeacherMessagingRepository(),
) : ViewModel() {
    private val _uiState = MutableStateFlow(TeacherMessagingUiState())
    val uiState: StateFlow<TeacherMessagingUiState> = _uiState.asStateFlow()
    private var sessionGeneration: Long = 0L

    fun clearSession() {
        sessionGeneration += 1L
        _uiState.value = TeacherMessagingUiState()
    }

    fun loadInbox() {
        if (_uiState.value.isLoading) return
        val generation = sessionGeneration
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        viewModelScope.launch {
            repository.getInbox()
                .onSuccess { threads ->
                    if (generation != sessionGeneration) return@launch
                    _uiState.update { current ->
                        val selectedId = current.selectedThread?.id
                        current.copy(
                            threads = threads,
                            selectedThread = selectedId?.let { id -> threads.firstOrNull { it.id == id } }
                                ?: current.selectedThread,
                            selectedThreadIds = current.selectedThreadIds.intersect(
                                TeacherMessagingBulkSelection.openThreadIds(threads)
                            ),
                            isLoading = false,
                        )
                    }
                }
                .onFailure { error ->
                    if (generation != sessionGeneration) return@launch
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = error.message ?: "تعذر تحميل رسائل أولياء الأمور.",
                        )
                    }
                }
        }
    }

    fun openThread(threadId: String) {
        val generation = sessionGeneration
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        viewModelScope.launch {
            repository.getThread(threadId)
                .onSuccess { thread ->
                    if (generation != sessionGeneration) return@launch
                    _uiState.update { current ->
                        current.copy(
                            threads = current.threads.upsert(thread),
                            selectedThread = thread,
                            isLoading = false,
                        )
                    }
                }
                .onFailure { error ->
                    if (generation != sessionGeneration) return@launch
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = error.message ?: "هذه المحادثة غير متاحة.",
                        )
                    }
                }
        }
    }

    private var realtimeThreadId: String? = null
    private var realtimeJob: Job? = null
    private var threadRefreshJob: Job? = null

    private fun updateThread(threadId: String, transform: (TeacherMessageThread) -> TeacherMessageThread) {
        _uiState.update { current ->
            val thread = current.selectedThread?.takeIf { it.id == threadId }
                ?: current.threads.firstOrNull { it.id == threadId }
                ?: return@update current
            val updated = transform(thread)
            current.copy(
                threads = current.threads.upsert(updated),
                selectedThread = if (current.selectedThread?.id == threadId) updated else current.selectedThread,
            )
        }
    }

    fun startRealtimeThread(threadId: String) {
        if (threadId.isBlank() || SupabaseClientProvider.baseUrl.contains("placeholder", ignoreCase = true)) return
        if (realtimeThreadId == threadId && realtimeJob?.isActive == true) return
        realtimeJob?.cancel()
        realtimeThreadId = threadId
        realtimeJob = TeacherChatRealtimeObserver.observe(
            client = SupabaseClientProvider.client,
            threadId = threadId,
            scope = viewModelScope,
            onChanged = { refreshThread(threadId) },
        )
    }

    fun stopRealtimeThread(threadId: String) {
        if (realtimeThreadId != threadId) return
        realtimeJob?.cancel()
        realtimeJob = null
        realtimeThreadId = null
    }

    fun refreshThread(threadId: String) {
        val currentThread = _uiState.value.selectedThread?.takeIf { it.id == threadId }
            ?: _uiState.value.threads.firstOrNull { it.id == threadId }
            ?: return
        threadRefreshJob?.cancel()
        val generation = sessionGeneration
        threadRefreshJob = viewModelScope.launch {
            // A message and its related state can emit adjacent Realtime events; coalesce them.
            delay(100)
            repository.getThreadMessages(threadId).onSuccess { messages ->
                if (generation != sessionGeneration) return@onSuccess
                updateThread(threadId) { current ->
                    val remoteIds = messages.map { it.id }.toSet()
                    val remoteClientRequestIds = messages.mapNotNull { it.clientRequestId }.toSet()
                    val localPending = current.messages.filter { local ->
                        val isUnconfirmedLocal = local.isPending || local.id.startsWith("local-")
                        val matchedByClientRequestId = local.clientRequestId != null &&
                            local.clientRequestId in remoteClientRequestIds
                        val matchedByServerId = !local.id.startsWith("local-") && local.id in remoteIds
                        isUnconfirmedLocal && !matchedByClientRequestId && !matchedByServerId
                    }
                    current.copy(messages = messages + localPending)
                }
            }.onFailure { error ->
                if (generation == sessionGeneration) {
                    _uiState.update { it.copy(errorMessage = error.message ?: "تعذر تحديث المحادثة.") }
                }
            }
        }
    }

    fun toggleReaction(threadId: String, messageId: String, emoji: String) {
        val generation = sessionGeneration
        viewModelScope.launch {
            repository.toggleReaction(messageId, emoji)
                .onFailure { error ->
                    if (generation == sessionGeneration) {
                        _uiState.update { it.copy(errorMessage = error.message ?: "تعذر حفظ التفاعل.") }
                    }
                }
            // Realtime updates the current thread after the RPC; avoid a second history read.
        }
    }

    fun sendReply(body: String) {
        val current = _uiState.value
        val thread = current.selectedThread ?: return
        if (current.isSending || (body.isBlank() && current.selectedAttachment == null)) return
        if (!thread.canSendReply) {
            _uiState.update { it.copy(errorMessage = thread.unavailableReason ?: "لا يمكن الإرسال في هذه المحادثة حاليًا.") }
            return
        }

        val attachment = current.selectedAttachment
        val messageBody = body.trim().ifBlank {
            if (attachment?.isAudio == true) {
                TeacherChatMessage.PLACEHOLDER_VOICE_NOTE
            } else {
                TeacherChatMessage.PLACEHOLDER_ATTACHMENT
            }
        }
        val nowMillis = System.currentTimeMillis()
        val formattedNow = TeacherChatTimeFormatter.formatMessageTime(nowMillis, fallbackRaw = "الآن")
        val clientRequestId = UUID.randomUUID().toString()
        val localId = "local-$clientRequestId"
        updateThread(thread.id) { selected ->
            selected.copy(
                lastMessagePreview = messageBody,
                lastMessageAt = formattedNow,
                lastMessageAtEpochMillis = nowMillis,
                messages = selected.messages + TeacherChatMessage(
                    id = localId,
                    senderRole = "TEACHER",
                    body = messageBody,
                    createdAt = formattedNow,
                    attachmentName = attachment?.fileName,
                    attachmentMimeType = attachment?.mimeType,
                    createdAtEpochMillis = nowMillis,
                    clientRequestId = clientRequestId,
                    isPending = true,
                ),
            )
        }
        val generation = sessionGeneration
        _uiState.update { it.copy(isSending = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                repository.sendReply(thread.id, messageBody, attachment)
                    .onSuccess { messageId ->
                        if (generation != sessionGeneration) return@onSuccess
                        val isQueued = messageId.startsWith("queued:")
                        val visibleMessageId = if (isQueued) {
                            "local-" + messageId.removePrefix("queued:")
                        } else {
                            messageId
                        }
                        updateThread(thread.id) { selected ->
                            val alreadyPresent = selected.messages.any { it.id == visibleMessageId }
                            val updatedMessages = if (alreadyPresent) {
                                selected.messages.map { message ->
                                    if (message.id == visibleMessageId) {
                                        message.copy(isPending = isQueued)
                                    } else message
                                }.filterNot { it.clientRequestId == clientRequestId && it.id == localId && alreadyPresent }
                            } else {
                                selected.messages.map { message ->
                                    if (message.clientRequestId == clientRequestId && message.id == localId) {
                                        message.copy(id = visibleMessageId, isPending = isQueued)
                                    } else message
                                }
                            }
                            selected.copy(
                                lastMessagePreview = messageBody,
                                messages = updatedMessages,
                            )
                        }
                        _uiState.update {
                            it.copy(
                                selectedAttachment = null,
                                lastSentMessageId = visibleMessageId,
                                errorMessage = if (isQueued) {
                                    "تم حفظ الرسالة ومرفقها مشفّرين على هذا الجهاز. سيتم إرسالهما تلقائيًا عند عودة الإنترنت."
                                } else null,
                            )
                        }
                    }
                    .onFailure { error ->
                        if (generation != sessionGeneration) return@onFailure
                        updateThread(thread.id) { selected ->
                            selected.copy(
                                messages = selected.messages.filterNot {
                                    it.clientRequestId == clientRequestId && it.id == localId
                                },
                            )
                        }
                        _uiState.update {
                            it.copy(errorMessage = error.message ?: "تعذر إرسال الرد. حاول مرة أخرى.")
                        }
                    }
            } finally {
                if (generation == sessionGeneration) {
                    _uiState.update { it.copy(isSending = false) }
                }
            }
        }
    }

    fun selectAttachment(attachment: TeacherMessageAttachment?) {
        if (attachment == null || attachment.isAllowed()) {
            _uiState.update { it.copy(selectedAttachment = attachment, errorMessage = null) }
        } else {
            _uiState.update {
                it.copy(errorMessage = "الملف غير مسموح. أرفق صورة أو PDF أو تسجيلًا صوتيًا أو فيديو حتى 25 ميجابايت.")
            }
        }
    }

    suspend fun resolveAttachmentUrl(storagePath: String): String? =
        repository.createSignedAttachmentUrl(storagePath).getOrNull()

    fun openAttachment(storagePath: String) {
        viewModelScope.launch {
            repository.createSignedAttachmentUrl(storagePath)
                .onSuccess { url -> _uiState.update { it.copy(attachmentUrlToOpen = url) } }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(errorMessage = error.message ?: "تعذر فتح المرفق.")
                    }
                }
        }
    }

    fun clearAttachmentUrl() {
        _uiState.update { it.copy(attachmentUrlToOpen = null) }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun toggleThreadSelection(threadId: String) {
        val eligible = TeacherMessagingBulkSelection.openThreadIds(_uiState.value.threads)
        _uiState.update { current ->
            current.copy(
                selectedThreadIds = TeacherMessagingBulkSelection.toggle(
                    current.selectedThreadIds,
                    threadId,
                    eligible
                ),
                broadcastSummary = null
            )
        }
    }

    fun toggleSelectAllOpenThreads() {
        val eligible = TeacherMessagingBulkSelection.openThreadIds(_uiState.value.threads)
        _uiState.update { current ->
            current.copy(
                selectedThreadIds = TeacherMessagingBulkSelection.toggleAllOpen(
                    current.selectedThreadIds,
                    eligible
                ),
                broadcastSummary = null
            )
        }
    }

    fun clearThreadSelection() {
        _uiState.update { it.copy(selectedThreadIds = emptySet(), broadcastSummary = null) }
    }

    /**
     * Sends a separate teacher-authorized reply into every selected open thread.
     * Each reply keeps the repository's encrypted outbox and idempotency protections,
     * so offline recipients are queued rather than reported as delivered.
     */
    fun sendBroadcast(body: String) {
        val message = body.trim()
        if (message.isBlank()) {
            _uiState.update { it.copy(errorMessage = "اكتب نص الرسالة الجماعية أولاً.") }
            return
        }
        val current = _uiState.value
        if (current.isBroadcasting) return
        val targets = current.threads.filter { thread ->
            thread.id in current.selectedThreadIds && thread.isOpen
        }
        if (targets.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "حدد محادثة مفتوحة واحدة على الأقل.") }
            return
        }

        val generation = sessionGeneration
        _uiState.update {
            it.copy(
                isBroadcasting = true,
                broadcastProgress = 0,
                broadcastTotal = targets.size,
                broadcastSummary = null,
                errorMessage = null
            )
        }

        viewModelScope.launch {
            var sentNow = 0
            var queuedOffline = 0
            var failed = 0
            val failedIds = linkedSetOf<String>()
            val nowMillis = System.currentTimeMillis()
            val formattedNow = TeacherChatTimeFormatter.formatMessageTime(nowMillis, fallbackRaw = "الآن")

            targets.forEachIndexed { index, thread ->
                if (generation != sessionGeneration) return@launch
                val result = repository.sendReply(thread.id, message)
                result.onSuccess { messageId ->
                    if (messageId.startsWith("queued:")) queuedOffline++ else sentNow++
                    updateThread(thread.id) { latest ->
                        latest.copy(
                            lastMessagePreview = message,
                            lastMessageAt = formattedNow,
                            lastMessageAtEpochMillis = nowMillis
                        )
                    }
                }.onFailure {
                    failed++
                    failedIds += thread.id
                }
                _uiState.update {
                    it.copy(
                        broadcastProgress = index + 1,
                        selectedThreadIds = if (failedIds.isEmpty()) it.selectedThreadIds else failedIds
                    )
                }
            }

            if (generation != sessionGeneration) return@launch
            val summary = buildString {
                append("اكتملت الرسالة الجماعية: ")
                append("تم إرسالها الآن إلى $sentNow محادثة")
                if (queuedOffline > 0) append("، وحُفظت $queuedOffline للإرسال تلقائيًا عند رجوع الإنترنت")
                if (failed > 0) append("، وفشل الإرسال إلى $failed محادثات (ما زالت محددة لإعادة المحاولة)")
                append(".")
            }
            _uiState.update {
                it.copy(
                    isBroadcasting = false,
                    broadcastProgress = targets.size,
                    broadcastTotal = targets.size,
                    selectedThreadIds = failedIds,
                    broadcastSummary = summary,
                    errorMessage = if (failed > 0) "بعض الرسائل لم تُرسل. راجع المحادثات المحددة ثم أعد المحاولة." else null
                )
            }
        }
    }

    private fun List<TeacherMessageThread>.upsert(thread: TeacherMessageThread): List<TeacherMessageThread> {
        val next = if (any { it.id == thread.id }) {
            map { if (it.id == thread.id) thread else it }
        } else {
            listOf(thread) + this
        }
        return next.sortedByDescending { it.lastMessageAtEpochMillis ?: Long.MIN_VALUE }
    }
}
