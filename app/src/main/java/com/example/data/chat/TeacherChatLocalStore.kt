package com.example.data.chat

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.core.model.TeacherChatMessage
import com.example.core.model.TeacherChatTimeFormatter
import com.example.core.model.TeacherMessageThread
import com.example.core.model.TeacherMessageAttachment
import com.example.core.model.TeacherMessageDeliveryStatus
import com.example.core.model.TeacherMessageReaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.ByteBuffer
import java.io.File
import java.security.MessageDigest
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
internal data class TeacherChatLocalReaction(
    val emoji: String,
    val count: Int,
    val reactedByMe: Boolean,
)

@Serializable
internal data class TeacherChatLocalPayload(
    val messageId: String,
    val threadId: String,
    val senderRole: String,
    val body: String,
    val createdAt: String,
    val createdAtEpochMillis: Long,
    val attachmentPath: String? = null,
    val attachmentName: String? = null,
    val attachmentMimeType: String? = null,
    val attachmentBytesBase64: String? = null,
    val isRead: Boolean = false,
    val reactions: List<TeacherChatLocalReaction> = emptyList(),
    val clientRequestId: String? = null,
    val state: String = "SENT",
)

@Serializable
internal data class TeacherChatLocalThreadPayload(
    val threadId: String,
    val familyStudentId: String,
    val teacherStudentId: String,
    val studentName: String,
    val subjectName: String,
    val status: String,
    val lastMessagePreview: String,
    val lastMessageAt: String,
    val lastMessageAtEpochMillis: Long?,
    val recipientType: String = "PARENT",
    val parentParticipantId: String? = null,
    val studentParticipantId: String? = null,
    val allowStudentParticipation: Boolean = false,
)

@Serializable
internal data class TeacherChatPendingMutation(
    val clientRequestId: String,
    val threadId: String,
    val body: String,
    val createdAtEpochMillis: Long,
    val attachmentName: String? = null,
    val attachmentMimeType: String? = null,
    val attachmentBytesBase64: String? = null,
)

/**
 * Encrypted, account-scoped local chat cache and durable send outbox.
 *
 * The standalone SQLite file avoids modifying the academic Room schema. Both message history
 * and queued attachment bytes are encrypted with AES-GCM using a non-exportable Android Keystore key.
 */
object TeacherChatLocalStore {
    private const val DATABASE_NAME = "madar_teacher_chat_v1.db"
    private const val KEY_ALIAS = "madar_teacher_chat_aes_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128
    private const val TABLE = "teacher_chat_messages"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Volatile private var helper: ChatDatabase? = null
    @Volatile private var appContext: Context? = null
    private const val MAX_CACHED_ATTACHMENT_BYTES = 25 * 1024 * 1024

    fun initialize(context: Context) {
        appContext = context.applicationContext
        if (helper != null) return
        synchronized(this) {
            if (helper == null) helper = ChatDatabase(context.applicationContext)
        }
    }

