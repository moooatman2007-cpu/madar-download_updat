package com.example.data.sync

import com.example.data.local.entity.OutboxEntity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class OutboxErrorKind {
    PERMISSION,
    VALIDATION,
    NETWORK,
    CONFLICT,
    MAX_RETRIES,
    UNKNOWN
}

data class OutboxErrorSummary(
    val kind: OutboxErrorKind,
    val messageAr: String,
    val isManualRetryBlocked: Boolean
)

data class OutboxOperationUiItem(
    val id: String,
    val entityType: String,
    val operationType: String,
    val entityTypeLabelAr: String,
    val operationTypeLabelAr: String,
    val status: String,
    val statusLabelAr: String,
    val createdAt: Long,
    val createdAtFormatted: String,
    val retryCount: Int,
    val maxRetries: Int,
    val errorSummary: OutboxErrorSummary?,
    val canRetry: Boolean
)

object OutboxSyncErrorClassifier {
    const val DEFAULT_MAX_RETRIES = 10

    private val dateTimeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy/MM/dd hh:mm a", Locale("ar"))

    fun isPermissionMessage(message: String): Boolean {
        val m = message.lowercase()
        return m.contains("42501") ||
            m.contains("permission denied") ||
            m.contains("unauthorized") ||
            m.contains("forbidden") ||
            m.contains("row-level security") ||
            m.contains("rls") ||
            m.contains("jwt") ||
            m.contains("not authenticated") ||
            m.contains("securityexception")
    }

    fun isValidationMessage(message: String): Boolean {
        val m = message.lowercase()
        return m.contains("paid_amount") ||
            m.contains("أقل من") ||
            m.contains("cannot reduce") ||
            m.contains("p0001") ||
            m.contains("22p02") ||
            m.contains("23502") ||
            m.contains("23503") ||
            m.contains("23514") ||
            m.contains("invalid") ||
            m.contains("illegalargument") ||
            m.contains("constraint") ||
            m.contains("foreign key") ||
            m.contains("bad request")
    }

    fun isNetworkMessage(message: String): Boolean {
        val m = message.lowercase()
        return m.contains("timeout") ||
            m.contains("timed out") ||
            m.contains("unknownhost") ||
            m.contains("unable to resolve host") ||
            m.contains("connect") ||
            m.contains("network") ||
            m.contains("socket") ||
            m.contains("ioexception") ||
            m.contains("offline") ||
            m.contains("no address associated")
    }

    fun isConflictMessage(message: String): Boolean {
        val m = message.lowercase()
        return m.contains("23505") ||
            m.contains("duplicate key") ||
            m.contains("already exists") ||
            m.contains("conflict") ||
            m.contains("409")
    }

    fun isSerializationMessage(message: String): Boolean {
        val m = message.lowercase()
        return m.contains("unknown key") ||
            m.contains("missing field") ||
            m.contains("jsondecodingexception") ||
            m.contains("serializationexception") ||
            m.contains("unexpected json token")
    }

    /**
     * Classifies an error without ever echoing raw SQL, JSON payloads, student data, or monetary values.
     */
    fun classify(
        rawError: String?,
        retryCount: Int,
        maxRetries: Int = DEFAULT_MAX_RETRIES
    ): OutboxErrorSummary {
        val safeRaw = rawError?.trim().orEmpty()
        return when {
            safeRaw.isNotBlank() && isPermissionMessage(safeRaw) -> OutboxErrorSummary(
                kind = OutboxErrorKind.PERMISSION,
                messageAr = "رفض الخادم العملية بسبب الصلاحيات أو انتهاء الجلسة. سجّل الدخول مجددًا أو راجع صلاحيات الحساب.",
                isManualRetryBlocked = true
            )
            safeRaw.isNotBlank() && isValidationMessage(safeRaw) -> OutboxErrorSummary(
                kind = OutboxErrorKind.VALIDATION,
                messageAr = "البيانات غير متوافقة مع قواعد الحفظ على الخادم. راجع العملية داخل التطبيق قبل إعادة الإرسال.",
                isManualRetryBlocked = true
            )
            safeRaw.isNotBlank() && isSerializationMessage(safeRaw) -> OutboxErrorSummary(
                kind = OutboxErrorKind.UNKNOWN,
                messageAr = "تعذر قراءة رد الخادم لهذه العملية. يمكنك إعادة المحاولة بعد تحديث التطبيق للتحقق من إتمام الحفظ.",
                isManualRetryBlocked = false
            )
            safeRaw.isNotBlank() && isNetworkMessage(safeRaw) -> OutboxErrorSummary(
                kind = OutboxErrorKind.NETWORK,
                messageAr = "تعذر الاتصال بالخادم. تأكد من الإنترنت ثم أعد المحاولة.",
                isManualRetryBlocked = false
            )
            safeRaw.isNotBlank() && isConflictMessage(safeRaw) -> OutboxErrorSummary(
                kind = OutboxErrorKind.CONFLICT,
                messageAr = "تعارضت العملية مع سجل موجود مسبقًا على الخادم. يمكنك إعادة المحاولة للتحقق والمزامنة.",
                isManualRetryBlocked = false
            )
            retryCount >= maxRetries -> OutboxErrorSummary(
                kind = OutboxErrorKind.MAX_RETRIES,
                messageAr = "توقفت العملية بعد $retryCount محاولات متكررة. بعد التأكد من الاتصال يمكنك إعادة المحاولة يدويًا.",
                isManualRetryBlocked = false
            )
            safeRaw.isBlank() -> OutboxErrorSummary(
                kind = OutboxErrorKind.UNKNOWN,
                messageAr = "تعذر إكمال المزامنة لسبب غير محدد. يمكنك المحاولة مرة أخرى.",
                isManualRetryBlocked = false
            )
            else -> OutboxErrorSummary(
                kind = OutboxErrorKind.UNKNOWN,
                messageAr = "حدث خطأ أثناء المزامنة مع الخادم. تحقق من الاتصال ثم أعد المحاولة.",
                isManualRetryBlocked = false
            )
        }
    }

