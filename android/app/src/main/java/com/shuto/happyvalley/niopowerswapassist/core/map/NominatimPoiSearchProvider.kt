package com.shuto.happyvalley.niopowerswapassist.core.map

import com.shuto.happyvalley.niopowerswapassist.core.domain.CoordTransform
import com.shuto.happyvalley.niopowerswapassist.core.domain.LatLon
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendApiClient
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

data class PoiSearchResult(
    val id: String,
    val name: String,
    val address: String,
    val position: LatLon
)

@Serializable
private data class NominatimPlaceDto(
    @SerialName("place_id") val placeId: Long = 0,
    val name: String? = null,
    @SerialName("display_name") val displayName: String = "",
    val lat: String = "",
    val lon: String = ""
)

/** Zero-key OSM Nominatim POI search provider, converting returned WGS-84 coordinates into GCJ-02 for CN vehicle compatibility. */
class NominatimPoiSearchProvider(
    private val client: OkHttpClient = BackendApiClient.defaultReadClient()
) {
    suspend fun search(query: String, limit: Int = 8): List<PoiSearchResult> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        val url = "https://nominatim.openstreetmap.org/search".toHttpUrl().newBuilder()
            .addQueryParameter("format", "jsonv2")
            .addQueryParameter("q", trimmed)
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("countrycodes", "cn")
            .addQueryParameter("accept-language", "zh-CN")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "NioPowerSwapAssistAndroid/1.0")
            .header("Accept", "application/json")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("地点搜索失败（HTTP ${response.code}）")
            }
            val raw = response.body?.string().orEmpty()
            val items = BackendJson.decodeFromString<List<NominatimPlaceDto>>(raw)
            items.mapNotNull { item ->
                val lat = item.lat.toDoubleOrNull() ?: return@mapNotNull null
                val lon = item.lon.toDoubleOrNull() ?: return@mapNotNull null
                val wgsCoord = LatLon(lat, lon).takeIf { it.isValid } ?: return@mapNotNull null
                val gcjCoord = CoordTransform.wgs84ToGcj02(wgsCoord.latitude, wgsCoord.longitude)
                val title = item.name?.takeIf { it.isNotBlank() }
                    ?: item.displayName.substringBefore(",").trim().ifBlank { trimmed }
                PoiSearchResult(
                    id = "nom-${item.placeId}",
                    name = title,
                    address = item.displayName,
                    position = gcjCoord
                )
            }
        }
    }
}
