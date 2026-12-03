package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "outbox_operations",
    indices = [
        Index(value = ["teacherId", "status", "createdAt"]),
        Index(value = ["teacherId", "entityType", "entityId"])
    ]
)
data class OutboxEntity(
    @PrimaryKey val id: String,
    val operationType: String,
    val entityType: String,
    val entityId: String,
    val payload: String,
    val createdAt: Long,
    val status: String,
    val retryCount: Int = 0,
    val lastError: String? = null,
    val teacherId: String
)
