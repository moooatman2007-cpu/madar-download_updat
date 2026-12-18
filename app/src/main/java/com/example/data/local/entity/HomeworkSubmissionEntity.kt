package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "homework_submission_cache",
    indices = [Index(value = ["teacherId", "studentId", "cachedAt"])]
)
data class HomeworkSubmissionEntity(
    @PrimaryKey val submissionId: String,
    val teacherId: String,
    val studentId: String,
    val payload: String,
    val cachedAt: Long,
    val attachmentBytesBase64: String? = null,
)
