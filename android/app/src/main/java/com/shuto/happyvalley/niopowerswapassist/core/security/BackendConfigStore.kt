package com.shuto.happyvalley.niopowerswapassist.core.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.AppDesignStyle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.net.URI

private val Context.assistDataStore: DataStore<Preferences> by preferencesDataStore(name = "nio_assist_prefs")

data class BackendConfig(
    val baseUrl: String = DEFAULT_BASE_URL,
    val apiKey: String = "",
    val controlKey: String = ""
) {
    val isConfigured: Boolean
        get() = validateBaseUrl(baseUrl).isSuccess &&
            validateSecretKey(apiKey, "API Key", allowEmpty = false).isSuccess

    val isControlConfigured: Boolean
        get() = isConfigured &&
            controlKey.trim().isNotEmpty() &&
            validateSecretKey(controlKey, "车控 Key", allowEmpty = false).isSuccess

    companion object {
        const val DEFAULT_BASE_URL = "http://10.0.2.2:8080"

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

        fun validate(baseUrl: String, apiKey: String, controlKey: String): Result<BackendConfig> {
            val normalizedUrl = validateBaseUrl(baseUrl).getOrElse { return Result.failure(it) }
            val validatedKey = validateSecretKey(apiKey, "API Key", allowEmpty = false)
                .getOrElse { return Result.failure(it) }
            val validatedControl = validateSecretKey(controlKey, "车控 Key", allowEmpty = true)
                .getOrElse { return Result.failure(it) }
            return Result.success(
                BackendConfig(
                    baseUrl = normalizedUrl,
                    apiKey = validatedKey,
                    controlKey = validatedControl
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
    val designStyle: AppDesignStyle = AppDesignStyle.CLASSIC,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val selectedStationId: String = "",
    val preferredBatteryType: String = "全部"
)

class BackendConfigStore(
    private val context: Context,
    private val cipher: SecretCipher = AndroidKeystoreCipher()
) {
    private object Keys {
        val BASE_URL = stringPreferencesKey("backend_base_url")
        val API_KEY_ENC = stringPreferencesKey("backend_api_key_enc")
        val CONTROL_KEY_ENC = stringPreferencesKey("backend_control_key_enc")
        val DESIGN_STYLE = stringPreferencesKey("ui_design_style")
        val THEME_MODE = stringPreferencesKey("ui_theme_mode")
        val SELECTED_STATION_ID = stringPreferencesKey("selected_station_id")
        val PREFERRED_BATTERY_TYPE = stringPreferencesKey("preferred_battery_type")
    }

    val configFlow: Flow<BackendConfig> = context.assistDataStore.data.map { prefs ->
        decodeConfig(prefs)
    }

    val preferencesFlow: Flow<UserPreferences> = context.assistDataStore.data.map { prefs ->
        UserPreferences(
            designStyle = AppDesignStyle.fromKey(prefs[Keys.DESIGN_STYLE]),
            themeMode = ThemeMode.fromKey(prefs[Keys.THEME_MODE]),
            selectedStationId = prefs[Keys.SELECTED_STATION_ID].orEmpty(),
            preferredBatteryType = prefs[Keys.PREFERRED_BATTERY_TYPE] ?: "全部"
        )
    }

    suspend fun currentConfig(): BackendConfig = decodeConfig(context.assistDataStore.data.first())

    suspend fun currentPreferences(): UserPreferences = preferencesFlow.first()

    suspend fun saveBackendConfig(baseUrl: String, apiKey: String, controlKey: String): Result<BackendConfig> {
        val validated = BackendConfig.validate(baseUrl, apiKey, controlKey)
        val config = validated.getOrElse { return Result.failure(it) }
        val encApi = cipher.encrypt(config.apiKey)
        val encControl = if (config.controlKey.isEmpty()) "" else cipher.encrypt(config.controlKey)
        context.assistDataStore.edit { prefs ->
            prefs[Keys.BASE_URL] = config.baseUrl
            prefs[Keys.API_KEY_ENC] = encApi
            prefs[Keys.CONTROL_KEY_ENC] = encControl
        }
        return Result.success(config)
    }

    suspend fun clearBackendConfig() {
        context.assistDataStore.edit { prefs ->
            prefs.remove(Keys.API_KEY_ENC)
            prefs.remove(Keys.CONTROL_KEY_ENC)
        }
    }

    suspend fun setDesignStyle(style: AppDesignStyle) {
        context.assistDataStore.edit { it[Keys.DESIGN_STYLE] = style.key }
    }

    suspend fun toggleDesignStyle(): AppDesignStyle {
        var next = AppDesignStyle.CLASSIC
        context.assistDataStore.edit { prefs ->
            val current = AppDesignStyle.fromKey(prefs[Keys.DESIGN_STYLE])
            next = if (current == AppDesignStyle.CLASSIC) AppDesignStyle.MATERIAL_YOU else AppDesignStyle.CLASSIC
            prefs[Keys.DESIGN_STYLE] = next.key
        }
        return next
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.assistDataStore.edit { it[Keys.THEME_MODE] = mode.key }
    }

    suspend fun setSelectedStationId(stationId: String) {
        context.assistDataStore.edit { it[Keys.SELECTED_STATION_ID] = stationId.trim() }
    }

    suspend fun setPreferredBatteryType(batteryType: String) {
        context.assistDataStore.edit { it[Keys.PREFERRED_BATTERY_TYPE] = batteryType }
    }

    private fun decodeConfig(prefs: Preferences): BackendConfig {
        val url = BackendConfig.sanitizeSecretInput(prefs[Keys.BASE_URL] ?: BackendConfig.DEFAULT_BASE_URL).trim()
        val apiKey = prefs[Keys.API_KEY_ENC]?.let { cipher.decrypt(it) }?.let(BackendConfig::sanitizeStoredSecret).orEmpty()
        val controlKey = prefs[Keys.CONTROL_KEY_ENC]?.let { cipher.decrypt(it) }?.let(BackendConfig::sanitizeStoredSecret).orEmpty()
        return BackendConfig(baseUrl = url, apiKey = apiKey, controlKey = controlKey)
    }
}
