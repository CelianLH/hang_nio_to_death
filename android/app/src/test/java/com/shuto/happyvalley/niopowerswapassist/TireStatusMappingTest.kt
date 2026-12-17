package com.shuto.happyvalley.niopowerswapassist

import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardMapper
import com.shuto.happyvalley.niopowerswapassist.core.network.TyreStatusDto
import com.shuto.happyvalley.niopowerswapassist.core.network.UpstreamVehicleStatusResponse
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleStatusPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class TireStatusMappingTest {

    @Test
    fun mapsAllFourWheelsFromRemoteStatus() {
        val status = VehicleStatusPayload(
            tyreStatus = TyreStatusDto(
                frontLeftPressBar = 2.4f,
                frontLeftTemp = 25,
                frontLeftPressAlarm = 1,
                frontRightPressBar = 2.5f,
                frontRightTemp = 26,
                rearLeftPressBar = 2.3f,
                rearLeftTemp = 23,
                rearRightPressBar = 2.6f,
                rearRightTemp = 24,
                rearRightTempAlarm = 1,
            )
        )
        val dash = VehicleDashboardMapper.map(
            UpstreamVehicleStatusResponse(data = status),
            null,
            null,
        ) ?: error("dashboard should map")

        assertEquals(2.4f, dash.tireFrontLeft?.pressureBar ?: 0f, 0.001f)
        assertEquals(25, dash.tireFrontLeft?.temperatureC)
        assertEquals(true, dash.tireFrontLeft?.pressureAlarm)
        assertEquals(2.5f, dash.tireFrontRight?.pressureBar ?: 0f, 0.001f)
        assertEquals(2.3f, dash.tireRearLeft?.pressureBar ?: 0f, 0.001f)
        assertEquals(2.6f, dash.tireRearRight?.pressureBar ?: 0f, 0.001f)
        assertEquals(24, dash.tireRearRight?.temperatureC)
        assertEquals(true, dash.tireRearRight?.temperatureAlarm)
    }

    @Test
    fun invalidTireSentinelsBecomeUnavailable() {
        val status = VehicleStatusPayload(
            tyreStatus = TyreStatusDto(
                frontLeftPressBar = Float.MIN_VALUE,
                frontLeftTemp = Int.MIN_VALUE,
                rearRightPressBar = 2.4f,
                rearRightTemp = 24,
            )
        )
        val dash = VehicleDashboardMapper.map(
            UpstreamVehicleStatusResponse(data = status),
            null,
            null,
        ) ?: error("dashboard should map")

        assertNull(dash.tireFrontLeft)
        assertNull(dash.tireRearLeft)
        assertFalse(dash.tireFrontRight?.pressureAlarm ?: false)
        assertEquals(2.4f, dash.tireRearRight?.pressureBar ?: 0f, 0.0001f)
    }
}
