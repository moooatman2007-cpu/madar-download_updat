package com.example.data.repository

import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.PaymentRecordResult
import com.example.core.model.PaymentReceipt
import com.example.core.model.SmartPaymentCollectionRow
import com.example.core.model.Student
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Bridges the newer smart collection UI to the repository's existing offline-first payment ledger.
 *
 * Every mutation is delegated to PaymentRepository, which persists Room + Outbox atomically.
 * Group operations intentionally report per-student outcomes; they are not represented as one
 * atomic server transaction.
 */
class SmartPaymentsRepositoryAdapter(
    private val paymentRepository: PaymentRepository
) {
    data class OperationSummary(
        val successCount: Int,
        val failedCount: Int,
        val receipts: List<PaymentReceipt> = emptyList()
    )

    suspend fun getCollectionDetails(
        students: List<Student>,
        grades: List<Grade>,
        groups: List<Group>,
        year: Int,
        month: Int
    ): List<SmartPaymentCollectionRow> {
        val activeStudents = students.filter { it.deletedAt == null }
        val payments = paymentRepository.getMonthlyPaymentsList(year, month).associateBy { it.studentId }
        val transactions = paymentRepository.fetchTransactionsByMonth(year, month).getOrDefault(emptyList())
        val transactionsByStudent = transactions.groupBy { it.studentId }
        val gradeNames = grades.associate { it.id to it.name }
        val groupById = groups.associateBy { it.id }
        val currentPeriod = YearMonth.now()

        return activeStudents.sortedBy { it.fullName }.map { student ->
            val payment = payments[student.studentId]
            val studentTransactions = transactionsByStudent[student.studentId].orEmpty()
            val due = payment?.amount ?: 0.0
            val paid = payment?.paidAmount
                ?: studentTransactions.sumOf { it.amount }
            val remaining = (due - paid).coerceAtLeast(0.0)
            val status = when {
                due > 0.0 && remaining <= 0.0001 -> "PAID"
                paid > 0.0001 -> "PARTIAL"
                else -> "UNPAID"
            }
            val period = YearMonth.of(year, month)
            SmartPaymentCollectionRow(
                monthlyPaymentId = payment?.paymentId?.takeIf { it.isNotBlank() },
                teacherId = payment?.teacherId?.ifBlank { student.teacherId.orEmpty() } ?: student.teacherId.orEmpty(),
                studentId = student.studentId,
                fullName = student.fullName,
                studentCode = student.studentCode,
                gradeId = student.gradeId,
                gradeName = gradeNames[student.gradeId].orEmpty(),
                groupId = student.groupId,
                groupName = student.groupId?.let { groupById[it]?.name },
                year = year,
                month = month,
                dueAmount = due,
                paidAmount = paid,
                remainingAmount = remaining,
                paymentStatus = status,
                isOverdue = due > 0.0 && remaining > 0.0001 && period.isBefore(currentPeriod),
                transactionCount = studentTransactions.size,
                transactionTotal = studentTransactions.sumOf { it.amount },
                hasLedgerMismatch = studentTransactions.isNotEmpty() &&
                    kotlin.math.abs(studentTransactions.sumOf { it.amount } - paid) > 0.01,
                hasLegacyStatusMismatch = payment?.isPaid == true && remaining > 0.0001
            )
        }
    }

    suspend fun recordPayment(
        row: SmartPaymentCollectionRow,
        amount: Double,
        paymentMethod: String,
        note: String?
    ): Result<PaymentReceipt> {
        val result = paymentRepository.recordPayment(
            studentId = row.studentId,
            year = row.year,
            month = row.month,
            dueAmount = row.dueAmount,
            amount = amount,
            paymentMethod = paymentMethod,
            note = note
        )
        return result.map { it.toReceipt(row) }
    }

    suspend fun recordGroupPayments(
        selectedRows: List<SmartPaymentCollectionRow>,
        paymentMethod: String
    ): OperationSummary {
        var succeeded = 0
        var failed = 0
        val receipts = mutableListOf<PaymentReceipt>()
        selectedRows.forEach { row ->
            val result = runCatching {
                recordPayment(row, row.remainingAmount, paymentMethod, "تحصيل جماعي")
            }.getOrElse { Result.failure(it) }
            result.fold(
                onSuccess = { succeeded++; receipts += it },
                onFailure = { failed++ }
            )
        }
        return OperationSummary(succeeded, failed, receipts)
    }

    suspend fun setGroupDues(
        students: List<Student>,
        year: Int,
        month: Int,
        dueAmount: Double
    ): OperationSummary {
        var succeeded = 0
        var failed = 0
        students.forEach { student ->
            val result = runCatching {
                paymentRepository.updateMonthlyDue(student.studentId, year, month, dueAmount)
            }.getOrNull()
            if (result?.isSuccess == true) succeeded++ else failed++
        }
        return OperationSummary(succeeded, failed)
    }

    suspend fun getReceipts(row: SmartPaymentCollectionRow): List<PaymentReceipt> {
        val transactions = paymentRepository.fetchTransactionsByMonth(row.year, row.month).getOrThrow()
            .filter { it.studentId == row.studentId }
            .sortedWith(compareBy({ it.paidAt }, { it.createdAt }))
        var runningTotal = 0.0
        return transactions.map { transaction ->
            runningTotal += transaction.amount
            val balance = (row.dueAmount - runningTotal).coerceAtLeast(0.0)
            PaymentReceipt(
                transactionId = transaction.transactionId,
                receiptNumber = receiptNumber(transaction.transactionId),
                teacherId = transaction.teacherId,
                studentId = transaction.studentId,
                fullName = row.fullName,
                studentCode = row.studentCode,
                gradeId = row.gradeId,
                gradeName = row.gradeName,
                groupId = row.groupId,
                groupName = row.groupName,
                year = transaction.year,
                month = transaction.month,
                dueAmount = row.dueAmount,
                transactionAmount = transaction.amount,
                totalPaidToDate = runningTotal,
                currentRemainingAmount = balance,
                balanceAfter = balance,
                paymentMethod = transaction.paymentMethod,
                note = transaction.note,
                paidAt = transaction.paidAt,
                createdAt = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(
                    Instant.ofEpochMilli(transaction.createdAt).atOffset(ZoneOffset.UTC)
                ),
                isPendingSync = transaction.isPendingSync
            )
        }
    }

    private fun PaymentRecordResult.toReceipt(row: SmartPaymentCollectionRow): PaymentReceipt =
        PaymentReceipt(
            transactionId = transaction.transactionId,
            receiptNumber = receiptNumber(transaction.transactionId),
            teacherId = transaction.teacherId,
            studentId = transaction.studentId,
            fullName = row.fullName,
            studentCode = row.studentCode,
            gradeId = row.gradeId,
            gradeName = row.gradeName,
            groupId = row.groupId,
            groupName = row.groupName,
            year = transaction.year,
            month = transaction.month,
            dueAmount = payment.amount,
            transactionAmount = transaction.amount,
            totalPaidToDate = payment.paidAmount,
            currentRemainingAmount = payment.remainingAmount,
            balanceAfter = payment.remainingAmount,
            paymentMethod = transaction.paymentMethod,
            note = transaction.note,
            paidAt = transaction.paidAt,
            createdAt = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(
                Instant.ofEpochMilli(transaction.createdAt).atOffset(ZoneOffset.UTC)
            ),
            isPendingSync = isPendingSync
        )

    private fun receiptNumber(transactionId: String): String =
        "LP-${transactionId.replace("-", "").uppercase(Locale.ROOT)}"
}
