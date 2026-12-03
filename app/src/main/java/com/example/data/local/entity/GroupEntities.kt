package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "groups",
    indices = [
        Index(value = ["teacherId", "gradeId"]),
        Index(value = ["teacherId", "active"])
    ]
)
data class GroupEntity(
    @PrimaryKey val id: String,
    val teacherId: String,
    val gradeId: String,
    val name: String,
    val active: Boolean,
    val startTime: String,
    val endTime: String,
    val capacity: Int?,
    val location: String?,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "group_days",
    primaryKeys = ["teacherId", "groupId", "dayOfWeek"],
    indices = [
        Index(value = ["teacherId", "groupId"])
    ]
)
data class GroupDayEntity(
    val teacherId: String,
    val groupId: String,
    val dayOfWeek: String
)
