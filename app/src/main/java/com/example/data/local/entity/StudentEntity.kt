package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "students",
    indices = [
        Index(value = ["teacherId", "deletedAt"]),
        Index(value = ["teacherId", "gradeId"]),
        Index(value = ["teacherId", "groupId"]),
        Index(value = ["teacherId", "studentCode"])
    ]
)
data class StudentEntity(
    @PrimaryKey val studentId: String,
    val studentCode: String,
    val fullName: String,
    val gradeId: String,
    val parentPhone: String,
    val hasWhatsApp: Boolean,
    val alternativePhone: String?,
    val teacherId: String,
    val groupId: String?,
    val deletedAt: String?,
    val createdAtRaw: String?,
    val updatedAtRaw: String?,
    val createdAt: Long
)
