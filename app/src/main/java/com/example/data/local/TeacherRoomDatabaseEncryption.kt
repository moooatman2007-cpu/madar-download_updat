package com.example.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import net.zetetic.database.sqlcipher.SQLiteDatabase as SQLCipherDatabase
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts the teacher's existing Room database with SQLCipher before Room opens it.
 *
 * The passphrase is random and is wrapped by an Android Keystore AES-GCM key. It is stored
 * only in noBackupFilesDir, so a database backup can never be restored without its Keystore
 * material. Existing plaintext databases are exported to a temporary encrypted file, verified,
 * and atomically swapped; the plaintext source is retained until Room successfully opens.
 *
 * Any encryption/key failure is fail-closed. The original database is never deleted as a
 * fallback and Room is never opened against plaintext after this migration has started.
 */
internal object TeacherRoomDatabaseEncryption {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "madar_teacher_room_database_key_v1"
    private const val KEY_FILE_NAME = "teacher_room_database_key_v1.bin"
    private const val KEY_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val KEY_SIZE_BITS = 256
    private const val PASSPHRASE_BYTES = 32
    private const val FORMAT_VERSION = 1

    private val lock = Any()

    internal class PreparedDatabase internal constructor(
        val passphrase: String,
    )

    fun prepare(context: Context, databaseName: String): PreparedDatabase = synchronized(lock) {
        System.loadLibrary("sqlcipher")

        val appContext = context.applicationContext
        val databaseFile = appContext.getDatabasePath(databaseName)
        val parent = databaseFile.parentFile
            ?: throw IllegalStateException("Room database directory is unavailable.")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IllegalStateException("Room database directory could not be created.")
        }

        val tempFile = File(parent, "$databaseName.encrypted.tmp")
        val plaintextBackup = File(parent, "$databaseName.plaintext.bak")
        val keyFile = File(appContext.noBackupFilesDir, KEY_FILE_NAME)

        recoverInterruptedSwap(databaseFile, tempFile, plaintextBackup, keyFile)

        val passphrase = loadOrCreatePassphrase(keyFile, databaseFile)

        if (databaseFile.exists() && !isEncryptedDatabase(databaseFile, passphrase)) {
            if (!isPlaintextDatabase(databaseFile)) {
                throw IllegalStateException(
                    "The existing Room database is neither readable plaintext nor readable with its Keystore key. " +
                        "It was preserved; no destructive fallback was attempted."
                )
            }
            if (plaintextBackup.exists()) {
                throw IllegalStateException(
                    "A previous plaintext Room backup still exists. Automatic migration stopped to preserve both files."
                )
            }

            tempFile.delete()
            encryptPlaintextDatabase(
                sourceFile = databaseFile,
                encryptedFile = tempFile,
                backupFile = plaintextBackup,
                passphrase = passphrase,
            )
        } else if (tempFile.exists()) {
            // A valid encrypted database already exists. A leftover temp file is never authoritative.
            if (!tempFile.delete()) {
                throw IllegalStateException("A stale encrypted database temporary file could not be removed.")
            }
        }

        // The temporary plaintext rollback copy is needed only while the encrypted export
        // is being validated and swapped. Once the encrypted file passes integrity verification,
        // remove the plaintext copy before Room opens it. A later Room schema failure leaves a
        // valid encrypted database that can be retried with the same Keystore key.
        if (plaintextBackup.exists()) {
            if (!isEncryptedDatabase(databaseFile, passphrase)) {
                throw IllegalStateException(
                    "An encrypted Room database was not verified; its plaintext recovery copy was preserved."
                )
            }
            deleteSidecars(plaintextBackup)
            if (!plaintextBackup.delete()) {
                throw IllegalStateException(
                    "The encrypted Room database is valid, but its temporary plaintext recovery copy could not be removed."
                )
            }
        }

