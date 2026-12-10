package com.example.data.local.mapper

import com.example.core.model.LessonSession
import com.example.data.local.entity.LessonSessionEntity

fun LessonSession.toEntity(): LessonSessionEntity = LessonSessionEntity(
    id = id,
    teacherId = teacherId,
    groupId = groupId,
    sessionDate = sessionDate,
    startTime = startTime,
    endTime = endTime,
    sessionType = sessionType,
    status = status,
    sourceSessionId = sourceSessionId,
    notes = notes,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun LessonSessionEntity.toDomain(): LessonSession = LessonSession(
    id = id,
    teacherId = teacherId,
    groupId = groupId,
    sessionDate = sessionDate,
    startTime = startTime,
    endTime = endTime,
    sessionType = sessionType,
    status = status,
    sourceSessionId = sourceSessionId,
    notes = notes,
    createdAt = createdAt,
    updatedAt = updatedAt
)
