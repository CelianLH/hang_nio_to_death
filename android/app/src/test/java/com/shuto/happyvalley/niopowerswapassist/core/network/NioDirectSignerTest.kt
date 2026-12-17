package com.shuto.happyvalley.niopowerswapassist.core.network

import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class NioDirectSignerTest {
    @Test
    fun matchesOfficialCanonicalSigning() {
        val config = NioDirectConfig(
            token = "2.01abc",
            vehicleId = "v",
            deviceId = "d",
            appSecret = "0123456789abcdef0123456789abcdef",
            appVer = "6.9.0"
        )
        val signed = NioDirectSigner.sign(
            base = "https://icar.nio.com",
            method = "GET",
            path = "/api/2/rvs/vehicle/v/status",
            params = listOf(NioDirectSignerParam("field", "soc")),
            form = emptyMap(),
            config = config,
            timestamp = 1700000000
        )
        assertEquals("5ce21da06287c369075b09733c99e17f", signed.sign)
        assertEquals("1700000000", signed.url.queryParameter("timestamp"))
        assertEquals("soc", signed.url.queryParameter("field"))
    }
}
