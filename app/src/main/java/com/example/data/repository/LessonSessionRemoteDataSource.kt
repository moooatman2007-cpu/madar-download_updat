package com.example.data.repository

import com.example.core.model.LessonSession
import com.example.data.SupabaseClientProvider
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.CancellationException

interface LessonSessionRemoteDataSource {
    suspend fun fetchSessions(teacherId: String, fromDate: String, toDate: String): List<LessonSession>
    suspend fun upsertSession(session: LessonSession): LessonSession
    suspend fun deleteSession(teacherId: String, sessionId: String)
}

class SupabaseLessonSessionRemoteDataSource(
    private val clientProvider: () -> SupabaseClient = { SupabaseClientProvider.client }
) : LessonSessionRemoteDataSource {
    private val client: SupabaseClient
        get() = clientProvider()

    override suspend fun fetchSessions(
        teacherId: String,
        fromDate: String,
        toDate: String
    ): List<LessonSession> {
        return client.postgrest["lesson_sessions"].select {
            filter {
                eq("teacher_id", teacherId)
                gte("session_date", fromDate)
                lte("session_date", toDate)
            }
        }.decodeList<LessonSession>()
    }

    override suspend fun upsertSession(session: LessonSession): LessonSession {
        return client.postgrest["lesson_sessions"].upsert(session) {
            onConflict = "id"
            select()
        }.decodeSingle<LessonSession>()
    }

    override suspend fun deleteSession(teacherId: String, sessionId: String) {
        client.postgrest["lesson_sessions"].delete {
            filter {
                eq("teacher_id", teacherId)
                eq("id", sessionId)
            }
        }
    }
}
