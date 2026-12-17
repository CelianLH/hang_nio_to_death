package com.shuto.happyvalley.niopowerswapassist.core.unity

import android.content.Context
import android.util.Log
import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
import com.shuto.happyvalley.niopowerswapassist.core.network.NioCarModelClient
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * UaaL bridge contract. It has no compile-time dependency on Unity classes so
 * the normal app still builds before unityLibrary is dropped in.
 *
 * After exporting the Unity module, the Kotlin app calls [sendState] via
 * UnityPlayer.UnitySendMessage and starts UnityCarActivity (provided by the
 * integration step).
 */
object UnityBridge {
    private const val TAG = "NioCarUnity"
    private const val UNITY_PLAYER = "com.unity3d.player.UnityPlayer"
    private const val BRIDGE_OBJECT = "CarModelBridge"

    @Volatile
    private var activeConfig: NioDirectConfig? = null

    fun setActiveConfig(config: NioDirectConfig) {
        activeConfig = config
    }

    fun isCustomLocked(): Boolean = activeConfig?.garageCustomLocked == true

    fun currentConfig(): NioDirectConfig? = activeConfig

    val isUnityRuntimeAvailable: Boolean
        get() = runCatching { Class.forName(UNITY_PLAYER) }.isSuccess &&
            runCatching { Class.forName("com.nio.unity3d.UnityManager") }.isSuccess

    fun resetUnityRuntimeState() {
        runCatching {
            Class.forName("com.nio.unity3d.UnityManager")
                .getMethod("resetRuntimeState")
                .invoke(null)
        }
    }

    fun isUnityReady(): Boolean = runCatching {
        Class.forName("com.nio.unity3d.UnityManager")
            .getMethod("isReady")
            .invoke(null) as Boolean
    }.getOrDefault(false)

    fun isUnitySceneReady(): Boolean = runCatching {
        Class.forName("com.nio.unity3d.UnityManager")
            .getMethod("isSceneReady")
            .invoke(null) as Boolean
    }.getOrDefault(false)

