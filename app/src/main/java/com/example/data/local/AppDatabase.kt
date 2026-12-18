package com.example.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.dao.AttendanceDao
import com.example.data.local.dao.ExamDao
import com.example.data.local.dao.GradeDao
import com.example.data.local.dao.GradeMonthlyFeeDao
import com.example.data.local.dao.GroupDao
import com.example.data.local.dao.GroupDayDao
import com.example.data.local.dao.LessonSessionDao
import com.example.data.local.dao.HomeworkDao
import com.example.data.local.dao.HomeworkSubmissionDao
import com.example.data.local.dao.MonthlyReportDao
import com.example.data.local.dao.OutboxDao
import com.example.data.local.dao.PaymentDao
import com.example.data.local.dao.RecitationDao
import com.example.data.local.dao.StudentDao
import com.example.data.local.entity.AttendanceEntity
import com.example.data.local.entity.ExamEntity
import com.example.data.local.entity.GradeEntity
import com.example.data.local.entity.GradeMonthlyFeeEntity
import com.example.data.local.entity.GroupDayEntity
import com.example.data.local.entity.LessonSessionEntity
import com.example.data.local.entity.GroupEntity
import com.example.data.local.entity.HomeworkEntity
import com.example.data.local.entity.HomeworkSubmissionEntity
import com.example.data.local.entity.MonthlyReportEntity
import com.example.data.local.entity.OutboxEntity
import com.example.data.local.entity.PaymentEntity
import com.example.data.local.entity.PaymentTransactionEntity
import com.example.data.local.entity.RecitationEntity
import com.example.data.local.entity.StudentEntity

