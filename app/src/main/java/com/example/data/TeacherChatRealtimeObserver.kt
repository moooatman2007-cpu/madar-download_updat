package com.example.data

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import java.util.UUID

/** Participant-RLS-scoped Realtime listener for a single teacher conversation. */
object TeacherChatRealtimeObserver {
    fun observe(
        client: SupabaseClient,
        threadId: String,
        scope: CoroutineScope,
        onChanged: () -> Unit,
    ): Job {
        require(threadId.isNotBlank())
        return scope.launch {
            val realtime = client.realtime
            val channel = realtime.createChannel("teacher-chat:$threadId:${UUID.randomUUID()}")
            val messageChanges = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
                table = "family_messages"
                filter = "thread_id=eq.$threadId"
            }
            val reactionChanges = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
                table = "family_message_reactions"
            }
            val messageCollector = launch { messageChanges.catch { }.collect { onChanged() } }
            val reactionCollector = launch { reactionChanges.catch { }.collect { onChanged() } }
            try {
                val joined = runCatching {
                    realtime.connect()
                    channel.join(blockUntilJoined = true)
                }.isSuccess
                if (joined) awaitCancellation()
            } finally {
                messageCollector.cancel()
                reactionCollector.cancel()
                runCatching { realtime.removeChannel(channel) }
            }
        }
    }
}
