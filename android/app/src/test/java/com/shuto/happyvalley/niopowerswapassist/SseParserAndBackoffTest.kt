package com.shuto.happyvalley.niopowerswapassist

import com.shuto.happyvalley.niopowerswapassist.core.network.BackendEventReconnectPolicy
import com.shuto.happyvalley.niopowerswapassist.core.network.ServerSentEventParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SseParserAndBackoffTest {

    @Test
    fun parsesMultilineEventWithIdAndRetry() {
        val parser = ServerSentEventParser()
        assertNull(parser.consume(": keepalive"))
        assertNull(parser.consume("id: 42"))
        assertNull(parser.consume("event: vehicle_changed"))
        assertNull(parser.consume("retry: 4500"))
        assertNull(parser.consume("data: {\"soc\":88"))
        assertNull(parser.consume("data: }"))

        val event = parser.consume("")
        assertNotNull(event)
        assertEquals("42", event!!.id)
        assertEquals("vehicle_changed", event.name)
        assertEquals("{\"soc\":88\n}", event.data)
        assertEquals(4500, event.retryMilliseconds)
    }

    @Test
    fun ignoresIdContainingNullByteAndDefaultsEventName() {
        val parser = ServerSentEventParser()
        parser.consume("id: bad\u0000id")
        parser.consume("data: ping")
        val event = parser.consume("")
        assertNotNull(event)
        assertNull(event!!.id)
        assertEquals("message", event.name)
        assertEquals("ping", event.data)
    }

    @Test
    fun reconnectPolicyRespectsBoundsAndServerRetry() {
        assertEquals(800L, BackendEventReconnectPolicy.delayMillis(0, null, 0.5))
        assertEquals(1200L, BackendEventReconnectPolicy.delayMillis(0, null, 1.5))
        assertEquals(5000L, BackendEventReconnectPolicy.delayMillis(0, 5000, 1.0))
        assertEquals(30_000L, BackendEventReconnectPolicy.delayMillis(10, null, 1.2))
    }
}
