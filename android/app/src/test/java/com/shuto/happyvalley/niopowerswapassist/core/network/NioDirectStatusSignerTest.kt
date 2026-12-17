package com.shuto.happyvalley.niopowerswapassist.core.network

import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class NioDirectStatusSignerTest {
    @Test
    fun matchesRustStatusSignatureVector() {
        val config = NioDirectConfig(
            token = "tok",
            vehicleId = "v".repeat(32),
            deviceId = "a".repeat(32),
            appId = "10001",
            appSecret = "0123456789abcdef0123456789abcdef"
        )
        val fields = listOf(
            "offcar_mode_status", "special", "connection", "exterior",
            "position", "soc", "hvac", "door"
        )
        val params = buildList {
            fields.forEach { add(NioDirectSignerParam("field", it)) }
            add(NioDirectSignerParam("lang", "zh-CN"))
            add(NioDirectSignerParam("app_id", config.appId))
            add(NioDirectSignerParam("device_id", config.deviceId))
            add(NioDirectSignerParam("app_ver", config.appVer))
            add(NioDirectSignerParam("region", "cn"))
        }
        val signed = NioDirectSigner.sign(
            base = "https://icar.nio.com",
            method = "GET",
            path = "/api/2/rvs/vehicle/${config.vehicleId}/status",
            params = params,
            form = emptyMap(),
            config = config,
            timestamp = 1_700_000_000L,
            nioKeyCommon = false
        )
        assertEquals("fc4c65d2b2c5fb420845f2584c9f557d", signed.sign)
    }
}
