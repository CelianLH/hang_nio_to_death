package com.shuto.happyvalley.niopowerswapassist.core.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.ThemeMode
import com.shuto.happyvalley.niopowerswapassist.core.domain.RangeDisplayMode
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.BottomNavStyle
import com.shuto.happyvalley.niopowerswapassist.core.domain.SavedRoutePreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URI

private val Context.assistDataStore: DataStore<Preferences> by preferencesDataStore(name = "nio_assist_prefs")

data class BackendConfig(
    val baseUrl: String = DEFAULT_BASE_URL,
    val apiKey: String = "",
    val controlKey: String = "",
    val allowInsecureTls: Boolean = false
) {
    val isConfigured: Boolean
        get() = validateBaseUrl(baseUrl).isSuccess &&
            validateSecretKey(apiKey, "API Key", allowEmpty = false).isSuccess

    val isControlConfigured: Boolean
        get() = isConfigured &&
            controlKey.trim().isNotEmpty() &&
            validateSecretKey(controlKey, "车控 Key", allowEmpty = false).isSuccess

    companion object {
        const val DEFAULT_BASE_URL = ""

        fun sanitizeSecretInput(raw: String): String =
            raw.filterNot { it == '\r' || it == '\n' || it.isISOControl() }

        fun containsInnerLineBreak(raw: String): Boolean =
            raw.trim().any { it == '\r' || it == '\n' }

        fun sanitizeStoredSecret(raw: String): String {
            val candidate = if (raw.any { it == '\r' || it == '\n' }) {
                raw.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
            } else {
                raw.trim()
            }
            return candidate.filterNot { it.isISOControl() }
        }

        fun validateSecretKey(raw: String, label: String, allowEmpty: Boolean): Result<String> {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                return if (allowEmpty) {
                    Result.success("")
                } else {
                    Result.failure(IllegalArgumentException("$label 长度应为 32–512 字符"))
                }
            }
            if (trimmed.any { it.isWhitespace() || it.isISOControl() }) {
                return Result.failure(IllegalArgumentException("$label 不能包含空格、换行或控制字符，请检查粘贴内容"))
            }
            if (trimmed.any { it !in '\u0021'..'\u007e' }) {
                return Result.failure(IllegalArgumentException("$label 仅支持可见英文、数字或符号（不能包含中文或不可见字符）"))
            }
            if (trimmed.length !in 32..512) {
                val suffix = if (allowEmpty) "（留空表示禁用车控）" else ""
                return Result.failure(IllegalArgumentException("$label 长度应为 32–512 字符$suffix"))
            }
            return Result.success(trimmed)
        }

        fun validate(
            baseUrl: String,
            apiKey: String,
            controlKey: String,
            allowInsecureTls: Boolean = false
        ): Result<BackendConfig> {
            val normalizedUrl = validateBaseUrl(baseUrl).getOrElse { return Result.failure(it) }
            val validatedKey = validateSecretKey(apiKey, "API Key", allowEmpty = false)
                .getOrElse { return Result.failure(it) }
            val validatedControl = validateSecretKey(controlKey, "车控 Key", allowEmpty = true)
                .getOrElse { return Result.failure(it) }
            return Result.success(
                BackendConfig(
                    baseUrl = normalizedUrl,
                    apiKey = validatedKey,
                    controlKey = validatedControl,
                    allowInsecureTls = allowInsecureTls
                )
            )
        }

        fun validateBaseUrl(raw: String): Result<String> {
            val trimmed = raw.trim().replace(Regex("/+$"), "")
            if (trimmed.any { it.isWhitespace() || it.isISOControl() }) {
                return Result.failure(IllegalArgumentException("后端地址不能包含空格或换行符"))
            }
            val uri = try {
                URI(trimmed)
            } catch (_: Throwable) {
                return Result.failure(IllegalArgumentException("请输入有效的 HTTP/HTTPS 后端地址"))
            }
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") {
                return Result.failure(IllegalArgumentException("后端地址必须以 http:// 或 https:// 开头"))
            }
            if (uri.host.isNullOrBlank() || uri.userInfo != null || uri.query != null || uri.fragment != null) {
                return Result.failure(IllegalArgumentException("后端地址格式无效（不能包含用户名、查询参数或片段）"))
            }
            return Result.success(trimmed)
        }
    }
}

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val bottomNavStyle: BottomNavStyle = BottomNavStyle.LIQUID_GLASS,
    val selectedStationId: String = "",
    val preferredBatteryType: String = "全部",
    val routePresets: List<SavedRoutePreset> = emptyList(),
    val rangeDisplayMode: RangeDisplayMode = RangeDisplayMode.STANDARD,
    val lastCheckInBeijingDay: String = "",
    val swapReminderEnabled: Boolean = false
)

