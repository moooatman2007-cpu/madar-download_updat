package com.example.data.repository

import com.example.core.model.TeacherChatMessage
import com.example.core.model.TeacherChatTimeFormatter
import com.example.core.model.TeacherFamilyMessageDto
import com.example.core.model.TeacherMessageAttachment
import com.example.core.model.TeacherMessageThread
import com.example.core.model.TeacherMessageThreadDto
import com.example.core.model.TeacherMessageReaction
import com.example.core.model.TeacherMessageReactionDto
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.storage.storage
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlin.time.Duration.Companion.minutes

/**
 * Teacher-scoped access to the family messaging RPCs.
 *
 * All inbox/thread permissions are rechecked by SECURITY DEFINER RPCs on the server.
 * This repository never accepts a family/student identity from the caller to widen access.
 */
class TeacherMessagingRepository {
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

    suspend fun getInbox(): Result<List<TeacherMessageThread>> = runCatching {
        val teacherId = activeTeacherId() ?: error("جلسة المدرس غير صالحة.")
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
        rows.map { row ->
            row.toDomain(subject)
        }
    }

    suspend fun getThread(threadId: String): Result<TeacherMessageThread> = runCatching {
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
        threadDto.toDomain(subject).copy(
            messages = messages.reversed().map { message ->
                message.toDomain().copy(reactions = reactionsByMessage[message.messageId].orEmpty())
            },
        )
    }

    /** Fetch only the active thread's messages/reactions; never reload the entire teacher inbox on Realtime. */
    suspend fun getThreadMessages(threadId: String): Result<List<TeacherChatMessage>> = runCatching {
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
        messages.reversed().map { message ->
            message.toDomain().copy(reactions = reactionsByMessage[message.messageId].orEmpty())
        }
    }

    suspend fun toggleReaction(messageId: String, reaction: String): Result<Unit> = runCatching {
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

    suspend fun sendReply(
        threadId: String,
        body: String,
        attachment: TeacherMessageAttachment? = null,
    ): Result<String> {
        if (body.isBlank() && attachment == null) {
            return Result.failure(IllegalArgumentException("اكتب رسالة أو أرفق ملفًا أولاً."))
        }
        if (attachment != null && !attachment.isAllowed()) {
            return Result.failure(IllegalArgumentException("نوع الملف أو حجمه غير مسموح. الحد الأقصى 15 ميجابايت."))
        }
        return runCatching {
            val teacherId = activeTeacherId() ?: error("جلسة المدرس غير صالحة.")
            val path = attachment?.let { uploadAttachment(threadId, it).getOrThrow() }
            try {
                val messageId = client.postgrest.rpc(
                    function = "send_teacher_reply",
                    parameters = buildJsonObject {
                        put("p_thread_id", threadId)
                        put("p_body", body.trim().ifBlank { if (attachment?.isAudio == true) "رسالة صوتية" else "مرفق" })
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
                messageId
            } catch (error: Throwable) {
                if (path != null) {
                    runCatching { client.storage.from("family-message-attachments").delete(path) }
                }
                throw error
            }
        }
    }

    private suspend fun uploadAttachment(
        threadId: String,
        attachment: TeacherMessageAttachment,
    ): Result<String> = runCatching {
        val uid = activeTeacherId() ?: error("جلسة المدرس غير صالحة.")
        val safeName = attachment.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "attachment" }
        val path = "$threadId/$uid/${System.currentTimeMillis()}_$safeName"
        client.storage.from("family-message-attachments").upload(path, attachment.bytes)
        path
    }

    suspend fun createSignedAttachmentUrl(storagePath: String): Result<String> = runCatching {
        require(storagePath.isNotBlank() && !storagePath.contains("..")) { "مسار المرفق غير صالح." }
        activeTeacherId() ?: error("جلسة المدرس غير صالحة.")
        client.storage.from("family-message-attachments").createSignedUrl(
            storagePath,
            expiresIn = 5.minutes,
        )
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
            lastMessagePreview = lastMessagePreview?.takeIf { it.isNotBlank() } ?: "ابدأ المحادثة مع ولي الأمر",
            lastMessageAt = formattedTime,
            lastMessageAtEpochMillis = epoch,
        )
    }

    private fun TeacherFamilyMessageDto.toDomain(): TeacherChatMessage {
        val epoch = TeacherChatTimeFormatter.parseEpochMillis(createdAt)
        val formattedTime = TeacherChatTimeFormatter.formatMessageTime(
            epochMillis = epoch,
            fallbackRaw = createdAt.take(16).replace("T", " "),
        )
        return TeacherChatMessage(
            id = messageId,
            senderRole = senderRole.uppercase(),
            body = body,
            createdAt = formattedTime,
            attachmentPath = attachmentPath,
            attachmentName = attachmentPath?.substringAfterLast('/'),
            isRead = readAt != null || status.equals("read", ignoreCase = true),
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
        )
    }
}
