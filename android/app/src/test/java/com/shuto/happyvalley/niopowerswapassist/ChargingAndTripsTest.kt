package com.shuto.happyvalley.niopowerswapassist

import com.shuto.happyvalley.niopowerswapassist.core.domain.LatLon
import com.shuto.happyvalley.niopowerswapassist.core.map.GeoJsonTrackBuilder
import com.shuto.happyvalley.niopowerswapassist.core.map.MapPin
import com.shuto.happyvalley.niopowerswapassist.core.network.AvailableCouponsPage
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendJson
import com.shuto.happyvalley.niopowerswapassist.core.network.EnergyStats
import com.shuto.happyvalley.niopowerswapassist.core.network.SwapEvent
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleChargingSample
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleTripPage
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleTripTrack
import com.shuto.happyvalley.niopowerswapassist.feature.insights.ChargingMetric
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargingAndTripsTest {

    @Test
    fun chargingMetricsConvertWattsToKwCorrectly() {
        val sample = VehicleChargingSample(
            vehicleId = "v1",
            sampledAt = "2026-12-09T10:00:00Z",
            chargeState = 1,
            soc = 64.4,
            chargingPower = 48_500.0,
            chargingVoltage = 740.2,
            chargingCurrent = 65.5
        )
        assertEquals(64.4, ChargingMetric.SOC.extract(sample)!!, 0.01)
        assertEquals(48.5, ChargingMetric.POWER.extract(sample)!!, 0.01)
        assertEquals("48.5 kW", ChargingMetric.POWER.format(sample))
        assertEquals("64%", ChargingMetric.SOC.format(sample))
        assertEquals("740.2 V", ChargingMetric.VOLTAGE.format(sample))
        assertEquals("65.5 A", ChargingMetric.CURRENT.format(sample))
    }

    @Test
    fun decodesEnergyStatsTripsSwapsAndCoupons() {
        val statsJson = """
            {
              "from": "2026-11-09T00:00:00Z",
              "to": "2026-12-09T00:00:00Z",
              "swap_count": 6,
              "current_month_swap_count": 2,
              "actual_paid_cny_known": 148.5,
              "coupon_discount_cny_known": 30.0,
              "swap_energy_kwh_known": 290.0,
              "charging_energy_kwh_estimated": 55.2,
              "total_energy_kwh_known": 345.2,
              "energy_coverage_complete": true
            }
        """.trimIndent()
        val stats = BackendJson.decodeFromString<EnergyStats>(statsJson)
        assertEquals(6, stats.swapCount)
        assertEquals(148.5, stats.actualPaidCnyKnown, 0.01)

        val tripPageJson = """
            {
              "has_more": true,
              "next_query_time": 1796800000,
              "items": [
                {
                  "id": "j_1",
                  "started_at": "2026-12-09T08:00:00Z",
                  "ended_at": "2026-12-09T08:30:00Z",
                  "distance_kilometers": 18.4,
                  "duration_minutes": 30,
                  "average_speed_kph": 36.8,
                  "energy_consumed_kwh": 3.1,
                  "is_combined": false,
                  "start_location": { "poi": "张江科学城", "latitude": 31.2, "longitude": 121.6 },
                  "end_location": { "poi": "陆家嘴", "latitude": 31.23, "longitude": 121.5 }
                }
              ]
            }
        """.trimIndent()
        val page = BackendJson.decodeFromString<VehicleTripPage>(tripPageJson)
        assertTrue(page.hasMore)
        assertEquals("j_1", page.items.first().id)

        val trackJson = """
            {
              "journey_id": "j_1",
              "points": [
                { "latitude": 31.2, "longitude": 121.6, "sampled_at": "2026-12-09T08:00:00Z", "speed_kph": 32.0, "np_status": 1 },
                { "latitude": 31.23, "longitude": 121.5, "sampled_at": "2026-12-09T08:30:00Z", "speed_kph": 0.0, "np_status": 0 }
              ]
            }
        """.trimIndent()
        val track = BackendJson.decodeFromString<VehicleTripTrack>(trackJson)
        assertEquals(2, track.points.size)

        val swapJson = """
            {
              "id": "sw_1",
              "status": "confirmed",
              "confidence": "exact",
              "occurred_at": "2026-12-08T18:00:00Z",
              "station_name": "测试换电站",
              "exact_energy_kwh": 42.5,
              "price_amount": 65.0,
              "payment_items": [{"name": "电费", "amount": 35.0}, {"name": "服务费", "amount": 30.0}]
            }
        """.trimIndent()
        val swap = BackendJson.decodeFromString<SwapEvent>(swapJson)
        assertEquals(2, swap.paymentItems.size)

        val couponsJson = """
            {
              "amount": 1,
              "limit": 50,
              "offset": 0,
              "has_more": false,
              "coupon_groups": [{"title": "免费换电券", "count": 2, "face_value_cny": 80}],
              "coupons": [{"coupon_name": "80元换电券", "sub_title": "仅限四代站"}]
            }
        """.trimIndent()
        val coupons = BackendJson.decodeFromString<AvailableCouponsPage>(couponsJson)
        assertEquals(1, coupons.couponGroups.size)
        assertEquals(1, coupons.coupons.size)
    }

    @Test
    fun geoJsonBuilderOutputsLonLatOrderAndValidFeatures() {
        val lineJson = GeoJsonTrackBuilder.lineStringFeatureCollection(
            listOf(LatLon(31.2, 121.5), LatLon(31.25, 121.55))
        )
        assertTrue(lineJson.contains("\"LineString\""))
        assertTrue(lineJson.contains("[121.5,31.2]"))

        val pinJson = GeoJsonTrackBuilder.pinFeatureCollection(
            MapPin("p1", "起点", LatLon(31.2, 121.5), 0xFF26855CL)
        )
        assertTrue(pinJson.contains("\"Point\""))
        assertTrue(pinJson.contains("[121.5,31.2]"))
    }
}
