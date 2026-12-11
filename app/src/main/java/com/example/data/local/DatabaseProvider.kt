package com.example.data.local

import android.content.Context
import androidx.room.Room

object DatabaseProvider {
    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var instance: AppDatabase? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun getDatabase(): AppDatabase {
        instance?.let { return it }
        synchronized(this) {
            instance?.let { return it }
            val ctx = appContext
                ?: throw IllegalStateException("DatabaseProvider not initialized. Call DatabaseProvider.init(context) first.")
            val db = Room.databaseBuilder(
                ctx,
                AppDatabase::class.java,
                "midar_teacher_offline.db"
            )
                .addMigrations(
                    AppDatabase.MIGRATION_1_2,
                    AppDatabase.MIGRATION_2_3,
                    AppDatabase.MIGRATION_3_4,
                    AppDatabase.MIGRATION_4_5
                )
                .build()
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
}
