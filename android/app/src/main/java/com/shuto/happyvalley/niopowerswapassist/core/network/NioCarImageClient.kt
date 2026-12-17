package com.shuto.happyvalley.niopowerswapassist.core.network

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardUi
import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Official 2D plugin APK renderer.
 *
 * The plugin contains pre-rendered car images for every supported door/window
 * state combination. `config_park.json` defines the 11 bit order and
 * `resources.arsc` maps the generated resource names (rb_1_0_...) to the
 * obfuscated res/<hash>.webp files. We use the official mapping captured from the
 * current 2D plugin and select the exact image for the live vehicle state.
 */
class NioCarImageClient(
    private val modelClient: NioCarModelClient = NioCarModelClient(),
) {
    suspend fun fetchPackage(config: NioDirectConfig): ByteArray? = withContext(Dispatchers.IO) {
        runCatching { modelClient.download2d(config) }.getOrNull()
    }

    /** Kept for callers that only need the closed-car image. */
    suspend fun fetch(config: NioDirectConfig): ByteArray? = withContext(Dispatchers.IO) {
        val zip = fetchPackage(config) ?: return@withContext null
        renderStateZip(zip, null, null)
    }

    fun renderState(context: Context, zip: ByteArray, dash: VehicleDashboardUi?): ByteArray? {
        val map = loadStateMap(context)
        return renderStateZip(zip, dash, map)
    }

    private fun loadStateMap(context: Context): Map<String, String> = runCatching {
        val json = context.assets.open("official_2d_state_map.json").bufferedReader().use { it.readText() }
        val obj = JSONObject(json)
        buildMap {
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                put(key, obj.optString(key))
            }
        }
    }.getOrDefault(emptyMap())

    private fun renderStateZip(
        zip: ByteArray,
        dash: VehicleDashboardUi?,
        stateMap: Map<String, String>?
    ): ByteArray? {
        val map = stateMap ?: emptyMap()
        val requested = if (dash == null) "rb_0_0_0_0_0_0_0_0_0_0_0" else stateResource(dash)
        val fallback = map["rb_0_0_0_0_0_0_0_0_0_0_0"] ?: "res/6S.webp"
        val path = map[requested] ?: fallback
        val chosenBytes = readZipEntry(zip, listOf(path, fallback, "res/6S.webp"))
            ?: return null
        val chosen = runCatching { BitmapFactory.decodeByteArray(chosenBytes, 0, chosenBytes.size) }.getOrNull()
            ?: return null
        val cropped = cropAlpha(chosen)
        return ByteArrayOutputStream().use { out ->
            cropped.compress(Bitmap.CompressFormat.PNG, 100, out)
            if (cropped !== chosen) cropped.recycle()
            chosen.recycle()
            out.toByteArray()
        }
    }

    private fun stateResource(dash: VehicleDashboardUi): String {
        // Official state resources for charging/swapping/repair/FOTA scenes.
        if (dash.isSwapping) return "rb_state_swap_0"
        if (dash.isRepairing) return "rb_state_maintain_0"
        if ((dash.fotaStatusCode ?: 0) > 0) return "rb_state_fota_0"
        if (dash.isCharging) return "rb_state_charge_ch0"
        // The official 2D package only contains art for the 7 state bits
        // present in official_2d_state_map.json: front/rear-left/front-right
        // doors, the same three windows, and the tailgate. Rear-right doors /
        // windows and the frunk remain at their default closed image.
        val bits = listOf(
            dash.doorFrontLeftOpen, dash.doorRearLeftOpen,
            dash.doorFrontRightOpen, false,
            dash.windowFrontLeftOpen, dash.windowRearLeftOpen,
            dash.windowFrontRightOpen, false,
            false, dash.tailgateOpen, false
        )
        return "rb_" + bits.joinToString("_") { if (it) "1" else "0" }
    }

    private fun readZipEntry(zip: ByteArray, names: List<String>): ByteArray? {
        val wanted = names.map { it.trimStart('/').lowercase() }.toSet()
        ZipInputStream(ByteArrayInputStream(zip)).use { input ->
            var entry = input.nextEntry
            while (entry != null) {
                val normalized = entry.name.trimStart('/').lowercase()
                if (normalized in wanted) {
                    return input.readBytes()
                }
                entry = input.nextEntry
            }
        }
        return null
    }

    private fun cropAlpha(bitmap: Bitmap): Bitmap {
        var minX = bitmap.width
        var minY = bitmap.height
        var maxX = -1
        var maxY = -1
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                if (android.graphics.Color.alpha(bitmap.getPixel(x, y)) > 12) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
                x += 2
            }
            y += 2
        }
        if (maxX <= minX || maxY <= minY) return bitmap
        return Bitmap.createBitmap(bitmap, minX, minY, maxX - minX + 1, maxY - minY + 1)
    }
}
