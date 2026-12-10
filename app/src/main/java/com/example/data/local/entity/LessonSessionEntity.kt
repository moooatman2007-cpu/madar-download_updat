package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "lesson_sessions",
    indices = [
        Index(value = ["teacherId", "sessionDate", "startTime"]),
        Index(value = ["teacherId", "groupId", "sessionDate"]),
        Index(value = ["teacherId", "status"])
    ]
)
data class LessonSessionEntity(
    @PrimaryKey val id: String,
    val teacherId: String,
    val groupId: String,
    val sessionDate: String,
    val startTime: String,
    val endTime: String,
    val sessionType: String,
    val status: String,
    val sourceSessionId: String?,
    val notes: String?,
    val createdAt: String?,
    val updatedAt: String?
)
