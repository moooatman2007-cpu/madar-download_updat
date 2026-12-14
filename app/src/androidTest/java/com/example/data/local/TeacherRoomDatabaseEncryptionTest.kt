package com.example.data.local

import android.database.sqlite.SQLiteDatabase as FrameworkSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.zetetic.database.sqlcipher.SQLiteDatabase as SQLCipherDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class TeacherRoomDatabaseEncryptionTest {

    @Test
    fun plaintextRoomFileIsEncryptedWithoutLosingRowsOrSchemaVersion() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val databaseName = "room_encryption_${UUID.randomUUID()}.db"
        val databaseFile = context.getDatabasePath(databaseName)
        databaseFile.parentFile?.mkdirs()

        val plaintext = FrameworkSQLiteDatabase.openOrCreateDatabase(databaseFile, null)
        plaintext.execSQL("CREATE TABLE legacy_students (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL)")
        plaintext.execSQL("INSERT INTO legacy_students (id, name) VALUES ('student-1', 'سالم أحمد')")
        plaintext.version = 5
        plaintext.close()

        try {
            val prepared = TeacherRoomDatabaseEncryption.prepare(context, databaseName)
            val encrypted = SQLCipherDatabase.openDatabase(
                databaseFile.absolutePath,
                prepared.passphrase,
                null,
                SQLCipherDatabase.OPEN_READWRITE,
                null,
            )
            try {
                assertEquals(5, encrypted.version)
                encrypted.rawQuery(
                    "SELECT name FROM legacy_students WHERE id = ?",
                    arrayOf("student-1"),
                ).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals("سالم أحمد", cursor.getString(0))
                }
                encrypted.rawQuery("PRAGMA integrity_check", emptyArray()).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals("ok", cursor.getString(0).lowercase())
                }
            } finally {
                encrypted.close()
            }

            prepared.markRoomOpen()
            assertFalse(File(databaseFile.parentFile, "$databaseName.plaintext.bak").exists())

            // Reopening must reuse the same Keystore-wrapped key and preserve existing encrypted rows.
            val reopened = TeacherRoomDatabaseEncryption.prepare(context, databaseName)
            assertEquals(prepared.passphrase, reopened.passphrase)
            val encryptedAgain = SQLCipherDatabase.openDatabase(
                databaseFile.absolutePath,
                reopened.passphrase,
                null,
                SQLCipherDatabase.OPEN_READWRITE,
                null,
            )
            try {
                encryptedAgain.rawQuery(
                    "SELECT name FROM legacy_students WHERE id = ?",
                    arrayOf("student-1"),
                ).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals("سالم أحمد", cursor.getString(0))
                }
            } finally {
                encryptedAgain.close()
            }
            reopened.markRoomOpen()
        } finally {
            databaseFile.delete()
            File(databaseFile.absolutePath + "-wal").delete()
            File(databaseFile.absolutePath + "-shm").delete()
            File(databaseFile.absolutePath + "-journal").delete()
            File(databaseFile.parentFile, "$databaseName.encrypted.tmp").delete()
            File(databaseFile.parentFile, "$databaseName.plaintext.bak").delete()
        }
    }

    @Test
    fun encryptedDatabaseCannotBeOpenedWithoutItsPassphrase() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val databaseName = "room_key_guard_${UUID.randomUUID()}.db"
        val databaseFile = context.getDatabasePath(databaseName)
        databaseFile.parentFile?.mkdirs()

        val plaintext = FrameworkSQLiteDatabase.openOrCreateDatabase(databaseFile, null)
        plaintext.execSQL("CREATE TABLE key_guard (id INTEGER NOT NULL PRIMARY KEY)")
        plaintext.execSQL("INSERT INTO key_guard (id) VALUES (1)")
        plaintext.close()

        try {
            val prepared = TeacherRoomDatabaseEncryption.prepare(context, databaseName)
            prepared.markRoomOpen()
            var wrongKeyRejected = false
            try {
                val wrongKeyDb = SQLCipherDatabase.openDatabase(
                    databaseFile.absolutePath,
                    "00".repeat(32),
                    null,
                    SQLCipherDatabase.OPEN_READWRITE,
                    null,
                )
                try {
                    wrongKeyDb.rawQuery("SELECT count(*) FROM key_guard", emptyArray()).use { cursor ->
                        cursor.moveToFirst()
                    }
                } finally {
                    wrongKeyDb.close()
                }
            } catch (_: Exception) {
                wrongKeyRejected = true
            }
            assertTrue("A wrong SQLCipher key must not read the teacher database.", wrongKeyRejected)
        } finally {
            databaseFile.delete()
            File(databaseFile.absolutePath + "-wal").delete()
            File(databaseFile.absolutePath + "-shm").delete()
            File(databaseFile.absolutePath + "-journal").delete()
            File(databaseFile.parentFile, "$databaseName.encrypted.tmp").delete()
            File(databaseFile.parentFile, "$databaseName.plaintext.bak").delete()
        }
    }
}
