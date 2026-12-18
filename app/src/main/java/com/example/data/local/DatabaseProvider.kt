package com.example.data.local

import android.content.Context
import android.os.Build
import androidx.room.Room
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

object DatabaseProvider {
    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var instance: AppDatabase? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun getApplicationContext(): Context = appContext
        ?: throw IllegalStateException("DatabaseProvider not initialized.")

    fun getDatabase(): AppDatabase {
        instance?.let { return it }
        synchronized(this) {
            instance?.let { return it }
            val ctx = appContext
                ?: throw IllegalStateException("DatabaseProvider not initialized. Call DatabaseProvider.init(context) first.")

            // Robolectric runs on the host JVM and has no Android SQLCipher native library.
            // Keep unit tests isolated on framework SQLite; real Android devices (including emulators)
            // never take this branch and must use SQLCipher + Android Keystore below.
            if (Build.FINGERPRINT.contains("robolectric", ignoreCase = true)) {
                val testDatabase = Room.databaseBuilder(
                    ctx,
                    AppDatabase::class.java,
                    DATABASE_NAME,
                )
                    .openHelperFactory(FrameworkSQLiteOpenHelperFactory())
                    .addMigrations(
                        AppDatabase.MIGRATION_1_2,
                        AppDatabase.MIGRATION_2_3,
                        AppDatabase.MIGRATION_3_4,
                        AppDatabase.MIGRATION_4_5,
                        AppDatabase.MIGRATION_5_6,
                        AppDatabase.MIGRATION_6_7,
                    )
                    .build()
                testDatabase.openHelper.writableDatabase
                instance = testDatabase
                return testDatabase
            }

            // Encrypt/migrate the existing local Room file before Room can open it.
            // If Keystore or SQLCipher is unavailable, fail closed and preserve the source file.
            val preparedEncryption = TeacherRoomDatabaseEncryption.prepare(
                context = ctx,
                databaseName = DATABASE_NAME,
            )
            val db = Room.databaseBuilder(
                ctx,
                AppDatabase::class.java,
                DATABASE_NAME,
            )
                .openHelperFactory(
                    SupportOpenHelperFactory(
                        preparedEncryption.passphrase.toByteArray(Charsets.UTF_8),
                    ),
                )
                .addMigrations(
                    AppDatabase.MIGRATION_1_2,
                    AppDatabase.MIGRATION_2_3,
                    AppDatabase.MIGRATION_3_4,
                    AppDatabase.MIGRATION_4_5,
                    AppDatabase.MIGRATION_5_6,
                        AppDatabase.MIGRATION_6_7,
                )
                .build()

            try {
                // Force SQLCipher open + Room schema migration before removing the plaintext recovery copy.
                db.openHelper.writableDatabase
            } catch (failure: Throwable) {
                runCatching { db.close() }
                throw IllegalStateException(
                    "Encrypted teacher database could not be opened safely. Existing local data was preserved.",
                    failure,
                )
            }

            instance = db
            return db
        }
    }

    fun setDatabase(db: AppDatabase, context: Context? = null) {
        synchronized(this) {
            if (context != null) {
                appContext = context.applicationContext
            }
            instance = db
        }
    }

    fun resetForTesting() {
        synchronized(this) {
            instance = null
        }
    }

    private const val DATABASE_NAME = "midar_teacher_offline.db"
}
