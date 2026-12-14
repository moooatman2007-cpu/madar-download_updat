package com.example.data.chat

import android.content.Context
import android.util.Base64
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.core.model.TeacherMessageAttachment
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.storage.storage
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.TimeUnit

object TeacherChatSyncScheduler {
    private const val WORK_NAME = "madar_teacher_chat_outbox"

    @Volatile private var appContext: Context? = null

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    fun schedule() {
        val context = appContext ?: return
        val request = OneTimeWorkRequestBuilder<TeacherChatSyncWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK_NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request,
        )
    }

    fun cancel() {
        appContext?.let { WorkManager.getInstance(it).cancelUniqueWork(WORK_NAME) }
    }
}

class TeacherChatSyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        SupabaseClientProvider.init(applicationContext)
        TeacherChatLocalStore.initialize(applicationContext)
        if (SupabaseClientProvider.baseUrl.contains("placeholder", ignoreCase = true)) return Result.success()

        return try {
            val client = SupabaseClientProvider.client
            client.auth.awaitInitialization()
            val teacherId = AccountSessionManager.getActiveTeacherId() ?: return Result.success()
            if (!AccountSessionManager.isSessionActive(teacherId)) return Result.success()

            val pending = TeacherChatLocalStore.getPending(teacherId)
            for (item in pending) {
                if (!AccountSessionManager.isSessionActive(teacherId)) return Result.success()
                try {
                    val attachmentBytes = item.attachmentBytesBase64?.let { encoded ->
                        val maxEncodedBytes = ((TeacherMessageAttachment.MAX_BYTES + 2) / 3) * 4
                        require(encoded.length in 4..maxEncodedBytes) { "Invalid queued attachment payload." }
                        Base64.decode(encoded, Base64.DEFAULT).also { bytes ->
                            require(bytes.size in 1..TeacherMessageAttachment.MAX_BYTES) {
                                "Queued attachment exceeds the configured 25 MiB limit."
                            }
                        }
                    }
                    if (attachmentBytes != null &&
                        (item.attachmentName.isNullOrBlank() || item.attachmentMimeType.isNullOrBlank())
                    ) {
                        error("Queued chat attachment metadata is incomplete.")
                    }

                    val attachmentPath = if (attachmentBytes != null) {
                        val safeName = item.attachmentName.orEmpty()
                            .replace(Regex("[^A-Za-z0-9._-]"), "_")
                            .ifBlank { "attachment" }
                        val path = "${item.threadId}/${teacherId}/${item.clientRequestId}_${safeName}"
                        try {
                            client.storage.from("family-message-attachments").upload(path, attachmentBytes)
                        } catch (error: Throwable) {
                            if (!isDuplicateObject(error)) throw error
                        }
                        path
                    } else null

                    val messageId = client.postgrest.rpc(
                        function = "send_teacher_reply_idempotent",
                        parameters = buildJsonObject {
                            put("p_thread_id", item.threadId)
                            put("p_body", item.body)
                            put("p_client_request_id", item.clientRequestId)
                            if (attachmentPath != null) put("p_attachment_path", attachmentPath)
                        },
                    ).decodeAs<String>()

                    if (attachmentPath != null) {
                        client.postgrest.rpc(
                            function = "register_family_message_attachment",
                            parameters = buildJsonObject {
                                put("p_message_id", messageId)
                                put("p_storage_path", attachmentPath)
                                put("p_file_name", item.attachmentName.orEmpty().take(255))
                                put("p_mime_type", item.attachmentMimeType.orEmpty())
                                put("p_byte_size", attachmentBytes!!.size)
                            },
                        )
                    }

                    TeacherChatLocalStore.markSent(
                        teacherId = teacherId,
                        clientRequestId = item.clientRequestId,
                        serverMessageId = messageId,
                        attachmentPath = attachmentPath,
                    )
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    if (isConnectivityFailure(error)) {
                        TeacherChatLocalStore.resetToPending(teacherId, item.clientRequestId)
                        return Result.retry()
                    }
                    TeacherChatLocalStore.markFailed(teacherId, item.clientRequestId)
                }
            }
            Result.success()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            if (isConnectivityFailure(error)) Result.retry() else Result.failure()
        }
    }

    private fun isDuplicateObject(error: Throwable): Boolean {
        return generateSequence(error) { it.cause }.any { cause ->
            val text = cause.message.orEmpty().lowercase()
            text.contains("already exists") ||
                text.contains("resource already exists") ||
                text.contains("object already exists")
        }
    }

    private fun isConnectivityFailure(error: Throwable): Boolean {
        return generateSequence(error) { it.cause }.take(8).any { cause ->
            cause is java.io.IOException ||
                cause is java.net.SocketTimeoutException ||
                cause is java.net.UnknownHostException ||
                cause is java.net.ConnectException ||
                cause.message.orEmpty().lowercase().let { message ->
                    message.contains("timeout") ||
                        message.contains("failed to connect") ||
                        message.contains("network is unreachable") ||
                        message.contains("unable to resolve host")
                }
        }
    }
}
