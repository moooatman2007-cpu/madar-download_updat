package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.data.local.entity.AttendanceEntity
import com.example.data.local.entity.GradeMonthlyFeeEntity
import com.example.data.local.entity.PaymentEntity
import com.example.data.local.entity.PaymentTransactionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AttendanceDao {
    @Query("SELECT * FROM attendance WHERE teacherId = :teacherId AND studentId = :studentId ORDER BY date DESC")
    fun getAttendanceByStudent(teacherId: String, studentId: String): Flow<List<AttendanceEntity>>

    @Query("SELECT * FROM attendance WHERE teacherId = :teacherId AND studentId = :studentId AND date >= :startDate AND date <= :endDate ORDER BY date DESC")
    fun getAttendanceByStudentAndRange(teacherId: String, studentId: String, startDate: String, endDate: String): Flow<List<AttendanceEntity>>

    @Query("SELECT * FROM attendance WHERE teacherId = :teacherId AND studentId = :studentId ORDER BY date DESC")
    suspend fun getAttendanceByStudentSync(teacherId: String, studentId: String): List<AttendanceEntity>

    @Query("SELECT * FROM attendance WHERE teacherId = :teacherId AND studentId = :studentId AND date = :date LIMIT 1")
    suspend fun getAttendanceByDateSync(teacherId: String, studentId: String, date: String): AttendanceEntity?

    @Query("SELECT * FROM attendance WHERE teacherId = :teacherId AND date = :date AND (:groupId IS NULL OR groupId = :groupId OR groupId IS NULL) ORDER BY updatedAt DESC")
    suspend fun getAttendanceByDateAndGroupSync(teacherId: String, date: String, groupId: String?): List<AttendanceEntity>

    @Query("SELECT * FROM attendance WHERE teacherId = :teacherId ORDER BY date DESC")
    fun getAllAttendanceByTeacher(teacherId: String): Flow<List<AttendanceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttendance(entity: AttendanceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttendance(entities: List<AttendanceEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSingleAttendance(entity: AttendanceEntity)

    @Query("DELETE FROM attendance WHERE teacherId = :teacherId AND studentId = :studentId AND date = :date")
    suspend fun deleteByStudentAndDate(teacherId: String, studentId: String, date: String)

    @Transaction
    suspend fun reconcileAttendance(teacherId: String, entity: AttendanceEntity) {
        deleteByStudentAndDate(teacherId, entity.studentId, entity.date)
        upsertAttendance(entity.copy(teacherId = teacherId, attendanceId = entity.attendanceId.ifBlank { "${entity.studentId}_${entity.date}" }))
    }

    @Query("DELETE FROM attendance WHERE teacherId = :teacherId AND attendanceId = :attendanceId")
    suspend fun deleteAttendanceById(teacherId: String, attendanceId: String)
}

@Dao
interface PaymentDao {
    @Query("SELECT * FROM lesson_payments WHERE teacherId = :teacherId AND year = :year AND month = :month")
    fun getPaymentsByMonth(teacherId: String, year: Int, month: Int): Flow<List<PaymentEntity>>

    @Query("SELECT * FROM lesson_payments WHERE teacherId = :teacherId")
    fun observeAllPaymentsByTeacher(teacherId: String): Flow<List<PaymentEntity>>

    @Query("SELECT * FROM lesson_payments WHERE teacherId = :teacherId AND studentId = :studentId ORDER BY year DESC, month DESC")
    fun getPaymentsByStudent(teacherId: String, studentId: String): Flow<List<PaymentEntity>>

    @Query("SELECT * FROM lesson_payments WHERE teacherId = :teacherId AND year = :year AND month = :month")
    suspend fun getPaymentsByMonthSync(teacherId: String, year: Int, month: Int): List<PaymentEntity>

    @Query("SELECT * FROM lesson_payments WHERE teacherId = :teacherId AND studentId = :studentId ORDER BY year DESC, month DESC")
    suspend fun getPaymentsByStudentSync(teacherId: String, studentId: String): List<PaymentEntity>

    @Query("SELECT * FROM lesson_payments WHERE teacherId = :teacherId AND studentId = :studentId AND year = :year AND month = :month LIMIT 1")
    suspend fun getPaymentSync(teacherId: String, studentId: String, year: Int, month: Int): PaymentEntity?

    @Query("SELECT * FROM lesson_payments WHERE teacherId = :teacherId AND studentId = :studentId AND year = :year AND month = :month LIMIT 1")
    suspend fun getPaymentForStudentSync(teacherId: String, studentId: String, year: Int, month: Int): PaymentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPayments(entities: List<PaymentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSinglePayment(entity: PaymentEntity)

    @Query("SELECT * FROM lesson_payment_transactions WHERE teacherId = :teacherId AND year = :year AND month = :month ORDER BY paidAt DESC")
    fun getTransactionsByMonth(teacherId: String, year: Int, month: Int): Flow<List<PaymentTransactionEntity>>

    @Query("SELECT * FROM lesson_payment_transactions WHERE teacherId = :teacherId AND studentId = :studentId ORDER BY paidAt DESC")
    fun getTransactionsByStudent(teacherId: String, studentId: String): Flow<List<PaymentTransactionEntity>>

    @Query("SELECT * FROM lesson_payment_transactions WHERE teacherId = :teacherId AND year = :year AND month = :month ORDER BY paidAt DESC")
    suspend fun getTransactionsByMonthSync(teacherId: String, year: Int, month: Int): List<PaymentTransactionEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTransaction(entity: PaymentTransactionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTransaction(entity: PaymentTransactionEntity)

    @Query("DELETE FROM lesson_payments WHERE teacherId = :teacherId")
    suspend fun deletePaymentsByTeacher(teacherId: String)
}

@Dao
interface GradeMonthlyFeeDao {
    @Query("SELECT * FROM grade_monthly_fees WHERE teacherId = :teacherId")
    fun observeFeesByTeacher(teacherId: String): Flow<List<GradeMonthlyFeeEntity>>

    @Query("SELECT * FROM grade_monthly_fees WHERE teacherId = :teacherId")
    suspend fun getFeesByTeacherSync(teacherId: String): List<GradeMonthlyFeeEntity>

    @Query("SELECT * FROM grade_monthly_fees WHERE teacherId = :teacherId AND gradeId = :gradeId LIMIT 1")
    suspend fun getFeeSync(teacherId: String, gradeId: String): GradeMonthlyFeeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFee(entity: GradeMonthlyFeeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFees(entities: List<GradeMonthlyFeeEntity>)

    @Query("UPDATE grade_monthly_fees SET syncStatus = :syncStatus, lastError = :lastError, updatedAt = :updatedAt WHERE teacherId = :teacherId AND gradeId = :gradeId")
    suspend fun updateSyncState(
        teacherId: String,
        gradeId: String,
        syncStatus: String,
        lastError: String?,
        updatedAt: Long
    )

    @Query("DELETE FROM grade_monthly_fees WHERE teacherId = :teacherId")
    suspend fun deleteByTeacher(teacherId: String)
}