    private fun extractMainScene(zip: ByteArray): ByteArray {
        java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(zip)).use { input ->
            var entry = input.nextEntry
            while (entry != null) {
                if (entry.name.endsWith("mainscene.ab")) return input.readBytes()
                entry = input.nextEntry
            }
        }
        error("car_model zip has no mainscene.ab")
    }

    private fun extractDependencyBundles(zip: ByteArray, dir: File): Int {
        val outDir = File(dir, "bundles").apply { mkdirs() }
        var count = 0
        java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(zip)).use { input ->
            var entry = input.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && (entry.name.endsWith(".ab") || entry.name.endsWith("resources.json")) && !entry.name.endsWith("mainscene.ab")) {
                    val name = File(entry.name).name
                    File(outDir, name).writeBytes(input.readBytes())
                    if (entry.name.endsWith(".ab")) count++
                }
                entry = input.nextEntry
            }
        }
        return count
    }

    suspend fun prepareBundle(context: Context, config: NioDirectConfig): File? =
        withContext(Dispatchers.IO) {
            val dir = context.getExternalFilesDir(null) ?: context.filesDir
            val file = File(dir, "car_model.ab")
            val deps = File(dir, "bundles")
            val fresh = file.exists() && deps.exists() &&
                deps.listFiles()?.any { it.name == "materials.ab" } == true &&
                System.currentTimeMillis() - file.lastModified() < 30L * 24 * 60 * 60 * 1000
            if (fresh) {
                officialBundleDir(context)
                Log.i(TAG, "bundle cache hit bytes=${file.length()}")
                return@withContext file
            }
            val bytes = runCatching { NioCarModelClient().download(config) }.getOrNull() ?: return@withContext null
            val bundle = extractMainScene(bytes)
            file.writeBytes(bundle)
            val count = extractDependencyBundles(bytes, dir)
            officialBundleDir(context)
            Log.i(TAG, "bundle cached bytes=${bundle.size} dependencies=$count")
            file
        }

    fun launch(context: Context): Boolean {
        if (!isUnityRuntimeAvailable) return false
        return runCatching {
            val intent = android.content.Intent().apply {
                setClassName(context.packageName, "com.unity3d.player.UnityPlayerActivity")
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    suspend fun prepareForEmbedded(context: Context, config: NioDirectConfig): Boolean {
        if (!isUnityRuntimeAvailable) return false
        activeConfig = config
        return prepareBundle(context, config) != null
    }

    suspend fun prepareAndLaunch(context: Context, config: NioDirectConfig): Boolean {
        if (!isUnityRuntimeAvailable) return false
        activeConfig = config
        prepareBundle(context, config) ?: return false
        if (!launch(context)) return false
        kotlinx.coroutines.delay(2500)
        sendOfficialEnterVehicle(context)
        return true
    }

    /** Organize the downloaded bundles in the layout expected by the official Unity scripts. */
    fun officialBundleDir(context: Context): File {
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        val out = File(dir, "car_model").apply { mkdirs() }
        fun copyIfNeeded(source: File) {
            val target = File(out, source.name)
            if (!target.exists() || target.length() != source.length() || target.lastModified() < source.lastModified()) {
                source.copyTo(target, overwrite = true)
            }
        }
        val main = File(dir, "car_model.ab")
        if (main.exists()) {
            val target = File(out, "mainscene.ab")
            if (!target.exists() || target.length() != main.length() || target.lastModified() < main.lastModified()) {
                main.copyTo(target, overwrite = true)
            }
        }
        val deps = File(dir, "bundles")
        if (deps.exists()) deps.listFiles()?.filter { it.name.endsWith(".ab") || it.name == "resources.json" }?.forEach { copyIfNeeded(it) }
        return out
    }

    fun sendOfficialEnterVehicle(
        context: Context,
        extraParts: Map<String, Int> = emptyMap(),
        cameraView: String = "default",
        sunTimeMs: LongArray? = null,
    ) {
        if (!isUnityRuntimeAvailable) return
        val localPath = officialBundleDir(context).absolutePath
        val parts = org.json.JSONArray()
        val standardParts = listOf(
            "door_front_left", "door_front_right", "door_rear_left", "door_rear_right",
            "window_front_left", "window_front_right", "window_rear_left", "window_rear_right",
            "window_top", "trunk", "bonnet", "door_lock_front_left", "door_lock_front_right",
            "door_lock_rear_left", "door_lock_rear_right", "air_condition",
        )
        for (key in standardParts) {
            parts.put(JSONObject().put("part_key", key).put("status", extraParts[key] ?: 0))
        }
        extraParts.filterKeys { it !in standardParts }.forEach { (key, status) ->
            parts.put(JSONObject().put("part_key", key).put("status", status))
        }
        val options = org.json.JSONArray()
        val config = activeConfig
        val custom = config?.garageCustomLocked == true
        val effectiveOptions = if (custom) config?.garageCustomOptionsJson else config?.carOptionsJson
        var customModelVersion: String? = null
        runCatching {
            val raw = effectiveOptions?.takeIf { it.isNotBlank() }
            if (raw != null) {
                val array = org.json.JSONArray(raw)
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val feature = item.optString("type").takeIf { it.isNotBlank() } ?: continue
                    val code = item.optString("code").takeIf { it.isNotBlank() } ?: continue
                    if (feature == "F00001" && custom) customModelVersion = code
                    options.put(JSONObject()
                        .put("feature_code", feature)
                        .put("option_code", code)
                        .put("pin_enable", false))
                }
            }
        }.onFailure { Log.w(TAG, "car option list parse failed", it) }
        if (options.length() == 0) {
            options.put(JSONObject()
                .put("feature_code", "F00002")
                .put("option_code", "961")
                .put("pin_enable", false))
        }
        val carVersion = customModelVersion?.takeIf { it.isNotBlank() }
            ?: config?.modelSeries?.trim()?.takeIf { it.isNotBlank() } ?: "et5t_v2"
        val carGeneration = config?.modelTypeYear?.trim()?.takeIf { it.isNotBlank() } ?: "2025"
        val carModel = config?.modelType?.trim()?.takeIf { it.isNotBlank() } ?: "ET5T"
        Log.i(TAG, "enter car model=$carModel version=$carVersion generation=$carGeneration options=${options.length()}")
        val json = JSONObject()
            .put("type", 3001)
            .put("request_id", "nio-car-1")
            .put("data", JSONObject()
                .put("car_version", carVersion)
                .put("car_generation", carGeneration)
                .put("car_model", carModel)
                .put("options", options)
                .put("res_url", "file://" + localPath)
                .put("local_path", localPath)
                .put("check_device_support", false)
                .put("show_enter_anim", false)
                .put("first_battery", false)
                .put("custom_state", JSONObject())
                .put("skin_bg_path", "")
                .put("parts", parts)
                .put("show_bottom_mask", false)
                .put("time", if (sunTimeMs != null && sunTimeMs.size >= 3) {
                    JSONObject()
                        .put("sunrise_timestamp", sunTimeMs[0])
                        .put("sunset_timestamp", sunTimeMs[1])
                        .put("timestamp", sunTimeMs[2])
                } else JSONObject())
                .put("screen_offset", JSONObject()
                    .put("horizontal", 50)
                    .put("vertical", 38))
                .put("camera_view", cameraView)
                .put("script_normal_params", org.json.JSONArray()))
            .toString()
        Log.i(TAG, "send official enter vehicle path=$localPath")
        runCatching {
            val player = Class.forName(UNITY_PLAYER)
            player.getMethod("UnitySendMessage", String::class.java, String::class.java, String::class.java)
                .invoke(null, "APIManager", "OnMessage", json)
        }.onFailure { Log.w(TAG, "official enter message failed", it) }
    }

    fun sendConfiguratorVehicle(context: Context) {
        val config = activeConfig ?: return
        val localPath = try { officialBundleDir(context) } catch (t: Throwable) { Log.w(TAG, "configurator model dir failed", t); return }
        val custom = config.garageCustomLocked
        val effectiveOptions = if (custom) config.garageCustomOptionsJson else config.carOptionsJson
        val options = org.json.JSONArray()
        runCatching {
            JSONArray(effectiveOptions).let { array ->
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val feature = item.optString("type")
                    val code = item.optString("code")
                    if (feature.isNotBlank() && code.isNotBlank()) {
                        options.put(JSONObject().put("feature_code", feature).put("option_code", code))
                    }
                }
            }
        }
        val carVersion = extractModelVersion(effectiveOptions) ?: config.modelSeries.ifBlank { "et5t_v2" }
        val json = JSONObject()
            .put("type", 2001)
            .put("request_id", "nio-config-" + System.currentTimeMillis())
            .put("data", JSONObject()
                .put("car_model", config.modelType ?: "ET5T")
                .put("car_version", carVersion)
                .put("car_generation", config.modelTypeYear.ifBlank { "2025" })
                .put("options", options)
                .put("res_url", "file://" + localPath)
                .put("local_path", localPath)
                .put("check_device_support", false)
                .put("show_enter_anim", false)
                .put("first_battery", false)
                .put("custom_state", JSONObject())
                .put("enable_lazy_render", false)
                .put("settings", JSONObject()))
            .toString()
        sendJson(json)
    }

    private fun extractModelVersion(optionsJson: String?): String? = runCatching {
        if (optionsJson.isNullOrBlank()) return@runCatching null
        val array = JSONArray(optionsJson)
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (item.optString("type") == "F00001") return@runCatching item.optString("code").takeIf { it.isNotBlank() }
        }
        null
    }.getOrNull()

    fun sendGarageVehicle(
        context: Context,
        config: NioDirectConfig,
        extraParts: Map<String, Int> = emptyMap(),
        cameraView: String = "default",
        sunTimeMs: LongArray? = null,
    ) {
        activeConfig = config
        sendOfficialEnterVehicle(context, extraParts, cameraView, sunTimeMs)
    }

    fun sendCameraView(context: Context, parts: Map<String, Int>, cameraView: String) {
        sendParts(context, parts, force = false, cameraView = cameraView)
    }

    fun sendEnterInterior(context: Context, position: String) {
        val json = JSONObject()
            .put("type", 2017)
            .put("request_id", "nio-interior-" + System.currentTimeMillis())
            .put("data", JSONObject().put("position", position))
            .toString()
        sendJson(json)
    }

    fun sendSwitchInteriorPosition(context: Context, position: String) {
        val json = JSONObject()
            .put("type", 2021)
            .put("request_id", "nio-interior-" + System.currentTimeMillis())
            .put("data", JSONObject().put("position", position))
            .toString()
        sendJson(json)
    }

    fun sendExitInterior(context: Context) {
        val json = JSONObject()
            .put("type", 2019)
            .put("request_id", "nio-interior-" + System.currentTimeMillis())
            .put("data", JSONObject())
            .toString()
        sendJson(json)
    }

    fun sendParts(context: Context, parts: Map<String, Int>, force: Boolean = true, cameraView: String = "default") {
        if (!isUnityRuntimeAvailable || parts.isEmpty()) return
        val partArray = org.json.JSONArray()
        parts.forEach { (key, status) -> partArray.put(JSONObject().put("part_key", key).put("status", status)) }
        val json = JSONObject()
            .put("type", 3003)
            .put("request_id", "nio-parts-" + System.currentTimeMillis())
            .put("data", JSONObject()
                .put("camera_view", cameraView)
                .put("parts", partArray)
                .put("force", force))
            .toString()
        sendJson(json)
    }

    fun sendUpdateTime(context: Context, sunriseSec: Long, sunsetSec: Long, timestampSec: Long) {
        val json = JSONObject()
            .put("type", 3013)
            .put("request_id", "nio-time-" + System.currentTimeMillis())
            .put("data", JSONObject()
                .put("sunrise_timestamp", sunriseSec)
                .put("sunset_timestamp", sunsetSec)
                .put("timestamp", timestampSec))
            .toString()
        sendJson(json)
    }

    fun sendUpdateEnvironment(context: Context, rainy: Int, cloudy: Int, yin: Int) {
        val json = JSONObject()
            .put("type", 3015)
            .put("request_id", "nio-env-" + System.currentTimeMillis())
            .put("data", JSONObject().put("rainy", rainy).put("cloudy", cloudy).put("yin", yin))
            .toString()
        sendJson(json)
    }

    fun sendSpecialScene(context: Context, scene: String) {
        val json = JSONObject()
            .put("type", 3005)
            .put("request_id", "nio-scene-" + System.currentTimeMillis())
            .put("data", JSONObject()
                .put("scene", scene)
                .put("screen_offset", JSONObject().put("horizontal", 50).put("vertical", 38)))
            .toString()
        sendJson(json)
    }

    fun sendChargingScene(context: Context, code: String = "CH0", state: Int = 0) {
        val json = JSONObject()
            .put("type", 3009)
            .put("request_id", "nio-charge-" + System.currentTimeMillis())
            .put("data", JSONObject()
                .put("code", code)
                .put("state", state)
                .put("screen_offset", JSONObject().put("horizontal", 50).put("vertical", 38)))
            .toString()
        sendJson(json)
    }

    fun sendBackNormalScene(context: Context) {
        val json = JSONObject()
            .put("type", 3007)
            .put("request_id", "nio-scene-" + System.currentTimeMillis())
            .put("data", JSONObject()
                .put("screen_offset", JSONObject().put("horizontal", 50).put("vertical", 38)))
            .toString()
        sendJson(json)
    }

    private fun sendJson(json: String) {
        runCatching {
            val player = Class.forName(UNITY_PLAYER)
            player.getMethod("UnitySendMessage", String::class.java, String::class.java, String::class.java)
                .invoke(null, "APIManager", "OnMessage", json)
        }.onFailure { Log.w(TAG, "unity message failed", it) }
    }

    fun sendState(
        doorLF: Boolean,
        doorRF: Boolean,
        doorLB: Boolean,
        doorRB: Boolean,
        winLF: Boolean,
        winRF: Boolean,
        winLB: Boolean,
        winRB: Boolean,
        trunk: Boolean,
        frunk: Boolean,
        airOn: Boolean = false,
    ) {
        if (!isUnityRuntimeAvailable) return
        val parts = org.json.JSONArray()
        fun addPart(key: String, open: Boolean) {
            parts.put(JSONObject().put("part_key", key).put("status", if (open) 1 else 0))
        }
        addPart("door_front_left", doorLF)
        addPart("door_front_right", doorRF)
        addPart("door_rear_left", doorLB)
        addPart("door_rear_right", doorRB)
        addPart("window_front_left", winLF)
        addPart("window_front_right", winRF)
        addPart("window_rear_left", winLB)
        addPart("window_rear_right", winRB)
        addPart("trunk", trunk)
        addPart("bonnet", frunk)
        addPart("air_condition", airOn)
        val json = JSONObject()
            .put("type", 3003)
            .put("request_id", "nio-status-" + System.currentTimeMillis())
            .put("data", JSONObject()
                .put("camera_view", "default")
                .put("parts", parts)
                .put("force", true))
            .toString()
        Log.i(TAG, "send official status parts=${parts.length()}")
        runCatching {
            val player = Class.forName(UNITY_PLAYER)
            player.getMethod("UnitySendMessage", String::class.java, String::class.java, String::class.java)
                .invoke(null, "APIManager", "OnMessage", json)
        }.onFailure { Log.w(TAG, "official status message failed", it) }
    }

    @JvmStatic
    fun onUnityMessage(kind: String?, message: String?) {
        Log.i(TAG, "unity $kind: $message")
    }
}