        PreparedDatabase(passphrase)
    }

    private fun recoverInterruptedSwap(
        databaseFile: File,
        tempFile: File,
        plaintextBackup: File,
        keyFile: File,
    ) {
        if (databaseFile.exists()) return

        if (plaintextBackup.exists()) {
            val passphrase = if (keyFile.exists()) runCatching { readPassphrase(keyFile) }.getOrNull() else null
            val tempIsValidEncrypted = passphrase != null &&
                tempFile.exists() &&
                isEncryptedDatabase(tempFile, passphrase)

            val recoverySource = if (tempIsValidEncrypted) tempFile else plaintextBackup
            if (!recoverySource.renameTo(databaseFile)) {
                throw IllegalStateException(
                    "Room database recovery could not restore a complete source file. " +
                        "The plaintext backup and encrypted temporary file were preserved."
                )
            }
            return
        }

        if (tempFile.exists()) {
            val passphrase = if (keyFile.exists()) readPassphrase(keyFile) else null
            if (passphrase == null || !isEncryptedDatabase(tempFile, passphrase)) {
                throw IllegalStateException(
                    "An interrupted encrypted Room file exists but cannot be authenticated. It was preserved."
                )
            }
            if (!tempFile.renameTo(databaseFile)) {
                throw IllegalStateException("The verified encrypted Room file could not be restored.")
            }
        }
    }

    private fun loadOrCreatePassphrase(keyFile: File, databaseFile: File): String {
        if (keyFile.exists()) return readPassphrase(keyFile)

        // If a database exists without its wrapped key, only an ordinary SQLite file is eligible
        // for first-time encryption. An encrypted/corrupt file must never be assigned a new key.
        if (databaseFile.exists() && !isPlaintextDatabase(databaseFile)) {
            throw IllegalStateException(
                "The Room database exists but its Android Keystore wrapping key is missing or unreadable. " +
                    "The database was preserved and no new key was generated."
            )
        }

        val random = ByteArray(PASSPHRASE_BYTES).also(SecureRandom()::nextBytes)
        val passphrase = random.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        random.fill(0)
        writeWrappedPassphrase(keyFile, passphrase)
        return passphrase
    }

    private fun getOrCreateWrappingKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(KEY_SIZE_BITS)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun writeWrappedPassphrase(keyFile: File, passphrase: String) {
        val parent = keyFile.parentFile
            ?: throw IllegalStateException("Keystore key directory is unavailable.")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IllegalStateException("Keystore key directory could not be created.")
        }

        val cipher = Cipher.getInstance(KEY_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateWrappingKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(passphrase.toByteArray(Charsets.UTF_8))
        val payload = ByteBuffer.allocate(2 + iv.size + encrypted.size)
            .put(FORMAT_VERSION.toByte())
            .put(iv.size.toByte())
            .put(iv)
            .put(encrypted)
            .array()

        val tempKeyFile = File(parent, "$KEY_FILE_NAME.tmp")
        if (tempKeyFile.exists() && !tempKeyFile.delete()) {
            throw IllegalStateException("An incomplete database-key file could not be removed.")
        }
        FileOutputStream(tempKeyFile).use { output ->
            output.write(payload)
            output.fd.sync()
        }
        if (!tempKeyFile.renameTo(keyFile)) {
            tempKeyFile.delete()
            throw IllegalStateException("The wrapped Room database key could not be stored atomically.")
        }
    }

    private fun readPassphrase(keyFile: File): String {
        val payload = keyFile.readBytes()
        if (payload.size < 2 || payload[0].toInt() != FORMAT_VERSION) {
            throw IllegalStateException("The wrapped Room database key has an unsupported format.")
        }
        val ivLength = payload[1].toInt() and 0xff
        if (ivLength !in 12..16 || payload.size <= 2 + ivLength) {
            throw IllegalStateException("The wrapped Room database key is incomplete.")
        }
        val iv = payload.copyOfRange(2, 2 + ivLength)
        val ciphertext = payload.copyOfRange(2 + ivLength, payload.size)

        val cipher = Cipher.getInstance(KEY_TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getOrCreateWrappingKey(),
            GCMParameterSpec(GCM_TAG_BITS, iv),
        )
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8).also {
            if (it.length != PASSPHRASE_BYTES * 2 || !it.matches(Regex("[0-9a-f]{64}"))) {
                throw IllegalStateException("The unwrapped Room database key is invalid.")
            }
        }
    }

    private fun isPlaintextDatabase(file: File): Boolean {
        if (!file.exists()) return false
        return runCatching {
            val database = SQLCipherDatabase.openDatabase(
                file.absolutePath,
                "",
                null,
                SQLCipherDatabase.OPEN_READWRITE or SQLCipherDatabase.CREATE_IF_NECESSARY,
                null,
            )
            try {
                database.rawQuery("SELECT count(*) FROM sqlite_master", emptyArray<String>()).use { cursor ->
                    cursor.moveToFirst()
                }
            } finally {
                database.close()
            }
        }.getOrDefault(false)
    }

    private fun isEncryptedDatabase(file: File, passphrase: String): Boolean {
        if (!file.exists() || file.length() == 0L) return false
        return runCatching {
            val database = SQLCipherDatabase.openDatabase(
                file.absolutePath,
                passphrase,
                null,
                SQLCipherDatabase.OPEN_READWRITE,
                null,
            )
            try {
                val schemaReadable = database.rawQuery(
                    "SELECT count(*) FROM sqlite_master",
                    emptyArray(),
                ).use { cursor -> cursor.moveToFirst() }
                val integrityOk = database.rawQuery("PRAGMA integrity_check", emptyArray()).use { cursor ->
                    cursor.moveToFirst() && cursor.getString(0).equals("ok", ignoreCase = true)
                }
                schemaReadable && integrityOk
            } finally {
                database.close()
            }
        }.getOrDefault(false)
    }

    private fun encryptPlaintextDatabase(
        sourceFile: File,
        encryptedFile: File,
        backupFile: File,
        passphrase: String,
    ) {
        val source = SQLCipherDatabase.openDatabase(
            sourceFile.absolutePath,
            "",
            null,
            SQLCipherDatabase.OPEN_READWRITE or SQLCipherDatabase.CREATE_IF_NECESSARY,
            null,
        )
        val sourceVersion: Int
        try {
            source.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", emptyArray()).use { cursor ->
                if (cursor.moveToFirst() && cursor.getInt(0) != 0) {
                    throw IllegalStateException("The existing Room database could not checkpoint its write-ahead log.")
                }
            }
            sourceVersion = source.version
            source.rawExecSQL(
                "ATTACH DATABASE ? AS encrypted KEY ?",
                encryptedFile.absolutePath,
                passphrase,
            )
            source.rawExecSQL("SELECT sqlcipher_export('encrypted')")
            source.rawExecSQL("DETACH DATABASE encrypted")
        } catch (failure: Throwable) {
            encryptedFile.delete()
            throw IllegalStateException(
                "Room data encryption failed. The original plaintext database was preserved.",
                failure,
            )
        } finally {
            source.close()
        }

        val encrypted = SQLCipherDatabase.openDatabase(
            encryptedFile.absolutePath,
            passphrase,
            null,
            SQLCipherDatabase.OPEN_READWRITE,
            null,
        )
        try {
            encrypted.version = sourceVersion
            val integrityOk = encrypted.rawQuery("PRAGMA integrity_check", emptyArray()).use { cursor ->
                cursor.moveToFirst() && cursor.getString(0).equals("ok", ignoreCase = true)
            }
            if (!integrityOk) {
                throw IllegalStateException("The encrypted Room database failed its integrity check.")
            }
        } finally {
            encrypted.close()
        }

        deleteSidecars(sourceFile)
        if (backupFile.exists()) {
            throw IllegalStateException("A plaintext Room backup already exists; the source was not replaced.")
        }
        if (!sourceFile.renameTo(backupFile)) {
            throw IllegalStateException("The original Room database could not be moved to its recovery backup.")
        }
        if (!encryptedFile.renameTo(sourceFile)) {
            backupFile.renameTo(sourceFile)
            throw IllegalStateException("The encrypted Room database could not replace the original file.")
        }

        if (!isEncryptedDatabase(sourceFile, passphrase)) {
            sourceFile.renameTo(encryptedFile)
            backupFile.renameTo(sourceFile)
            throw IllegalStateException(
                "The encrypted Room database did not pass its post-swap verification; the original was restored."
            )
        }
    }

    private fun deleteSidecars(file: File) {
        listOf(
            File(file.absolutePath + "-wal"),
            File(file.absolutePath + "-shm"),
            File(file.absolutePath + "-journal"),
        ).forEach { sidecar ->
            if (sidecar.exists() && !sidecar.delete()) {
                throw IllegalStateException("A database sidecar could not be securely removed: ${sidecar.name}")
            }
        }
    }
}
