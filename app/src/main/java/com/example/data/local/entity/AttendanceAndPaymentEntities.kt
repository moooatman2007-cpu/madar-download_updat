package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "attendance",
    indices = [
        Index(value = ["teacherId", "studentId", "date"], unique = true),
        Index(value = ["teacherId", "date", "groupId"])
    ]
)
data class AttendanceEntity(
    @PrimaryKey val attendanceId: String,
    val studentId: String,
    val teacherId: String,
    val groupId: String?,
    val date: String,
    val status: String,
    val note: String?,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "lesson_payments",
    primaryKeys = ["teacherId", "studentId", "year", "month"],
    indices = [
        Index(value = ["teacherId", "year", "month"]),
        Index(value = ["teacherId", "studentId"])
    ]
)
data class PaymentEntity(
    val paymentId: String,
    val studentId: String,
    val teacherId: String,
    val year: Int,
    val month: Int,
    val amount: Double,
    val isPaid: Boolean,
    val paidAt: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val paidAmount: Double = if (isPaid) amount else 0.0
)

@Entity(
    tableName = "lesson_payment_transactions",
    indices = [
        Index(value = ["teacherId", "year", "month", "paidAt"]),
        Index(value = ["teacherId", "studentId", "year", "month"]),
        Index(value = ["idempotencyKey"], unique = true)
    ]
)
data class PaymentTransactionEntity(
    @PrimaryKey val transactionId: String,
    val teacherId: String,
    val studentId: String,
    val monthlyPaymentId: String?,
    val year: Int,
    val month: Int,
    val amount: Double,
    val paymentMethod: String,
    val note: String?,
    val idempotencyKey: String,
    val paidAt: String,
    val createdAt: Long
)

@Entity(
    tableName = "grade_monthly_fees",
    primaryKeys = ["teacherId", "gradeId"],
    indices = [
        Index(value = ["teacherId"])
    ]
)
data class GradeMonthlyFeeEntity(
    val teacherId: String,
    val gradeId: String,
    val organizationId: String? = null,
    val monthlyFee: Double,
    val syncStatus: String,
    val lastError: String? = null,
    val createdAt: Long,
    val updatedAt: Long
)

