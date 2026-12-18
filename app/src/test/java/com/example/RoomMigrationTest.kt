package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.Student
import com.example.data.local.AppDatabase
import com.example.data.local.entity.GroupDayEntity
import com.example.data.local.entity.GroupEntity
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SupabaseDtoRoundTripTest {

    @Test
    fun testStudentDtoJsonRoundTrip() {
        val student = Student(
            studentId = "s_test_1",
            studentCode = "ST-1001",
            fullName = "محمد أحمد",
            gradeId = "g_1",
            parentPhone = "01012345678",
            hasWhatsApp = true,
            teacherId = "teacher_1"
        )
        val jsonString = Json.encodeToString(Student.serializer(), student)
        assertNotNull(jsonString)
        val decoded = Json.decodeFromString(Student.serializer(), jsonString)
        assertEquals(student.studentId, decoded.studentId)
        assertEquals(student.fullName, decoded.fullName)
        assertEquals(student.studentCode, decoded.studentCode)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomMigrationTest {

    @Test
    fun migrate1To2PreservesExistingRecordsAndAddsGroupSupport() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_1_2_test_${UUID.randomUUID()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val v1Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `students` (
                                `studentId` TEXT NOT NULL,
                                `studentCode` TEXT NOT NULL,
                                `fullName` TEXT NOT NULL,
                                `gradeId` TEXT NOT NULL,
                                `parentPhone` TEXT NOT NULL,
                                `hasWhatsApp` INTEGER NOT NULL,
                                `alternativePhone` TEXT,
                                `teacherId` TEXT NOT NULL,
                                `deletedAt` TEXT,
                                `createdAtRaw` TEXT,
                                `updatedAtRaw` TEXT,
                                `createdAt` INTEGER NOT NULL,
                                PRIMARY KEY(`studentId`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_students_teacherId_deletedAt` ON `students` (`teacherId`, `deletedAt`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_students_teacherId_gradeId` ON `students` (`teacherId`, `gradeId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_students_teacherId_studentCode` ON `students` (`teacherId`, `studentCode`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `attendance` (
                                `attendanceId` TEXT NOT NULL,
                                `studentId` TEXT NOT NULL,
                                `teacherId` TEXT NOT NULL,
                                `date` TEXT NOT NULL,
                                `status` TEXT NOT NULL,
                                `note` TEXT,
                                `createdAt` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL,
                                PRIMARY KEY(`attendanceId`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_attendance_teacherId_studentId_date` ON `attendance` (`teacherId`, `studentId`, `date`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `lesson_payments` (
                                `paymentId` TEXT NOT NULL,
                                `studentId` TEXT NOT NULL,
                                `teacherId` TEXT NOT NULL,
                                `year` INTEGER NOT NULL,
                                `month` INTEGER NOT NULL,
                                `amount` REAL NOT NULL,
                                `isPaid` INTEGER NOT NULL,
                                `paidAt` TEXT,
                                `createdAt` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL,
                                PRIMARY KEY(`teacherId`, `studentId`, `year`, `month`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lesson_payments_teacherId_year_month` ON `lesson_payments` (`teacherId`, `year`, `month`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lesson_payments_teacherId_studentId` ON `lesson_payments` (`teacherId`, `studentId`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `grades` (
                                `id` TEXT NOT NULL,
                                `teacherId` TEXT NOT NULL,
                                `name` TEXT NOT NULL,
                                `displayOrder` INTEGER NOT NULL,
                                `studentCount` INTEGER NOT NULL,
                                PRIMARY KEY(`id`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_grades_teacherId_displayOrder` ON `grades` (`teacherId`, `displayOrder`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `exams` (
                                `examId` TEXT NOT NULL,
                                `studentId` TEXT NOT NULL,
                                `teacherId` TEXT NOT NULL,
                                `date` TEXT NOT NULL,
                                `examName` TEXT NOT NULL,
                                `subject` TEXT,
                                `score` REAL NOT NULL,
                                `maxScore` REAL NOT NULL,
                                `note` TEXT,
                                `createdAt` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL,
                                PRIMARY KEY(`examId`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_exams_teacherId_studentId_date` ON `exams` (`teacherId`, `studentId`, `date`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_exams_teacherId_date` ON `exams` (`teacherId`, `date`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `recitations` (
                                `recitationId` TEXT NOT NULL,
                                `studentId` TEXT NOT NULL,
                                `teacherId` TEXT NOT NULL,
                                `date` TEXT NOT NULL,
                                `title` TEXT NOT NULL,
                                `content` TEXT NOT NULL,
                                `score` REAL NOT NULL,
                                `maxScore` REAL NOT NULL,
                                `note` TEXT,
                                `createdAt` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL,
                                PRIMARY KEY(`recitationId`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_recitations_teacherId_studentId_date` ON `recitations` (`teacherId`, `studentId`, `date`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_recitations_teacherId_date` ON `recitations` (`teacherId`, `date`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `homework` (
                                `homeworkId` TEXT NOT NULL,
                                `studentId` TEXT NOT NULL,
                                `teacherId` TEXT NOT NULL,
                                `date` TEXT NOT NULL,
                                `title` TEXT NOT NULL,
                                `status` TEXT NOT NULL,
                                `note` TEXT,
                                `createdAt` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL,
                                PRIMARY KEY(`homeworkId`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_homework_teacherId_studentId_date` ON `homework` (`teacherId`, `studentId`, `date`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_homework_teacherId_date` ON `homework` (`teacherId`, `date`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `outbox_operations` (
                                `id` TEXT NOT NULL,
                                `operationType` TEXT NOT NULL,
                                `entityType` TEXT NOT NULL,
                                `entityId` TEXT NOT NULL,
                                `payload` TEXT NOT NULL,
                                `createdAt` INTEGER NOT NULL,
                                `status` TEXT NOT NULL,
                                `teacherId` TEXT NOT NULL,
                                PRIMARY KEY(`id`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_outbox_operations_teacherId_entityType_entityId` ON `outbox_operations` (`teacherId`, `entityType`, `entityId`)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        v1Helper.writableDatabase.use { v1Db ->
            v1Db.execSQL(
                "INSERT INTO students (studentId, studentCode, fullName, gradeId, parentPhone, hasWhatsApp, alternativePhone, teacherId, deletedAt, createdAtRaw, updatedAtRaw, createdAt) " +
                    "VALUES ('s_v1', 'ST-00010', 'عمر حسن', 'grade_v1', '01011112222', 1, NULL, 'teacher_A', NULL, NULL, NULL, 1000)"
            )
            v1Db.execSQL(
                "INSERT INTO attendance (attendanceId, studentId, teacherId, date, status, note, createdAt, updatedAt) " +
                    "VALUES ('att_v1', 's_v1', 'teacher_A', '2026-09-18', 'PRESENT', 'on time', 1000, 1000)"
            )
            v1Db.execSQL(
                "INSERT INTO outbox_operations (id, operationType, entityType, entityId, payload, createdAt, status, teacherId) " +
                    "VALUES ('op_v1', 'INSERT', 'STUDENT', 's_v1', '{}', 1000, 'PENDING', 'teacher_A')"
            )
        }
        v1Helper.close()

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6,
                AppDatabase.MIGRATION_6_7
            )
            .allowMainThreadQueries()
            .setTransactionExecutor(Runnable::run)
            .setQueryExecutor(Runnable::run)
            .build()

        try {
            val student = migratedDb.studentDao().getStudentByIdSync("teacher_A", "s_v1")
            assertNotNull(student)
            assertEquals("عمر حسن", student?.fullName)
            assertNull(student?.groupId)

            val attendance = migratedDb.attendanceDao().getAttendanceByDateSync("teacher_A", "s_v1", "2026-09-18")
            assertNotNull(attendance)
            assertEquals("PRESENT", attendance?.status)
            assertNull(attendance?.groupId)

            val outboxOp = migratedDb.outboxDao().getOperationById("op_v1")
            assertNotNull(outboxOp)
            assertEquals(0, outboxOp?.retryCount)
            assertNull(outboxOp?.lastError)

            migratedDb.groupDao().insertGroup(
                GroupEntity(
                    id = "grp_v2",
                    teacherId = "teacher_A",
                    gradeId = "grade_v1",
                    name = "مجموعة الأحد",
                    active = true,
                    startTime = "16:00",
                    endTime = "17:30",
                    capacity = 20,
                    location = "القاعة 1",
                    createdAt = 2000L,
                    updatedAt = 2000L
                )
            )
            migratedDb.groupDayDao().insertGroupDays(
                listOf(GroupDayEntity(teacherId = "teacher_A", groupId = "grp_v2", dayOfWeek = "SUNDAY"))
            )
            assertEquals("مجموعة الأحد", migratedDb.groupDao().getGroupById("teacher_A", "grp_v2")?.name)
            assertEquals(1, migratedDb.groupDayDao().getGroupDaysForGroupSync("teacher_A", "grp_v2").size)
            assertTrue(migratedDb.lessonSessionDao().getForDateRange("teacher_A", "2026-01-01", "2026-12-31").isEmpty())
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun migrate4To5AddsGradeMonthlyFeesAndPreservesPaymentLedgers() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_4_5_test_${UUID.randomUUID()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val v4Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `students` (
                                `studentId` TEXT NOT NULL, `studentCode` TEXT NOT NULL, `fullName` TEXT NOT NULL,
                                `gradeId` TEXT NOT NULL, `parentPhone` TEXT NOT NULL, `hasWhatsApp` INTEGER NOT NULL,
                                `alternativePhone` TEXT, `teacherId` TEXT NOT NULL, `groupId` TEXT,
                                `deletedAt` TEXT, `createdAtRaw` TEXT, `updatedAtRaw` TEXT, `createdAt` INTEGER NOT NULL,
                                PRIMARY KEY(`studentId`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_students_teacherId_deletedAt` ON `students` (`teacherId`, `deletedAt`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_students_teacherId_gradeId` ON `students` (`teacherId`, `gradeId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_students_teacherId_studentCode` ON `students` (`teacherId`, `studentCode`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_students_teacherId_groupId` ON `students` (`teacherId`, `groupId`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `groups` (
                                `id` TEXT NOT NULL, `teacherId` TEXT NOT NULL, `gradeId` TEXT NOT NULL,
                                `name` TEXT NOT NULL, `active` INTEGER NOT NULL, `startTime` TEXT NOT NULL,
                                `endTime` TEXT NOT NULL, `capacity` INTEGER, `location` TEXT,
                                `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL,
                                PRIMARY KEY(`id`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_groups_teacherId_gradeId` ON `groups` (`teacherId`, `gradeId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_groups_teacherId_active` ON `groups` (`teacherId`, `active`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `group_days` (
                                `teacherId` TEXT NOT NULL, `groupId` TEXT NOT NULL, `dayOfWeek` TEXT NOT NULL,
                                PRIMARY KEY(`teacherId`, `groupId`, `dayOfWeek`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_group_days_teacherId_groupId` ON `group_days` (`teacherId`, `groupId`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `attendance` (
                                `attendanceId` TEXT NOT NULL, `studentId` TEXT NOT NULL, `teacherId` TEXT NOT NULL,
                                `groupId` TEXT, `date` TEXT NOT NULL, `status` TEXT NOT NULL, `note` TEXT,
                                `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL,
                                PRIMARY KEY(`attendanceId`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_attendance_teacherId_studentId_date` ON `attendance` (`teacherId`, `studentId`, `date`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_attendance_teacherId_date_groupId` ON `attendance` (`teacherId`, `date`, `groupId`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `lesson_payments` (
                                `paymentId` TEXT NOT NULL, `studentId` TEXT NOT NULL, `teacherId` TEXT NOT NULL,
                                `year` INTEGER NOT NULL, `month` INTEGER NOT NULL, `amount` REAL NOT NULL,
                                `paidAmount` REAL NOT NULL DEFAULT 0, `isPaid` INTEGER NOT NULL,
                                `paidAt` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL,
                                PRIMARY KEY(`teacherId`, `studentId`, `year`, `month`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lesson_payments_teacherId_year_month` ON `lesson_payments` (`teacherId`, `year`, `month`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lesson_payments_teacherId_studentId` ON `lesson_payments` (`teacherId`, `studentId`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `lesson_payment_transactions` (
                                `transactionId` TEXT NOT NULL, `teacherId` TEXT NOT NULL, `studentId` TEXT NOT NULL,
                                `monthlyPaymentId` TEXT, `year` INTEGER NOT NULL, `month` INTEGER NOT NULL,
                                `amount` REAL NOT NULL, `paymentMethod` TEXT NOT NULL, `note` TEXT,
                                `idempotencyKey` TEXT NOT NULL, `paidAt` TEXT NOT NULL, `createdAt` INTEGER NOT NULL,
                                PRIMARY KEY(`transactionId`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lesson_payment_transactions_teacherId_year_month_paidAt` ON `lesson_payment_transactions` (`teacherId`, `year`, `month`, `paidAt`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lesson_payment_transactions_teacherId_studentId_year_month` ON `lesson_payment_transactions` (`teacherId`, `studentId`, `year`, `month`)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_lesson_payment_transactions_idempotencyKey` ON `lesson_payment_transactions` (`idempotencyKey`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `grades` (
                                `id` TEXT NOT NULL, `teacherId` TEXT NOT NULL, `name` TEXT NOT NULL,
                                `displayOrder` INTEGER NOT NULL, `studentCount` INTEGER NOT NULL,
                                PRIMARY KEY(`id`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_grades_teacherId_displayOrder` ON `grades` (`teacherId`, `displayOrder`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `exams` (
                                `examId` TEXT NOT NULL, `studentId` TEXT NOT NULL, `teacherId` TEXT NOT NULL,
                                `date` TEXT NOT NULL, `examName` TEXT NOT NULL, `subject` TEXT,
                                `score` REAL NOT NULL, `maxScore` REAL NOT NULL, `note` TEXT,
                                `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL,
                                PRIMARY KEY(`examId`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_exams_teacherId_studentId_date` ON `exams` (`teacherId`, `studentId`, `date`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_exams_teacherId_date` ON `exams` (`teacherId`, `date`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `recitations` (
                                `recitationId` TEXT NOT NULL, `studentId` TEXT NOT NULL, `teacherId` TEXT NOT NULL,
                                `date` TEXT NOT NULL, `title` TEXT NOT NULL, `content` TEXT NOT NULL,
                                `score` REAL NOT NULL, `maxScore` REAL NOT NULL, `note` TEXT,
                                `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL,
                                PRIMARY KEY(`recitationId`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_recitations_teacherId_studentId_date` ON `recitations` (`teacherId`, `studentId`, `date`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_recitations_teacherId_date` ON `recitations` (`teacherId`, `date`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `homework` (
                                `homeworkId` TEXT NOT NULL, `studentId` TEXT NOT NULL, `teacherId` TEXT NOT NULL,
                                `date` TEXT NOT NULL, `title` TEXT NOT NULL, `status` TEXT NOT NULL,
                                `note` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL,
                                PRIMARY KEY(`homeworkId`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_homework_teacherId_studentId_date` ON `homework` (`teacherId`, `studentId`, `date`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_homework_teacherId_date` ON `homework` (`teacherId`, `date`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `outbox_operations` (
                                `id` TEXT NOT NULL, `operationType` TEXT NOT NULL, `entityType` TEXT NOT NULL,
                                `entityId` TEXT NOT NULL, `payload` TEXT NOT NULL, `createdAt` INTEGER NOT NULL,
                                `status` TEXT NOT NULL, `teacherId` TEXT NOT NULL,
                                `retryCount` INTEGER NOT NULL DEFAULT 0, `lastError` TEXT,
                                PRIMARY KEY(`id`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_outbox_operations_teacherId_entityType_entityId` ON `outbox_operations` (`teacherId`, `entityType`, `entityId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_outbox_operations_teacherId_status_createdAt` ON `outbox_operations` (`teacherId`, `status`, `createdAt`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `lesson_sessions` (
                                `id` TEXT NOT NULL, `teacherId` TEXT NOT NULL, `groupId` TEXT NOT NULL,
                                `sessionDate` TEXT NOT NULL, `startTime` TEXT NOT NULL, `endTime` TEXT NOT NULL,
                                `sessionType` TEXT NOT NULL, `status` TEXT NOT NULL, `sourceSessionId` TEXT,
                                `notes` TEXT, `createdAt` TEXT, `updatedAt` TEXT,
                                PRIMARY KEY(`id`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lesson_sessions_teacherId_sessionDate_startTime` ON `lesson_sessions` (`teacherId`, `sessionDate`, `startTime`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lesson_sessions_teacherId_groupId_sessionDate` ON `lesson_sessions` (`teacherId`, `groupId`, `sessionDate`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lesson_sessions_teacherId_status` ON `lesson_sessions` (`teacherId`, `status`)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        v4Helper.writableDatabase.use { v4Db ->
            v4Db.execSQL(
                "INSERT INTO lesson_payments (paymentId, studentId, teacherId, year, month, amount, paidAmount, isPaid, paidAt, createdAt, updatedAt) " +
                    "VALUES ('pay_v4', 's_v4', 'teacher_A', 2026, 8, 200.0, 50.0, 0, NULL, 1000, 1000)"
            )
            v4Db.execSQL(
                "INSERT INTO lesson_payment_transactions (transactionId, teacherId, studentId, monthlyPaymentId, year, month, amount, paymentMethod, note, idempotencyKey, paidAt, createdAt) " +
                    "VALUES ('tx_v4', 'teacher_A', 's_v4', 'pay_v4', 2026, 8, 50.0, 'cash', 'دفعة أولى', 'idem_v4', '2026-08-05T12:00:00Z', 1000)"
            )
        }
        v4Helper.close()

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6,
                AppDatabase.MIGRATION_6_7
            )
            .allowMainThreadQueries()
            .setTransactionExecutor(Runnable::run)
            .setQueryExecutor(Runnable::run)
            .build()

        try {
            val preservedPayment = migratedDb.paymentDao().getPaymentSync("teacher_A", "s_v4", 2026, 8)
            assertNotNull(preservedPayment)
            assertEquals(200.0, preservedPayment!!.amount, 0.001)
            assertEquals(50.0, preservedPayment.paidAmount, 0.001)

            val preservedTx = migratedDb.paymentDao().getTransactionsByMonthSync("teacher_A", 2026, 8)
            assertEquals(1, preservedTx.size)
            assertEquals(50.0, preservedTx.first().amount, 0.001)

            val feeDao = migratedDb.gradeMonthlyFeeDao()
            feeDao.upsertFee(
                com.example.data.local.entity.GradeMonthlyFeeEntity(
                    teacherId = "teacher_A",
                    gradeId = "grade_v4",
                    organizationId = "org_1",
                    monthlyFee = 150.0,
                    syncStatus = "PENDING",
                    lastError = null,
                    createdAt = 2000L,
                    updatedAt = 2000L
                )
            )
            val savedFee = feeDao.getFeeSync("teacher_A", "grade_v4")
            assertNotNull(savedFee)
            assertEquals(150.0, savedFee!!.monthlyFee, 0.001)
            assertEquals("PENDING", savedFee.syncStatus)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }
}
