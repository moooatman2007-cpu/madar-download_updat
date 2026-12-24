package com.example.data.repository

import com.example.data.SupabaseClientProvider
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonPrimitive
import java.util.UUID

@Serializable
data class TeacherChatGroupDto(
    @SerialName("group_id") val groupId: String,
    val name: String,
    val description: String? = null,
    @SerialName("posting_policy") val postingPolicy: String = "ALL_MEMBERS",
    @SerialName("member_count") val memberCount: Long = 0,
    @SerialName("last_message_preview") val lastMessagePreview: String? = null,
    @SerialName("last_message_at") val lastMessageAt: String? = null,
    @SerialName("source_group_id") val sourceGroupId: String? = null,
    @SerialName("is_archived") val isArchived: Boolean = false,
)

@Serializable
data class TeacherChatGroupSettingsDto(
    val name: String,
    val description: String? = null,
    @SerialName("posting_policy") val postingPolicy: String = "ALL_MEMBERS",
    @SerialName("members_can_add") val membersCanAdd: Boolean = false,
)

@Serializable
data class TeacherChatGroupMemberDto(
    @SerialName("student_id") val studentId: String,
    @SerialName("student_name") val studentName: String,
    @SerialName("student_code") val studentCode: String,
    @SerialName("has_family_account") val hasFamilyAccount: Boolean,
    val status: String,
    @SerialName("joined_at") val joinedAt: String,
    @SerialName("member_role") val memberRole: String = "MEMBER",
)

@Serializable
data class TeacherChatGroupMessageDto(
    @SerialName("message_id") val messageId: String,
    @SerialName("group_id") val groupId: String,
    @SerialName("sender_user_id") val senderUserId: String,
    @SerialName("sender_role") val senderRole: String,
    @SerialName("sender_student_id") val senderStudentId: String? = null,
    @SerialName("sender_name") val senderName: String,
    val body: String,
    @SerialName("message_type") val messageType: String = "text",
    @SerialName("created_at") val createdAt: String,
)

class TeacherChatGroupsRepository {
    private val client get() = SupabaseClientProvider.client

    private suspend fun requireTeacherId(): String {
        val id = client.auth.currentUserOrNull()?.id
            ?: error("يجب تسجيل الدخول إلى حساب المدرس أولاً.")
        return id
    }

    suspend fun getGroups(): List<TeacherChatGroupDto> {
        requireTeacherId()
        return client.postgrest.rpc("get_teacher_chat_groups").decodeList()
    }

    suspend fun getMembers(groupId: String): List<TeacherChatGroupMemberDto> {
        requireTeacherId()
        requireUuid(groupId)
        return client.postgrest.rpc(
            function = "get_teacher_chat_group_members_with_roles",
            parameters = buildJsonObject { put("p_group_id", groupId) },
        ).decodeList()
    }

    suspend fun getSettings(groupId: String): TeacherChatGroupSettingsDto {
        requireTeacherId()
        requireUuid(groupId)
        return client.postgrest.rpc(
            function = "get_teacher_chat_group_settings",
            parameters = buildJsonObject { put("p_group_id", groupId) },
        ).decodeSingle<TeacherChatGroupSettingsDto>()
    }

    suspend fun addMembers(groupId: String, studentIds: List<String>): Int {
        requireTeacherId()
        requireUuid(groupId)
        val uniqueIds = studentIds.distinct()
        require(uniqueIds.isNotEmpty()) { "اختر طالبًا واحدًا على الأقل." }
        require(uniqueIds.size <= 100) { "يمكن إضافة 100 طالب كحد أقصى في العملية الواحدة." }
        uniqueIds.forEach(::requireUuid)
        return client.postgrest.rpc(
            function = "add_teacher_chat_group_members",
            parameters = buildJsonObject {
                put("p_group_id", groupId)
                put("p_student_ids", buildJsonArray {
                    uniqueIds.forEach { add(JsonPrimitive(it)) }
                })
            },
        ).decodeAs<Int>()
    }

    suspend fun setMemberRole(groupId: String, studentId: String, memberRole: String) {
        requireTeacherId()
        requireUuid(groupId)
        requireUuid(studentId)
        require(memberRole == "ADMIN" || memberRole == "MEMBER") { "صلاحية العضو غير صحيحة." }
        client.postgrest.rpc(
            function = "set_teacher_chat_group_member_role",
            parameters = buildJsonObject {
                put("p_group_id", groupId)
                put("p_student_id", studentId)
                put("p_member_role", memberRole)
            },
        )
    }

