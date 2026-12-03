package com.example

import com.example.data.SupabaseClientProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SupabaseEdgeFunctionUrlTest {

    private val baseProjectUrl = "https://oknpfsvmopdsgsfbbdcs.supabase.co"

    @Before
    fun resetOverridesBefore() {
        SupabaseClientProvider.endpointConfigOverrideForTesting = null
    }

    @After
    fun resetOverridesAfter() {
        SupabaseClientProvider.endpointConfigOverrideForTesting = null
    }

    @Test
    fun testWorkerUrlResolvedWhenConfiguredUrlPointsToWahaSession() {
        // Bug reproduction: When configured URL in .env is explicitly the waha-session URL
        val configuredUrl = "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/waha-session"

        val workerUrl = SupabaseClientProvider.resolveEdgeFunctionUrl(
            configuredUrl = configuredUrl,
            baseUrl = baseProjectUrl,
            functionName = "studentmanager-notification-worker"
        )

        assertEquals(
            "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/studentmanager-notification-worker",
            workerUrl
        )
    }

    @Test
    fun testWahaSessionUrlResolvedWhenConfiguredUrlPointsToWahaSession() {
        val configuredUrl = "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/waha-session"

        val sessionUrl = SupabaseClientProvider.resolveEdgeFunctionUrl(
            configuredUrl = configuredUrl,
            baseUrl = baseProjectUrl,
            functionName = "waha-session"
        )

        assertEquals(
            "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/waha-session",
            sessionUrl
        )
    }

    @Test
    fun testUrlsResolvedWhenConfiguredUrlIsStandardBaseEndpoint() {
        val configuredUrl = "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1"

        val workerUrl = SupabaseClientProvider.resolveEdgeFunctionUrl(
            configuredUrl = configuredUrl,
            baseUrl = baseProjectUrl,
            functionName = "studentmanager-notification-worker"
        )
        val sessionUrl = SupabaseClientProvider.resolveEdgeFunctionUrl(
            configuredUrl = configuredUrl,
            baseUrl = baseProjectUrl,
            functionName = "waha-session"
        )
        val webhookUrl = SupabaseClientProvider.resolveEdgeFunctionUrl(
            configuredUrl = configuredUrl,
            baseUrl = baseProjectUrl,
            functionName = "waha-webhook"
        )

        assertEquals(
            "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/studentmanager-notification-worker",
            workerUrl
        )
        assertEquals(
            "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/waha-session",
            sessionUrl
        )
        assertEquals(
            "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/waha-webhook",
            webhookUrl
        )
    }

    @Test
    fun testUrlsResolvedWithTrailingSlashInConfiguredUrl() {
        val configuredUrl = "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/"

        val workerUrl = SupabaseClientProvider.resolveEdgeFunctionUrl(
            configuredUrl = configuredUrl,
            baseUrl = baseProjectUrl,
            functionName = "studentmanager-notification-worker"
        )

        assertEquals(
            "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/studentmanager-notification-worker",
            workerUrl
        )
    }

    @Test
    fun testFallbackToBaseUrlWhenConfiguredUrlIsBlankOrPlaceholder() {
        val workerUrlFromBlank = SupabaseClientProvider.resolveEdgeFunctionUrl(
            configuredUrl = "",
            baseUrl = baseProjectUrl,
            functionName = "studentmanager-notification-worker"
        )
        val workerUrlFromPlaceholder = SupabaseClientProvider.resolveEdgeFunctionUrl(
            configuredUrl = "https://placeholder.supabase.co/functions/v1",
            baseUrl = baseProjectUrl,
            functionName = "studentmanager-notification-worker"
        )

        assertEquals(
            "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/studentmanager-notification-worker",
            workerUrlFromBlank
        )
        assertEquals(
            "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/studentmanager-notification-worker",
            workerUrlFromPlaceholder
        )
    }

    @Test
    fun testSanitizesLeadingAndTrailingSlashesInFunctionName() {
        val configuredUrl = "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/waha-session"

        val workerUrl = SupabaseClientProvider.resolveEdgeFunctionUrl(
            configuredUrl = configuredUrl,
            baseUrl = baseProjectUrl,
            functionName = "/studentmanager-notification-worker/"
        )

        assertEquals(
            "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/studentmanager-notification-worker",
            workerUrl
        )
    }

    @Test
    fun testReturnsBaseFunctionsUrlWhenFunctionNameIsBlank() {
        val configuredUrl = "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/waha-session"

        val baseEndpoint = SupabaseClientProvider.resolveEdgeFunctionUrl(
            configuredUrl = configuredUrl,
            baseUrl = baseProjectUrl,
            functionName = ""
        )

        assertEquals(
            "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1",
            baseEndpoint
        )
    }

    @Test
    fun testLiveGetEdgeFunctionUrlProvidesExpectedEndpoints() {
        // Explicit non-secret unit configuration so URL resolution is tested through
        // SupabaseClientProvider.baseUrl + getEdgeFunctionUrl(...) without requiring a local .env file.
        SupabaseClientProvider.endpointConfigOverrideForTesting = SupabaseClientProvider.EndpointConfigOverride(
            supabaseUrl = "$baseProjectUrl/",
            edgeFunctionUrl = "$baseProjectUrl/functions/v1/waha-session"
        )

        val workerUrl = SupabaseClientProvider.getEdgeFunctionUrl("studentmanager-notification-worker")
        val sessionUrl = SupabaseClientProvider.getEdgeFunctionUrl("waha-session")
        val webhookUrl = SupabaseClientProvider.getEdgeFunctionUrl("waha-webhook")

        val expectedBase = "${SupabaseClientProvider.baseUrl}/functions/v1"

        assertEquals(baseProjectUrl, SupabaseClientProvider.baseUrl)
        assertTrue(SupabaseClientProvider.baseUrl.startsWith("https://"))
        assertFalse(SupabaseClientProvider.baseUrl.contains("placeholder", ignoreCase = true))

        assertEquals(
            "$expectedBase/studentmanager-notification-worker",
            workerUrl
        )
        assertEquals(
            "$expectedBase/waha-session",
            sessionUrl
        )
        assertEquals(
            "$expectedBase/waha-webhook",
            webhookUrl
        )
    }

    @Test
    fun testResolveBaseUrlExposesPlaceholderWhenUnconfiguredInsteadOfMaskingMissingEnv() {
        assertEquals("https://placeholder.supabase.co", SupabaseClientProvider.resolveBaseUrl(""))
        assertEquals(
            "https://placeholder.supabase.co",
            SupabaseClientProvider.resolveBaseUrl("https://placeholder.supabase.co")
        )
        assertEquals(baseProjectUrl, SupabaseClientProvider.resolveBaseUrl(" $baseProjectUrl/ "))
    }
}
