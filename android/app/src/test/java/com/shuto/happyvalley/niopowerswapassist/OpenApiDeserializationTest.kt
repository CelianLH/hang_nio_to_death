package com.shuto.happyvalley.niopowerswapassist

import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleBrand
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardMapper
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendJson
import com.shuto.happyvalley.niopowerswapassist.core.network.NearbyStationResult
import com.shuto.happyvalley.niopowerswapassist.core.network.StationLiveResponse
import com.shuto.happyvalley.niopowerswapassist.core.network.UpstreamVehicleStatusResponse
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenApiDeserializationTest {

    @Test
    fun mapsOnvoL90WithoutWidgetInfo() {
        val statusJson = """
            {
              "result_code": "success",
              "server_time": 1796800000,
              "data": {
                "vehicle_id": "veh_demo_l90",
                "connection_status": { "connected": true },
                "exterior_status": { "mileage": 3240.5, "vehicle_state": 0 },
                "special_status": { "swapping": false, "fota_status": "0", "repairing": 0 },
                "soc_status": {
                  "soc": 76.0,
                  "remaining_range": 412.0,
                  "remaining_actual_range": 356.0,
                  "charge_state": 1,
                  "charging_power": 11500.0,
                  "charging_voltage": 720.0,
                  "charging_current": 16.0,
                  "max_soc": 90.0,
                  "max_soc_enable_on_vehl": true
                },
                "hvac_status": { "temperature": 23.5, "outside_temperature": 12.0 },
                "door_status": { "vehicle_lock_status": 1 },
                "position_status": { "latitude": 31.2304, "longitude": 121.4737 }
              }
            }
        """.trimIndent()

        val profileJson = """
            {
              "vehicle_id": "veh_demo_l90",
              "display_name": "乐道L90",
              "model_type": "L90",
              "color": "white",
              "image_available": false
            }
        """.trimIndent()

        val statusRes = BackendJson.decodeFromString<UpstreamVehicleStatusResponse>(statusJson)
        val profile = BackendJson.decodeFromString<VehicleProfile>(profileJson)
        val dash = VehicleDashboardMapper.map(statusRes, null, profile)

        assertNotNull(dash)
        assertEquals(VehicleBrand.ONVO, dash!!.brand)
        assertEquals("乐道L90", dash.title)
        assertTrue(dash.isCharging)
        assertEquals(11.5, dash.chargingPowerKw!!, 0.01)
        assertEquals(90.0, dash.chargeLimitPercent!!, 0.01)
        assertEquals(1, dash.lockStatusCode)
        assertNull(dash.fotaStatusCode)
    }

    @Test
    fun decodesOnvoSharedStationWith60And85Kwh() {
        val json = """
            {
              "station_id": "ps_demo_4g",
              "station_name": "北京六里桥 蔚来换电站",
              "straight_line_distance_km": 2.4,
              "captured_at": "2026-12-09T12:00:00Z",
              "is_scannable": true,
              "queue": { "vehicles_ahead": 1, "estimated_wait_minutes": 4 },
              "battery_readiness": [
                { "slot_id": 1, "capacity_kwh": 60, "progress_percent": 100, "battery_occupied": false },
                { "slot_id": 2, "capacity_kwh": 85, "progress_percent": 82, "battery_occupied": false, "charging_remaining_minutes": 11 }
              ],
              "current_fees": [
                { "name": "服务费", "fee": "30.00", "unit": "元/次", "currency": "¥", "is_total": false },
                { "name": "电费", "fee": "1.25", "unit": "元/度", "currency": "¥", "is_total": false }
              ],
              "fee_periods": []
            }
        """.trimIndent()

        val parsed = BackendJson.decodeFromString<StationLiveResponse>(json)
        assertEquals("ps_demo_4g", parsed.stationId)
        assertEquals(2, parsed.batteryReadiness.size)
        assertEquals(60.0, parsed.batteryReadiness[0].capacityKwh!!, 0.01)
        assertEquals(85.0, parsed.batteryReadiness[1].capacityKwh!!, 0.01)
    }

    @Test
    fun decodesNearbyStationResultWithFloatScreenRatio() {
        val json = """
            {
              "source": "nio_cn_around_recall",
              "fetched_at": "2026-12-10T04:00:00Z",
              "viewport_zoom_level": 14,
              "viewport_screen_ratio": 1.4586666666666666,
              "coverage": "upstream_viewport_results_not_a_radius_complete_list",
              "stations": [
                {
                  "station_id": "PS-NIO-harbin-1",
                  "name": "哈尔滨宜家 蔚来换电站",
                  "latitude": 45.7,
                  "longitude": 126.6,
                  "straight_line_distance_km": 3.2
                }
              ]
            }
        """.trimIndent()

        val parsed = BackendJson.decodeFromString<NearbyStationResult>(json)
        assertEquals(14, parsed.viewportZoomLevel)
        assertEquals(1.4586666666666666, parsed.viewportScreenRatio, 1e-9)
        assertEquals(1, parsed.stations.size)
        assertEquals("PS-NIO-harbin-1", parsed.stations.first().stationId)
        assertEquals(3.2, parsed.stations.first().straightLineDistanceKm, 1e-6)
    }
}