    suspend fun updateSettings(
        groupId: String,
        name: String,
        description: String,
        teacherOnly: Boolean,
        membersCanAdd: Boolean,
    ) {
        requireTeacherId()
        requireUuid(groupId)
        require(name.trim().length in 2..80) { "اسم المجموعة يجب أن يكون من حرفين إلى 80 حرفًا." }
        require(description.length <= 500) { "وصف المجموعة أطول من الحد المسموح." }
        client.postgrest.rpc(
            function = "update_teacher_chat_group_settings",
            parameters = buildJsonObject {
                put("p_group_id", groupId)
                put("p_name", name.trim())
                put("p_description", description.trim().ifBlank { null })
                put("p_posting_policy", if (teacherOnly) "TEACHER_ONLY" else "ALL_MEMBERS")
                put("p_members_can_add", membersCanAdd)
            },
        )
    }

    suspend fun createGroup(
        name: String,
        description: String,
        studentIds: List<String>,
        sourceGroupId: String?,
        teacherOnly: Boolean,
    ): String {
        requireTeacherId()
        require(name.trim().length in 2..80) { "اسم المجموعة يجب أن يكون من حرفين إلى 80 حرفًا." }
        require(studentIds.isNotEmpty()) { "اختر طالبًا واحدًا على الأقل." }
        studentIds.forEach(::requireUuid)
        sourceGroupId?.let(::requireUuid)
        return client.postgrest.rpc(
            function = "create_teacher_chat_group",
            parameters = buildJsonObject {
                put("p_name", name.trim())
                put("p_description", description.trim().ifBlank { null })
                put("p_student_ids", buildJsonArray { studentIds.distinct().forEach { add(JsonPrimitive(it)) } })
                put("p_source_group_id", sourceGroupId)
                put("p_posting_policy", if (teacherOnly) "TEACHER_ONLY" else "ALL_MEMBERS")
            },
        ).decodeAs<String>()
    }

    suspend fun addMember(groupId: String, studentId: String) {
        requireTeacherId()
        requireUuid(groupId)
        requireUuid(studentId)
        client.postgrest.rpc(
            function = "manage_teacher_chat_group_member",
            parameters = buildJsonObject {
                put("p_group_id", groupId)
                put("p_student_id", studentId)
                put("p_action", "ADD")
            },
        )
    }

    suspend fun removeMember(groupId: String, studentId: String) {
        requireTeacherId()
        requireUuid(groupId)
        requireUuid(studentId)
        client.postgrest.rpc(
            function = "manage_teacher_chat_group_member",
            parameters = buildJsonObject {
                put("p_group_id", groupId)
                put("p_student_id", studentId)
                put("p_action", "REMOVE")
            },
        )
    }

    suspend fun getMessages(groupId: String, limit: Int = 100): List<TeacherChatGroupMessageDto> {
        requireTeacherId()
        requireUuid(groupId)
        return client.postgrest.rpc(
            function = "get_teacher_chat_group_messages",
            parameters = buildJsonObject {
                put("p_group_id", groupId)
                put("p_limit", limit.coerceIn(1, 100))
                put("p_before", null as String?)
            },
        ).decodeList<TeacherChatGroupMessageDto>().reversed()
    }

    suspend fun sendMessage(groupId: String, body: String): String {
        requireTeacherId()
        requireUuid(groupId)
        require(body.trim().isNotEmpty()) { "اكتب رسالتك أولاً." }
        require(body.trim().length <= 4000) { "الرسالة أطول من الحد المسموح." }
        return client.postgrest.rpc(
            function = "send_teacher_chat_group_message",
            parameters = buildJsonObject {
                put("p_group_id", groupId)
                put("p_body", body.trim())
                put("p_client_request_id", UUID.randomUUID().toString())
                put("p_message_type", "text")
            },
        ).decodeAs<String>()
    }

    suspend fun markRead(groupId: String) {
        requireTeacherId()
        requireUuid(groupId)
        client.postgrest.rpc(
            function = "mark_teacher_chat_group_read",
            parameters = buildJsonObject { put("p_group_id", groupId) },
        )
    }

    private fun requireUuid(value: String) {
        UUID.fromString(value)
    }
}
