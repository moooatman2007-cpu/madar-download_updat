package com.example.data.repository

import com.example.core.model.TeacherChatMessage
import com.example.core.model.TeacherChatTimeFormatter
import com.example.core.model.TeacherFamilyMessageDto
import com.example.core.model.TeacherMessageAttachment
import com.example.core.model.TeacherMessageDeliveryStatus
import com.example.core.model.TeacherMessageThread
import com.example.core.model.TeacherMessageThreadDto
import com.example.core.model.TeacherMessageReaction
import com.example.core.model.TeacherMessageReactionDto
import com.example.data.SupabaseClientProvider
import com.example.data.chat.TeacherChatLocalStore
import com.example.data.chat.TeacherChatSyncScheduler
import com.example.data.auth.AccountSessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.storage.storage
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.time.Duration.Companion.minutes
import java.net.URL

/**
 * Teacher-scoped access to the family messaging RPCs.
 *
 * All inbox/thread permissions are rechecked by SECURITY DEFINER RPCs on the server.
 * This repository never accepts a family/student identity from the caller to widen access.
 */
interface TeacherMessagingDataSource {
    suspend fun getInbox(): Result<List<TeacherMessageThread>>
    suspend fun getThread(threadId: String): Result<TeacherMessageThread>
    suspend fun getThreadMessages(threadId: String): Result<List<TeacherChatMessage>>
    suspend fun toggleReaction(messageId: String, reaction: String): Result<Unit>
    suspend fun sendReply(
        threadId: String,
        body: String,
        attachment: TeacherMessageAttachment? = null,
    ): Result<String>
    suspend fun createSignedAttachmentUrl(storagePath: String): Result<String>
}

class TeacherMessagingRepository : TeacherMessagingDataSource {
    private val client get() = SupabaseClientProvider.client

    private suspend fun activeTeacherId(): String? {
        val teacherId = SupabaseClientProvider.mockTeacherId
            ?: client.auth.currentUserOrNull()?.id
        return teacherId?.takeIf { it.isNotBlank() && AccountSessionManager.isSessionActive(it) }
    }

    private suspend fun teacherSubject(): String {
        val teacher = runCatching { RepositoryProvider.teacherRepository.fetchCurrentTeacher() }.getOrNull()
        return teacher?.subject?.takeIf { it.isNotBlank() } ?: "التواصل مع الأسرة"
    }

    override suspend fun getInbox(): Result<List<TeacherMessageThread>> = runCatching {
        val teacherId = activeTeacherId() ?: error("جلسة المدرس غير صالحة.")
        if (TeacherChatLocalStore.getPending(teacherId).isNotEmpty()) {
            TeacherChatSyncScheduler.schedule()
        }
        val subject = teacherSubject()
        val rows = client.postgrest.rpc(
            function = "get_teacher_message_threads",
            parameters = buildJsonObject {
                put("p_limit", 100)
                put("p_offset", 0)
            },
        ).decodeList<TeacherMessageThreadDto>()

        // The RPC itself is teacher-scoped. Keep a second client-side guard against
        // accidental cross-teacher rows or a stale account after session switching.
        if (activeTeacherId() != teacherId) error("انتهت جلسة المدرس.")
        val mappedThreads = rows.map { row -> row.toDomain(subject) }
        TeacherChatLocalStore.cacheThreads(teacherId, mappedThreads)
        prefetchRecentThreadMessages(teacherId, mappedThreads)
        mappedThreads
    }.recoverCatching { error ->
        if (!isConnectivityFailure(error)) throw error
        val teacherId = activeTeacherId() ?: throw error
        val cached = TeacherChatLocalStore.getCachedThreads(teacherId)
        if (cached.isEmpty()) throw error
        cached
    }

