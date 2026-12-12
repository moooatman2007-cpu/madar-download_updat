package com.example

import com.example.core.model.LessonPayment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartPaymentAmountsTest {

    @Test
    fun unpaidMonthShowsFullRemainingBalance() {
        val payment = LessonPayment(
            studentId = "student-1",
            year = 2026,
            month = 12,
            amount = 250.0,
            paidAmount = 0.0
        )

        assertEquals(250.0, payment.remainingAmount, 0.001)
        assertEquals("UNPAID", payment.paymentStatus)
    }

    @Test
    fun partialPaymentShowsOnlyOutstandingBalance() {
        val payment = LessonPayment(
            studentId = "student-1",
            year = 2026,
            month = 12,
            amount = 250.0,
            paidAmount = 90.0
        )

        assertEquals(160.0, payment.remainingAmount, 0.001)
        assertEquals("PARTIAL", payment.paymentStatus)
    }

    @Test
    fun fullPaymentHasZeroRemainingBalance() {
        val payment = LessonPayment(
            studentId = "student-1",
            year = 2026,
            month = 12,
            amount = 250.0,
            paidAmount = 250.0
        )

        assertEquals(0.0, payment.remainingAmount, 0.001)
        assertEquals("PAID", payment.paymentStatus)
    }

    @Test
    fun overpaidLegacyAmountNeverProducesNegativeRemaining() {
        val payment = LessonPayment(
            studentId = "student-1",
            year = 2026,
            month = 12,
            amount = 250.0,
            paidAmount = 275.0
        )

        assertEquals(0.0, payment.remainingAmount, 0.001)
        assertEquals("PAID", payment.paymentStatus)
        assertTrue(payment.remainingAmount >= 0.0)
    }
}
