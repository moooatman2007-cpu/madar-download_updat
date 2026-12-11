package com.example

import com.example.core.model.LessonPayment
import com.example.core.model.Student
import com.example.data.repository.MockPaymentRepository
import com.example.data.repository.SmartPaymentsRepositoryAdapter
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartPaymentsRepositoryAdapterTest {

    @Test
    fun getCollectionDetailsBuildsStudentRowsFromOfflineFirstLedger() = runTest {
        val student = Student(
            studentId = "student-1",
            studentCode = "S-001",
            fullName = "طالب تجريبي",
            gradeId = "grade-1",
            teacherId = "mock-teacher-id"
        )
        val repository = MockPaymentRepository(
            initialPayments = listOf(
                LessonPayment(
                    paymentId = "payment-1",
                    studentId = student.studentId,
                    teacherId = "mock-teacher-id",
                    year = 2026,
                    month = 12,
                    amount = 100.0,
                    paidAmount = 25.0,
                    isPaid = false
                )
            )
        )
        val adapter = SmartPaymentsRepositoryAdapter(repository)

        val row = adapter.getCollectionDetails(
            students = listOf(student),
            grades = emptyList(),
            groups = emptyList(),
            year = 2026,
            month = 12
        ).single()

        assertEquals(student.studentId, row.studentId)
        assertEquals(100.0, row.dueAmount, 0.001)
        assertEquals(25.0, row.paidAmount, 0.001)
        assertEquals(75.0, row.remainingAmount, 0.001)
        assertEquals("PARTIAL", row.paymentStatus)
    }

    @Test
    fun recordPaymentCreatesReceiptAndUpdatesRemainingBalance() = runTest {
        val student = Student(
            studentId = "student-2",
            studentCode = "S-002",
            fullName = "طالب آخر",
            gradeId = "grade-1",
            teacherId = "mock-teacher-id"
        )
        val repository = MockPaymentRepository(
            initialPayments = listOf(
                LessonPayment(
                    paymentId = "payment-2",
                    studentId = student.studentId,
                    teacherId = "mock-teacher-id",
                    year = 2026,
                    month = 12,
                    amount = 100.0,
                    paidAmount = 20.0,
                    isPaid = false
                )
            )
        )
        val adapter = SmartPaymentsRepositoryAdapter(repository)
        val row = adapter.getCollectionDetails(listOf(student), emptyList(), emptyList(), 2026, 12).single()

        val receipt = adapter.recordPayment(row, 30.0, "cash", "دفعة اختبار").getOrThrow()

        assertEquals(30.0, receipt.transactionAmount, 0.001)
        assertEquals(50.0, receipt.totalPaidToDate, 0.001)
        assertEquals(50.0, receipt.balanceAfter, 0.001)
        assertTrue(receipt.receiptNumber.startsWith("MAD-"))
        assertEquals(50.0, repository.getPaymentForStudent(student.studentId, 2026, 12)!!.remainingAmount, 0.001)
    }

    @Test
    fun groupDuesAreAppliedIndividuallyAndResultsAreCounted() = runTest {
        val students = listOf(
            Student(studentId = "student-3", fullName = "أ", gradeId = "grade-1", teacherId = "mock-teacher-id"),
            Student(studentId = "student-4", fullName = "ب", gradeId = "grade-1", teacherId = "mock-teacher-id")
        )
        val adapter = SmartPaymentsRepositoryAdapter(MockPaymentRepository())

        val result = adapter.setGroupDues(students, 2026, 12, 150.0)

        assertEquals(2, result.successCount)
        assertEquals(0, result.failedCount)
    }
}