private val routePresetJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

class BackendConfigStore(
    private val context: Context,
    private val cipher: SecretCipher = AndroidKeystoreCipher()
) {
    private object Keys {
        val BASE_URL = stringPreferencesKey("backend_base_url")
        val API_KEY_ENC = stringPreferencesKey("backend_api_key_enc")
        val CONTROL_KEY_ENC = stringPreferencesKey("backend_control_key_enc")
        val THEME_MODE = stringPreferencesKey("ui_theme_mode")
        val BOTTOM_NAV_STYLE = stringPreferencesKey("ui_bottom_nav_style")
        val SELECTED_STATION_ID = stringPreferencesKey("selected_station_id")
        val PREFERRED_BATTERY_TYPE = stringPreferencesKey("preferred_battery_type")
        val ROUTE_PRESETS = stringPreferencesKey("saved_route_presets")
        val RANGE_DISPLAY_MODE = stringPreferencesKey("range_display_mode")
        val LAST_CHECK_IN_BEIJING_DAY = stringPreferencesKey("last_check_in_beijing_day")
        val ALLOW_INSECURE_TLS = stringPreferencesKey("allow_insecure_tls")
        val SWAP_REMINDER_ENABLED = stringPreferencesKey("swap_reminder_enabled")
        val DIRECT_TOKEN_ENC = stringPreferencesKey("direct_nio_token_enc")
        val DIRECT_VEHICLE_ID = stringPreferencesKey("direct_nio_vehicle_id")
        val DIRECT_DEVICE_ID = stringPreferencesKey("direct_nio_device_id")
        val DIRECT_LOGIN_CLIENT_ID = stringPreferencesKey("direct_login_client_id")
        val DIRECT_DEVICE_CUSTOM = booleanPreferencesKey("direct_device_custom")
        val DIRECT_APP_ID = stringPreferencesKey("direct_nio_app_id")
        val DIRECT_MODEL_TYPE = stringPreferencesKey("direct_nio_model_type")
        val DIRECT_IMAGE_URL = stringPreferencesKey("direct_nio_image_url")
        val DIRECT_MODEL_YEAR = stringPreferencesKey("direct_nio_model_year")
        val DIRECT_MODEL_SERIES = stringPreferencesKey("direct_nio_model_series")
        val DIRECT_CAR_OPTIONS = stringPreferencesKey("direct_nio_car_options")
        val DIRECT_GARAGE_OPTIONS = stringPreferencesKey("direct_nio_garage_options")
        val DIRECT_GARAGE_LOCKED = booleanPreferencesKey("direct_nio_garage_locked")
        val DIRECT_BATTERY_LEVEL = intPreferencesKey("direct_nio_battery_level")
        val DIRECT_DEVICE_ID_ENC = stringPreferencesKey("direct_nio_device_id_enc")
        val DIRECT_SECRET_ENC = stringPreferencesKey("direct_nio_secret_enc")
        val DIRECT_IDENTITY_ENC = stringPreferencesKey("direct_nio_identity_enc")
        val DIRECT_APP_VER = stringPreferencesKey("direct_nio_app_ver")
        val DIRECT_HASH_TYPE = stringPreferencesKey("direct_nio_hash_type")
        val DIRECT_CONTROL_PIN_ENC = stringPreferencesKey("direct_nio_control_pin_enc")
        val DIRECT_DISPLAY_NAME = stringPreferencesKey("direct_nio_display_name")
        val DIRECT_ENABLED = stringPreferencesKey("direct_nio_enabled")
        val BACKEND_MODE = stringPreferencesKey("backend_mode")
    }

    val configFlow: Flow<BackendConfig> = context.assistDataStore.data.map { prefs ->
        decodeConfig(prefs)
    }

    val backendModeFlow: Flow<BackendMode> = context.assistDataStore.data.map { prefs ->
        decodeBackendMode(prefs)
    }

    val directConfigFlow: Flow<NioDirectConfig> = context.assistDataStore.data.map { prefs ->
        decodeDirectConfig(prefs)
    }

    val preferencesFlow: Flow<UserPreferences> = context.assistDataStore.data.map { prefs ->
        UserPreferences(
            themeMode = ThemeMode.fromKey(prefs[Keys.THEME_MODE]),
            bottomNavStyle = BottomNavStyle.fromKey(prefs[Keys.BOTTOM_NAV_STYLE]),
            selectedStationId = prefs[Keys.SELECTED_STATION_ID].orEmpty(),
            preferredBatteryType = prefs[Keys.PREFERRED_BATTERY_TYPE] ?: "全部",
            routePresets = decodeRoutePresets(prefs[Keys.ROUTE_PRESETS]),
            rangeDisplayMode = RangeDisplayMode.fromKey(prefs[Keys.RANGE_DISPLAY_MODE]),
            lastCheckInBeijingDay = prefs[Keys.LAST_CHECK_IN_BEIJING_DAY].orEmpty(),
            swapReminderEnabled = prefs[Keys.SWAP_REMINDER_ENABLED] == "true"
        )
    }

    suspend fun currentConfig(): BackendConfig = decodeConfig(context.assistDataStore.data.first())

    suspend fun currentPreferences(): UserPreferences = preferencesFlow.first()

    suspend fun currentDirectConfig(): NioDirectConfig = decodeDirectConfig(context.assistDataStore.data.first())

    /**
     * Stable device identity for in-app SMS login. Prefer the official identity
     * embedded in client.p12, then any previously stored value, then generate.
     * Persisted independently of Token/Vehicle ID so the user never has to type it.
     */
    suspend fun ensureEmbeddedDeviceId(preferredCertificateId: String? = null): String {
        val prefs = context.assistDataStore.data.first()
        val existing = prefs[Keys.DIRECT_DEVICE_ID]?.takeIf { it.length == 32 }
        val direct = decodeDirectConfig(prefs).deviceId.takeIf { it.length == 32 }
        val cert = preferredCertificateId?.takeIf { it.length == 32 }
        val custom = prefs[Keys.DIRECT_DEVICE_CUSTOM] == true
        // Default to the embedded official device identity; only an explicit
        // reset opts into a locally generated identity.
        val deviceId = if (custom && existing != null) existing else cert ?: direct ?: existing
            ?: java.util.UUID.randomUUID().toString().replace("-", "").take(32)
        if (prefs[Keys.DIRECT_DEVICE_ID] != deviceId) {
            context.assistDataStore.edit { it[Keys.DIRECT_DEVICE_ID] = deviceId }
        }
        return deviceId
    }

    suspend fun embeddedLoginClientId(): String =
        context.assistDataStore.data.first()[Keys.DIRECT_LOGIN_CLIENT_ID]
            .orEmpty()
            .filter { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }

    suspend fun setEmbeddedLoginClientId(clientId: String) {
        val normalized = clientId.trim()
            .filter { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }
        context.assistDataStore.edit { it[Keys.DIRECT_LOGIN_CLIENT_ID] = normalized }
    }

    suspend fun setEmbeddedDeviceId(deviceId: String): String {
        val normalized = NioDirectConfig.cleanDeviceId(deviceId)
        require(normalized.length == 32) { "Device ID 必须为 32 位" }
        context.assistDataStore.edit {
            it[Keys.DIRECT_DEVICE_ID] = normalized
            it[Keys.DIRECT_DEVICE_CUSTOM] = false
        }
        return normalized
    }

    suspend fun resetEmbeddedDeviceId(): String {
        val deviceId = java.util.UUID.randomUUID().toString().replace("-", "").take(32)
        context.assistDataStore.edit {
            it[Keys.DIRECT_DEVICE_ID] = deviceId
            it[Keys.DIRECT_DEVICE_CUSTOM] = true
        }
        return deviceId
    }

    suspend fun currentBackendMode(): BackendMode =
        decodeBackendMode(context.assistDataStore.data.first())

    suspend fun setBackendMode(mode: BackendMode) {
        context.assistDataStore.edit { prefs ->
            prefs[Keys.BACKEND_MODE] = mode.key
            // Keep the legacy direct flag in sync so older code paths cannot
            // accidentally keep two sources active.
            // Both in-app modes use the direct NIO transport. The manual mode
            // simply uses a pasted token instead of the embedded SMS login.
            prefs[Keys.DIRECT_ENABLED] = if (mode == BackendMode.REMOTE) "false" else "true"
        }
    }

    suspend fun setDirectControlPin(rawPin: String) {
        val pin = rawPin.trim().filter { it.isDigit() }
        require(pin.isEmpty() || pin.length in 4..8) { "车控 PIN 应为 4–8 位数字" }
        context.assistDataStore.edit {
            if (pin.isEmpty()) it.remove(Keys.DIRECT_CONTROL_PIN_ENC)
            else it[Keys.DIRECT_CONTROL_PIN_ENC] = cipher.encrypt(pin)
        }
    }

    suspend fun saveDirectConfig(config: NioDirectConfig): Result<NioDirectConfig> {
        val normalized = config.copy(
            token = NioDirectConfig.cleanToken(config.token),
            vehicleId = NioDirectConfig.cleanVehicleId(config.vehicleId),
            deviceId = NioDirectConfig.cleanDeviceId(config.deviceId),
            appId = config.appId.trim().ifBlank { "10001" },
            modelType = config.modelType?.trim()?.takeIf { it.isNotBlank() },
            imageUrl = config.imageUrl?.trim()?.takeIf { it.isNotBlank() },
            modelTypeYear = config.modelTypeYear.trim().ifBlank { "G1.2" },
            targetBatteryCapLevel = config.targetBatteryCapLevel.coerceIn(1, 8),
            appSecret = NioDirectConfig.cleanHex(config.appSecret).ifBlank { NioDirectConfig.DEFAULT_SECRET },
            identityDigest = config.identityDigest.trim(),
            appVer = config.appVer.trim().ifBlank { NioDirectConfig.DEFAULT_APP_VER },
            hashType = if (config.hashType.equals("sha256", true)) "sha256" else "md5",
            displayName = config.displayName.trim().ifBlank { "我的蔚来" }
        )
        if (normalized.token.isBlank() || normalized.vehicleId.isBlank() || normalized.deviceId.isBlank()) {
            return Result.failure(IllegalArgumentException("Token、车辆 ID 与设备 ID 均为必填"))
        }
        if (normalized.vehicleId.length < 8) {
            return Result.failure(IllegalArgumentException("车辆 ID 格式不正确"))
        }
        if (normalized.appSecret.length != 32) {
            return Result.failure(IllegalArgumentException("AppSecret 应为 32 位十六进制"))
        }
        context.assistDataStore.edit { prefs ->
            prefs[Keys.DIRECT_TOKEN_ENC] = cipher.encrypt(normalized.token)
            prefs[Keys.DIRECT_VEHICLE_ID] = normalized.vehicleId
            prefs[Keys.DIRECT_DEVICE_ID] = normalized.deviceId
            prefs[Keys.DIRECT_APP_ID] = normalized.appId
            normalized.modelType?.let { prefs[Keys.DIRECT_MODEL_TYPE] = it }
            normalized.imageUrl?.let { prefs[Keys.DIRECT_IMAGE_URL] = it }
            prefs[Keys.DIRECT_MODEL_YEAR] = normalized.modelTypeYear
            prefs[Keys.DIRECT_MODEL_SERIES] = normalized.modelSeries
            prefs[Keys.DIRECT_CAR_OPTIONS] = normalized.carOptionsJson
            prefs[Keys.DIRECT_GARAGE_OPTIONS] = normalized.garageCustomOptionsJson
            prefs[Keys.DIRECT_GARAGE_LOCKED] = normalized.garageCustomLocked
            prefs[Keys.DIRECT_BATTERY_LEVEL] = normalized.targetBatteryCapLevel
            prefs[Keys.DIRECT_DEVICE_ID_ENC] = cipher.encrypt(normalized.deviceId)
            prefs[Keys.DIRECT_SECRET_ENC] = cipher.encrypt(normalized.appSecret)
            prefs[Keys.DIRECT_IDENTITY_ENC] = cipher.encrypt(normalized.identityDigest)
            prefs[Keys.DIRECT_APP_VER] = normalized.appVer
            prefs[Keys.DIRECT_HASH_TYPE] = normalized.hashType
            prefs[Keys.DIRECT_DISPLAY_NAME] = normalized.displayName
            prefs[Keys.DIRECT_ENABLED] = normalized.enabled.toString()
        }
        return Result.success(normalized)
    }

    suspend fun setDirectEnabled(enabled: Boolean) {
        context.assistDataStore.edit { it[Keys.DIRECT_ENABLED] = enabled.toString() }
    }

    private fun decodeDirectConfig(prefs: Preferences): NioDirectConfig = NioDirectConfig(
        token = prefs[Keys.DIRECT_TOKEN_ENC]?.let { cipher.decrypt(it) }.orEmpty(),
        vehicleId = prefs[Keys.DIRECT_VEHICLE_ID].orEmpty(),
        deviceId = prefs[Keys.DIRECT_DEVICE_ID]?.takeIf { it.isNotBlank() }
            ?: prefs[Keys.DIRECT_DEVICE_ID_ENC]?.let { cipher.decrypt(it) }.orEmpty(),
        appId = prefs[Keys.DIRECT_APP_ID].orEmpty().ifBlank { "10001" },
        modelType = prefs[Keys.DIRECT_MODEL_TYPE]?.takeIf { it.isNotBlank() },
        imageUrl = prefs[Keys.DIRECT_IMAGE_URL]?.takeIf { it.isNotBlank() },
        modelTypeYear = prefs[Keys.DIRECT_MODEL_YEAR].orEmpty().ifBlank { "G1.2" },
        modelSeries = prefs[Keys.DIRECT_MODEL_SERIES].orEmpty(),
        carOptionsJson = prefs[Keys.DIRECT_CAR_OPTIONS].orEmpty(),
        garageCustomOptionsJson = prefs[Keys.DIRECT_GARAGE_OPTIONS].orEmpty(),
        garageCustomLocked = prefs[Keys.DIRECT_GARAGE_LOCKED] == true,
        targetBatteryCapLevel = (prefs[Keys.DIRECT_BATTERY_LEVEL] ?: 1).coerceIn(1, 8),
        controlPin = prefs[Keys.DIRECT_CONTROL_PIN_ENC]?.let { cipher.decrypt(it) }.orEmpty(),
        appSecret = prefs[Keys.DIRECT_SECRET_ENC]?.let { cipher.decrypt(it) }
            .orEmpty().ifBlank { NioDirectConfig.DEFAULT_SECRET },
        identityDigest = prefs[Keys.DIRECT_IDENTITY_ENC]?.let { cipher.decrypt(it) }.orEmpty(),
        appVer = prefs[Keys.DIRECT_APP_VER].orEmpty().ifBlank { NioDirectConfig.DEFAULT_APP_VER },
        hashType = prefs[Keys.DIRECT_HASH_TYPE].orEmpty().ifBlank { "md5" },
        displayName = prefs[Keys.DIRECT_DISPLAY_NAME].orEmpty().ifBlank { "我的蔚来" },
        enabled = prefs[Keys.DIRECT_ENABLED] == "true"
    )

    suspend fun saveBackendConfig(
        baseUrl: String,
        apiKey: String,
        controlKey: String,
        allowInsecureTls: Boolean = false
    ): Result<BackendConfig> {
        val validated = BackendConfig.validate(baseUrl, apiKey, controlKey, allowInsecureTls)
        val config = validated.getOrElse { return Result.failure(it) }
        val encApi = cipher.encrypt(config.apiKey)
        val encControl = if (config.controlKey.isEmpty()) "" else cipher.encrypt(config.controlKey)
        context.assistDataStore.edit { prefs ->
            prefs[Keys.BASE_URL] = config.baseUrl
            prefs[Keys.API_KEY_ENC] = encApi
            prefs[Keys.CONTROL_KEY_ENC] = encControl
            prefs[Keys.ALLOW_INSECURE_TLS] = allowInsecureTls.toString()
        }
        return Result.success(config)
    }

    suspend fun clearBackendConfig() {
        context.assistDataStore.edit { prefs ->
            prefs.remove(Keys.API_KEY_ENC)
            prefs.remove(Keys.CONTROL_KEY_ENC)
            prefs.remove(Keys.ALLOW_INSECURE_TLS)
        }
    }

    suspend fun clearDirectCredentials() {
        context.assistDataStore.edit { prefs ->
            prefs.remove(Keys.DIRECT_TOKEN_ENC)
            prefs.remove(Keys.DIRECT_VEHICLE_ID)
            prefs.remove(Keys.DIRECT_DEVICE_ID)
            prefs.remove(Keys.DIRECT_DEVICE_ID_ENC)
            prefs.remove(Keys.DIRECT_SECRET_ENC)
            prefs.remove(Keys.DIRECT_IDENTITY_ENC)
            prefs.remove(Keys.DIRECT_CONTROL_PIN_ENC)
            prefs.remove(Keys.DIRECT_LOGIN_CLIENT_ID)
            prefs.remove(Keys.DIRECT_DEVICE_CUSTOM)
            prefs[Keys.DIRECT_ENABLED] = "false"
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.assistDataStore.edit { it[Keys.THEME_MODE] = mode.key }
    }

    suspend fun setBottomNavStyle(style: BottomNavStyle) {
        context.assistDataStore.edit { it[Keys.BOTTOM_NAV_STYLE] = style.key }
    }

    suspend fun setSelectedStationId(stationId: String) {
        context.assistDataStore.edit { it[Keys.SELECTED_STATION_ID] = stationId.trim() }
    }

    suspend fun setSwapReminderEnabled(enabled: Boolean) {
        context.assistDataStore.edit { it[Keys.SWAP_REMINDER_ENABLED] = enabled.toString() }
    }

    suspend fun setLastCheckInBeijingDay(day: String) {
        context.assistDataStore.edit { it[Keys.LAST_CHECK_IN_BEIJING_DAY] = day }
    }

    suspend fun setRangeDisplayMode(mode: RangeDisplayMode) {
        context.assistDataStore.edit { it[Keys.RANGE_DISPLAY_MODE] = mode.key }
    }


    suspend fun setPreferredBatteryType(batteryType: String) {
        context.assistDataStore.edit { it[Keys.PREFERRED_BATTERY_TYPE] = batteryType }
    }

    suspend fun saveRoutePreset(preset: SavedRoutePreset): List<SavedRoutePreset> {
        var result = emptyList<SavedRoutePreset>()
        context.assistDataStore.edit { prefs ->
            val current = decodeRoutePresets(prefs[Keys.ROUTE_PRESETS])
            val merged = (current.filterNot { it.id == preset.id } + preset)
                .sortedByDescending { it.lastUsedAtMs.takeIf { t -> t > 0 } ?: it.createdAtMs }
                .take(12)
            result = merged
            prefs[Keys.ROUTE_PRESETS] = routePresetJson.encodeToString(merged)
        }
        return result
    }

    suspend fun renameRoutePreset(id: String, name: String): List<SavedRoutePreset> {
        var result = emptyList<SavedRoutePreset>()
        context.assistDataStore.edit { prefs ->
            val merged = decodeRoutePresets(prefs[Keys.ROUTE_PRESETS])
                .map { if (it.id == id) it.copy(name = name) else it }
            result = merged
            prefs[Keys.ROUTE_PRESETS] = routePresetJson.encodeToString(merged)
        }
        return result
    }

    suspend fun deleteRoutePreset(id: String): List<SavedRoutePreset> {
        var result = emptyList<SavedRoutePreset>()
        context.assistDataStore.edit { prefs ->
            val merged = decodeRoutePresets(prefs[Keys.ROUTE_PRESETS]).filterNot { it.id == id }
            result = merged
            prefs[Keys.ROUTE_PRESETS] = routePresetJson.encodeToString(merged)
        }
        return result
    }

    private fun decodeRoutePresets(raw: String?): List<SavedRoutePreset> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { routePresetJson.decodeFromString<List<SavedRoutePreset>>(raw) }.getOrDefault(emptyList())
    }

    private fun decodeBackendMode(prefs: Preferences): BackendMode {
        prefs[Keys.BACKEND_MODE]?.let { return BackendMode.fromKey(it) }
        if (prefs[Keys.DIRECT_ENABLED] == "true") return BackendMode.MANUAL
        // Existing installs with a saved remote backend stay remote. A fresh
        // install starts in the self-contained embedded mode.
        return if (!prefs[Keys.API_KEY_ENC].isNullOrBlank()) BackendMode.REMOTE else BackendMode.EMBEDDED
    }

    private fun decodeConfig(prefs: Preferences): BackendConfig {
        val url = BackendConfig.sanitizeSecretInput(prefs[Keys.BASE_URL] ?: BackendConfig.DEFAULT_BASE_URL).trim()
        val apiKey = prefs[Keys.API_KEY_ENC]?.let { cipher.decrypt(it) }?.let(BackendConfig::sanitizeStoredSecret).orEmpty()
        val controlKey = prefs[Keys.CONTROL_KEY_ENC]?.let { cipher.decrypt(it) }?.let(BackendConfig::sanitizeStoredSecret).orEmpty()
        return BackendConfig(
            baseUrl = url,
            apiKey = apiKey,
            controlKey = controlKey,
            allowInsecureTls = prefs[Keys.ALLOW_INSECURE_TLS] == "true"
        )
    }
}
