package com.example.data.sync

import android.util.Log
import com.example.BuildConfig
import com.example.data.SupabaseConfigValidator
import java.time.Instant

/**
 * Debug-only safe structured logger for Supabase operations.
 * Strictly forbids logging API keys, Authorization headers, JWTs, refresh tokens,
 * passwords, emails, phone numbers, student names, financial payloads, or private messages.
 */
object SafeSupabaseLogger {
    private val httpStatusRegex = Regex("""\b(400|401|403|404|408|409|413|422|429|500|502|503|504)\b""")
    private val sqlStateRegex = Regex("""\b(42501|42703|42P01|23505|23503|23502|23514|22P02|P0001|PGRST\d{3})\b""", RegexOption.IGNORE_CASE)

    fun extractHttpStatus(rawMessage: String?): Int? {
        if (rawMessage.isNullOrBlank()) return null
        return httpStatusRegex.find(rawMessage)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    fun extractSqlState(rawMessage: String?): String? {
        if (rawMessage.isNullOrBlank()) return null
        return sqlStateRegex.find(rawMessage)?.groupValues?.getOrNull(1)?.uppercase()
    }

    fun buildSafeMetadataLine(
        repository: String,
        operation: String,
        throwable: Throwable?,
        projectRef: String = SupabaseConfigValidator.EXPECTED_PROJECT_REF,
        explicitHttpStatus: Int? = null,
        explicitSqlState: String? = null
    ): String {
        val type = throwable?.javaClass?.simpleName ?: "None"
        val raw = throwable?.message.orEmpty()
        val status = explicitHttpStatus ?: extractHttpStatus(raw)
        val sqlState = explicitSqlState ?: extractSqlState(raw)
        val ts = Instant.now().toString()
        return "repo=$repository op=$operation ref=$projectRef type=$type http=${status ?: "-"} sqlstate=${sqlState ?: "-"} ts=$ts"
    }

    fun logError(
        repository: String,
        operation: String,
        throwable: Throwable?,
        projectRef: String = SupabaseConfigValidator.EXPECTED_PROJECT_REF,
        explicitHttpStatus: Int? = null,
        explicitSqlState: String? = null
    ) {
        if (!BuildConfig.DEBUG) return
        val line = buildSafeMetadataLine(
            repository = repository,
            operation = operation,
            throwable = throwable,
            projectRef = projectRef,
            explicitHttpStatus = explicitHttpStatus,
            explicitSqlState = explicitSqlState
        )
        runCatching { Log.w("MadarSupabase", line) }
    }
}
