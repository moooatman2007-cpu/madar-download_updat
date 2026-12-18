package com.example.data.repository

import com.example.core.model.Teacher
import com.example.core.model.UpdateTeacherRequest
import com.example.core.model.UpsertTeacherRequest
import com.example.data.SupabaseClientProvider
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest

interface TeacherProfileOutboxRemoteDataSource {
    suspend fun upsertProfile(teacher: Teacher)
}

class SupabaseTeacherProfileOutboxRemoteDataSource(
    private val client: SupabaseClient = SupabaseClientProvider.client,
) : TeacherProfileOutboxRemoteDataSource {
    override suspend fun upsertProfile(teacher: Teacher) {
        require(teacher.id.isNotBlank()) { "Missing teacher id in profile outbox payload." }
        val update = UpdateTeacherRequest(
            fullName = teacher.fullName,
            phoneNumber = teacher.phoneNumber,
            subject = teacher.subject,
            centerName = teacher.centerName,
            educationalStage = teacher.educationalStage,
            avatarUrl = teacher.avatarUrl,
            subjects = teacher.subjects,
        )
        try {
            client.postgrest["teachers"].update(update) {
                filter { eq("id", teacher.id) }
            }
        } catch (updateFailure: Exception) {
            val insert = UpsertTeacherRequest(
                id = teacher.id,
                email = teacher.email,
                fullName = teacher.fullName,
                phoneNumber = teacher.phoneNumber,
                subject = teacher.subject,
                centerName = teacher.centerName,
                educationalStage = teacher.educationalStage,
                avatarUrl = teacher.avatarUrl,
                subjects = teacher.subjects,
            )
            client.postgrest["teachers"].upsert(insert)
        }
    }
}
