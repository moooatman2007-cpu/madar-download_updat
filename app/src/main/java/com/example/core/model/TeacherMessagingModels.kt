package com.example.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
data class TeacherMessageThreadDto(
    @SerialName("thread_id") val threadId: String,
    @SerialName("family_student_id") val familyStudentId: String,
    @SerialName("teacher_student_id") val teacherStudentId: String,
    @SerialName("student_name") val studentName: String,
    val status: String = "open",
    @SerialName("last_message_preview") val lastMessagePreview: String? = null,
    @SerialName("last_message_at") val lastMessageAt: String? = null,
    @SerialName("recipient_type") val recipientType: String = "PARENT",
    @SerialName("parent_participant_id") val parentParticipantId: String? = null,
    @SerialName("student_participant_id") val studentParticipantId: String? = null,
    @SerialName("allow_student_participation") val allowStudentParticipation: Boolean = false,
)

@Serializable
data class TeacherFamilyMessageDto(
    @SerialName("message_id") val messageId: String,
    @SerialName("thread_id") val threadId: String,
    @SerialName("sender_user_id") val senderUserId: String,
    @SerialName("sender_role") val senderRole: String,
    @SerialName("message_type") val messageType: String = "text",
    val body: String,
    @SerialName("attachment_path") val attachmentPath: String? = null,
    val status: String = "sent",
    @SerialName("read_at") val readAt: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("client_request_id") val clientRequestId: String? = null,
)

@Serializable
data class TeacherMessageReactionDto(
    @SerialName("message_id") val messageId: String,
    val reaction: String,
    @SerialName("reaction_count") val reactionCount: Int,
    @SerialName("reacted_by_me") val reactedByMe: Boolean,
)

data class TeacherMessageThread(
    val id: String,
    val familyStudentId: String,
    val teacherStudentId: String,
    val studentName: String,
    val subjectName: String,
    val status: String,
    val lastMessagePreview: String,
    val lastMessageAt: String,
    val messages: List<TeacherChatMessage> = emptyList(),
    val lastMessageAtEpochMillis: Long? = null,
    val recipientType: String = "PARENT",
    val parentParticipantId: String? = null,
    val studentParticipantId: String? = null,
    val allowStudentParticipation: Boolean = false,
    // Local student enrichment used by inbox grade/group filtering and broadcast previews.
    val gradeId: String? = null,
    val gradeName: String? = null,
    val groupId: String? = null,
    val groupName: String? = null,
    val isLinkedToLocalStudent: Boolean = false,
) {
    companion object {
        const val UNGROUPED_LABEL = "بدون مجموعة"
    }

    val isOpen: Boolean get() = status.equals("open", ignoreCase = true)
    val isStudentConversation: Boolean get() = recipientType.equals("STUDENT", ignoreCase = true)
    val recipientLabel: String get() = if (isStudentConversation) "محادثة الطالب" else "محادثة ولي الأمر"
    val hasLinkedRecipient: Boolean get() = if (isStudentConversation) !studentParticipantId.isNullOrBlank() else !parentParticipantId.isNullOrBlank()
    val canSendReply: Boolean get() = isOpen && hasLinkedRecipient
    val unavailableReason: String?
        get() = when {
            !hasLinkedRecipient && isStudentConversation -> "لا يوجد حساب طالب مرتبط حتى الآن"
            !hasLinkedRecipient -> "لا يوجد حساب ولي أمر مرتبط حتى الآن"
            !isOpen -> "هذه المحادثة مغلقة"
            else -> null
        }
}

enum class TeacherMessageDeliveryStatus {
    PENDING,
    SENT,
    DELIVERED,
    READ,
    FAILED,
}

data class TeacherMessageReaction(
    val emoji: String,
    val count: Int,
    val reactedByMe: Boolean,
)

data class TeacherChatMessage(
    val id: String,
    val senderRole: String,
    val body: String,
    val createdAt: String,
    val attachmentPath: String? = null,
    val attachmentName: String? = null,
    val isRead: Boolean = false,
    val attachmentMimeType: String? = null,
    val reactions: List<TeacherMessageReaction> = emptyList(),
    val createdAtEpochMillis: Long? = null,
    val clientRequestId: String? = null,
    val isPending: Boolean = false,
    val isDelivered: Boolean = false,
    val isFailed: Boolean = false,
    val deliveryState: TeacherMessageDeliveryStatus? = null,
) {
    val isFromTeacher: Boolean get() = senderRole.equals("TEACHER", ignoreCase = true)
    val hasAttachment: Boolean get() = !attachmentPath.isNullOrBlank() || !attachmentName.isNullOrBlank()

    val resolvedDeliveryStatus: TeacherMessageDeliveryStatus
        get() = when {
            deliveryState != null -> deliveryState
            isFailed -> TeacherMessageDeliveryStatus.FAILED
            isPending -> TeacherMessageDeliveryStatus.PENDING
            isRead -> TeacherMessageDeliveryStatus.READ
            isDelivered -> TeacherMessageDeliveryStatus.DELIVERED
            else -> TeacherMessageDeliveryStatus.SENT
        }

    val displayTime: String
        get() = TeacherChatTimeFormatter.formatMessageDisplayTime(createdAt, createdAtEpochMillis)

    /**
     * Hides RPC placeholder text ("مرفق" / "رسالة صوتية") when an attachment is present,
     * while preserving the server RPC contract on send.
     */
    val displayBody: String
        get() {
            val trimmed = body.trim()
            if (hasAttachment && (trimmed == PLACEHOLDER_ATTACHMENT || trimmed == PLACEHOLDER_VOICE_NOTE)) {
                return ""
            }
            return trimmed
        }

    companion object {
        const val PLACEHOLDER_ATTACHMENT = "مرفق"
        const val PLACEHOLDER_VOICE_NOTE = "رسالة صوتية"
        val REACTION_EMOJIS: List<String> = listOf("👍", "❤️", "😂", "😮", "😢", "👏")
        const val GROUP_WINDOW_MILLIS: Long = 2L * 60L * 1000L
    }
}

