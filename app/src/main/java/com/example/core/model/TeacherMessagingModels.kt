package com.example.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class TeacherMessageThreadDto(
    @SerialName("thread_id") val threadId: String,
    @SerialName("family_student_id") val familyStudentId: String,
    @SerialName("teacher_student_id") val teacherStudentId: String,
    @SerialName("student_name") val studentName: String,
    val status: String = "open",
    @SerialName("last_message_preview") val lastMessagePreview: String? = null,
    @SerialName("last_message_at") val lastMessageAt: String? = null,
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
) {
    val isOpen: Boolean get() = status.equals("open", ignoreCase = true)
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
) {
    val isFromTeacher: Boolean get() = senderRole.equals("TEACHER", ignoreCase = true)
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
