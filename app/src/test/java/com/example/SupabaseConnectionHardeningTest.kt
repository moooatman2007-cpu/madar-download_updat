package com.example

import com.example.data.SupabaseClientProvider
import com.example.data.SupabaseConfigValidator
import com.example.data.SupabaseConfigurationException
import com.example.data.SupabaseKeyKind
import com.example.data.sync.NetworkCapabilitiesValidator
import com.example.data.sync.NetworkStatusSnapshot
import com.example.data.sync.SafeSupabaseLogger
import com.example.ui.diagnostics.ConnectionDiagnosticsEngine
import com.example.ui.diagnostics.DiagnosticCheckStatus
import com.example.ui.diagnostics.DiagnosticsHttpProbe
import com.example.ui.diagnostics.OfflineDiagnosticState
import com.example.ui.diagnostics.ProbeHttpResponse
import com.example.util.isAuthOrForbiddenError
import com.example.util.isOfflineOrNetworkError
import com.example.util.toArabicErrorMessage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Base64
import javax.net.ssl.SSLHandshakeException

class SupabaseConnectionHardeningTest {

    private val expectedRef = SupabaseConfigValidator.EXPECTED_PROJECT_REF
    private val validUrl = SupabaseConfigValidator.EXPECTED_URL
    private val validEdgeUrl = SupabaseConfigValidator.EXPECTED_EDGE_URL
    private val validPublishableKey = "sb_publishable_testkey1234567890"

