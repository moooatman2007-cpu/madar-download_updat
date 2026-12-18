package com.example.ui.messaging

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.Student
import com.example.core.model.TeacherChatMessage
import com.example.core.model.TeacherChatTimeFormatter
import com.example.core.model.TeacherMessageAttachment
import com.example.core.model.TeacherMessageDeliveryStatus
import com.example.core.model.TeacherMessageThread
import com.example.data.SupabaseClientProvider
import com.example.data.TeacherChatRealtimeObserver
import com.example.data.auth.AccountSessionManager
import com.example.data.chat.TeacherChatLocalStore
import com.example.data.repository.GradeRepository
import com.example.data.repository.GroupRepository
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.StudentRepository
import com.example.data.repository.TeacherMessagingDataSource
import com.example.data.repository.TeacherMessagingRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class TeacherMessagingUiState(
    val threads: List<TeacherMessageThread> = emptyList(),
    val visibleThreads: List<TeacherMessageThread> = emptyList(),
    val selectedThread: TeacherMessageThread? = null,
    val grades: List<Grade> = emptyList(),
    val groups: List<Group> = emptyList(),
    val filteredGroups: List<Group> = emptyList(),
    val students: List<Student> = emptyList(),
    val searchQuery: String = "",
    val filterMode: MessagingFilterMode = MessagingFilterMode.ALL,
    val selectedGradeId: String? = null,
    val selectedGroupId: String? = null,
    val activeFilterLabel: String = "الكل",
    val activeFilterTotalStudents: Int = 0,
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

class TeacherMessagingViewModel @JvmOverloads constructor(
    private val repository: TeacherMessagingDataSource = TeacherMessagingRepository(),
    private val studentRepository: StudentRepository = RepositoryProvider.studentRepository,
    private val gradeRepository: GradeRepository = RepositoryProvider.gradeRepository,
    private val groupRepository: GroupRepository = RepositoryProvider.groupRepository,
    private val teacherIdProvider: suspend () -> String? = {
        AccountSessionManager.getActiveTeacherId()?.takeIf { it.isNotBlank() }
            ?: runCatching { RepositoryProvider.teacherRepository.fetchCurrentTeacher()?.id }
                .getOrNull()?.takeIf { it.isNotBlank() }
            ?: SupabaseClientProvider.mockTeacherId?.takeIf { it.isNotBlank() }
    },
) : ViewModel() {
    private val _uiState = MutableStateFlow(TeacherMessagingUiState())
    val uiState: StateFlow<TeacherMessagingUiState> = _uiState.asStateFlow()

    private var sessionGeneration: Long = 0L
    private var rawThreads: List<TeacherMessageThread> = emptyList()
    private var rawStudents: List<Student> = emptyList()
    private var rawGrades: List<Grade> = emptyList()
    private var rawGroups: List<Group> = emptyList()
    private var observedTeacherId: String? = null
    private var catalogJob: Job? = null
    private var groupObserveJob: Job? = null
    private var catalogRefreshedOnce: Boolean = false

    private var realtimeThreadId: String? = null
    private var realtimeJob: Job? = null
    private var threadRefreshJob: Job? = null
    private val failedAttachmentsByRequestId = mutableMapOf<String, TeacherMessageAttachment>()

    fun clearSession() {
        sessionGeneration += 1L
        catalogJob?.cancel()
        catalogJob = null
        groupObserveJob?.cancel()
        groupObserveJob = null
        realtimeJob?.cancel()
        realtimeJob = null
        threadRefreshJob?.cancel()
        threadRefreshJob = null
        realtimeThreadId = null
        observedTeacherId = null
        catalogRefreshedOnce = false
        failedAttachmentsByRequestId.clear()
        rawThreads = emptyList()
        rawStudents = emptyList()
        rawGrades = emptyList()
        rawGroups = emptyList()
        _uiState.value = TeacherMessagingUiState()
    }

    private fun startCatalogObservationIfNeeded(forceRefresh: Boolean = false) {
        val generation = sessionGeneration
        if (catalogJob == null || catalogJob?.isActive != true) {
            catalogJob = viewModelScope.launch {
                launch {
                    studentRepository.getStudents()
                        .catch { emit(emptyList()) }
                        .collect { students ->
                            if (generation != sessionGeneration) return@collect
                            rawStudents = students
                            _uiState.update { reconcileState(it) }
                        }
                }
                launch {
                    gradeRepository.getGrades()
                        .catch { emit(emptyList()) }
                        .collect { grades ->
                            if (generation != sessionGeneration) return@collect
                            rawGrades = grades
                            _uiState.update { reconcileState(it) }
                        }
                }
                launch {
                    ensureGroupObservation(generation, forceRefresh = forceRefresh || !catalogRefreshedOnce)
                }
            }
        } else if (forceRefresh || !catalogRefreshedOnce) {
            viewModelScope.launch {
                ensureGroupObservation(generation, forceRefresh = true)
            }
        }

        if (forceRefresh || !catalogRefreshedOnce) {
            catalogRefreshedOnce = true
            viewModelScope.launch {
                runCatching { gradeRepository.refreshGradesResult() }
            }
            viewModelScope.launch {
                runCatching { studentRepository.refreshStudents() }
            }
        }
    }

    private suspend fun ensureGroupObservation(generation: Long, forceRefresh: Boolean) {
        val teacherId = runCatching { teacherIdProvider() }.getOrNull()?.takeIf { it.isNotBlank() } ?: return
        if (generation != sessionGeneration) return
        if (observedTeacherId != teacherId || groupObserveJob == null || groupObserveJob?.isActive != true) {
            observedTeacherId = teacherId
            groupObserveJob?.cancel()
            groupObserveJob = viewModelScope.launch {
                groupRepository.observeGroups(teacherId)
                    .catch { emit(emptyList()) }
                    .collect { groups ->
                        if (generation != sessionGeneration) return@collect
                        rawGroups = groups
                        _uiState.update { reconcileState(it) }
                    }
            }
        }
        if (forceRefresh) {
            viewModelScope.launch {
                runCatching { groupRepository.refreshGroups(teacherId) }
            }
        }
    }

    fun loadInbox() {
        loadInboxInternal(forceCatalogRefresh = false)
    }

    fun refreshInbox() {
        loadInboxInternal(forceCatalogRefresh = true)
    }

    private fun loadInboxInternal(forceCatalogRefresh: Boolean) {
        val currentState = _uiState.value
        if (currentState.isLoading || currentState.isBroadcasting) return
        startCatalogObservationIfNeeded(forceRefresh = forceCatalogRefresh)
        val generation = sessionGeneration
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        viewModelScope.launch {
            repository.getInbox()
                .onSuccess { threads ->
                    if (generation != sessionGeneration) return@launch
                    if (_uiState.value.isBroadcasting) {
                        _uiState.update { it.copy(isLoading = false) }
                        return@launch
                    }
                    rawThreads = threads
                    _uiState.update { current ->
                        reconcileState(current.copy(isLoading = false))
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

    fun onSearchQueryChange(query: String) {
        if (_uiState.value.isBroadcasting) return
        _uiState.update { current ->
            reconcileState(
                current.copy(
                    searchQuery = query,
                    broadcastSummary = null,
                )
            )
        }
    }

    fun onFilterModeSelected(mode: MessagingFilterMode) {
        if (_uiState.value.isBroadcasting) return
        _uiState.update { current ->
            val updated = when (mode) {
                MessagingFilterMode.ALL -> current.copy(
                    filterMode = MessagingFilterMode.ALL,
                    selectedGradeId = null,
                    selectedGroupId = null,
                    broadcastSummary = null,
                )
                MessagingFilterMode.GRADE -> {
                    val sortedGrades = sortedGrades()
                    val resolvedGradeId = current.selectedGradeId
                        ?.takeIf { id -> sortedGrades.any { it.id == id } }
                        ?: sortedGrades.firstOrNull()?.id
                    current.copy(
                        filterMode = MessagingFilterMode.GRADE,
                        selectedGradeId = resolvedGradeId,
                        selectedGroupId = null,
                        broadcastSummary = null,
                    )
                }
                MessagingFilterMode.GROUP -> {
                    val sortedGrades = sortedGrades()
                    val resolvedGradeId = current.selectedGradeId
                        ?.takeIf { id -> sortedGrades.any { it.id == id } }
                    val candidateGroups = groupsForGrade(resolvedGradeId)
                    val resolvedGroupId = current.selectedGroupId
                        ?.takeIf { id -> candidateGroups.any { it.id == id } }
                        ?: candidateGroups.firstOrNull()?.id
                    current.copy(
                        filterMode = MessagingFilterMode.GROUP,
                        selectedGradeId = resolvedGradeId,
                        selectedGroupId = resolvedGroupId,
                        broadcastSummary = null,
                    )
                }
            }
            reconcileState(updated)
        }
    }

    fun onGradeSelected(gradeId: String?) {
        if (_uiState.value.isBroadcasting) return
        _uiState.update { current ->
            val candidateGroups = groupsForGrade(gradeId)
            val resolvedGroupId = if (current.filterMode == MessagingFilterMode.GROUP) {
                current.selectedGroupId?.takeIf { id -> candidateGroups.any { it.id == id } }
                    ?: candidateGroups.firstOrNull()?.id
            } else {
                null
            }
            reconcileState(
                current.copy(
                    selectedGradeId = gradeId,
                    selectedGroupId = resolvedGroupId,
                    broadcastSummary = null,
                )
            )
        }
    }

    fun onGroupSelected(groupId: String) {
        if (_uiState.value.isBroadcasting) return
        _uiState.update { current ->
            reconcileState(
                current.copy(
                    filterMode = MessagingFilterMode.GROUP,
                    selectedGroupId = groupId,
                    broadcastSummary = null,
                )
            )
        }
    }

    fun openThread(threadId: String) {
        startCatalogObservationIfNeeded(forceRefresh = false)
        val generation = sessionGeneration
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        viewModelScope.launch {
            repository.getThread(threadId)
                .onSuccess { thread ->
                    if (generation != sessionGeneration) return@launch
                    rawThreads = rawThreads.upsert(thread)
                    _uiState.update { current ->
                        reconcileState(
                            current.copy(
                                selectedThread = thread,
                                isLoading = false,
                            )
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

    private fun updateThread(threadId: String, transform: (TeacherMessageThread) -> TeacherMessageThread) {
        _uiState.update { current ->
            val thread = current.selectedThread?.takeIf { it.id == threadId }
                ?: rawThreads.firstOrNull { it.id == threadId }
                ?: current.threads.firstOrNull { it.id == threadId }
                ?: return@update current
            val updated = transform(thread)
            rawThreads = rawThreads.upsert(updated)
            reconcileState(
                current.copy(
                    selectedThread = if (current.selectedThread?.id == threadId) updated else current.selectedThread,
                )
            )
        }
    }

    fun startRealtimeThread(threadId: String) {
        if (threadId.isBlank() || SupabaseClientProvider.baseUrl.contains("placeholder", ignoreCase = true)) return
        val client = SupabaseClientProvider.getClientOrNull() ?: return
        if (realtimeThreadId == threadId && realtimeJob?.isActive == true) return
        realtimeJob?.cancel()
        realtimeThreadId = threadId
        realtimeJob = TeacherChatRealtimeObserver.observe(
            client = client,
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
        _uiState.value.selectedThread?.takeIf { it.id == threadId }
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
                    val localPendingOrFailed = current.messages.filter { local ->
                        val isUnconfirmedLocal = local.isPending || local.isFailed || local.id.startsWith("local-")
                        val matchedByClientRequestId = local.clientRequestId != null &&
                            local.clientRequestId in remoteClientRequestIds
                        val matchedByServerId = !local.id.startsWith("local-") && local.id in remoteIds
                        isUnconfirmedLocal && !matchedByClientRequestId && !matchedByServerId
                    }
                    current.copy(messages = messages + localPendingOrFailed)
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
        val formattedNow = TeacherChatTimeFormatter.formatMessageTime(nowMillis)
        val clientRequestId = UUID.randomUUID().toString()
        val localId = "local-$clientRequestId"
        if (attachment != null) {
            failedAttachmentsByRequestId[clientRequestId] = attachment
        }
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
                    isFailed = false,
                    deliveryState = TeacherMessageDeliveryStatus.PENDING,
                ),
            )
        }
        val generation = sessionGeneration
        _uiState.update {
            it.copy(
                isSending = true,
                selectedAttachment = null,
                lastSentMessageId = localId,
                errorMessage = null,
            )
        }
        viewModelScope.launch {
            try {
                repository.sendReply(thread.id, messageBody, attachment)
                    .onSuccess { messageId ->
                        if (generation != sessionGeneration) return@onSuccess
                        failedAttachmentsByRequestId.remove(clientRequestId)
                        val isQueued = messageId.startsWith("queued:")
                        val visibleMessageId = if (isQueued) {
                            "local-" + messageId.removePrefix("queued:")
                        } else {
                            messageId
                        }
                        val nextStatus = if (isQueued) {
                            TeacherMessageDeliveryStatus.PENDING
                        } else {
                            TeacherMessageDeliveryStatus.SENT
                        }
                        updateThread(thread.id) { selected ->
                            val alreadyPresent = selected.messages.any { it.id == visibleMessageId }
                            val updatedMessages = if (alreadyPresent) {
                                selected.messages.map { message ->
                                    if (message.id == visibleMessageId) {
                                        message.copy(
                                            isPending = isQueued,
                                            isFailed = false,
                                            deliveryState = nextStatus,
                                        )
                                    } else message
                                }.filterNot { it.clientRequestId == clientRequestId && it.id == localId && alreadyPresent }
                            } else {
                                selected.messages.map { message ->
                                    if (message.clientRequestId == clientRequestId && message.id == localId) {
                                        message.copy(
                                            id = visibleMessageId,
                                            isPending = isQueued,
                                            isFailed = false,
                                            deliveryState = nextStatus,
                                        )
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
                                messages = selected.messages.map { message ->
                                    if (message.clientRequestId == clientRequestId && message.id == localId) {
                                        message.copy(
                                            isPending = false,
                                            isFailed = true,
                                            deliveryState = TeacherMessageDeliveryStatus.FAILED,
                                        )
                                    } else message
                                },
                            )
                        }
                        _uiState.update {
                            it.copy(errorMessage = error.message ?: "تعذر إرسال الرد. اضغط إعادة المحاولة.")
                        }
                    }
            } finally {
                if (generation == sessionGeneration) {
                    _uiState.update { it.copy(isSending = false) }
                }
            }
        }
    }

    fun retryMessage(threadId: String, message: TeacherChatMessage) {
        val current = _uiState.value
        val thread = current.selectedThread?.takeIf { it.id == threadId } ?: return
        if (current.isSending) return
        if (!thread.canSendReply) {
            _uiState.update { it.copy(errorMessage = thread.unavailableReason ?: "لا يمكن الإرسال في هذه المحادثة حاليًا.") }
            return
        }

        val oldRequestId = message.clientRequestId
        val attachment = oldRequestId?.let { failedAttachmentsByRequestId.remove(it) }
        val newRequestId = UUID.randomUUID().toString()
        val newLocalId = "local-$newRequestId"
        val nowMillis = System.currentTimeMillis()
        val formattedNow = TeacherChatTimeFormatter.formatMessageTime(nowMillis)
        if (attachment != null) {
            failedAttachmentsByRequestId[newRequestId] = attachment
        }

        updateThread(threadId) { selected ->
            selected.copy(
                messages = selected.messages.map { item ->
                    if (item.id == message.id) {
                        item.copy(
                            id = newLocalId,
                            createdAt = formattedNow,
                            createdAtEpochMillis = nowMillis,
                            clientRequestId = newRequestId,
                            isPending = true,
                            isFailed = false,
                            deliveryState = TeacherMessageDeliveryStatus.PENDING,
                        )
                    } else item
                },
            )
        }

        val generation = sessionGeneration
        _uiState.update { it.copy(isSending = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                if (!oldRequestId.isNullOrBlank()) {
                    val teacherId = runCatching { teacherIdProvider() }.getOrNull()
                    if (!teacherId.isNullOrBlank()) {
                        runCatching { TeacherChatLocalStore.deleteByRequestId(teacherId, oldRequestId) }
                    }
                }
                repository.sendReply(threadId, message.body, attachment)
                    .onSuccess { messageId ->
                        if (generation != sessionGeneration) return@onSuccess
                        failedAttachmentsByRequestId.remove(newRequestId)
                        val isQueued = messageId.startsWith("queued:")
                        val visibleMessageId = if (isQueued) {
                            "local-" + messageId.removePrefix("queued:")
                        } else {
                            messageId
                        }
                        val nextStatus = if (isQueued) {
                            TeacherMessageDeliveryStatus.PENDING
                        } else {
                            TeacherMessageDeliveryStatus.SENT
                        }
                        updateThread(threadId) { selected ->
                            val alreadyPresent = selected.messages.any { it.id == visibleMessageId }
                            val updatedMessages = if (alreadyPresent) {
                                selected.messages.map { item ->
                                    if (item.id == visibleMessageId) {
                                        item.copy(
                                            isPending = isQueued,
                                            isFailed = false,
                                            deliveryState = nextStatus,
                                        )
                                    } else item
                                }.filterNot { it.clientRequestId == newRequestId && it.id == newLocalId && alreadyPresent }
                            } else {
                                selected.messages.map { item ->
                                    if (item.clientRequestId == newRequestId && item.id == newLocalId) {
                                        item.copy(
                                            id = visibleMessageId,
                                            isPending = isQueued,
                                            isFailed = false,
                                            deliveryState = nextStatus,
                                        )
                                    } else item
                                }
                            }
                            selected.copy(
                                lastMessagePreview = message.body,
                                lastMessageAt = formattedNow,
                                lastMessageAtEpochMillis = nowMillis,
                                messages = updatedMessages,
                            )
                        }
                        _uiState.update {
                            it.copy(
                                lastSentMessageId = visibleMessageId,
                                errorMessage = if (isQueued) {
                                    "تم حفظ الرسالة ومرفقها مشفّرين على هذا الجهاز. سيتم إرسالهما تلقائيًا عند عودة الإنترنت."
                                } else null,
                            )
                        }
                    }
                    .onFailure { error ->
                        if (generation != sessionGeneration) return@onFailure
                        updateThread(threadId) { selected ->
                            selected.copy(
                                messages = selected.messages.map { item ->
                                    if (item.clientRequestId == newRequestId && item.id == newLocalId) {
                                        item.copy(
                                            isPending = false,
                                            isFailed = true,
                                            deliveryState = TeacherMessageDeliveryStatus.FAILED,
                                        )
                                    } else item
                                },
                            )
                        }
                        _uiState.update {
                            it.copy(errorMessage = error.message ?: "تعذر إعادة إرسال الرسالة. حاول مرة أخرى.")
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
        val current = _uiState.value
        if (current.isBroadcasting) return
        val eligible = TeacherMessagingBulkSelection.openThreadIds(current.visibleThreads)
        _uiState.update { state ->
            state.copy(
                selectedThreadIds = TeacherMessagingBulkSelection.toggle(
                    state.selectedThreadIds,
                    threadId,
                    eligible,
                ),
                broadcastSummary = null,
            )
        }
    }

    fun toggleSelectAllOpenThreads() {
        val current = _uiState.value
        if (current.isBroadcasting) return
        val eligible = TeacherMessagingBulkSelection.openThreadIds(current.visibleThreads)
        _uiState.update { state ->
            state.copy(
                selectedThreadIds = TeacherMessagingBulkSelection.toggleAllOpen(
                    state.selectedThreadIds,
                    eligible,
                ),
                broadcastSummary = null,
            )
        }
    }

    fun clearThreadSelection() {
        if (_uiState.value.isBroadcasting) return
        _uiState.update { it.copy(selectedThreadIds = emptySet(), broadcastSummary = null) }
    }

    /**
     * Sends a separate teacher-authorized reply into every selected, visible, open thread.
     * Hidden threads are never targeted; failed threads stay selected for retry.
     */
    fun sendBroadcast(body: String) {
        val message = body.trim()
        if (message.isBlank()) {
            _uiState.update { it.copy(errorMessage = "اكتب نص الرسالة الجماعية أولاً.") }
            return
        }
        val current = _uiState.value
        if (current.isBroadcasting) return
        val targets = current.visibleThreads.filter { thread ->
            thread.id in current.selectedThreadIds && thread.canSendReply && !thread.isStudentConversation
        }
        if (targets.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "حدد محادثة ولي أمر مفتوحة واحدة على الأقل.") }
            return
        }

        val generation = sessionGeneration
        _uiState.update {
            it.copy(
                isBroadcasting = true,
                broadcastProgress = 0,
                broadcastTotal = targets.size,
                broadcastSummary = null,
                errorMessage = null,
            )
        }

        viewModelScope.launch {
            var sentNow = 0
            var queuedOffline = 0
            var failed = 0
            val failedIds = linkedSetOf<String>()
            val remainingSelected = targets.map { it.id }.toMutableSet()
            val nowMillis = System.currentTimeMillis()
            val formattedNow = TeacherChatTimeFormatter.formatMessageTime(nowMillis, fallbackRaw = "الآن")

            targets.forEachIndexed { index, thread ->
                if (generation != sessionGeneration) return@launch
                val result = repository.sendReply(thread.id, message)
                result.onSuccess { messageId ->
                    if (messageId.startsWith("queued:")) queuedOffline++ else sentNow++
                    remainingSelected.remove(thread.id)
                    updateThread(thread.id) { latest ->
                        latest.copy(
                            lastMessagePreview = message,
                            lastMessageAt = formattedNow,
                            lastMessageAtEpochMillis = nowMillis,
                        )
                    }
                }.onFailure {
                    failed++
                    failedIds += thread.id
                }
                _uiState.update {
                    it.copy(
                        broadcastProgress = index + 1,
                        selectedThreadIds = remainingSelected.toSet(),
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
            _uiState.update { state ->
                reconcileState(
                    state.copy(
                        isBroadcasting = false,
                        broadcastProgress = targets.size,
                        broadcastTotal = targets.size,
                        selectedThreadIds = failedIds,
                        broadcastSummary = summary,
                        errorMessage = if (failed > 0) {
                            "بعض الرسائل لم تُرسل. راجع المحادثات المحددة ثم أعد المحاولة."
                        } else null,
                    )
                )
            }
        }
    }

    private fun activeStudents(): List<Student> =
        rawStudents.filter { it.deletedAt.isNullOrBlank() }

    private fun sortedGrades(): List<Grade> =
        rawGrades.sortedWith(compareBy<Grade> { it.displayOrder }.thenBy { it.name })

    private fun sortedGroups(activeStudents: List<Student>): List<Group> =
        rawGroups
            .filter { group -> group.active || activeStudents.any { it.groupId == group.id } }
            .sortedBy { it.name }

    private fun groupsForGrade(gradeId: String?): List<Group> {
        val groups = sortedGroups(activeStudents())
        return if (gradeId.isNullOrBlank()) groups else groups.filter { it.gradeId == gradeId }
    }

    private fun reconcileState(current: TeacherMessagingUiState): TeacherMessagingUiState {
        val activeStudents = activeStudents()
        val grades = sortedGrades()
        val allGroups = sortedGroups(activeStudents)

        val enrichedThreads = TeacherMessagingBulkSelection.enrichThreads(
            threads = rawThreads,
            students = activeStudents,
            grades = grades,
            groups = allGroups,
        )

        val resolvedGradeId = when (current.filterMode) {
            MessagingFilterMode.ALL -> null
            MessagingFilterMode.GRADE -> {
                current.selectedGradeId?.takeIf { id -> grades.any { it.id == id } }
                    ?: grades.firstOrNull()?.id
            }
            MessagingFilterMode.GROUP -> {
                current.selectedGradeId?.takeIf { id -> grades.any { it.id == id } }
            }
        }

        val filteredGroups = if (resolvedGradeId != null) {
            allGroups.filter { it.gradeId == resolvedGradeId }
        } else {
            allGroups
        }

        val resolvedGroupId = when (current.filterMode) {
            MessagingFilterMode.GROUP -> {
                current.selectedGroupId?.takeIf { id -> filteredGroups.any { it.id == id } }
                    ?: filteredGroups.firstOrNull()?.id
            }
            else -> null
        }

        val visibleThreads = TeacherMessagingBulkSelection.filterThreads(
            threads = enrichedThreads,
            filterMode = current.filterMode,
            selectedGradeId = resolvedGradeId,
            selectedGroupId = resolvedGroupId,
            query = current.searchQuery,
        )

        val nextSelectedThreadIds = if (current.isBroadcasting) {
            current.selectedThreadIds
        } else {
            TeacherMessagingBulkSelection.pruneSelection(current.selectedThreadIds, visibleThreads)
        }

        val activeFilterLabel = when (current.filterMode) {
            MessagingFilterMode.ALL -> "الكل"
            MessagingFilterMode.GRADE -> grades.firstOrNull { it.id == resolvedGradeId }?.name ?: "الصف"
            MessagingFilterMode.GROUP -> filteredGroups.firstOrNull { it.id == resolvedGroupId }?.name ?: "المجموعة"
        }

        val activeFilterTotalStudents = when (current.filterMode) {
            MessagingFilterMode.ALL -> activeStudents.size
            MessagingFilterMode.GRADE -> {
                if (resolvedGradeId == null) 0 else activeStudents.count { it.gradeId == resolvedGradeId }
            }
            MessagingFilterMode.GROUP -> {
                if (resolvedGroupId == null) 0 else activeStudents.count { it.groupId == resolvedGroupId }
            }
        }

        val updatedSelectedThread = current.selectedThread?.let { selected ->
            enrichedThreads.firstOrNull { it.id == selected.id }?.copy(messages = selected.messages) ?: selected
        }

        return current.copy(
            threads = enrichedThreads,
            visibleThreads = visibleThreads,
            selectedThread = updatedSelectedThread,
            grades = grades,
            groups = allGroups,
            filteredGroups = filteredGroups,
            students = activeStudents,
            selectedGradeId = resolvedGradeId,
            selectedGroupId = resolvedGroupId,
            activeFilterLabel = activeFilterLabel,
            activeFilterTotalStudents = activeFilterTotalStudents,
            selectedThreadIds = nextSelectedThreadIds,
        )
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
