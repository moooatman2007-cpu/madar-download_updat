package com.example

import com.example.data.repository.buildNotificationWorkerRequest
import com.example.data.repository.sanitizeNotificationWorkerErrorBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NotificationWorkerRequestTest {

    @Test
    fun requestUsesUserJwtAndPublishableKeyInSeparateHeaders() {
        val request = buildNotificationWorkerRequest(
            workerUrl = "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/studentmanager-notification-worker",
            accessToken = "test.user.jwt",
            publishableKey = "sb_publishable_test_key",
            eventType = " MONTHLY_REPORT "
        )

        assertEquals("POST", request.method)
        assertEquals(
            "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/studentmanager-notification-worker",
            request.url.toString()
        )
        assertEquals("Bearer test.user.jwt", request.header("Authorization"))
        assertEquals("sb_publishable_test_key", request.header("apikey"))
        assertEquals("application/json", request.header("Accept"))

        val buffer = Buffer()
        request.body!!.writeTo(buffer)
        assertEquals("""{"event_type":"MONTHLY_REPORT"}""", buffer.readUtf8())
    }

    @Test
    fun requestWithoutEventTypeSendsEmptyJsonObject() {
        val request = buildNotificationWorkerRequest(
            workerUrl = "https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/studentmanager-notification-worker",
            accessToken = "test.user.jwt",
            publishableKey = "sb_publishable_test_key",
            eventType = null
        )

        val buffer = Buffer()
        request.body!!.writeTo(buffer)
        assertEquals("{}", buffer.readUtf8())
    }

    @Test
    fun diagnosticBodyRedactsJwtBearerAndSupabaseKeys() {
        val raw = """{"message":"bad request","authorization":"Bearer abc.def.ghi","token":"eyJhbGci.eyJzdWI.signature","key":"sb_publishable_123456"}"""

        val safe = sanitizeNotificationWorkerErrorBody(raw)

        assertFalse(safe.contains("abc.def.ghi"))
        assertFalse(safe.contains("eyJhbGci.eyJzdWI.signature"))
        assertFalse(safe.contains("sb_publishable_123456"))
        assertEquals(true, safe.contains("[REDACTED]"))
    }
}
