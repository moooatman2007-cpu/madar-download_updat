package com.example.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.Teacher
import com.example.data.auth.KeystoreEncryptedSettings
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PersistentTeacherProfileCacheSecurityTest {

    private val json = Json { encodeDefaults = true }

    private fun testKeyProvider() = KeystoreEncryptedSettings.SecretKeyProvider {
        SecretKeySpec(ByteArray(32) { 0x2A }, "AES")
    }

    @Test
    fun legacyPlaintextProfileIsMigratedToEncryptedStoreAndRemoved() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val legacy = context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
        val encrypted = context.getSharedPreferences(ENCRYPTED_PREFS, Context.MODE_PRIVATE)
        legacy.edit().clear().commit()
        encrypted.edit().clear().commit()

        val teacher = Teacher(
            id = "teacher-cache-migration-test",
            email = "cache@test.madar",
            fullName = "مدرس اختبار",
            accountStatus = "active"
        )
        val rawJson = json.encodeToString(teacher)
        val key = "$KEY_PREFIX${teacher.id}"
        assertTrue(legacy.edit().putString(key, rawJson).commit())

        val cache = PersistentTeacherProfileCache(context, testKeyProvider())

        assertTrue("Legacy plaintext preferences must be cleared", legacy.all.isEmpty())
        assertEquals(teacher, cache.get(teacher.id))
        val storedValue = encrypted.getString(key, null)
        assertNotNull(storedValue)
        assertNotEquals("Profile JSON must not be stored as plaintext", rawJson, storedValue)

        cache.clear(teacher.id)
        legacy.edit().clear().commit()
        encrypted.edit().clear().commit()
    }

    @Test
    fun unavailableKeystoreClearsLegacyPlaintextAndNeverCreatesPlaintextFallback() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val legacy = context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
        val fallback = context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
        val encrypted = context.getSharedPreferences(ENCRYPTED_PREFS, Context.MODE_PRIVATE)
        legacy.edit().clear().commit()
        encrypted.edit().clear().commit()

        val teacher = Teacher(
            id = "teacher-cache-keystore-failure-test",
            email = "offline@test.madar",
            fullName = "مدرس دون مفتاح",
            accountStatus = "active"
        )
        val legacyKey = "$KEY_PREFIX${teacher.id}"
        legacy.edit().putString(legacyKey, json.encodeToString(teacher)).commit()

        val failingProvider = KeystoreEncryptedSettings.SecretKeyProvider {
            throw IllegalStateException("simulated Keystore failure")
        }
        val cache = PersistentTeacherProfileCache(context, failingProvider)

        assertTrue("Legacy plaintext copy must be removed even when migration fails", legacy.all.isEmpty())
        cache.save(teacher)

        assertNull(encrypted.getString(legacyKey, null))
        assertFalse(fallback.contains(legacyKey))

        cache.clear(teacher.id)
        legacy.edit().clear().commit()
        encrypted.edit().clear().commit()
    }

    private companion object {
        const val LEGACY_PREFS = "madar_teacher_profile_fallback"
        const val ENCRYPTED_PREFS = "madar_teacher_profile_enc"
        const val KEY_PREFIX = "teacher_profile_"
    }
}
