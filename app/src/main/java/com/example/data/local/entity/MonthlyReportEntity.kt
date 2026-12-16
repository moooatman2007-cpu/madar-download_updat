package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import com.example.core.model.MonthlyReport

@Entity(
    tableName = "monthly_reports",
    primaryKeys = ["teacherId", "studentId", "year", "month"],
    indices = [
        Index(value = ["teacherId", "studentId"]),
        Index(value = ["teacherId", "year", "month"])
    ]
)
data class MonthlyReportEntity(
    val teacherId: String,
    val studentId: String,
    val year: Int,
    val month: Int,
    val reportId: String,
    val teacherNote: String,
    val createdAt: Long,
    val updatedAt: Long,
    val cachedAt: Long = System.currentTimeMillis()
) {
    fun toMonthlyReport(): MonthlyReport = MonthlyReport(
        reportId = reportId,
        studentId = studentId,
        month = month,
        year = year,
        teacherNote = teacherNote,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    companion object {
        fun fromModel(teacherId: String, report: MonthlyReport): MonthlyReportEntity =
            MonthlyReportEntity(
                teacherId = teacherId,
                studentId = report.studentId,
                year = report.year,
                month = report.month,
                reportId = report.reportId,
                teacherNote = report.teacherNote,
                createdAt = report.createdAt,
                updatedAt = report.updatedAt,
                cachedAt = System.currentTimeMillis()
            )
    }
}
