package com.shuto.happyvalley.niopowerswapassist.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualStationTest {
    @Test
    fun parsesCurlUrlAndHeaders() {
        val parsed = CurlCommandParser.parse(
            "curl 'https://app.nio.com/nio/app/bff/map/resources/v1/swap/PS-NIO-ABC123?foo=bar' \\\n" +
                "  -H 'Authorization: Bearer token-value' -H 'X-Test: yes'"
        )
        assertEquals("app.nio.com", parsed.url.host)
        assertEquals("PS-NIO-ABC123", NioSwapRequestSigner.stationIdFrom(parsed.url))
        assertEquals("Bearer token-value", parsed.headers["Authorization"])
        assertEquals("yes", parsed.headers["X-Test"])
    }

    @Test
    fun refreshesTimestampAndSign() {
        val parsed = CurlCommandParser.parse(
            "curl 'https://app.nio.com/nio/app/bff/map/resources/v1/swap/PS-NIO-ABC123?b=2&a=1&sign=old&timestamp=1' " +
                "-H 'Authorization: Bearer token-value'"
        )
        val signed = NioSwapRequestSigner.signedUrl(parsed.url, parsed.headers, timestamp = 1700000000)
        assertEquals("1700000000", signed.queryParameter("timestamp"))
        val sign = signed.queryParameter("sign")
        assertEquals("b58128cf272bcb9521d77cc7a4edd6bf", sign)
        assertEquals(null, signed.queryParameterValues("sign")?.drop(1)?.firstOrNull())
        assertEquals("1", signed.queryParameter("a"))
        assertEquals("2", signed.queryParameter("b"))
    }

    @Test
    fun rejectsNonHttpsCurl() {
        val error = runCatching { CurlCommandParser.parse("curl 'http://example.com/a'") }.exceptionOrNull()
        assertTrue(error is ManualStationException)
    }

    @Test
    fun stationIdsMustBeValidated() {
        val parsed = CurlCommandParser.parse("curl 'https://app.nio.com/nio/app/bff/map/resources/v1/swap/PS-NIO-BAD/..'")
        assertEquals(null, NioSwapRequestSigner.stationIdFrom(parsed.url))
    }
}