    /**
     * Prime local storage for recent inbox threads without marking them as read.
     * Only threads with no local history are fetched, so periodic inbox refreshes stay lightweight.
     */
    private suspend fun prefetchRecentThreadMessages(
        teacherId: String,
        threads: List<TeacherMessageThread>,
    ) = coroutineScope {
        val semaphore = Semaphore(3)
        threads.take(20)
            .filterNot { thread -> TeacherChatLocalStore.hasCachedMessages(teacherId, thread.id) }
            .map { thread ->
                async {
                    semaphore.withPermit {
                        runCatching {
                            val (rows, reactionRows) = coroutineScope {
                                val messagesRequest = async {
                                    client.postgrest.rpc(
                                        function = "get_family_thread_messages",
                                        parameters = buildJsonObject {
                                            put("p_thread_id", thread.id)
                                            put("p_limit", 100)
                                            put("p_offset", 0)
                                        },
                                    ).decodeList<TeacherFamilyMessageDto>()
                                }
                                val reactionsRequest = async {
                                    runCatching {
                                        client.postgrest.rpc(
                                            function = "get_family_thread_message_reactions",
                                            parameters = buildJsonObject { put("p_thread_id", thread.id) },
                                        ).decodeList<TeacherMessageReactionDto>()
                                    }.getOrDefault(emptyList())
                                }
                                messagesRequest.await() to reactionsRequest.await()
                            }
                            if (activeTeacherId() == teacherId) {
                                val reactionsByMessage = reactionRows.groupBy { it.messageId }.mapValues { (_, values) ->
                                    values.map { TeacherMessageReaction(it.reaction, it.reactionCount, it.reactedByMe) }
                                }
                                TeacherChatLocalStore.cacheRemoteMessages(
                                    teacherId,
                                    thread.id,
                                    rows.reversed().map { dto ->
                                        dto.toDomain().copy(reactions = reactionsByMessage[dto.messageId].orEmpty())
                                    },
                                )
                            }
                        }
                    }
                }
            }.awaitAll()
    }

    override suspend fun getThread(threadId: String): Result<TeacherMessageThread> = runCatching {
        require(threadId.isNotBlank()) { "معرّف المحادثة غير صالح." }
        val teacherId = activeTeacherId() ?: error("جلسة المدرس غير صالحة.")

        // Load the authorised inbox metadata and teacher subject concurrently.
        val (subject, threads) = coroutineScope {
            val subjectRequest = async { teacherSubject() }
            val inboxRequest = async {
                client.postgrest.rpc(
                    function = "get_teacher_message_threads",
                    parameters = buildJsonObject {
                        put("p_limit", 100)
                        put("p_offset", 0)
                    },
                ).decodeList<TeacherMessageThreadDto>()
            }
            subjectRequest.await() to inboxRequest.await()
        }
        val threadDto = threads.firstOrNull { it.threadId == threadId }
            ?: error("هذه المحادثة غير متاحة لهذا المدرس.")

        // Messages, reactions and read acknowledgement are independent after thread authorization.
        val (messages, reactionRows) = coroutineScope {
            val messagesRequest = async {
                client.postgrest.rpc(
                    function = "get_family_thread_messages",
                    parameters = buildJsonObject {
                        put("p_thread_id", threadId)
                        put("p_limit", 100)
                        put("p_offset", 0)
                    },
                ).decodeList<TeacherFamilyMessageDto>()
            }
            val reactionsRequest = async {
                runCatching {
                    client.postgrest.rpc(
                        function = "get_family_thread_message_reactions",
                        parameters = buildJsonObject { put("p_thread_id", threadId) },
                    ).decodeList<TeacherMessageReactionDto>()
                }.getOrDefault(emptyList())
            }
            val markReadRequest = async {
                runCatching {
                    client.postgrest.rpc(
                        function = "mark_family_thread_read",
                        parameters = buildJsonObject { put("p_thread_id", threadId) },
                    )
                }
            }
            messagesRequest.await() to reactionsRequest.await().also { markReadRequest.await() }
        }

        if (activeTeacherId() != teacherId) error("انتهت جلسة المدرس.")
        val reactionsByMessage = reactionRows.groupBy { it.messageId }.mapValues { (_, rows) ->
            rows.map { TeacherMessageReaction(it.reaction, it.reactionCount, it.reactedByMe) }
        }
        val mappedMessages = messages.reversed().map { message ->
            message.toDomain().copy(reactions = reactionsByMessage[message.messageId].orEmpty())
        }
        TeacherChatLocalStore.cacheRemoteMessages(teacherId, threadId, mappedMessages)
        val mappedThread = threadDto.toDomain(subject)
        TeacherChatLocalStore.cacheThreads(teacherId, listOf(mappedThread))
        mappedThread.copy(
            messages = TeacherChatLocalStore.getThreadMessages(teacherId, threadId),
        )
    }.recoverCatching { error ->
        if (!isConnectivityFailure(error)) throw error
        val teacherId = activeTeacherId() ?: throw error
        val cached = TeacherChatLocalStore.getCachedThreads(teacherId)
            .firstOrNull { it.id == threadId } ?: throw error
        cached.copy(messages = TeacherChatLocalStore.getThreadMessages(teacherId, threadId))
    }

