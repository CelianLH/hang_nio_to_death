package com.shuto.happyvalley.niopowerswapassist.core.network

import org.junit.Assert.assertEquals
import org.junit.Test

class NioLoginSignerTest {
    @Test
    fun matchesOfficialBackendVector() {
        val device = "a".repeat(32)
        val query = linkedMapOf(
            "app_id" to "10002",
            "region" to "cn",
            "lang" to "zh-CN",
            "app_ver" to "6.9.0",
            "timestamp" to "1700000000",
            "device_id" to device
        )
        val form = linkedMapOf(
            "classifier" to "login",
            "client_id" to device,
            "country_code" to "86",
            "device_id" to device,
            "mobile" to "IPPex/GQGfxQsJle8zdUaQ==",
            "nonce" to "A".repeat(32),
            "terminal" to """{"model":"iPad","name":"iPad"}"""
        )
        assertEquals(
            "962bf54bd43c41ebc93bb6fbcbbcb93c",
            NioLoginSigner.sign("/n/a/user/encryption/access/verification_code", query, form)
        )
    }
}