    suspend fun cacheThreads(teacherId: String, threads: List<TeacherMessageThread>) =
        withContext(Dispatchers.IO) {
            require(teacherId.isNotBlank())
            val db = requireDatabase().writableDatabase
            db.beginTransaction()
            try {
                threads.forEach { thread ->
                    val payload = TeacherChatLocalThreadPayload(
                        threadId = thread.id,
                        familyStudentId = thread.familyStudentId,
                        teacherStudentId = thread.teacherStudentId,
                        studentName = thread.studentName,
                        subjectName = thread.subjectName,
                        status = thread.status,
                        lastMessagePreview = thread.lastMessagePreview,
                        lastMessageAt = thread.lastMessageAt,
                        lastMessageAtEpochMillis = thread.lastMessageAtEpochMillis,
                        recipientType = thread.recipientType,
                        parentParticipantId = thread.parentParticipantId,
                        studentParticipantId = thread.studentParticipantId,
                        allowStudentParticipation = thread.allowStudentParticipation,
                    )
                    val values = ContentValues().apply {
                        put("teacher_id", teacherId)
                        put("thread_id", thread.id)
                        put("updated_at_ms", System.currentTimeMillis())
                        put("encrypted_payload", encryptPayload(json.encodeToString(payload).toByteArray(Charsets.UTF_8)))
                    }
                    db.insertWithOnConflict("teacher_chat_threads", null, values, SQLiteDatabase.CONFLICT_REPLACE)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }

    suspend fun getCachedThreads(teacherId: String): List<TeacherMessageThread> =
        withContext(Dispatchers.IO) {
            if (teacherId.isBlank()) return@withContext emptyList()
            val cursor = requireDatabase().readableDatabase.query(
                "teacher_chat_threads",
                arrayOf("encrypted_payload"),
                "teacher_id = ?",
                arrayOf(teacherId),
                null,
                null,
                "updated_at_ms DESC",
            )
            cursor.use {
                buildList {
                    while (it.moveToNext()) {
                        val payload = runCatching {
                            val clear = decryptPayloadBytes(it.getBlob(0))
                            json.decodeFromString<TeacherChatLocalThreadPayload>(clear.decodeToString())
                        }.getOrNull() ?: continue
                        add(
                            TeacherMessageThread(
                                id = payload.threadId,
                                familyStudentId = payload.familyStudentId,
                                teacherStudentId = payload.teacherStudentId,
                                studentName = payload.studentName,
                                subjectName = payload.subjectName,
                                status = payload.status,
                                lastMessagePreview = payload.lastMessagePreview,
                                lastMessageAt = payload.lastMessageAt,
                                lastMessageAtEpochMillis = payload.lastMessageAtEpochMillis,
                                recipientType = payload.recipientType,
                                parentParticipantId = payload.parentParticipantId,
                                studentParticipantId = payload.studentParticipantId,
                                allowStudentParticipation = payload.allowStudentParticipation,
                            ),
                        )
                    }
                }
            }
        }

    suspend fun cacheRemoteMessages(
        teacherId: String,
        threadId: String,
        messages: List<TeacherChatMessage>,
    ) = withContext(Dispatchers.IO) {
        require(teacherId.isNotBlank() && threadId.isNotBlank())
        val db = requireDatabase().writableDatabase
        db.beginTransaction()
        try {
            messages.forEach { message ->
                val payload = TeacherChatLocalPayload(
                    messageId = message.id,
                    threadId = threadId,
                    senderRole = message.senderRole,
                    body = message.body,
                    createdAt = message.createdAt,
                    createdAtEpochMillis = message.createdAtEpochMillis ?: System.currentTimeMillis(),
                    attachmentPath = message.attachmentPath,
                    attachmentName = message.attachmentName,
                    attachmentMimeType = message.attachmentMimeType,
                    attachmentBytesBase64 = findByMessageId(db, teacherId, threadId, message.id)
                        ?.takeIf { it.attachmentPath == message.attachmentPath }
                        ?.attachmentBytesBase64,
                    isRead = message.isRead,
                    reactions = message.reactions.map { reaction ->
                        TeacherChatLocalReaction(
                            emoji = reaction.emoji,
                            count = reaction.count,
                            reactedByMe = reaction.reactedByMe,
                        )
                    },
                    clientRequestId = message.clientRequestId,
                    state = "SENT",
                )
                upsertPayload(db, teacherId, payload)
                if (!message.clientRequestId.isNullOrBlank()) {
                    db.delete(
                        TABLE,
                        "teacher_id = ? AND thread_id = ? AND client_request_id = ? AND message_id <> ?",
                        arrayOf(teacherId, threadId, message.clientRequestId, message.id),
                    )
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    suspend fun hasCachedMessages(teacherId: String, threadId: String): Boolean =
        withContext(Dispatchers.IO) {
            if (teacherId.isBlank() || threadId.isBlank()) return@withContext false
            val cursor = requireDatabase().readableDatabase.query(
                TABLE,
                arrayOf("message_id"),
                "teacher_id = ? AND thread_id = ?",
                arrayOf(teacherId, threadId),
                null,
                null,
                "created_at_ms DESC",
                "1",
            )
            cursor.use { it.moveToFirst() }
        }

    /** Stores received attachment bytes inside the AES-GCM encrypted chat payload. */
    suspend fun cacheAttachmentBytes(teacherId: String, storagePath: String, bytes: ByteArray): Boolean =
        withContext(Dispatchers.IO) {
            require(teacherId.isNotBlank() && storagePath.isNotBlank() && !storagePath.contains(".."))
            if (bytes.isEmpty() || bytes.size > MAX_CACHED_ATTACHMENT_BYTES) return@withContext false
            val db = requireDatabase().writableDatabase
            val cursor = db.query(
                TABLE,
                arrayOf("thread_id", "encrypted_payload"),
                "teacher_id = ?",
                arrayOf(teacherId),
                null,
                null,
                "created_at_ms DESC",
            )
            val match = cursor.use {
                var found: Pair<String, TeacherChatLocalPayload>? = null
                while (it.moveToNext()) {
                    val threadId = it.getString(0)
                    val payload = runCatching { decryptPayload(it.getBlob(1)) }.getOrNull() ?: continue
                    if (payload.attachmentPath == storagePath) {
                        found = threadId to payload
                        break
                    }
                }
                found
            } ?: return@withContext false
            upsertPayload(
                db,
                teacherId,
                match.second.copy(attachmentBytesBase64 = Base64.encodeToString(bytes, Base64.NO_WRAP)),
            )
            true
        }

    /** Decrypts a cached attachment into the app's private cache directory for Android media viewers. */
    suspend fun getCachedAttachmentFileUri(teacherId: String, storagePath: String): String? =
        withContext(Dispatchers.IO) {
            if (teacherId.isBlank() || storagePath.isBlank() || storagePath.contains("..")) return@withContext null
            val bytes = getCachedAttachmentBytesInternal(teacherId, storagePath) ?: return@withContext null
            val context = appContext ?: return@withContext null
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(storagePath.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
                .take(32)
            val extension = storagePath.substringAfterLast('.', "").lowercase()
                .takeIf { it.matches(Regex("[a-z0-9]{1,8}")) } ?: "bin"
            val directory = File(context.cacheDir, "teacher_chat_attachments").apply { mkdirs() }
            val file = File(directory, "$digest.$extension")
            if (!file.exists() || file.length() != bytes.size.toLong()) file.writeBytes(bytes)
            android.net.Uri.fromFile(file).toString()
        }

    private fun getCachedAttachmentBytesInternal(teacherId: String, storagePath: String): ByteArray? {
        val cursor = requireDatabase().readableDatabase.query(
            TABLE,
            arrayOf("encrypted_payload"),
            "teacher_id = ?",
            arrayOf(teacherId),
            null,
            null,
            "created_at_ms DESC",
        )
        return cursor.use {
            while (it.moveToNext()) {
                val payload = runCatching { decryptPayload(it.getBlob(0)) }.getOrNull() ?: continue
                if (payload.attachmentPath != storagePath) continue
                val encoded = payload.attachmentBytesBase64 ?: return@use null
                return@use runCatching { Base64.decode(encoded, Base64.NO_WRAP) }.getOrNull()
            }
            null
        }
    }

    private fun findByMessageId(
        db: SQLiteDatabase,
        teacherId: String,
        threadId: String,
        messageId: String,
    ): TeacherChatLocalPayload? {
        val cursor = db.query(
            TABLE,
            arrayOf("encrypted_payload"),
            "teacher_id = ? AND thread_id = ? AND message_id = ?",
            arrayOf(teacherId, threadId, messageId),
            null,
            null,
            null,
            "1",
        )
        return cursor.use {
            if (it.moveToFirst()) runCatching { decryptPayload(it.getBlob(0)) }.getOrNull() else null
        }
    }

    suspend fun enqueue(
        teacherId: String,
        threadId: String,
        clientRequestId: String,
        body: String,
        attachment: TeacherMessageAttachment?,
        createdAtEpochMillis: Long,
    ) = withContext(Dispatchers.IO) {
        require(teacherId.isNotBlank() && threadId.isNotBlank() && clientRequestId.isNotBlank())
        val payload = TeacherChatLocalPayload(
            messageId = "local-$clientRequestId",
            threadId = threadId,
            senderRole = "TEACHER",
            body = body,
            createdAt = TeacherChatTimeFormatter.formatMessageTime(createdAtEpochMillis),
            createdAtEpochMillis = createdAtEpochMillis,
            attachmentName = attachment?.fileName,
            attachmentMimeType = attachment?.mimeType,
            attachmentBytesBase64 = attachment?.let {
                Base64.encodeToString(it.bytes, Base64.NO_WRAP)
            },
            clientRequestId = clientRequestId,
            state = "PENDING",
        )
        upsertPayload(requireDatabase().writableDatabase, teacherId, payload)
    }

    suspend fun getThreadMessages(teacherId: String, threadId: String): List<TeacherChatMessage> =
        withContext(Dispatchers.IO) {
            require(teacherId.isNotBlank() && threadId.isNotBlank())
            val db = requireDatabase().readableDatabase
            val cursor = db.query(
                TABLE,
                arrayOf("encrypted_payload"),
                "teacher_id = ? AND thread_id = ?",
                arrayOf(teacherId, threadId),
                null,
                null,
                "created_at_ms ASC, message_id ASC",
            )
            cursor.use {
                buildList {
                    while (it.moveToNext()) {
                        val encrypted = it.getBlob(0) ?: continue
                        val payload = runCatching { decryptPayload(encrypted) }.getOrNull() ?: continue
                        add(payload.toDomain())
                    }
                }
            }
        }

    internal suspend fun getPending(teacherId: String): List<TeacherChatPendingMutation> =
        withContext(Dispatchers.IO) {
            require(teacherId.isNotBlank())
            val db = requireDatabase().readableDatabase
            val cursor = db.query(
                TABLE,
                arrayOf("encrypted_payload"),
                "teacher_id = ? AND state = 'PENDING'",
                arrayOf(teacherId),
                null,
                null,
                "created_at_ms ASC",
            )
            cursor.use {
                buildList {
                    while (it.moveToNext()) {
                        val payload = runCatching { decryptPayload(it.getBlob(0)) }.getOrNull() ?: continue
                        if (payload.state == "PENDING" && !payload.clientRequestId.isNullOrBlank()) {
                            add(
                                TeacherChatPendingMutation(
                                    clientRequestId = payload.clientRequestId,
                                    threadId = payload.threadId,
                                    body = payload.body,
                                    createdAtEpochMillis = payload.createdAtEpochMillis,
                                    attachmentName = payload.attachmentName,
                                    attachmentMimeType = payload.attachmentMimeType,
                                    attachmentBytesBase64 = payload.attachmentBytesBase64,
                                ),
                            )
                        }
                    }
                }
            }
        }

    suspend fun markSent(
        teacherId: String,
        clientRequestId: String,
        serverMessageId: String,
        attachmentPath: String?,
    ) = withContext(Dispatchers.IO) {
        val db = requireDatabase().writableDatabase
        val payload = findByRequestId(db, teacherId, clientRequestId) ?: return@withContext
        val sent = payload.copy(
            messageId = serverMessageId,
            attachmentPath = attachmentPath,
            attachmentBytesBase64 = null,
            state = "SENT",
        )
        upsertPayload(db, teacherId, sent)
        db.delete(
            TABLE,
            "teacher_id = ? AND client_request_id = ? AND message_id <> ?",
            arrayOf(teacherId, clientRequestId, serverMessageId),
        )
    }

    suspend fun markFailed(teacherId: String, clientRequestId: String) = withContext(Dispatchers.IO) {
        val db = requireDatabase().writableDatabase
        val payload = findByRequestId(db, teacherId, clientRequestId) ?: return@withContext
        upsertPayload(db, teacherId, payload.copy(state = "FAILED"))
    }

    suspend fun resetToPending(teacherId: String, clientRequestId: String) = withContext(Dispatchers.IO) {
        val db = requireDatabase().writableDatabase
        val payload = findByRequestId(db, teacherId, clientRequestId) ?: return@withContext
        upsertPayload(db, teacherId, payload.copy(state = "PENDING"))
    }

    suspend fun deleteByRequestId(teacherId: String, clientRequestId: String) = withContext(Dispatchers.IO) {
        val dbHelper = helper ?: return@withContext
        if (teacherId.isBlank() || clientRequestId.isBlank()) return@withContext
        dbHelper.writableDatabase.delete(
            TABLE,
            "teacher_id = ? AND client_request_id = ?",
            arrayOf(teacherId, clientRequestId),
        )
    }

    private fun findByRequestId(
        db: SQLiteDatabase,
        teacherId: String,
        requestId: String,
    ): TeacherChatLocalPayload? {
        val cursor = db.query(
            TABLE,
            arrayOf("encrypted_payload"),
            "teacher_id = ? AND client_request_id = ?",
            arrayOf(teacherId, requestId),
            null,
            null,
            null,
            "1",
        )
        return cursor.use {
            if (it.moveToFirst()) runCatching { decryptPayload(it.getBlob(0)) }.getOrNull() else null
        }
    }

    private fun upsertPayload(db: SQLiteDatabase, teacherId: String, payload: TeacherChatLocalPayload) {
        val encrypted = encryptPayload(json.encodeToString(payload).toByteArray(Charsets.UTF_8))
        val values = ContentValues().apply {
            put("teacher_id", teacherId)
            put("thread_id", payload.threadId)
            put("message_id", payload.messageId)
            put("client_request_id", payload.clientRequestId)
            put("created_at_ms", payload.createdAtEpochMillis)
            put("state", payload.state)
            put("encrypted_payload", encrypted)
        }
        db.insertWithOnConflict(TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun TeacherChatLocalPayload.toDomain(): TeacherChatMessage {
        val normalizedState = state.uppercase()
        val resolvedStatus = when (normalizedState) {
            "PENDING" -> TeacherMessageDeliveryStatus.PENDING
            "FAILED" -> TeacherMessageDeliveryStatus.FAILED
            "DELIVERED" -> TeacherMessageDeliveryStatus.DELIVERED
            else -> if (isRead) TeacherMessageDeliveryStatus.READ else TeacherMessageDeliveryStatus.SENT
        }
        return TeacherChatMessage(
            id = messageId,
            senderRole = senderRole,
            body = body,
            createdAt = TeacherChatTimeFormatter.formatMessageDisplayTime(createdAt, createdAtEpochMillis),
            attachmentPath = attachmentPath,
            attachmentName = attachmentName,
            isRead = isRead,
            attachmentMimeType = attachmentMimeType,
            reactions = reactions.map { reaction ->
                TeacherMessageReaction(
                    emoji = reaction.emoji,
                    count = reaction.count,
                    reactedByMe = reaction.reactedByMe,
                )
            },
            createdAtEpochMillis = createdAtEpochMillis,
            clientRequestId = clientRequestId,
            isPending = normalizedState == "PENDING",
            isDelivered = isRead || normalizedState == "DELIVERED",
            isFailed = normalizedState == "FAILED",
            deliveryState = resolvedStatus,
        )
    }

    private fun encryptPayload(plainText: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(plainText)
        val iv = cipher.iv
        return ByteBuffer.allocate(1 + iv.size + encrypted.size)
            .put(iv.size.toByte())
            .put(iv)
            .put(encrypted)
            .array()
    }

    private fun decryptPayload(payload: ByteArray): TeacherChatLocalPayload =
        json.decodeFromString(decryptPayloadBytes(payload).decodeToString())

    private fun decryptPayloadBytes(payload: ByteArray): ByteArray {
        require(payload.size > 1)
        val ivSize = payload[0].toInt() and 0xFF
        require(ivSize in 12..16 && payload.size > 1 + ivSize)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getOrCreateKey(),
            GCMParameterSpec(TAG_BITS, payload.copyOfRange(1, 1 + ivSize)),
        )
        return cipher.doFinal(payload.copyOfRange(1 + ivSize, payload.size))
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private fun requireDatabase(): ChatDatabase =
        requireNotNull(helper) { "TeacherChatLocalStore is not initialized." }

    private class ChatDatabase(context: Context) :
        SQLiteOpenHelper(context, DATABASE_NAME, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE $TABLE (
                    teacher_id TEXT NOT NULL,
                    thread_id TEXT NOT NULL,
                    message_id TEXT NOT NULL,
                    client_request_id TEXT,
                    created_at_ms INTEGER NOT NULL,
                    state TEXT NOT NULL,
                    encrypted_payload BLOB NOT NULL,
                    PRIMARY KEY (teacher_id, thread_id, message_id)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX index_teacher_chat_thread ON $TABLE(teacher_id, thread_id, created_at_ms)")
            db.execSQL("CREATE INDEX index_teacher_chat_pending ON $TABLE(teacher_id, state, created_at_ms)")
            db.execSQL("CREATE INDEX index_teacher_chat_request ON $TABLE(teacher_id, client_request_id)")
            db.execSQL(
                """
                CREATE TABLE teacher_chat_threads (
                    teacher_id TEXT NOT NULL,
                    thread_id TEXT NOT NULL,
                    updated_at_ms INTEGER NOT NULL,
                    encrypted_payload BLOB NOT NULL,
                    PRIMARY KEY (teacher_id, thread_id)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX index_teacher_chat_threads_updated ON teacher_chat_threads(teacher_id, updated_at_ms)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
}