    /** Fetch only the active thread's messages/reactions; never reload the entire teacher inbox on Realtime. */
    override suspend fun getThreadMessages(threadId: String): Result<List<TeacherChatMessage>> = runCatching {
        require(threadId.isNotBlank()) { "معرّف المحادثة غير صالح." }
        val teacherId = activeTeacherId() ?: error("جلسة المدرس غير صالحة.")
        val (messages, reactionRows) = coroutineScope {
            val messagesRequest = async {
                client.postgrest.rpc(
                    function = "get_family_thread_messages",
                    parameters = buildJsonObject {
                        put("p_thread_id", threadId)
                        put("p_limit", 100)
                        put("p_offset", 0)
                    },
                ).decodeList<TeacherFamilyMessageDto>()
            }
            val reactionsRequest = async {
                runCatching {
                    client.postgrest.rpc(
                        function = "get_family_thread_message_reactions",
                        parameters = buildJsonObject { put("p_thread_id", threadId) },
                    ).decodeList<TeacherMessageReactionDto>()
                }.getOrDefault(emptyList())
            }
            messagesRequest.await() to reactionsRequest.await()
        }
        if (activeTeacherId() != teacherId) error("انتهت جلسة المدرس.")
        val reactionsByMessage = reactionRows.groupBy { it.messageId }.mapValues { (_, rows) ->
            rows.map { TeacherMessageReaction(it.reaction, it.reactionCount, it.reactedByMe) }
        }
        val mappedMessages = messages.reversed().map { message ->
            message.toDomain().copy(reactions = reactionsByMessage[message.messageId].orEmpty())
        }
        TeacherChatLocalStore.cacheRemoteMessages(teacherId, threadId, mappedMessages)
        TeacherChatLocalStore.getThreadMessages(teacherId, threadId)
    }.recoverCatching { error ->
        if (!isConnectivityFailure(error)) throw error
        val teacherId = activeTeacherId() ?: throw error
        val cached = TeacherChatLocalStore.getThreadMessages(teacherId, threadId)
        if (cached.isEmpty()) throw error
        cached
    }

    override suspend fun toggleReaction(messageId: String, reaction: String): Result<Unit> = runCatching {
        require(messageId.isNotBlank()) { "معرّف الرسالة غير صالح." }
        val teacherId = activeTeacherId() ?: error("جلسة المدرس غير صالحة.")
        client.postgrest.rpc(
            function = "toggle_family_message_reaction",
            parameters = buildJsonObject {
                put("p_message_id", messageId)
                put("p_reaction", reaction)
            },
        )
        if (activeTeacherId() != teacherId) error("انتهت جلسة المدرس.")
        Unit
    }

