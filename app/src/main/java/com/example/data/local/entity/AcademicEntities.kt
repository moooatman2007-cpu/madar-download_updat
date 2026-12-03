package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "grades",
    indices = [Index(value = ["teacherId", "displayOrder"])]
)
data class GradeEntity(
    @PrimaryKey val id: String,
    val teacherId: String,
    val name: String,
    val displayOrder: Int,
    val studentCount: Int
) {
    val gradeId: String get() = id
    val gradeName: String get() = name
}

@Entity(
    tableName = "exams",
    indices = [
        Index(value = ["teacherId", "studentId", "date"]),
        Index(value = ["teacherId", "date"])
    ]
)
data class ExamEntity(
    @PrimaryKey val examId: String,
    val studentId: String,
    val teacherId: String,
    val date: String,
    val examName: String,
    val subject: String?,
    val score: Double,
    val maxScore: Double,
    val note: String?,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "recitations",
    indices = [
        Index(value = ["teacherId", "studentId", "date"]),
        Index(value = ["teacherId", "date"])
    ]
)
data class RecitationEntity(
    @PrimaryKey val recitationId: String,
    val studentId: String,
    val teacherId: String,
    val date: String,
    val title: String,
    val content: String,
    val score: Double,
    val maxScore: Double,
    val note: String?,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "homework",
    indices = [
        Index(value = ["teacherId", "studentId", "date"]),
        Index(value = ["teacherId", "date"])
    ]
)
data class HomeworkEntity(
    @PrimaryKey val homeworkId: String,
    val studentId: String,
    val teacherId: String,
    val date: String,
    val title: String,
    val status: String,
    val note: String?,
    val createdAt: Long,
    val updatedAt: Long
)
