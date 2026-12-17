package com.shuto.happyvalley.niopowerswapassist.core.security

import com.shuto.happyvalley.niopowerswapassist.BuildConfig

data class NioDirectConfig(
    val token: String = "",
    val vehicleId: String = "",
    val deviceId: String = "",
    val appId: String = "10001",
    val appSecret: String = DEFAULT_SECRET,
    val identityDigest: String = "",
    val appVer: String = DEFAULT_APP_VER,
    val hashType: String = "md5",
    val displayName: String = "我的蔚来",
    val modelType: String? = null,
    val imageUrl: String? = null,
    val modelTypeYear: String = "G1.2",
    val modelSeries: String = "",
    val carOptionsJson: String = "",
    val garageCustomOptionsJson: String = "",
    val garageCustomLocked: Boolean = false,
    val targetBatteryCapLevel: Int = 1,
    val controlPin: String = "",
    val enabled: Boolean = false
) {
    val isConfigured: Boolean
        get() = token.isNotBlank() && vehicleId.isNotBlank() && deviceId.isNotBlank()

    /** NIO signs/receives the token exactly as issued; never append padding. */
    val paddedToken: String
        get() = token.trim()

    companion object {
        val DEFAULT_SECRET: String get() = BuildConfig.NIO_APP_SECRET
        const val DEFAULT_APP_VER = "6.9.0"

        fun cleanToken(raw: String): String = raw.trim()
            .removePrefix("Bearer ")
            .removePrefix("bearer ")
            .filterNot { it.isISOControl() || it.isWhitespace() }

        fun cleanHex(raw: String, length: Int = 32): String =
            raw.trim().filter { it.isLetterOrDigit() }.lowercase().take(length)

        fun cleanDeviceId(raw: String): String =
            raw.trim().filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(64)

        fun cleanVehicleId(raw: String): String =
            raw.trim().filter { it.isLetterOrDigit() }.lowercase().take(64)
    }
}
