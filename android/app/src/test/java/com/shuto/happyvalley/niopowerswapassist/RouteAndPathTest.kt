package com.shuto.happyvalley.niopowerswapassist

import com.shuto.happyvalley.niopowerswapassist.core.domain.SavedRoutePreset
import kotlinx.serialization.decodeFromString
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehiclePathBuilder
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehiclePathSegment
import com.shuto.happyvalley.niopowerswapassist.core.network.SendRoutePoiInput
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleSnapshot
import com.shuto.happyvalley.niopowerswapassist.feature.route.RouteUiState
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteAndPathTest {

    private fun poi(name: String, lat: Double = 31.2, lon: Double = 121.4) =
        SendRoutePoiInput(name = name, latitude = lat, longitude = lon)

    @Test
    fun routeRequestIncludesOriginWaypointsAndDestinationInOrder() {
        val state = RouteUiState(
            destination = poi("终点"),
            customOrigin = poi("起点"),
            waypoints = (1..10).map { poi("途经$it") }
        )
        val pois = state.buildRequestPois()
        assertEquals(12, pois.size)
        assertEquals("orig", pois.first().stationType)
        assertEquals("起点", pois.first().name)
        assertEquals("途经1", pois[1].name)
        assertEquals("waypoint", pois[1].stationType)
        assertEquals("途经10", pois[10].name)
        assertEquals("dest", pois.last().stationType)
        assertEquals("终点", pois.last().name)
    }

    @Test
    fun savedRoutePresetJsonRoundTrips() {
        val preset = SavedRoutePreset(
            id = "route-1",
            name = "回家",
            origin = poi("公司"),
            waypoints = listOf(poi("补能站")),
            destination = poi("家"),
            includeChargeStops = true,
            createdAtMs = 1L,
            lastUsedAtMs = 2L
        )
        val json = Json { encodeDefaults = true }
        val encoded = json.encodeToString(preset)
        val decoded = json.decodeFromString<SavedRoutePreset>(encoded)
        assertEquals(preset, decoded)
        assertEquals("经 1 点 → 家", decoded.subtitle)
    }

    @Test
    fun pathBuilderSplitsOnMissingSamplesAndDropsStationarySegments() {
        val base = listOf(
            VehicleSnapshot(vehicleId = "v", sampledAt = "2026-01-01T10:00:00Z", latitude = 31.0000, longitude = 121.0000),
            VehicleSnapshot(vehicleId = "v", sampledAt = "2026-01-01T10:01:00Z", latitude = 31.0010, longitude = 121.0010),
            VehicleSnapshot(vehicleId = "v", sampledAt = "2026-01-01T10:02:00Z", latitude = 31.0020, longitude = 121.0020),
            // 31 minute gap -> new segment
            VehicleSnapshot(vehicleId = "v", sampledAt = "2026-01-01T10:33:00Z", latitude = 31.0100, longitude = 121.0100),
            VehicleSnapshot(vehicleId = "v", sampledAt = "2026-01-01T10:34:00Z", latitude = 31.0110, longitude = 121.0110)
        )
        val segments: List<VehiclePathSegment> = VehiclePathBuilder.buildSegments(base)
        assertEquals(2, segments.size)
        assertTrue(segments.all { it.points.size >= 2 })
        assertTrue(segments.all { it.distanceKm > 0.0 })
    }
}
