package com.shuto.happyvalley.niopowerswapassist

import com.shuto.happyvalley.niopowerswapassist.core.network.BackendEventStreamClient
import com.shuto.happyvalley.niopowerswapassist.core.security.BackendConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class BackendConfigValidationTest {

    private val validKey64 = "0123456789abcdef".repeat(4)
    private val validControlKey = "c".repeat(48)

    @Test
    fun acceptsValidKeysAndTrimsOuterWhitespaceOrTrailingNewline() {
        val result = BackendConfig.validate(
            baseUrl = "http://192.0.2.10:8080/",
            apiKey = "  $validKey64\n",
            controlKey = "\n$validControlKey  "
        )
        assertTrue(result.isSuccess)
        val cfg = result.getOrThrow()
        assertEquals("http://192.0.2.10:8080", cfg.baseUrl)
        assertEquals(validKey64, cfg.apiKey)
        assertEquals(validControlKey, cfg.controlKey)
        assertTrue(cfg.isConfigured)
        assertTrue(cfg.isControlConfigured)

        val emptyControlResult = BackendConfig.validate(
            baseUrl = "https://nio.example.com",
            apiKey = validKey64,
            controlKey = "   "
        )
        assertTrue(emptyControlResult.isSuccess)
        assertFalse(emptyControlResult.getOrThrow().isControlConfigured)
    }

    @Test
    fun rejectsMultilineSpacesAndNonAsciiInApiKey() {
        val multiline = BackendConfig.validate(
            baseUrl = "http://192.0.2.10:8080",
            apiKey = "$validKey64\n第二行备注文字",
            controlKey = ""
        )
        assertTrue(multiline.isFailure)

        val crlf = BackendConfig.validate(
            baseUrl = "http://192.0.2.10:8080",
            apiKey = "$validKey64\r\nextra_token_text",
            controlKey = ""
        )
        assertTrue(crlf.isFailure)

        val innerSpace = BackendConfig.validate(
            baseUrl = "http://192.0.2.10:8080",
            apiKey = "${"a".repeat(20)} ${"b".repeat(20)}",
            controlKey = ""
        )
        assertTrue(innerSpace.isFailure)

        val nonAscii = BackendConfig.validate(
            baseUrl = "http://192.0.2.10:8080",
            apiKey = "${validKey64.dropLast(2)}中文",
            controlKey = ""
        )
        assertTrue(nonAscii.isFailure)
    }

    @Test
    fun rejectsMultilineSpacesAndNonAsciiInControlKeyAndBaseUrl() {
        val multilineCtrl = BackendConfig.validate(
            baseUrl = "http://192.0.2.10:8080",
            apiKey = validKey64,
            controlKey = "$validControlKey\nextra"
        )
        assertTrue(multilineCtrl.isFailure)

        val spacedCtrl = BackendConfig.validate(
            baseUrl = "http://192.0.2.10:8080",
            apiKey = validKey64,
            controlKey = "${"x".repeat(20)} ${"y".repeat(20)}"
        )
        assertTrue(spacedCtrl.isFailure)

        val nonAsciiCtrl = BackendConfig.validate(
            baseUrl = "http://192.0.2.10:8080",
            apiKey = validKey64,
            controlKey = "${validControlKey}密钥"
        )
        assertTrue(nonAsciiCtrl.isFailure)

        val multilineUrl = BackendConfig.validateBaseUrl("http://192.0.2.10:8080\nextra")
        assertTrue(multilineUrl.isFailure)
    }

    @Test
    fun flagsInvalidPersistedConfigStatesSafely() {
        val newlineKeyConfig = BackendConfig(
            baseUrl = "http://192.0.2.10:8080",
            apiKey = "$validKey64\nextra",
            controlKey = validControlKey
        )
        assertFalse(newlineKeyConfig.isConfigured)
        assertFalse(newlineKeyConfig.isControlConfigured)

        val invalidControlConfig = BackendConfig(
            baseUrl = "http://192.0.2.10:8080",
            apiKey = validKey64,
            controlKey = "$validControlKey\n中文"
        )
        assertTrue(invalidControlConfig.isConfigured)
        assertFalse(invalidControlConfig.isControlConfigured)
    }

    @Test
    fun sanitizesPastedAndHistoricallyStoredSecrets() {
        assertEquals(
            "${validKey64}extra",
            BackendConfig.sanitizeSecretInput("$validKey64\r\nextra\u0000")
        )
        assertTrue(BackendConfig.containsInnerLineBreak("$validKey64\n第二行说明"))
        assertFalse(BackendConfig.containsInnerLineBreak("$validKey64\n"))
        assertEquals(
            validKey64,
            BackendConfig.sanitizeStoredSecret("\n  $validKey64  \r\n第二行说明")
        )
        assertEquals(
            validKey64,
            BackendConfig.sanitizeStoredSecret("  $validKey64\u0007  ")
        )
    }

    @Test
    fun sseBuildRequestRejectsInvalidKeyWithIOExceptionInsteadOfOkHttpCrash() {
        val client = BackendEventStreamClient()
        val badConfig = BackendConfig(
            baseUrl = "http://192.0.2.10:8080",
            apiKey = "$validKey64\nextra"
        )
        var thrown: Throwable? = null
        try {
            client.buildRequest(badConfig, null)
        } catch (t: Throwable) {
            thrown = t
        }
        assertTrue("Expected IOException instead of ${thrown?.javaClass}", thrown is IOException)
    }
}