@Database(
    entities = [
        StudentEntity::class,
        GroupEntity::class,
        GroupDayEntity::class,
        AttendanceEntity::class,
        PaymentEntity::class,
        PaymentTransactionEntity::class,
        GradeEntity::class,
        GradeMonthlyFeeEntity::class,
        ExamEntity::class,
        RecitationEntity::class,
        HomeworkEntity::class,
        OutboxEntity::class,
        LessonSessionEntity::class,
        MonthlyReportEntity::class,
        HomeworkSubmissionEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun studentDao(): StudentDao
    abstract fun groupDao(): GroupDao
    abstract fun groupDayDao(): GroupDayDao
    abstract fun lessonSessionDao(): LessonSessionDao
    abstract fun attendanceDao(): AttendanceDao
    abstract fun paymentDao(): PaymentDao
    abstract fun gradeDao(): GradeDao
    abstract fun gradeMonthlyFeeDao(): GradeMonthlyFeeDao
    abstract fun examDao(): ExamDao
    abstract fun recitationDao(): RecitationDao
    abstract fun homeworkDao(): HomeworkDao
    abstract fun homeworkSubmissionDao(): HomeworkSubmissionDao
    abstract fun monthlyReportDao(): MonthlyReportDao
    abstract fun outboxDao(): OutboxDao

    companion object {
        /**
         * Preserves existing local v1 records while adding group support (`groups`, `group_days`,
         * `students.groupId`, `attendance.groupId`) and multi-tenant indexes.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                if (!hasColumn(db, "students", "groupId")) {
                    db.execSQL("ALTER TABLE students ADD COLUMN groupId TEXT")
                }
                if (!hasColumn(db, "attendance", "groupId")) {
                    db.execSQL("ALTER TABLE attendance ADD COLUMN groupId TEXT")
                }
                if (!hasColumn(db, "outbox_operations", "retryCount")) {
                    db.execSQL("ALTER TABLE outbox_operations ADD COLUMN retryCount INTEGER NOT NULL DEFAULT 0")
                }
                if (!hasColumn(db, "outbox_operations", "lastError")) {
                    db.execSQL("ALTER TABLE outbox_operations ADD COLUMN lastError TEXT")
                }

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `groups` (
                        `id` TEXT NOT NULL,
                        `teacherId` TEXT NOT NULL,
                        `gradeId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `active` INTEGER NOT NULL,
                        `startTime` TEXT NOT NULL,
                        `endTime` TEXT NOT NULL,
                        `capacity` INTEGER,
                        `location` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `group_days` (
                        `teacherId` TEXT NOT NULL,
                        `groupId` TEXT NOT NULL,
                        `dayOfWeek` TEXT NOT NULL,
                        PRIMARY KEY(`teacherId`, `groupId`, `dayOfWeek`)
                    )
                    """.trimIndent()
                )

                db.execSQL("CREATE INDEX IF NOT EXISTS `index_groups_teacherId_gradeId` ON `groups` (`teacherId`, `gradeId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_groups_teacherId_active` ON `groups` (`teacherId`, `active`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_group_days_teacherId_groupId` ON `group_days` (`teacherId`, `groupId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_students_teacherId_groupId` ON `students` (`teacherId`, `groupId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_attendance_teacherId_date_groupId` ON `attendance` (`teacherId`, `date`, `groupId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_outbox_operations_teacherId_status_createdAt` ON `outbox_operations` (`teacherId`, `status`, `createdAt`)")
            }

            private fun hasColumn(db: SupportSQLiteDatabase, table: String, column: String): Boolean {
                db.query("PRAGMA table_info(`$table`)").use { cursor ->
                    val nameIdx = cursor.getColumnIndex("name")
                    while (cursor.moveToNext()) {
                        if (nameIdx >= 0 && cursor.getString(nameIdx) == column) {
                            return true
                        }
                    }
                }
                return false
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `lesson_sessions` (
                        `id` TEXT NOT NULL,
                        `teacherId` TEXT NOT NULL,
                        `groupId` TEXT NOT NULL,
                        `sessionDate` TEXT NOT NULL,
                        `startTime` TEXT NOT NULL,
                        `endTime` TEXT NOT NULL,
                        `sessionType` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `sourceSessionId` TEXT,
                        `notes` TEXT,
                        `createdAt` TEXT,
                        `updatedAt` TEXT,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lesson_sessions_teacherId_sessionDate_startTime` ON `lesson_sessions` (`teacherId`, `sessionDate`, `startTime`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lesson_sessions_teacherId_groupId_sessionDate` ON `lesson_sessions` (`teacherId`, `groupId`, `sessionDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lesson_sessions_teacherId_status` ON `lesson_sessions` (`teacherId`, `status`)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE lesson_payments ADD COLUMN paidAmount REAL NOT NULL DEFAULT 0")
                db.execSQL("UPDATE lesson_payments SET paidAmount = amount WHERE isPaid = 1 AND paidAmount = 0")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS lesson_payment_transactions (
                        transactionId TEXT NOT NULL,
                        teacherId TEXT NOT NULL,
                        studentId TEXT NOT NULL,
                        monthlyPaymentId TEXT,
                        year INTEGER NOT NULL,
                        month INTEGER NOT NULL,
                        amount REAL NOT NULL,
                        paymentMethod TEXT NOT NULL,
                        note TEXT,
                        idempotencyKey TEXT NOT NULL,
                        paidAt TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        PRIMARY KEY(transactionId)
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_lesson_payment_transactions_teacherId_year_month_paidAt ON lesson_payment_transactions (teacherId, year, month, paidAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_lesson_payment_transactions_teacherId_studentId_year_month ON lesson_payment_transactions (teacherId, studentId, year, month)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_lesson_payment_transactions_idempotencyKey ON lesson_payment_transactions (idempotencyKey)")
                db.execSQL("""
                    INSERT OR IGNORE INTO lesson_payment_transactions (
                        transactionId, teacherId, studentId, monthlyPaymentId,
                        year, month, amount, paymentMethod, note,
                        idempotencyKey, paidAt, createdAt
                    )
                    SELECT
                        'legacy-' || paymentId, teacherId, studentId, paymentId,
                        year, month, amount, 'other', 'سجل مدفوع قديم',
                        'legacy-' || paymentId,
                        COALESCE(paidAt, datetime(createdAt / 1000, 'unixepoch')),
                        createdAt
                    FROM lesson_payments
                    WHERE isPaid = 1 AND amount > 0
                """.trimIndent())
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `grade_monthly_fees` (
                        `teacherId` TEXT NOT NULL,
                        `gradeId` TEXT NOT NULL,
                        `organizationId` TEXT,
                        `monthlyFee` REAL NOT NULL,
                        `syncStatus` TEXT NOT NULL,
                        `lastError` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`teacherId`, `gradeId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_grade_monthly_fees_teacherId` ON `grade_monthly_fees` (`teacherId`)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `monthly_reports` (
                        `teacherId` TEXT NOT NULL,
                        `studentId` TEXT NOT NULL,
                        `year` INTEGER NOT NULL,
                        `month` INTEGER NOT NULL,
                        `reportId` TEXT NOT NULL,
                        `teacherNote` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`teacherId`, `studentId`, `year`, `month`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_monthly_reports_teacherId_studentId` ON `monthly_reports` (`teacherId`, `studentId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_monthly_reports_teacherId_year_month` ON `monthly_reports` (`teacherId`, `year`, `month`)")
            }
        }


        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `homework_submission_cache` (
                        `submissionId` TEXT NOT NULL,
                        `teacherId` TEXT NOT NULL,
                        `studentId` TEXT NOT NULL,
                        `payload` TEXT NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        `attachmentBytesBase64` TEXT,
                        PRIMARY KEY(`submissionId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_homework_submission_cache_teacherId_studentId_cachedAt` ON `homework_submission_cache` (`teacherId`, `studentId`, `cachedAt`)"
                )
            }
        }

    }
}
