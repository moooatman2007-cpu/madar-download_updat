package com.example.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Teacher(
    @SerialName("id") val id: String = "",
    @SerialName("email") val email: String = "",
    @SerialName("full_name") val fullName: String = "",
    @SerialName("phone_number") val phoneNumber: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("subject") val subject: String? = null,
    @SerialName("center_name") val centerName: String? = null,
    @SerialName("educational_stage") val educationalStage: String? = null,
    @SerialName("theme_mode") val themeMode: String = "SYSTEM",
    @SerialName("account_status") val accountStatus: String = "pending",
    @SerialName("plan_id") val planId: String? = null,
    @SerialName("subscription_status") val subscriptionStatus: String? = null,
    @SerialName("subscription_end_date") val subscriptionEndDate: String? = null,
    // Structured list backed by public.teachers.subjects; subject remains the legacy display field.
    @SerialName("subjects") val subjects: List<String> = emptyList()
)

@Serializable
data class UpdateTeacherRequest(
    @SerialName("full_name") val fullName: String,
    @SerialName("phone_number") val phoneNumber: String? = null,
    @SerialName("subject") val subject: String? = null,
    @SerialName("center_name") val centerName: String? = null,
    @SerialName("educational_stage") val educationalStage: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("subjects") val subjects: List<String>? = null
)

@Serializable
data class UpsertTeacherRequest(
    @SerialName("id") val id: String,
    @SerialName("email") val email: String,
    @SerialName("full_name") val fullName: String,
    @SerialName("phone_number") val phoneNumber: String? = null,
    @SerialName("subject") val subject: String? = null,
    @SerialName("center_name") val centerName: String? = null,
    @SerialName("educational_stage") val educationalStage: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("subjects") val subjects: List<String>? = null
)

@Serializable
data class TeacherStats(
    val totalStudents: Int = 0,
    val gradeCounts: Map<String, Int> = emptyMap(),
    val whatsappEnabledCount: Int = 0,
    val hasAlternativePhoneCount: Int = 0
)


/**
 * Reads the backward-compatible subject summary into a stable list.
 * Arabic comma is the canonical separator; ASCII comma is accepted for legacy records.
 */
fun parseTeacherSubjects(subject: String?): List<String> =
    subject.orEmpty()
        .split(Regex("\\s*[،,]\\s*"))
        .map(String::trim)
        .filter(String::isNotEmpty)
        .distinct()
