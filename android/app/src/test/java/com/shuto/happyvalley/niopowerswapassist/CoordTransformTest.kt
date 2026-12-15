package com.shuto.happyvalley.niopowerswapassist

import com.shuto.happyvalley.niopowerswapassist.core.domain.CoordSystem
import com.shuto.happyvalley.niopowerswapassist.core.domain.CoordTransform
import com.shuto.happyvalley.niopowerswapassist.core.domain.ExternalNavigation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoordTransformTest {

    @Test
    fun roundTripInChinaIsAccurateWithinTwoMeters() {
        val wgsLat = 31.2304
        val wgsLon = 121.4737
        val gcj = CoordTransform.wgs84ToGcj02(wgsLat, wgsLon)
        // GCJ-02 shifts hundreds of meters in Shanghai
        val shiftMeters = CoordTransform.haversineMeters(wgsLat, wgsLon, gcj.latitude, gcj.longitude)
        assertTrue(shiftMeters in 100.0..1000.0)

        val back = CoordTransform.gcj02ToWgs84(gcj.latitude, gcj.longitude)
        val residualMeters = CoordTransform.haversineMeters(wgsLat, wgsLon, back.latitude, back.longitude)
        assertTrue(residualMeters < 2.0)
    }

    @Test
    fun outOfChinaPassesThroughUnchanged() {
        val londonLat = 51.5074
        val londonLon = -0.1278
        val out = CoordTransform.wgs84ToGcj02(londonLat, londonLon)
        assertEquals(londonLat, out.latitude, 1e-9)
        assertEquals(londonLon, out.longitude, 1e-9)
    }

    @Test
    fun haversineBetweenBeijingAndShanghaiIsReasonable() {
        val meters = CoordTransform.haversineMeters(39.9042, 116.4074, 31.2304, 121.4737)
        assertTrue(meters in 1_050_000.0..1_090_000.0)
    }

    @Test
    fun externalMapUrisEncodeGcj02AndLabels() {
        val gcj = CoordTransform.wgs84ToGcj02(31.2304, 121.4737)
        val naviUri = ExternalNavigation.buildAmapUriString(gcj, "换电站 A", startNavigation = true)
        assertTrue(naviUri.startsWith("androidamap://navi?"))
        assertTrue(naviUri.contains("lat=${gcj.latitude}&lon=${gcj.longitude}"))
        assertTrue(naviUri.contains("poiname=%E6%8D%A2%E7%94%B5%E7%AB%99%20A"))
        assertFalse(naviUri.contains("+"))

        val viewUri = ExternalNavigation.buildAmapUriString(gcj, "", startNavigation = false)
        assertTrue(viewUri.startsWith("androidamap://viewMap?"))
        assertTrue(viewUri.contains("poiname=%E7%9B%AE%E7%9A%84%E5%9C%B0"))

        val baiduUri = ExternalNavigation.buildBaiduUriString(gcj, "乐道中心", startNavigation = true)
        assertTrue(baiduUri.startsWith("baidumap://map/direction?"))
        assertTrue(baiduUri.contains("coord_type=gcj02"))

        val tencentUri = ExternalNavigation.buildTencentUriString(gcj, "乐道中心", startNavigation = false)
        assertTrue(tencentUri.startsWith("qqmap://map/marker?"))
        assertTrue(tencentUri.contains("marker=coord:${gcj.latitude},${gcj.longitude}"))

        val geoUri = ExternalNavigation.buildGeoUriString(gcj, "车辆位置")
        assertTrue(geoUri.startsWith("geo:${gcj.latitude},${gcj.longitude}?q="))

        val webUri = ExternalNavigation.buildAmapWebFallbackUrl(gcj, "车辆位置")
        assertTrue(webUri.startsWith("https://uri.amap.com/marker?position=${gcj.longitude},${gcj.latitude}"))
    }

    @Test
    fun resolveTargetsRespectsGcj02AndWgs84Inputs() {
        val gcjLat = 39.065025
        val gcjLon = 117.625325

        // Default GCJ02 mode passes GCJ-02 straight to Amap (no double shift), while converting geo: to WGS-84
        val (amapTarget, geoTarget) = ExternalNavigation.resolveTargets(gcjLat, gcjLon, CoordSystem.GCJ02)
        assertEquals(gcjLat, amapTarget.latitude, 1e-9)
        assertEquals(gcjLon, amapTarget.longitude, 1e-9)
        val shiftToWgs = CoordTransform.haversineMeters(gcjLat, gcjLon, geoTarget.latitude, geoTarget.longitude)
        assertTrue(shiftToWgs in 100.0..1000.0)

        // WGS84 mode converts WGS-84 to GCJ-02 for Amap and keeps WGS-84 for geo:
        val (shiftedAmap, unshiftedGeo) = ExternalNavigation.resolveTargets(geoTarget.latitude, geoTarget.longitude, CoordSystem.WGS84)
        assertTrue(CoordTransform.haversineMeters(gcjLat, gcjLon, shiftedAmap.latitude, shiftedAmap.longitude) < 2.0)
        assertEquals(geoTarget.latitude, unshiftedGeo.latitude, 1e-9)
        assertEquals(geoTarget.longitude, unshiftedGeo.longitude, 1e-9)
    }
}
