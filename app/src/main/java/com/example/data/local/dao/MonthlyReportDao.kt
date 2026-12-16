package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.entity.MonthlyReportEntity

@Dao
interface MonthlyReportDao {
    @Query(
        """
        SELECT * FROM monthly_reports
        WHERE teacherId = :teacherId AND studentId = :studentId
        ORDER BY year DESC, month DESC
        """
    )
    suspend fun getReportsForStudent(teacherId: String, studentId: String): List<MonthlyReportEntity>

    @Query(
        """
        SELECT * FROM monthly_reports
        WHERE teacherId = :teacherId AND studentId = :studentId AND year = :year AND month = :month
        LIMIT 1
        """
    )
    suspend fun getReport(teacherId: String, studentId: String, year: Int, month: Int): MonthlyReportEntity?

    @Query(
        """
        SELECT * FROM monthly_reports
        WHERE teacherId = :teacherId AND studentId = :studentId
        ORDER BY year DESC, month DESC
        LIMIT 1
        """
    )
    suspend fun getLatestReportForStudent(teacherId: String, studentId: String): MonthlyReportEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReport(report: MonthlyReportEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReports(reports: List<MonthlyReportEntity>)

    @Query("DELETE FROM monthly_reports WHERE teacherId = :teacherId")
    suspend fun deleteAllForTeacher(teacherId: String)
}
