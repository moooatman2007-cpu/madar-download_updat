package com.example.data.repository

import android.util.Log
import com.example.core.model.Teacher
import com.example.core.model.parseTeacherSubjects
import com.example.core.model.UpdateTeacherRequest
import com.example.core.model.UpsertTeacherRequest
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.storage.storage
import com.example.data.sync.SafeSupabaseLogger
import com.example.util.isOfflineOrNetworkError
import com.example.util.isAuthOrForbiddenError
import com.example.util.toArabicErrorMessage
import io.ktor.http.ContentType
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface TeacherProfileCache {
    fun get(teacherId: String): Teacher?
    fun save(teacher: Teacher)
    fun clear(teacherId: String)
}

class PersistentTeacherProfileCache(
    context: android.content.Context,
    private val secretKeyProvider: com.example.data.auth.KeystoreEncryptedSettings.SecretKeyProvider? = null
) : TeacherProfileCache {
    private val appContext = context.applicationContext
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Volatile
    private var cachedSettings: com.russhwolf.settings.Settings? = null

    /**
     * Do a real AES-GCM write/read round trip before trusting the encrypted store.
     * Constructing the wrapper or checking hasKey() alone does not prove encryption works.
     */
    private fun getEncryptedSettings(): com.russhwolf.settings.Settings? {
        cachedSettings?.let { return it }
        return synchronized(this) {
            cachedSettings?.let { return@synchronized it }
            try {
                val encrypted = if (secretKeyProvider == null) {
                    com.example.data.auth.KeystoreEncryptedSettings(
                        context = appContext,
                        prefsName = PREFS_NAME,
                        legacyPrefsName = null
                    )
                } else {
                    com.example.data.auth.KeystoreEncryptedSettings(
                        context = appContext,
                        prefsName = PREFS_NAME,
                        legacyPrefsName = null,
                        keyProvider = secretKeyProvider
                    )
                }
                encrypted.putString(PROBE_KEY, PROBE_VALUE)
                check(encrypted.getStringOrNull(PROBE_KEY) == PROBE_VALUE) {
                    "Encrypted teacher profile cache probe failed"
                }
                encrypted.remove(PROBE_KEY)
                cachedSettings = encrypted
                encrypted
            } catch (error: Throwable) {
                Log.w(
                    "TeacherProfileCache",
                    "Encrypted teacher profile cache unavailable: ${error.javaClass.simpleName}"
                )
                null
            }
        }
    }

    /**
     * Migrate the legacy plaintext convenience cache to AES-GCM, then clear it.
     * Room and Supabase remain the durable sources of truth; the release app never
     * falls back to persisting teacher profile details in plaintext preferences.
     */
    private fun removeLegacyPlaintextCache() {
        val legacy = appContext.getSharedPreferences(
            LEGACY_FALLBACK_PREFS_NAME,
            android.content.Context.MODE_PRIVATE
        )
        val entries = legacy.all
        if (entries.isEmpty()) return

        try {
            val encrypted = getEncryptedSettings()
                ?: throw IllegalStateException("Android Keystore is unavailable")
            entries.forEach { (key, value) ->
                if (key.startsWith(KEY_PREFIX) && value is String) {
                    encrypted.putString(key, value)
                    check(encrypted.getStringOrNull(key) == value) {
                        "Legacy teacher profile migration verification failed"
                    }
                }
            }
        } catch (error: Throwable) {
            Log.w(
                "TeacherProfileCache",
                "Legacy plaintext profile cache could not be migrated: ${error.javaClass.simpleName}"
            )
        } finally {
            // This cache is disposable; never retain a plaintext copy when encryption fails.
            if (!legacy.edit().clear().commit()) {
                Log.e("TeacherProfileCache", "Unable to clear legacy plaintext teacher profile cache.")
            }
        }
    }

    init {
        removeLegacyPlaintextCache()
    }

    override fun get(teacherId: String): Teacher? {
        if (teacherId.isBlank()) return null
        val key = "$KEY_PREFIX$teacherId"
        val fromEncryptedStore = try {
            getEncryptedSettings()?.getStringOrNull(key)?.let { raw ->
                json.decodeFromString<Teacher>(raw).takeIf { it.id == teacherId }
            }
        } catch (error: Throwable) {
            Log.w(
                "TeacherProfileCache",
                "Unable to read encrypted teacher profile: ${error.javaClass.simpleName}"
            )
            null
        }
        if (fromEncryptedStore != null) return fromEncryptedStore

        // Debug/test-only fallback is memory-only and is never persisted to disk.
        return if (com.example.BuildConfig.DEBUG) debugMemoryCache[teacherId] else null
    }

    override fun save(teacher: Teacher) {
        if (teacher.id.isBlank()) return
        try {
            val raw = json.encodeToString(teacher)
            val encrypted = getEncryptedSettings()
                ?: throw IllegalStateException("Android Keystore is unavailable")
            val key = "$KEY_PREFIX${teacher.id}"
            encrypted.putString(key, raw)
            if (encrypted.getStringOrNull(key) != raw) {
                throw IllegalStateException("Encrypted teacher profile write could not be verified")
            }
            debugMemoryCache.remove(teacher.id)
        } catch (error: Throwable) {
            Log.w(
                "TeacherProfileCache",
                "Unable to persist encrypted teacher profile: ${error.javaClass.simpleName}"
            )
            if (com.example.BuildConfig.DEBUG) {
                debugMemoryCache[teacher.id] = teacher
            }
            // Release builds deliberately fail closed: no plaintext preferences fallback.
        }
    }

    override fun clear(teacherId: String) {
        if (teacherId.isBlank()) return
        debugMemoryCache.remove(teacherId)
        try {
            getEncryptedSettings()?.remove("$KEY_PREFIX$teacherId")
        } catch (error: Throwable) {
            Log.w(
                "TeacherProfileCache",
                "Unable to clear encrypted teacher profile: ${error.javaClass.simpleName}"
            )
        }
    }

    companion object {
        private const val PREFS_NAME = "madar_teacher_profile_enc"
        private const val LEGACY_FALLBACK_PREFS_NAME = "madar_teacher_profile_fallback"
        private const val KEY_PREFIX = "teacher_profile_"
        private const val PROBE_KEY = "__teacher_profile_encryption_probe__"
        private const val PROBE_VALUE = "madar-profile-cache-encryption-ok"

        private val debugMemoryCache = java.util.concurrent.ConcurrentHashMap<String, Teacher>()
    }
}
class SupabaseTeacherRepository(
    private val client: SupabaseClient = SupabaseClientProvider.client,
    private val teacherIdProvider: () -> String? = {
        SupabaseClientProvider.mockTeacherId
            ?: try { client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }
            ?: AccountSessionManager.getRestorableLocalSession()?.teacherId
    },
    private val sessionActiveChecker: (String) -> Boolean = { teacherId ->
        AccountSessionManager.isSessionActive(teacherId)
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val localCache: TeacherProfileCache? = null
) : TeacherRepository {

    private val _currentTeacher = MutableStateFlow<Teacher?>(null)

    private fun resolveActiveTeacherId(): String? {
        val teacherId = teacherIdProvider()?.takeIf { it.isNotBlank() } ?: return null
        return if (sessionActiveChecker(teacherId)) teacherId else null
    }

    private fun isStillAuthorized(teacherId: String): Boolean =
        sessionActiveChecker(teacherId) && teacherIdProvider() == teacherId

    fun clearCache() {
        _currentTeacher.value = null
    }

    override fun getCurrentTeacher(): Flow<Teacher?> = _currentTeacher.map { teacher ->
        val activeId = resolveActiveTeacherId() ?: return@map null
        if (teacher != null && teacher.id == activeId) {
            teacher
        } else {
            val diskCached = localCache?.get(activeId)
            if (diskCached != null && diskCached.id == activeId) {
                _currentTeacher.value = diskCached
                diskCached
            } else {
                null
            }
        }
    }

    override suspend fun fetchCurrentTeacher(): Teacher? = withContext(ioDispatcher) {
        val mockId = SupabaseClientProvider.mockTeacherId
        if (mockId != null) {
            if (!sessionActiveChecker(mockId)) {
                clearCache()
                return@withContext null
            }
            val cached = _currentTeacher.value
            if (cached != null && cached.id == mockId) return@withContext cached
            val mockTeacher = Teacher(id = mockId, email = "mock@teacher.com", fullName = "المدرس الحالي")
            _currentTeacher.value = mockTeacher
            return@withContext mockTeacher
        }

        val user = try { client.auth.currentUserOrNull() } catch (_: Exception) { null }
        val teacherId = resolveActiveTeacherId() ?: user?.id?.takeIf { it.isNotBlank() }
        if (teacherId == null || !isStillAuthorized(teacherId)) {
            clearCache()
            return@withContext null
        }

        // Hydrate from persisted local cache immediately so offline UI shows teacher name & profile.
        val diskCachedEarly = localCache?.get(teacherId)?.takeIf { it.id == teacherId }
        if (_currentTeacher.value == null && diskCachedEarly != null) {
            _currentTeacher.value = diskCachedEarly
        }

        // Execute PostgREST query directly with offline fallback for robust offline startup.
        val result = try {
            client.postgrest["teachers"]
                .select {
                    filter {
                        eq("id", teacherId)
                    }
                    limit(1)
                }
                .decodeSingleOrNull<Teacher>()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            SafeSupabaseLogger.logError("SupabaseTeacherRepository", "fetchCurrentTeacher", e)
            if (e.isAuthOrForbiddenError()) {
                localCache?.clear(teacherId)
                clearCache()
                throw e
            }
            val cached = _currentTeacher.value
            if (cached != null && cached.id == teacherId) {
                // Respect exact cached status (active, pending, suspended, etc.) without faking active
                return@withContext cached
            }
            if (diskCachedEarly != null) {
                // Respect exact persisted verified status across cold offline restarts
                _currentTeacher.value = diskCachedEarly
                return@withContext diskCachedEarly
            }
            if (e.isOfflineOrNetworkError()) {
                // No cached teacher data. Do NOT assume active! Default to pending (unverified) status.
                val unverifiedTeacher = Teacher(
                    id = teacherId,
                    email = user?.email ?: AccountSessionManager.getRestorableLocalSession()?.email ?: "",
                    fullName = user?.userMetadata?.get("full_name")?.toString()?.replace("\"", "") ?: "المدرس",
                    educationalStage = user?.userMetadata?.get("educational_stage")?.toString()?.replace("\"", ""),
                    accountStatus = "pending"
                )
                _currentTeacher.value = unverifiedTeacher
                return@withContext unverifiedTeacher
            }
            throw e
        }

        if (!isStillAuthorized(teacherId)) {
            clearCache()
            return@withContext null
        }

        val metaStage = user?.userMetadata?.get("educational_stage")?.toString()?.replace("\"", "")
        val finalTeacher = (result ?: Teacher(
            id = teacherId,
            email = user?.email ?: "",
            fullName = user?.userMetadata?.get("full_name")?.toString()?.replace("\"", "") ?: "",
            educationalStage = metaStage,
            accountStatus = "pending"
        )).let { t ->
            if (t.educationalStage == null && !metaStage.isNullOrBlank()) {
                t.copy(educationalStage = metaStage)
            } else t
        }
        if (result != null) {
            localCache?.save(finalTeacher)
        }
        _currentTeacher.value = finalTeacher
        finalTeacher
    }

    override suspend fun updateTeacherProfile(
        fullName: String,
        phoneNumber: String?,
        subject: String?,
        centerName: String?,
        educationalStage: String?,
        avatarUrl: String?
    ): Result<Teacher> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("جلسة تسجيل الدخول غير صحيحة أو انتهت."))

        try {
            val user = client.auth.currentUserOrNull()
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("جلسة تسجيل الدخول غير صحيحة أو انتهت."))
            }

            val updateDto = UpdateTeacherRequest(
                fullName = fullName,
                phoneNumber = phoneNumber?.ifBlank { null },
                subject = subject?.ifBlank { null },
                centerName = centerName?.ifBlank { null },
                educationalStage = educationalStage?.ifBlank { null },
                avatarUrl = avatarUrl
            )

            try {
                client.postgrest["teachers"]
                    .update(updateDto) {
                        filter {
                            eq("id", teacherId)
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("SupabaseTeacherRepo", "Update failed, falling back to upsert: ${e.message}")
                val upsertDto = UpsertTeacherRequest(
                    id = teacherId,
                    email = user?.email ?: _currentTeacher.value?.email ?: "",
                    fullName = fullName,
                    phoneNumber = phoneNumber?.ifBlank { null },
                    subject = subject?.ifBlank { null },
                    centerName = centerName?.ifBlank { null },
                    educationalStage = educationalStage?.ifBlank { null },
                    avatarUrl = avatarUrl
                )
                client.postgrest["teachers"].upsert(upsertDto)
            }

            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء حفظ البيانات."))
            }

            val existing = _currentTeacher.value?.takeIf { it.id == teacherId } ?: localCache?.get(teacherId)
            val updated = Teacher(
                id = teacherId,
                email = user?.email ?: existing?.email ?: "",
                fullName = fullName,
                phoneNumber = phoneNumber?.ifBlank { null },
                subject = subject?.ifBlank { null },
                centerName = centerName?.ifBlank { null },
                educationalStage = educationalStage?.ifBlank { null },
                avatarUrl = avatarUrl,
                themeMode = existing?.themeMode ?: "SYSTEM",
                accountStatus = existing?.accountStatus ?: "pending",
                planId = existing?.planId,
                subscriptionStatus = existing?.subscriptionStatus,
                subscriptionEndDate = existing?.subscriptionEndDate,
                subjects = parseTeacherSubjects(subject)
            )

            localCache?.save(updated)
            _currentTeacher.value = updated
            Result.success(updated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeSupabaseLogger.logError("SupabaseTeacherRepository", "updateTeacherProfile", e)
            Result.failure(Exception(e.toArabicErrorMessage()))
        }
    }

    override suspend fun uploadAvatar(bytes: ByteArray, fileName: String, mimeType: String): Result<String> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("جلسة تسجيل الدخول غير صحيحة أو انتهت."))

        if (bytes.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("ملف الصورة فارغ أو تالف."))
        }
        if (bytes.size > com.example.util.ReceiptFileProcessor.MAX_UPLOAD_BYTES) {
            return@withContext Result.failure(IllegalArgumentException("حجم الصورة يتجاوز الحد المسموح به (5 ميجابايت)."))
        }

        val normalizedMime = mimeType.lowercase().trim()
        val resolvedContentType = when (normalizedMime) {
            "image/jpeg", "image/jpg" -> ContentType.Image.JPEG
            "image/png" -> ContentType.Image.PNG
            "image/webp" -> ContentType.parse("image/webp")
            else -> return@withContext Result.failure(
                IllegalArgumentException("نوع الملف غير مدعوم. يرجى اختيار صورة (JPG, PNG, WEBP).")
            )
        }

        val expectedExt = when (normalizedMime) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val cleanName = fileName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
            .let { base ->
                if (base.isBlank()) {
                    com.example.util.ReceiptFileProcessor.buildSafeStorageFileName(expectedExt)
                } else if (base.contains('.')) {
                    base
                } else {
                    "$base.$expectedExt"
                }
            }

        try {
            val bucket = client.storage.from("teacher-avatars")
            val filePath = "$teacherId/$cleanName"

            withTimeout(45_000L) {
                bucket.upload(filePath, bytes) {
                    upsert = false
                    contentType = resolvedContentType
                }
            }
            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء رفع الصورة."))
            }
            val publicUrl = bucket.publicUrl(filePath)
            Result.success(publicUrl)
        } catch (_: TimeoutCancellationException) {
            Result.failure(Exception("انتهت مهلة رفع الصورة. يرجى التحقق من سرعة الإنترنت والمحاولة مرة أخرى."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseTeacherRepo", "uploadAvatar failed: ${e.message}", e)
            val msg = e.message?.lowercase().orEmpty()
            val userMsg = when {
                msg.contains("401") || msg.contains("unauthorized") || msg.contains("jwt") ->
                    "انتهت الجلسة. يرجى تسجيل الدخول مرة أخرى."
                msg.contains("403") || msg.contains("forbidden") || msg.contains("policy") || msg.contains("rls") ->
                    "لا توجد صلاحية لرفع الصورة الشخصية."
                msg.contains("404") || msg.contains("not found") ->
                    "مجلد تخزين الصور غير موجود."
                msg.contains("413") || msg.contains("too large") || msg.contains("payload") ->
                    "حجم الصورة يتجاوز الحد المسموح به."
                msg.contains("429") || msg.contains("too many") ->
                    "تم إرسال طلبات كثيرة. يرجى الانتظار قليلاً والمحاولة مرة أخرى."
                e.isOfflineOrNetworkError() ->
                    "تعذر الاتصال بالإنترنت. يرجى التحقق من الشبكة والمحاولة مرة أخرى."
                else -> "فشل رفع الصورة: ${e.localizedMessage ?: e.message ?: "خطأ غير معروف"}"
            }
            Result.failure(Exception(userMsg, e))
        }
    }

    override suspend fun deleteAvatar(): Result<Unit> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("غير مسجل الدخول."))

        try {
            val current = _currentTeacher.value
            val avatarUrl = current?.avatarUrl
            if (!avatarUrl.isNullOrBlank()) {
                val bucket = client.storage.from("teacher-avatars")
                val fileName = avatarUrl.substringAfterLast("/")
                if (fileName.isNotBlank()) {
                    try {
                        bucket.delete("$teacherId/$fileName")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("SupabaseTeacherRepo", "Failed to remove avatar file from storage: ${e.message}")
                    }
                }
            }

            if (!isStillAuthorized(teacherId)) {
                clearCache()
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء حذف الصورة."))
            }

            updateTeacherProfile(
                fullName = current?.fullName ?: "",
                phoneNumber = current?.phoneNumber,
                subject = current?.subject,
                centerName = current?.centerName,
                educationalStage = current?.educationalStage,
                avatarUrl = null
            ).map { Unit }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseTeacherRepo", "deleteAvatar failed: ${e.message}", e)
            val rawMsg = e.localizedMessage ?: e.message ?: e.toString()
            Result.failure(Exception("فشل حذف الصورة: $rawMsg"))
        }
    }
}
