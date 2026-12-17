package com.shuto.happyvalley.niopowerswapassist.core.network

import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

data class VehicleCatalogOption(val code: String, val name: String)
data class VehicleOptionCatalog(val byFeature: Map<String, List<VehicleCatalogOption>>)

/**
 * Reads the official OTD configurator catalog for the selected model.
 * The catalog is the same source used by the official car config page; it
 * replaces the old raw option-code input with real selectable choices.
 */
class NioDirectConfiguratorClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    suspend fun fetch(config: NioDirectConfig): VehicleOptionCatalog? = withContext(Dispatchers.IO) {
        val modelCode = when (config.modelType?.uppercase()) {
            "ET5T" -> "TT5"
            else -> config.modelType?.uppercase().orEmpty()
        }.takeIf { it.isNotBlank() } ?: return@withContext null
        val timestamp = System.currentTimeMillis() / 1000
        val query = linkedMapOf(
            "app_id" to config.appId,
            "app_ver" to config.appVer,
            "region" to "cn",
            "lang" to "zh-CN",
            "device_id" to config.deviceId,
            "timestamp" to timestamp.toString(),
            "model_code" to modelCode,
            // Omit generation_code: the official configurator returns every
            // paint/wheel/material and all available version generations.
        )
        val canonical = query.entries.sortedWith(compareBy({ it.key }, { it.value }))
            .joinToString("&") { "${it.key}=${it.value}" }
        val path = "/v1/in/configurator/feature/list"
        val sign = md5("GET$path?$canonical${config.appSecret}Bearer ${config.token.trim()}")
        val url = ("https://cetus.nio.com$path").toHttpUrl().newBuilder().apply {
            query.forEach { (k, v) -> addQueryParameter(k, v) }
            addQueryParameter("sign", sign)
        }.build()
        val request = Request.Builder().url(url)
            .header("Authorization", "Bearer ${config.token.trim()}")
            .header("Accept", "application/json")
            .header("Accept-Language", "zh-CN,zh-Hans;q=0.9")
            .header("User-Agent", "NioApp/${config.appVer} (Android)")
            .get().build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext null
            val root = runCatching { JSONObject(response.body?.string().orEmpty()) }.getOrNull() ?: return@withContext null
            if (root.optString("result_code") != "success") {
                android.util.Log.w("NioCatalog", "fetch failed: " + root.optString("result_code") + " " + root.optString("display_msg"))
                return@withContext null
            }
            val data = root.optJSONObject("data") ?: return@withContext null
            val optionMap = data.optJSONObject("option_map") ?: JSONObject()
            val byFeature = linkedMapOf<String, LinkedHashMap<String, String>>()
            fun addFeature(feature: JSONObject) {
                val rawCode = feature.optString("feature_code")
                val featureName = feature.optString("name")
                // The official version/year group has no feature_code; expose it
                // as F00001 so all generations (e.g. TT5007/TT5008/TT5009) are selectable.
                val featureCode = rawCode.ifBlank {
                    if (featureName.contains("版本") || featureName.contains("车型")) "F00001" else ""
                }
                if (featureCode.isBlank()) return
                val options = feature.optJSONArray("option_list") ?: return
                val target = byFeature.getOrPut(featureCode) { linkedMapOf() }
                val yearName = feature.optJSONArray("year_list")?.optJSONObject(0)?.optString("year_name").orEmpty()
                for (i in 0 until options.length()) {
                    val code = options.optString(i)
                    if (code.isBlank()) continue
                    val option = optionMap.optJSONObject(code)
                    val name = option?.optString("name")?.takeIf { it.isNotBlank() }
                        ?: option?.optString("desc")?.takeIf { it.isNotBlank() }
                        ?: code
                    target[code] = if (featureCode == "F00001" && yearName.isNotBlank()) "$yearName · $name" else name
                }
            }
            fun walkCategories(categories: JSONArray?) {
                if (categories == null) return
                for (i in 0 until categories.length()) {
                    val category = categories.optJSONObject(i) ?: continue
                    val subCategories = category.optJSONArray("sub_category_list")
                    if (subCategories == null) continue
                    for (j in 0 until subCategories.length()) {
                        val sub = subCategories.optJSONObject(j) ?: continue
                        val features = sub.optJSONArray("feature_list") ?: continue
                        for (k in 0 until features.length()) {
                            features.optJSONObject(k)?.let { feature ->
                                // A feature may be a group (no feature_code) with nested features.
                                addFeature(feature)
                                walkCategories(feature.optJSONArray("category_list"))
                            }
                        }
                    }
                }
            }
            // Some responses wrap category_list under data; handle both shapes.
            walkCategories(data.optJSONArray("category_list"))
            val clean = byFeature.mapValues { (_, map) ->
                map.entries.map { VehicleCatalogOption(it.key, it.value) }
            }.filterValues { it.isNotEmpty() }
            android.util.Log.i("NioCatalog", "features=" + clean.keys.joinToString(",") + " models=" + clean["F00001"]?.joinToString(",") { it.code + ":" + it.name } + " colors=" + clean["F00002"]?.size)
            if (clean.isEmpty()) null else VehicleOptionCatalog(clean)
        }
    }

    private fun md5(value: String): String =
        MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
