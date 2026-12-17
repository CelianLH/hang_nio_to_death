package com.shuto.happyvalley.niopowerswapassist

import com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode
import com.shuto.happyvalley.niopowerswapassist.feature.login.LoginUiState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginModeTest {
    @Test
    fun embeddedModeEnablesSmsWithGeneratedDeviceId() {
        val state = LoginUiState(
            mode = BackendMode.EMBEDDED,
            directDeviceId = "a".repeat(32),
            mobile = "13800138000"
        )
        assertTrue(state.canSendCode)
    }

    @Test
    fun remoteModeNeedsBackendConfig() {
        val state = LoginUiState(
            mode = BackendMode.REMOTE,
            isConfigured = false,
            mobile = "13800138000"
        )
        assertFalse(state.canSendCode)
    }

    @Test
    fun manualModeNeverUsesSms() {
        val state = LoginUiState(
            mode = BackendMode.MANUAL,
            directDeviceId = "a".repeat(32),
            mobile = "13800138000"
        )
        assertFalse(state.canSendCode)
    }
}