    fun entityLabelAr(entityType: String): String = when (entityType.uppercase()) {
        "GRADE" -> "الصفوف الدراسية"
        "GRADE_MONTHLY_FEE" -> "الرسوم الشهرية للصف"
        "GRADE_FEE_APPLY" -> "تطبيق الرسوم الشهرية"
        "GROUP" -> "المجموعات"
        "GROUP_DAYS" -> "مواعيد المجموعة"
        "LESSON_SESSION" -> "حصص الدروس"
        "STUDENT" -> "الطلاب"
        "ATTENDANCE" -> "الحضور والغياب"
        "RECITATION" -> "التسميع"
        "EXAM" -> "الاختبارات"
        "HOMEWORK" -> "الواجبات"
        "PAYMENT" -> "الاشتراكات"
        "PAYMENT_TRANSACTION" -> "حركة سداد"
        else -> "بيانات المدرس"
    }

    fun operationLabelAr(operationType: String): String = when (operationType.uppercase()) {
        "INSERT" -> "إضافة"
        "UPDATE" -> "تعديل"
        "UPSERT" -> "حفظ"
        "DELETE" -> "حذف"
        "RESTORE" -> "استعادة"
        "SET_FEE" -> "تحديد رسوم"
        "APPLY_TO_PERIOD" -> "تطبيق على الشهر"
        "SET_ACTIVE" -> "تحديث الحالة"
        "REPLACE" -> "تحديث المواعيد"
        else -> "عملية"
    }

    fun statusLabelAr(status: String): String = when (status.uppercase()) {
        "PENDING" -> "بانتظار المزامنة"
        "SYNCING" -> "جارٍ المزامنة"
        "FAILED" -> "متوقفة عن المزامنة"
        "SYNCED" -> "تمت المزامنة"
        else -> status
    }

    fun formatTimestamp(createdAt: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        if (createdAt <= 0L) return "غير محدد"
        return runCatching {
            Instant.ofEpochMilli(createdAt).atZone(zoneId).format(dateTimeFormatter)
        }.getOrDefault("غير محدد")
    }
}

fun OutboxEntity.toSafeUiItem(
    zoneId: ZoneId = ZoneId.systemDefault(),
    maxRetries: Int = OutboxSyncErrorClassifier.DEFAULT_MAX_RETRIES
): OutboxOperationUiItem {
    val isFailed = status.equals("FAILED", ignoreCase = true)
    val summary = if (isFailed || !lastError.isNullOrBlank()) {
        if (lastError == "Recovered after interrupted sync" && !isFailed) {
            OutboxErrorSummary(
                kind = OutboxErrorKind.NETWORK,
                messageAr = "تمت استعادة العملية بعد انقطاع المزامنة السابقة وجارٍ جدولتها.",
                isManualRetryBlocked = false
            )
        } else {
            OutboxSyncErrorClassifier.classify(lastError, retryCount, maxRetries)
        }
    } else {
        null
    }
    return OutboxOperationUiItem(
        id = id,
        entityType = entityType,
        operationType = operationType,
        entityTypeLabelAr = OutboxSyncErrorClassifier.entityLabelAr(entityType),
        operationTypeLabelAr = OutboxSyncErrorClassifier.operationLabelAr(operationType),
        status = status.uppercase(),
        statusLabelAr = OutboxSyncErrorClassifier.statusLabelAr(status),
        createdAt = createdAt,
        createdAtFormatted = OutboxSyncErrorClassifier.formatTimestamp(createdAt, zoneId),
        retryCount = retryCount,
        maxRetries = maxRetries,
        errorSummary = summary,
        canRetry = isFailed && summary?.isManualRetryBlocked != true
    )
}
