package com.example.data

import android.util.Log
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import io.github.jan.supabase.realtime.channel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

/** Participant-RLS-scoped Realtime listener for a single teacher conversation. */
object TeacherChatRealtimeObserver {
    private const val TAG = "MadarTeacherRealtime"
    private const val INITIAL_RETRY_DELAY_MS = 1_000L
    private const val MAX_RETRY_DELAY_MS = 30_000L
    private const val STABLE_CONNECTION_MS = 60_000L

    fun observe(
        client: SupabaseClient,
        threadId: String,
        scope: CoroutineScope,
        onChanged: () -> Unit,
    ): Job {
        require(threadId.isNotBlank())
        return scope.launch {
            var retryAttempt = 0
            while (isActive) {
                val realtime = client.realtime
                val channel = realtime.channel("teacher-chat:$threadId:${UUID.randomUUID()}")
                val connectedAt = System.currentTimeMillis()
                try {
                    val messageChanges = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
                        table = "family_messages"
                    }
                    val reactionChanges = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
                        table = "family_message_reactions"
                    }

                    coroutineScope {
                        // Collect before subscribing so no early Postgres change can be missed.
                        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
                            merge(messageChanges, reactionChanges).collect {
                                if (System.currentTimeMillis() - connectedAt >= STABLE_CONNECTION_MS) {
                                    retryAttempt = 0
                                }
                                onChanged()
                            }
                        }
                        try {
                            realtime.connect()
                            channel.subscribe(blockUntilSubscribed = true)
                            collector.join()
                            throw IllegalStateException("Teacher chat Realtime stream completed unexpectedly.")
                        } finally {
                            collector.cancel()
                        }
                    }

                    throw IllegalStateException("Teacher chat Realtime stream completed unexpectedly.")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    retryAttempt = (retryAttempt + 1).coerceAtMost(8)
                    val retryDelay = (INITIAL_RETRY_DELAY_MS shl (retryAttempt - 1))
                        .coerceAtMost(MAX_RETRY_DELAY_MS)
                    Log.w(TAG, "Realtime for thread $threadId disconnected; retrying in ${retryDelay}ms.", error)
                    delay(retryDelay)
                } finally {
                    runCatching { realtime.removeChannel(channel) }
                }
            }
        }
    }
}
