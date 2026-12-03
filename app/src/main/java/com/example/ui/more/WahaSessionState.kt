package com.example.ui.more

import org.json.JSONObject
import java.util.Locale

object WahaSessionNormalizer {
    const val STATUS_CONNECTED = "CONNECTED"
    const val STATUS_WORKING = "WORKING"
    const val STATUS_SCAN_QR_CODE = "SCAN_QR_CODE"
    const val STATUS_STARTING = "STARTING"
    const val STATUS_STOPPED = "STOPPED"
    const val STATUS_DISCONNECTED = "DISCONNECTED"
    const val STATUS_NOT_FOUND = "NOT_FOUND"
    const val STATUS_FAILED = "FAILED"
    const val STATUS_UNAUTHORIZED = "UNAUTHORIZED"
    const val STATUS_NETWORK_ERROR = "NETWORK_ERROR"

    fun normalize(
        rawStatus: String?,
        whatsappConnected: Boolean = false,
        reachable: Boolean = true
    ): String? {
        if (!reachable) return STATUS_NETWORK_ERROR

        val cleaned = rawStatus
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) && !it.all(Char::isDigit) }
            ?.uppercase(Locale.US)

        return when (cleaned) {
            STATUS_CONNECTED, STATUS_WORKING -> STATUS_CONNECTED
            STATUS_SCAN_QR_CODE -> STATUS_SCAN_QR_CODE
            STATUS_STARTING -> STATUS_STARTING
            STATUS_STOPPED -> STATUS_STOPPED
            STATUS_DISCONNECTED -> STATUS_DISCONNECTED
            STATUS_NOT_FOUND -> STATUS_NOT_FOUND
            STATUS_FAILED -> STATUS_FAILED
            STATUS_UNAUTHORIZED -> STATUS_UNAUTHORIZED
            STATUS_NETWORK_ERROR -> STATUS_NETWORK_ERROR
            null -> if (whatsappConnected) STATUS_CONNECTED else null
            else -> if (whatsappConnected) STATUS_CONNECTED else cleaned
        }
    }

    fun extractStatusFromJson(
        resJson: JSONObject?,
        defaultIfConnected: String? = null
    ): String? {
        if (resJson == null) return null
        val reachable = if (resJson.has("reachable")) resJson.optBoolean("reachable", true) else true
        val whatsappConnected = resJson.optBoolean("whatsapp_connected", false)

        val sessionStatus = resJson.optString("session_status", "")
            .takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }

        val rawStatusField = if (resJson.has("status") && !resJson.isNull("status")) {
            val rawVal = resJson.opt("status")
            if (rawVal is String) rawVal else null
        } else {
            null
        }

        val normalized = normalize(
            rawStatus = sessionStatus ?: rawStatusField,
            whatsappConnected = whatsappConnected,
            reachable = reachable
        )
        return normalized ?: if (reachable && whatsappConnected) defaultIfConnected ?: STATUS_CONNECTED else null
    }

    fun isConnected(status: String?): Boolean {
        val upper = status?.trim()?.uppercase(Locale.US) ?: return false
        return upper == STATUS_CONNECTED || upper == STATUS_WORKING
    }

    fun isWaitingForPairing(status: String?): Boolean {
        val upper = status?.trim()?.uppercase(Locale.US) ?: return false
        return upper == STATUS_SCAN_QR_CODE || upper == STATUS_STARTING
    }

    fun isError(status: String?): Boolean {
        val upper = status?.trim()?.uppercase(Locale.US) ?: return false
        return upper == STATUS_FAILED || upper == STATUS_UNAUTHORIZED || upper == STATUS_NETWORK_ERROR
    }

    fun isStoppedOrDisconnectedState(status: String?): Boolean {
        val upper = status?.trim()?.uppercase(Locale.US) ?: return false
        return upper == STATUS_STOPPED || upper == STATUS_DISCONNECTED || upper == STATUS_NOT_FOUND
    }

    fun formatArabicSubtitle(
        status: String?,
        connectedPhone: String?,
        statusError: String?
    ): String {
        if (!statusError.isNullOrBlank() && !isConnected(status)) {
            return "تعذر التحقق من الاتصال • اضغط لإعادة المحاولة"
        }
        return when (status?.trim()?.uppercase(Locale.US)) {
            STATUS_CONNECTED, STATUS_WORKING -> {
                "واتساب متصل (${connectedPhone ?: "جاهز"}) • إدارة الحساب"
            }
            STATUS_STARTING -> "جاري تشغيل جلسة واتساب..."
            STATUS_SCAN_QR_CODE -> "في انتظار إكمال الربط..."
            STATUS_STOPPED, STATUS_DISCONNECTED, STATUS_NOT_FOUND -> "غير متصل • اضغط لربط حسابك"
            STATUS_FAILED -> "تعذر تشغيل جلسة واتساب • اضغط للمحاولة"
            STATUS_UNAUTHORIZED -> "انتهت الجلسة • يرجى تسجيل الدخول"
            STATUS_NETWORK_ERROR -> "تعذر الاتصال بخادم واتساب • اضغط للمحاولة"
            else -> "ربط حسابك لإشعارات الرسائل والتقارير"
        }
    }
}