    override suspend fun sendReply(
        threadId: String,
        body: String,
        attachment: TeacherMessageAttachment?,
    ): Result<String> {
        if (body.isBlank() && attachment == null) {
            return Result.failure(IllegalArgumentException("اكتب رسالة أو أرفق ملفًا أولاً."))
        }
        if (attachment != null && !attachment.isAllowed()) {
            return Result.failure(IllegalArgumentException("نوع الملف أو حجمه غير مسموح. الحد الأقصى 25 ميجابايت."))
        }
        val teacherId = activeTeacherId()
            ?: return Result.failure(IllegalStateException("جلسة المدرس غير صالحة."))
        val requestId = java.util.UUID.randomUUID().toString()
        val messageBody = body.trim().ifBlank {
            if (attachment?.isAudio == true) "رسالة صوتية" else "مرفق"
        }
        return runCatching {
            // Persist before touching the network. If Android kills the process here, the worker
            // can resume the same client request after the next authenticated launch/network.
            TeacherChatLocalStore.enqueue(
                teacherId = teacherId,
                threadId = threadId,
                clientRequestId = requestId,
                body = messageBody,
                attachment = attachment,
                createdAtEpochMillis = System.currentTimeMillis(),
            )
            // The durable queue exists before network access; WorkManager survives process death.
            TeacherChatSyncScheduler.schedule()

            val path = attachment?.let {
                uploadAttachment(threadId, it, requestId).getOrThrow()
            }
            val messageId = client.postgrest.rpc(
                function = "send_teacher_reply_idempotent",
                parameters = buildJsonObject {
                    put("p_thread_id", threadId)
                    put("p_body", messageBody)
                    put("p_client_request_id", requestId)
                    if (path != null) put("p_attachment_path", path)
                },
            ).decodeAs<String>()

            if (attachment != null && path != null) {
                client.postgrest.rpc(
                    function = "register_family_message_attachment",
                    parameters = buildJsonObject {
                        put("p_message_id", messageId)
                        put("p_storage_path", path)
                        put("p_file_name", attachment.fileName)
                        put("p_mime_type", attachment.mimeType.lowercase())
                        put("p_byte_size", attachment.byteSize)
                    },
                )
            }
            if (activeTeacherId() != teacherId) error("انتهت جلسة المدرس أثناء الإرسال.")
            TeacherChatLocalStore.markSent(
                teacherId = teacherId,
                clientRequestId = requestId,
                serverMessageId = messageId,
                attachmentPath = path,
            )
            messageId
        }.recoverCatching { error ->
            when {
                isConnectivityFailure(error) -> {
                    TeacherChatSyncScheduler.schedule()
                    "queued:$requestId"
                }
                else -> {
                    runCatching { TeacherChatLocalStore.markFailed(teacherId, requestId) }
                    throw error
                }
            }
        }
    }

