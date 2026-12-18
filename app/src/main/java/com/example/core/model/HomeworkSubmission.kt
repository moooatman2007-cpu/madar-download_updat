package com.example.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class HomeworkSubmissionDto(
    val id: String,
    @SerialName("homework_id") val homeworkId: String,
    @SerialName("family_student_id") val familyStudentId: String,
    @SerialName("teacher_student_id") val teacherStudentId: String,
    @SerialName("teacher_id") val teacherId: String,
    @SerialName("organization_id") val organizationId: String? = null,
    @SerialName("submitted_by") val submittedBy: String,
    @SerialName("storage_bucket") val storageBucket: String,
    @SerialName("storage_path") val storagePath: String,
    @SerialName("file_name") val fileName: String,
    @SerialName("mime_type") val mimeType: String,
    @SerialName("byte_size") val byteSize: Int,
    val note: String? = null,
    val status: String = "SUBMITTED",
    val score: Double? = null,
    @SerialName("max_score") val maxScore: Double? = null,
    val feedback: String? = null,
    @SerialName("submitted_at") val submittedAt: String,
    @SerialName("reviewed_at") val reviewedAt: String? = null,
) {
    fun toDomain(): HomeworkSubmission = HomeworkSubmission(
        id = id,
        homeworkId = homeworkId,
        familyStudentId = familyStudentId,
        teacherStudentId = teacherStudentId,
        teacherId = teacherId,
        organizationId = organizationId,
        fileName = fileName,
        storageBucket = storageBucket,
        storagePath = storagePath,
        mimeType = mimeType,
        byteSize = byteSize,
        note = note,
        status = status,
        score = score,
        maxScore = maxScore,
        feedback = feedback,
        submittedAt = submittedAt,
        reviewedAt = reviewedAt,
    )
}

@Serializable
data class HomeworkSubmission(
    val id: String,
    val homeworkId: String,
    val familyStudentId: String,
    val teacherStudentId: String,
    val teacherId: String,
    val organizationId: String?,
    val fileName: String,
    val storageBucket: String,
    val storagePath: String,
    val mimeType: String,
    val byteSize: Int,
    val note: String?,
    val status: String,
    val score: Double?,
    val maxScore: Double?,
    val feedback: String?,
    val submittedAt: String,
    val reviewedAt: String?,
)
