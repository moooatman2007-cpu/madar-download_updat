package com.example.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class GradeMonthlyFeeSyncStatus {
    SYNCED,
    PENDING,
    FAILED;

    companion object {
        fun fromRaw(raw: String?): GradeMonthlyFeeSyncStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SYNCED
    }
}

data class GradeMonthlyFee(
    val teacherId: String,
    val gradeId: String,
    val organizationId: String? = null,
    val monthlyFee: Double = 0.0,
    val syncStatus: GradeMonthlyFeeSyncStatus = GradeMonthlyFeeSyncStatus.SYNCED,
    val lastError: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
data class SupabaseGradeMonthlyFeeDto(
    @SerialName("id") val id: String? = null,
    @SerialName("teacher_id") val teacherId: String,
    @SerialName("grade_id") val gradeId: String,
    @SerialName("organization_id") val organizationId: String? = null,
    @SerialName("monthly_fee") val monthlyFee: Double = 0.0,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
) {
    fun toDomain(): GradeMonthlyFee = GradeMonthlyFee(
        teacherId = teacherId,
        gradeId = gradeId,
        organizationId = organizationId,
        monthlyFee = monthlyFee,
        syncStatus = GradeMonthlyFeeSyncStatus.SYNCED,
        lastError = null,
        createdAt = parseFeeIsoToMillis(createdAt),
        updatedAt = parseFeeIsoToMillis(updatedAt)
    )
}

@Serializable
data class SetGradeMonthlyFeeRpcRequest(
    @SerialName("p_teacher_id") val teacherId: String,
    @SerialName("p_grade_id") val gradeId: String,
    @SerialName("p_monthly_fee") val monthlyFee: Double
)

@Serializable
data class EnsureTeacherMonthlyDuesRpcRequest(
    @SerialName("p_teacher_id") val teacherId: String,
    @SerialName("p_year") val year: Int,
    @SerialName("p_month") val month: Int
)

data class EnsureDuesResult(
    val year: Int,
    val month: Int,
    val createdCount: Int = 0,
    val isSyncedFromCloud: Boolean = false
)

data class ApplyGradeFeeResult(
    val year: Int,
    val month: Int,
    val createdCount: Int = 0,
    val updatedCount: Int = 0,
    val retainedCount: Int = 0,
    val isSyncedFromCloud: Boolean = false
)

@Serializable
data class ApplyGradeMonthlyFeeToPeriodRpcRequest(
    @SerialName("p_teacher_id") val teacherId: String,
    @SerialName("p_grade_id") val gradeId: String,
    @SerialName("p_year") val year: Int,
    @SerialName("p_month") val month: Int,
    @SerialName("p_monthly_fee") val monthlyFee: Double
)

private fun parseFeeIsoToMillis(isoString: String?): Long {
    if (isoString.isNullOrBlank()) return System.currentTimeMillis()
    return try {
        java.time.OffsetDateTime.parse(isoString).toInstant().toEpochMilli()
    } catch (_: Exception) {
        try {
            java.time.Instant.parse(isoString).toEpochMilli()
        } catch (_: Exception) {
            System.currentTimeMillis()
        }
    }
}