    private fun fakeJwt(payloadJson: String): String {
        val header = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray())
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString(payloadJson.toByteArray())
        return "$header.$payload.fakesignature"
    }

    @After
    fun tearDown() {
        SupabaseClientProvider.endpointConfigOverrideForTesting = null
    }

    @Test
    fun configValidatorAcceptsValidPublishableKeyAndExpectedProject() {
        val result = SupabaseConfigValidator.validate(
            supabaseUrl = validUrl,
            supabaseKey = validPublishableKey,
            supabaseEdgeUrl = validEdgeUrl
        )
        assertTrue(result.isValid)
        assertEquals(expectedRef, result.projectRef)
        assertTrue(result.urlMatchesExpected)
        assertEquals(SupabaseKeyKind.PUBLISHABLE, result.keyKind)
        assertFalse(result.maskedKey.contains("testkey1234567890"))
        assertTrue(result.isEdgeUrlValid)
        assertTrue(result.errorsAr.isEmpty())
    }

    @Test
    fun configValidatorAcceptsLegacyAnonJwtForExpectedProject() {
        val anonJwt = fakeJwt("""{"role":"anon","ref":"$expectedRef"}""")
        val result = SupabaseConfigValidator.validate(
            supabaseUrl = validUrl,
            supabaseKey = anonJwt,
            supabaseEdgeUrl = validEdgeUrl
        )
        assertTrue(result.isValid)
        assertEquals(SupabaseKeyKind.LEGACY_ANON, result.keyKind)
        assertFalse(result.maskedKey.contains("fakesignature"))
    }

    @Test
    fun configValidatorRejectsWrongUrlMismatchedRefPlaceholderMissingAndSecretKeys() {
        val wrongHost = SupabaseConfigValidator.validate("https://example.com", validPublishableKey, validEdgeUrl)
        assertFalse(wrongHost.isValid)
        assertTrue(wrongHost.errorCodes.contains("INVALID_URL_HOST"))

        val wrongRef = SupabaseConfigValidator.validate(
            "https://otherproject.supabase.co",
            validPublishableKey,
            "https://otherproject.supabase.co/functions/v1"
        )
        assertFalse(wrongRef.isValid)
        assertTrue(wrongRef.errorCodes.contains("PROJECT_REF_MISMATCH"))

        val missingKey = SupabaseConfigValidator.validate(validUrl, "", validEdgeUrl)
        assertFalse(missingKey.isValid)
        assertTrue(missingKey.errorCodes.contains("MISSING_KEY"))

        val placeholder = SupabaseConfigValidator.validate(
            "https://placeholder.supabase.co",
            "placeholder-key",
            "https://placeholder.supabase.co/functions/v1"
        )
        assertFalse(placeholder.isValid)
        assertTrue(placeholder.errorCodes.contains("PLACEHOLDER_URL"))
        assertTrue(placeholder.errorCodes.contains("PLACEHOLDER_KEY"))
        assertTrue(placeholder.errorCodes.contains("PLACEHOLDER_EDGE_URL"))

        val secretKey = SupabaseConfigValidator.validate(validUrl, "sb_secret_supersecret", validEdgeUrl)
        assertFalse(secretKey.isValid)
        assertTrue(secretKey.errorCodes.contains("SECRET_KEY_REJECTED"))

        val serviceRoleJwt = fakeJwt("""{"role":"service_role","ref":"$expectedRef"}""")
        val serviceRoleResult = SupabaseConfigValidator.validate(validUrl, serviceRoleJwt, validEdgeUrl)
        assertFalse(serviceRoleResult.isValid)
        assertTrue(serviceRoleResult.errorCodes.contains("SECRET_KEY_REJECTED"))

        val wrongJwtRef = fakeJwt("""{"role":"anon","ref":"otherref"}""")
        val wrongJwtRefResult = SupabaseConfigValidator.validate(validUrl, wrongJwtRef, validEdgeUrl)
        assertFalse(wrongJwtRefResult.isValid)
        assertTrue(wrongJwtRefResult.errorCodes.contains("KEY_PROJECT_REF_MISMATCH"))

        val badEdgePath = SupabaseConfigValidator.validate(validUrl, validPublishableKey, validUrl)
        assertFalse(badEdgePath.isValid)
        assertTrue(badEdgePath.errorCodes.contains("INVALID_EDGE_PATH"))
    }

    @Test
    fun supabaseClientProviderRefusesToInitializeWithMissingOrPlaceholderConfig() {
        SupabaseClientProvider.endpointConfigOverrideForTesting =
            SupabaseClientProvider.EndpointConfigOverride(
                supabaseUrl = "",
                edgeFunctionUrl = "",
                publishableKey = ""
            )

        assertFalse(SupabaseClientProvider.isConfigured())
        var threw = false
        try {
            SupabaseClientProvider.client
        } catch (e: SupabaseConfigurationException) {
            threw = true
            assertFalse(e.isOfflineOrNetworkError())
            assertFalse(e.isAuthOrForbiddenError())
            assertTrue(e.toArabicErrorMessage().contains("إعدادات"))
        }
        assertTrue("Expected SupabaseConfigurationException when config is missing", threw)
    }

    @Test
    fun networkCapabilitiesValidatorRequiresBothInternetAndValidated() {
        assertFalse(NetworkCapabilitiesValidator.isValidatedInternet(hasInternet = false, hasValidated = false))
        assertFalse(NetworkCapabilitiesValidator.isValidatedInternet(hasInternet = true, hasValidated = false))
        assertFalse(NetworkCapabilitiesValidator.isValidatedInternet(hasInternet = false, hasValidated = true))
        assertTrue(NetworkCapabilitiesValidator.isValidatedInternet(hasInternet = true, hasValidated = true))
    }

    @Test
    fun networkErrorMapperDistinguishesDnsTimeoutSsl401403404429And500() {
        assertTrue(UnknownHostException("Unable to resolve host").toArabicErrorMessage().contains("إنترنت"))
        assertTrue(SocketTimeoutException("timeout").toArabicErrorMessage().contains("وقتًا"))
        assertTrue(SSLHandshakeException("SSL handshake failed").toArabicErrorMessage().contains("آمن"))
        assertTrue(RuntimeException("HTTP 401 jwt expired").toArabicErrorMessage().contains("الجلسة"))
        assertTrue(RuntimeException("HTTP 403 42501 row-level security").toArabicErrorMessage().contains("الصلاحيات"))
        assertTrue(RuntimeException("42703 column does not exist").toArabicErrorMessage().contains("جدول أو عمود"))
        assertTrue(RuntimeException("HTTP 429 too many requests").toArabicErrorMessage().contains("حد الطلبات"))
        assertTrue(RuntimeException("HTTP 500 internal server error").toArabicErrorMessage().contains("داخلي"))
    }

    @Test
    fun safeSupabaseLoggerNeverLeaksSecretsOrPii() {
        val secretEx = RuntimeException("403 42501 Bearer eyJhbGciOiJIUzI1NiJ9.secret email=test@example.com phone=01012345678")
        val line = SafeSupabaseLogger.buildSafeMetadataLine(
            repository = "SupabaseTeacherRepository",
            operation = "fetchCurrentTeacher",
            throwable = secretEx
        )
        assertTrue(line.contains("http=403"))
        assertTrue(line.contains("sqlstate=42501"))
        assertTrue(line.contains("ref=$expectedRef"))
        assertFalse(line.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(line.contains("test@example.com"))
        assertFalse(line.contains("01012345678"))
    }

    @Test
    fun diagnosticsEngineClassifiesAuthHealthAndPostgrestResponses() = runBlocking {
        val validConfig = SupabaseConfigValidator.validate(validUrl, validPublishableKey, validEdgeUrl)
        val offlineState = OfflineDiagnosticState(0, 0, 0, null, isTeacherScoped = true)

        fun engineWith(
            authResp: ProbeHttpResponse,
            dbResp: ProbeHttpResponse,
            config: com.example.data.SupabaseConfigValidationResult = validConfig
        ) = ConnectionDiagnosticsEngine(
            httpProbe = object : DiagnosticsHttpProbe {
                override suspend fun get(url: String, headers: Map<String, String>): ProbeHttpResponse =
                    if (url.contains("/auth/v1/health")) authResp else dbResp
            },
            configProvider = { config },
            baseUrlProvider = { validUrl },
            publishableKeyProvider = { validPublishableKey },
            networkSnapshotProvider = { NetworkStatusSnapshot(true, true) },
            currentUserIdProvider = { "teacher-123" },
            hasStoredSessionProvider = { true },
            accessTokenProvider = { "valid-access-token" },
            isSessionExpiredProvider = { false },
            offlineStateProvider = { offlineState }
        )

        // 1. Success with 1 row
        val okReport = engineWith(
            authResp = ProbeHttpResponse(200, """{"version":"v2"}"""),
            dbResp = ProbeHttpResponse(200, """[{"id":"teacher-123","account_status":"active"}]""")
        ).runDiagnostics()
        assertEquals(DiagnosticCheckStatus.OK, okReport.auth.authServiceStatus)
        assertEquals(DiagnosticCheckStatus.OK, okReport.database.status)
        assertEquals(1, okReport.database.rowCount)

        // 2. Success with 0 rows
        val emptyReport = engineWith(
            authResp = ProbeHttpResponse(200),
            dbResp = ProbeHttpResponse(200, "[]")
        ).runDiagnostics()
        assertEquals(DiagnosticCheckStatus.WARNING, emptyReport.database.status)
        assertEquals(0, emptyReport.database.rowCount)

        // 3. 401
        val r401 = engineWith(ProbeHttpResponse(200), ProbeHttpResponse(401)).runDiagnostics()
        assertEquals(DiagnosticCheckStatus.ERROR, r401.database.status)
        assertEquals(401, r401.database.httpStatus)

        // 4. 403 / RLS
        val r403 = engineWith(ProbeHttpResponse(200), ProbeHttpResponse(403, """{"code":"42501"}""")).runDiagnostics()
        assertEquals(DiagnosticCheckStatus.ERROR, r403.database.status)
        assertEquals("42501", r403.database.sqlState)

        // 5. 404 / Missing column 42703
        val r404 = engineWith(ProbeHttpResponse(200), ProbeHttpResponse(404)).runDiagnostics()
        assertEquals(DiagnosticCheckStatus.ERROR, r404.database.status)

        val r42703 = engineWith(ProbeHttpResponse(200), ProbeHttpResponse(400, """{"code":"42703"}""")).runDiagnostics()
        assertEquals(DiagnosticCheckStatus.ERROR, r42703.database.status)
        assertEquals("42703", r42703.database.sqlState)

        // 6. 429 & 500
        assertEquals(DiagnosticCheckStatus.WARNING, engineWith(ProbeHttpResponse(200), ProbeHttpResponse(429)).runDiagnostics().database.status)
        assertEquals(DiagnosticCheckStatus.ERROR, engineWith(ProbeHttpResponse(200), ProbeHttpResponse(500)).runDiagnostics().database.status)

        // 7. Timeout
        val rTimeout = engineWith(
            ProbeHttpResponse(-1, error = SocketTimeoutException("timed out")),
            ProbeHttpResponse(-1, error = SocketTimeoutException("timed out"))
        ).runDiagnostics()
        assertEquals(DiagnosticCheckStatus.ERROR, rTimeout.auth.authServiceStatus)
        assertEquals(DiagnosticCheckStatus.ERROR, rTimeout.database.status)

        // 8. Invalid config stops probes immediately without calling httpProbe
        var called = false
        val stoppedReport = ConnectionDiagnosticsEngine(
            httpProbe = object : DiagnosticsHttpProbe {
                override suspend fun get(url: String, headers: Map<String, String>): ProbeHttpResponse {
                    called = true
                    return ProbeHttpResponse(200)
                }
            },
            configProvider = { SupabaseConfigValidator.validate("", "", "") },
            offlineStateProvider = { offlineState }
        ).runDiagnostics()
        assertFalse(called)
        assertEquals(DiagnosticCheckStatus.ERROR, stoppedReport.auth.authServiceStatus)
        assertEquals(DiagnosticCheckStatus.ERROR, stoppedReport.database.status)
    }
}
