package com.shuto.happyvalley.niopowerswapassist.core.domain

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import java.net.URLEncoder

enum class CoordSystem {
    GCJ02,
    WGS84
}

object ExternalNavigation {

    /**
     * Resolves backend coordinates into `(gcj02ForDomesticApps, wgs84ForGeoUri)`.
     * NIO/ONVO CN backend returns GCJ-02 coordinates by default.
     */
    internal fun resolveTargets(
        latitude: Double,
        longitude: Double,
        coordSystem: CoordSystem
    ): Pair<LatLon, LatLon> {
        val gcj = when (coordSystem) {
            CoordSystem.GCJ02 -> LatLon(latitude, longitude)
            CoordSystem.WGS84 -> CoordTransform.wgs84ToGcj02(latitude, longitude)
        }
        val wgs = when (coordSystem) {
            CoordSystem.WGS84 -> LatLon(latitude, longitude)
            CoordSystem.GCJ02 -> CoordTransform.gcj02ToWgs84(latitude, longitude)
        }
        return gcj to wgs
    }

    /**
     * Opens Amap directly if installed (passing GCJ-02 directly when backend already provides GCJ-02),
     * falling back through Baidu, Tencent, standard `geo:` (WGS-84), and Amap Web fallback.
     */
    fun openExternalMap(
        context: Context,
        latitude: Double,
        longitude: Double,
        label: String,
        startNavigation: Boolean = false,
        coordSystem: CoordSystem = CoordSystem.GCJ02
    ) {
        val (gcj, wgs) = resolveTargets(latitude, longitude, coordSystem)

        val candidates = listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse(buildAmapUriString(gcj, label, startNavigation))).apply {
                setPackage("com.autonavi.minimap")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Intent.ACTION_VIEW, Uri.parse(buildBaiduUriString(gcj, label, startNavigation))).apply {
                setPackage("com.baidu.BaiduMap")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Intent.ACTION_VIEW, Uri.parse(buildTencentUriString(gcj, label, startNavigation))).apply {
                setPackage("com.tencent.map")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Intent.ACTION_VIEW, Uri.parse(buildGeoUriString(wgs, label))).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Intent.ACTION_VIEW, Uri.parse(buildAmapWebFallbackUrl(gcj, label))).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )

        for (intent in candidates) {
            if (tryStartActivity(context, intent)) {
                return
            }
        }

        Toast.makeText(context, "未检测到可用的地图或导航应用", Toast.LENGTH_SHORT).show()
    }

    internal fun buildAmapUriString(gcj: LatLon, label: String, startNavigation: Boolean): String {
        val encodedLabel = encodeParam(label)
        return if (startNavigation) {
            "androidamap://navi?sourceApplication=NioAssist&poiname=$encodedLabel&lat=${gcj.latitude}&lon=${gcj.longitude}&dev=0&style=2"
        } else {
            "androidamap://viewMap?sourceApplication=NioAssist&poiname=$encodedLabel&lat=${gcj.latitude}&lon=${gcj.longitude}&dev=0"
        }
    }

    internal fun buildBaiduUriString(gcj: LatLon, label: String, startNavigation: Boolean): String {
        val encodedLabel = encodeParam(label)
        return if (startNavigation) {
            "baidumap://map/direction?destination=latlng:${gcj.latitude},${gcj.longitude}|name:$encodedLabel&coord_type=gcj02&mode=driving&src=NioAssist"
        } else {
            "baidumap://map/marker?location=${gcj.latitude},${gcj.longitude}&title=$encodedLabel&coord_type=gcj02&src=NioAssist"
        }
    }

    internal fun buildTencentUriString(gcj: LatLon, label: String, startNavigation: Boolean): String {
        val encodedLabel = encodeParam(label)
        return if (startNavigation) {
            "qqmap://map/routeplan?type=drive&to=$encodedLabel&tocoord=${gcj.latitude},${gcj.longitude}&referer=NioAssist"
        } else {
            "qqmap://map/marker?marker=coord:${gcj.latitude},${gcj.longitude};title:$encodedLabel&referer=NioAssist"
        }
    }

    internal fun buildGeoUriString(gcj: LatLon, label: String): String {
        val encodedLabel = encodeParam(label)
        return "geo:${gcj.latitude},${gcj.longitude}?q=${gcj.latitude},${gcj.longitude}($encodedLabel)"
    }

    internal fun buildAmapWebFallbackUrl(gcj: LatLon, label: String): String {
        val encodedLabel = encodeParam(label)
        return "https://uri.amap.com/marker?position=${gcj.longitude},${gcj.latitude}&name=$encodedLabel&coordinate=gaode&callnative=1"
    }

    private fun encodeParam(label: String): String {
        val normalized = label.ifBlank { "目的地" }
        return URLEncoder.encode(normalized, "UTF-8").replace("+", "%20")
    }

    private fun tryStartActivity(context: Context, intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
