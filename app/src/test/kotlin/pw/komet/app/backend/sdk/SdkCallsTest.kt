package pw.komet.app.backend.sdk

import kolibri.sdk.KolibriException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.ApiError

class SdkCallsTest {
    private fun failure(code: String, delivery: String) =
        sdkFailure(KolibriException(code, "", delivery, null, "ksdk_messages_send_draft"))

    @Test
    fun aProtocolFailureIsUncertainUnlessTheSdkRuledOutSending() {
        for (delivery in listOf("confirmed", "unknown", "other")) {
            val failure = failure("protocol", delivery)
            assertEquals(ApiError.MalformedResponse, failure.error)
            assertTrue(failure.unknownDelivery)
        }
        assertFalse(failure("protocol", "not_sent").unknownDelivery)
    }

    @Test
    fun otherFailuresStillFollowTheDeliveryFlagAndKeepTheirServerText() {
        assertTrue(failure("timeout", "unknown").unknownDelivery)
        assertFalse(failure("timeout", "confirmed").unknownDelivery)
        assertFalse(failure("not_connected", "not_sent").unknownDelivery)
        val refusal = sdkFailure(KolibriException(
            "server", "", "confirmed", null, "ksdk_messages_send_draft",
            serverKey = "refused", serverMessage = "Not allowed",
        ))
        assertFalse(refusal.unknownDelivery)
        assertEquals(ApiError.Server("Not allowed", "refused"), refusal.error)
    }
}