data class TeacherMessageAttachment(
    val fileName: String,
    val mimeType: String,
    val bytes: ByteArray,
) {
    val byteSize: Int get() = bytes.size
    fun isAllowed(): Boolean =
        mimeType.lowercase() in ALLOWED_MIME_TYPES && bytes.isNotEmpty() && bytes.size <= MAX_BYTES

    val isAudio: Boolean get() = mimeType.lowercase().startsWith("audio/")

    companion object {
        const val MAX_BYTES = 26_214_400
        val ALLOWED_MIME_TYPES = setOf(
            "image/jpeg", "image/png", "image/webp", "application/pdf",
            "audio/mp4", "audio/aac", "audio/ogg", "audio/webm",
            "audio/mpeg", "audio/3gpp", "audio/amr",
            "video/mp4", "video/webm",
        )
    }
}

object TeacherChatTimeFormatter {
    val CAIRO_ZONE: ZoneId = ZoneId.of("Africa/Cairo")

    private val timeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("h:mm a", Locale("ar"))
    private val dateTimeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy/MM/dd h:mm a", Locale("ar"))
    private val fullDateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMMM yyyy", Locale("ar"))

    fun parseEpochMillis(raw: String?): Long? {
        val text = raw?.trim().orEmpty()
        if (text.isBlank()) return null
        if (text.all { it.isDigit() } && text.length >= 10) {
            return text.toLongOrNull()
        }
        return runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching {
                val normalized = text.replace(" ", "T")
                LocalDateTime.parse(normalized).toInstant(ZoneOffset.UTC).toEpochMilli()
            }.getOrNull()
            ?: runCatching {
                val normalized = if (text.length >= 16) text.take(16).replace(" ", "T") else text
                LocalDateTime.parse(normalized).toInstant(ZoneOffset.UTC).toEpochMilli()
            }.getOrNull()
    }

    fun formatMessageTime(
        epochMillis: Long?,
        fallbackRaw: String = "",
        zoneId: ZoneId = CAIRO_ZONE,
    ): String {
        if (epochMillis == null) return fallbackRaw
        val zoned = Instant.ofEpochMilli(epochMillis).atZone(zoneId)
        return zoned.format(timeFormatter)
    }

    /**
     * Converts raw epoch strings (e.g. legacy queued pending timestamps "1797581067967")
     * or ISO strings into readable Cairo time like "11:36 ص".
     */
    fun formatMessageDisplayTime(
        createdAt: String,
        epochMillis: Long?,
        zoneId: ZoneId = CAIRO_ZONE,
    ): String {
        val trimmed = createdAt.trim()
        val isRawNumericEpoch = trimmed.isNotEmpty() && trimmed.all { it.isDigit() }
        if (trimmed.isBlank() || isRawNumericEpoch) {
            val resolvedEpoch = epochMillis ?: trimmed.toLongOrNull()
            return formatMessageTime(resolvedEpoch, fallbackRaw = "", zoneId = zoneId)
        }
        val parsedIsoEpoch = parseEpochMillis(trimmed)
        if (parsedIsoEpoch != null) {
            return formatMessageTime(parsedIsoEpoch, fallbackRaw = trimmed, zoneId = zoneId)
        }
        return trimmed
    }

    fun formatThreadTimestamp(
        epochMillis: Long?,
        fallbackRaw: String = "",
        zoneId: ZoneId = CAIRO_ZONE,
    ): String {
        if (epochMillis == null) return fallbackRaw
        val zoned = Instant.ofEpochMilli(epochMillis).atZone(zoneId)
        val today = LocalDate.now(zoneId)
        return when (zoned.toLocalDate()) {
            today -> zoned.format(timeFormatter)
            today.minusDays(1) -> "أمس"
            else -> zoned.format(dateTimeFormatter)
        }
    }

    fun localDateOf(
        epochMillis: Long?,
        zoneId: ZoneId = CAIRO_ZONE,
    ): LocalDate? = epochMillis?.let { Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate() }

    fun formatDateSeparator(
        date: LocalDate,
        today: LocalDate = LocalDate.now(CAIRO_ZONE),
    ): String = when (date) {
        today -> "اليوم"
        today.minusDays(1) -> "أمس"
        else -> date.format(fullDateFormatter)
    }
}
