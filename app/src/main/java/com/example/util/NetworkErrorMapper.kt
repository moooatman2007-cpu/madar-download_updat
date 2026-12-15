package com.example.util

import com.example.data.SupabaseConfigurationException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.channels.UnresolvedAddressException
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLException

fun Throwable.isOfflineOrNetworkError(): Boolean {
    var current: Throwable? = this
    var depth = 0
    while (current != null && depth < 8) {
        if (current is SupabaseConfigurationException) return false
        if (current is UnknownHostException ||
            current is ConnectException ||
            current is SocketTimeoutException ||
            current is SocketException ||
            current is TimeoutException ||
            current is UnresolvedAddressException ||
            current is SSLException ||
            current is IOException
        ) {
            return true
        }
        val text = "${current.message.orEmpty()} ${current.localizedMessage.orEmpty()}".lowercase()
        if (text.contains("unable to resolve host") ||
            text.contains("failed to connect") ||
            text.contains("no address associated with hostname") ||
            text.contains("eai_nodata") ||
            text.contains("econnrefused") ||
            text.contains("enetunreach") ||
            text.contains("network is unreachable") ||
            text.contains("network error") ||
            text.contains("offline") ||
            text.contains("timeout") ||
            text.contains("timed out") ||
            text.contains("connection reset") ||
            text.contains("connection closed") ||
            text.contains("sslhandshake")
        ) {
            return true
        }
        current = current.cause
        depth++
    }
    return false
}

fun Throwable.toArabicErrorMessage(): String {
    if (hasCause<SupabaseConfigurationException>()) {
        return "إعدادات اتصال قاعدة البيانات ناقصة أو غير صالحة."
    }

    val messages = buildString {
        var current: Throwable? = this@toArabicErrorMessage
        var depth = 0
        while (current != null && depth < 8) {
            append(current.message.orEmpty()).append(' ')
            append(current.localizedMessage.orEmpty()).append(' ')
            current = current.cause
            depth++
        }
    }
    val fullText = messages.lowercase()
    val localized = this.localizedMessage ?: ""

    return when {
        fullText.contains("placeholder.supabase.co") ->
            "إعدادات اتصال Supabase غير مضبوطة في هذه النسخة."

        hasCause<SSLException>() ||
            fullText.contains("sslhandshake") ||
            fullText.contains("certpathvalidator") ->
            "تعذر إنشاء اتصال آمن بالخادم. تحقق من الشبكة وتاريخ ووقت الجهاز."

        hasCause<UnknownHostException>() ||
            hasCause<ConnectException>() ||
            hasCause<UnresolvedAddressException>() ||
            fullText.contains("unable to resolve host") ||
            fullText.contains("failed to connect") ||
            fullText.contains("no address associated with hostname") ||
            fullText.contains("network is unreachable") ||
            fullText.contains("offline") ->
            "لا يوجد اتصال بالإنترنت، يرجى التحقق من الشبكة والمحاولة مرة أخرى."

        hasCause<TimeoutException>() ||
            hasCause<SocketTimeoutException>() ||
            fullText.contains("timeout") ||
            fullText.contains("timed out") ->
            "استغرقت العملية وقتًا أطول من المتوقع، يرجى إعادة المحاولة."

        fullText.contains("401") || fullText.contains("jwt expired") || fullText.contains("invalid jwt") ->
            "انتهت الجلسة، يرجى تسجيل الدخول مرة أخرى."

        fullText.contains("403") || fullText.contains("42501") || fullText.contains("row-level security") || fullText.contains("permission denied") ->
            "الصلاحيات غير كافية لتنفيذ هذا الطلب."

        fullText.contains("42703") || fullText.contains("42p01") || fullText.contains("pgrst204") || fullText.contains("pgrst205") || fullText.contains("404") ->
            "تعذر الوصول إلى جدول أو عمود غير متوافق في قاعدة البيانات."

        fullText.contains("429") || fullText.contains("too many requests") || fullText.contains("rate limit") ->
            "تم تجاوز حد الطلبات مؤقتًا، يرجى الانتظار قليلًا والمحاولة مرة أخرى."

        fullText.contains("500") || fullText.contains("502") || fullText.contains("503") || fullText.contains("504") || fullText.contains("internal server error") ->
            "حدث خطأ داخلي في خادم Supabase، يرجى المحاولة لاحقًا."

        isOfflineOrNetworkError() ->
            "تعذر الوصول إلى خادم Supabase، يرجى التحقق من اتصال الإنترنت والمحاولة مرة أخرى."

        fullText.contains("invalid login credentials") ->
            "اسم المستخدم أو كلمة المرور غير صحيحة."

        fullText.contains("user already registered") ->
            "هذا البريد الإلكتروني مسجل بالفعل."

        else ->
            if (localized.isNotBlank() &&
                !localized.contains("Exception") &&
                !localized.contains("http") &&
                !localized.contains("io.ktor") &&
                !localized.contains("Bearer", ignoreCase = true)
            ) {
                localized
            } else {
                "حدث خطأ أثناء الاتصال بالسيرفر، يرجى المحاولة لاحقًا."
            }
    }
}

fun Throwable.isAuthOrForbiddenError(): Boolean {
    var current: Throwable? = this
    var depth = 0
    while (current != null && depth < 8) {
        if (current is SupabaseConfigurationException) return false
        val text = "${current.message.orEmpty()} ${current.localizedMessage.orEmpty()}".lowercase()
        if (text.contains("401") ||
            text.contains("403") ||
            text.contains("42501") ||
            text.contains("unauthorized") ||
            text.contains("forbidden") ||
            text.contains("jwt") ||
            text.contains("token") ||
            text.contains("invalid login") ||
            text.contains("bearer")
        ) {
            return true
        }
        current = current.cause
        depth++
    }
    return false
}

private inline fun <reified T : Throwable> Throwable.hasCause(): Boolean {
    var current: Throwable? = this
    var depth = 0
    while (current != null && depth < 8) {
        if (current is T) return true
        current = current.cause
        depth++
    }
    return false
}