    private suspend fun uploadAttachment(
        threadId: String,
        attachment: TeacherMessageAttachment,
        requestId: String,
    ): Result<String> = runCatching {
        val uid = activeTeacherId() ?: error("جلسة المدرس غير صالحة.")
        val safeName = attachment.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "attachment" }
        val path = "$threadId/$uid/${requestId}_$safeName"
        try {
            client.storage.from("family-message-attachments").upload(path, attachment.bytes)
        } catch (error: Throwable) {
            val duplicate = generateSequence(error) { it.cause }.any { cause ->
                val message = cause.message.orEmpty().lowercase()
                message.contains("already exists") ||
                    message.contains("resource already exists") ||
                    message.contains("object already exists")
            }
            if (!duplicate) throw error
        }
        path
    }

    private fun isConnectivityFailure(error: Throwable): Boolean =
        generateSequence(error) { it.cause }.take(8).any { cause ->
            cause is java.io.IOException ||
                cause is java.net.SocketTimeoutException ||
                cause is java.net.UnknownHostException ||
                cause is java.net.ConnectException ||
                cause.message.orEmpty().lowercase().let { message ->
                    message.contains("timeout") ||
                        message.contains("failed to connect") ||
                        message.contains("network is unreachable") ||
                        message.contains("unable to resolve host")
                }
        }

    override suspend fun createSignedAttachmentUrl(storagePath: String): Result<String> = runCatching {
        require(storagePath.isNotBlank() && !storagePath.contains("..")) { "مسار المرفق غير صالح." }
        val teacherId = activeTeacherId() ?: error("جلسة المدرس غير صالحة.")
        // Use the encrypted local copy first, so previously downloaded files open offline.
        TeacherChatLocalStore.getCachedAttachmentFileUri(teacherId, storagePath)?.let { return@runCatching it }

        val signedUrl = client.storage.from("family-message-attachments").createSignedUrl(
            storagePath,
            expiresIn = 5.minutes,
        )
        // Cache first-open downloads (up to 25 MiB) inside the AES-GCM encrypted local store.
        // If caching fails, keep the signed URL as an online fallback instead of blocking the file.
        withContext(Dispatchers.IO) {
            runCatching {
                val connection = URL(signedUrl).openConnection().apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                }
                connection.getInputStream().use { input ->
                    val maxBytes = 25 * 1024 * 1024
                    val declared = connection.contentLengthLong
                    require(declared < 0 || declared <= maxBytes) { "Attachment exceeds offline cache limit." }
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= maxBytes) { "Attachment exceeds offline cache limit." }
                        output.write(buffer, 0, count)
                    }
                    TeacherChatLocalStore.cacheAttachmentBytes(teacherId, storagePath, output.toByteArray())
                }
            }
        }
        if (activeTeacherId() != teacherId) error("انتهت جلسة المدرس أثناء تجهيز المرفق.")
        signedUrl
    }

    private fun TeacherMessageThreadDto.toDomain(subject: String): TeacherMessageThread {
        val epoch = TeacherChatTimeFormatter.parseEpochMillis(lastMessageAt)
        val formattedTime = TeacherChatTimeFormatter.formatThreadTimestamp(
            epochMillis = epoch,
            fallbackRaw = lastMessageAt?.take(16)?.replace("T", " ").orEmpty(),
        )
        return TeacherMessageThread(
            id = threadId,
            familyStudentId = familyStudentId,
            teacherStudentId = teacherStudentId,
            studentName = studentName,
            subjectName = subject,
            status = status,
            lastMessagePreview = lastMessagePreview?.takeIf { it.isNotBlank() }
                ?: if (recipientType.equals("STUDENT", ignoreCase = true)) "ابدأ المحادثة مع الطالب" else "ابدأ المحادثة مع ولي الأمر",
            lastMessageAt = formattedTime,
            lastMessageAtEpochMillis = epoch,
            recipientType = recipientType,
            parentParticipantId = parentParticipantId,
            studentParticipantId = studentParticipantId,
            allowStudentParticipation = allowStudentParticipation,
        )
    }

    private fun TeacherFamilyMessageDto.toDomain(): TeacherChatMessage {
        val epoch = TeacherChatTimeFormatter.parseEpochMillis(createdAt)
        val formattedTime = TeacherChatTimeFormatter.formatMessageTime(
            epochMillis = epoch,
            fallbackRaw = createdAt.take(16).replace("T", " "),
        )
        val read = readAt != null || status.equals("read", ignoreCase = true)
        val delivered = read || status.equals("delivered", ignoreCase = true)
        val deliveryState = when {
            read -> TeacherMessageDeliveryStatus.READ
            delivered -> TeacherMessageDeliveryStatus.DELIVERED
            else -> TeacherMessageDeliveryStatus.SENT
        }
        return TeacherChatMessage(
            id = messageId,
            senderRole = senderRole.uppercase(),
            body = body,
            createdAt = formattedTime,
            attachmentPath = attachmentPath,
            attachmentName = attachmentPath?.substringAfterLast('/'),
            isRead = read,
            attachmentMimeType = attachmentPath?.substringAfterLast('.')?.lowercase()?.let { extension ->
                when (extension) {
                    "jpg", "jpeg" -> "image/jpeg"
                    "png" -> "image/png"
                    "webp" -> "image/webp"
                    "pdf" -> "application/pdf"
                    "m4a" -> "audio/mp4"
                    "mp4" -> "video/mp4"
                    "aac" -> "audio/aac"
                    "ogg" -> "audio/ogg"
                    "webm" -> "video/webm"
                    "mp3" -> "audio/mpeg"
                    "3gp" -> "audio/3gpp"
                    "amr" -> "audio/amr"
                    else -> null
                }
            },
            createdAtEpochMillis = epoch,
            clientRequestId = clientRequestId,
            isPending = false,
            isDelivered = delivered,
            isFailed = false,
            deliveryState = deliveryState,
        )
    }
}
