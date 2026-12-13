package com.example.ui.messaging

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.TeacherMessageAttachment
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

data class TeacherMessagingUiState(
    val threads: List<TeacherMessageThread> = emptyList(),
    val selectedThread: TeacherMessageThread? = null,
    val isLoading: Boolean = false,
    val isSending: Boolean = false,
    val selectedAttachment: TeacherMessageAttachment? = null,
    val errorMessage: String? = null,
    val attachmentUrlToOpen: String? = null,
    val lastSentMessageId: String? = null,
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
        if (_uiState.value.isSending) return
        val generation = sessionGeneration
        viewModelScope.launch {
            repository.getThread(threadId).onSuccess { thread ->
                if (generation != sessionGeneration) return@launch
                _uiState.update { current ->
                    current.copy(
                        threads = current.threads.upsert(thread),
                        selectedThread = if (current.selectedThread?.id == threadId) thread else current.selectedThread,
                    )
                }
            }
        }
    }

    fun toggleReaction(threadId: String, messageId: String, emoji: String) {
        val generation = sessionGeneration
        viewModelScope.launch {
            repository.toggleReaction(messageId, emoji)
                .onSuccess {
                    if (generation != sessionGeneration) return@launch
                    repository.getThread(threadId).onSuccess { refreshed ->
                        if (generation != sessionGeneration) return@onSuccess
                        _uiState.update { current ->
                            current.copy(
                                threads = current.threads.upsert(refreshed),
                                selectedThread = if (current.selectedThread?.id == threadId) refreshed else current.selectedThread,
                            )
                        }
                    }
                }
                .onFailure { error ->
                    if (generation == sessionGeneration) {
                        _uiState.update { it.copy(errorMessage = error.message ?: "تعذر حفظ التفاعل.") }
                    }
                }
        }
    }

    fun sendReply(body: String) {
        val current = _uiState.value
        val thread = current.selectedThread ?: return
        if (current.isSending || (body.isBlank() && current.selectedAttachment == null)) return
        if (!thread.isOpen) {
            _uiState.update { it.copy(errorMessage = "هذه المحادثة مغلقة ولا يمكن إرسال رد جديد.") }
            return
        }

        val generation = sessionGeneration
        _uiState.update { it.copy(isSending = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                repository.sendReply(thread.id, body, current.selectedAttachment)
                .onSuccess { messageId ->
                    if (generation != sessionGeneration) return@launch
                    _uiState.update { it.copy(selectedAttachment = null, lastSentMessageId = messageId) }
                    repository.getThread(thread.id).onSuccess { refreshed ->
                        _uiState.update { state ->
                            state.copy(
                                threads = state.threads.upsert(refreshed),
                                selectedThread = refreshed,
                            )
                        }
                    }
                }
                .onFailure { error ->
                    if (generation != sessionGeneration) return@launch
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
                it.copy(errorMessage = "الملف غير مسموح. أرفق صورة أو PDF أو تسجيلًا صوتيًا حتى 15 ميجابايت.")
            }
        }
    }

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

    private fun List<TeacherMessageThread>.upsert(thread: TeacherMessageThread): List<TeacherMessageThread> {
        val next = if (any { it.id == thread.id }) {
            map { if (it.id == thread.id) thread else it }
        } else {
            listOf(thread) + this
        }
        return next.sortedByDescending { it.lastMessageAt }
    }
}
