package com.shuto.happyvalley.niopowerswapassist

import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleBrand
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardUi
import com.shuto.happyvalley.niopowerswapassist.core.unity.UnityVehicleParts
import org.junit.Assert.assertEquals
import org.junit.Test

class UnityVehiclePartsTest {

    private fun dashboard(
        lockStatus: Int = 1,
        windowPosition: Int = 0,
        windowTopPosition: Int = 0,
        drl: Boolean = false,
        towHook: Boolean = false,
        mirrorStatus: Int? = null,
    ) = VehicleDashboardUi(
        vehicleId = "v_demo",
        title = "ET5T",
        brand = VehicleBrand.NIO,
        modelType = "ET5T",
        colorLabel = null,
        isConnected = true,
        vehicleStateCode = 2,
        mileageKm = 0.0,
        socPercent = 90.0,
        remainingRangeKm = 400.0,
        remainingActualRangeKm = 350.0,
        chargeStateCode = 0,
        chargingPowerKw = 0.0,
        chargingVoltage = 0.0,
        chargingCurrent = 0.0,
        chargeLimitPercent = 100.0,
        lockStatusCode = lockStatus,
        insideTempC = 22.0,
        outsideTempC = 15.0,
        location = null,
        isSwapping = false,
        isRepairing = false,
        fotaStatusCode = null,
        isSvtActive = false,
        serverTimeEpochSec = 1L,
        imageAvailable = false,
        imageSha256 = null,
        windowFrontLeftPosition = windowPosition,
        windowTopPosition = windowTopPosition,
        isDaytimeRunningLightOn = drl,
        isElectricTowHookDeployed = towHook,
        rearMirrorStatus = mirrorStatus,
    )

    @Test
    fun doorLockStatusMatchesOfficialUnitySemantics() {
        val locked = UnityVehicleParts.fromDashboard(dashboard(lockStatus = 1))
        val unlocked = UnityVehicleParts.fromDashboard(dashboard(lockStatus = 0))
        assertEquals(0, locked["door_lock_front_left"])
        assertEquals(0, locked["door_lock_rear_right"])
        assertEquals(1, unlocked["door_lock_front_left"])
        assertEquals(1, unlocked["door_lock_rear_right"])
    }

    @Test
    fun windowPositionIsSentAsPositionNotBoolean() {
        val parts = UnityVehicleParts.fromDashboard(
            dashboard(windowPosition = 30, windowTopPosition = 55)
        )
        assertEquals(30, parts["window_front_left"])
        assertEquals(55, parts["window_top"])
        assertEquals(0, parts["window_rear_left"])
    }

    @Test
    fun closedWindowSentinelsAreNotMappedToOpen() {
        assertEquals(0, UnityVehicleParts.fromDashboard(dashboard(windowPosition = 101))["window_front_left"])
        assertEquals(0, UnityVehicleParts.fromDashboard(dashboard(windowPosition = 127))["window_front_left"])
    }

    @Test
    fun liveLightTowHookAndMirrorAreMapped() {
        val parts = UnityVehicleParts.fromDashboard(
            dashboard(drl = true, towHook = true, mirrorStatus = 1)
        )
        assertEquals(1, parts["light_double_dash"])
        assertEquals(1, parts["hook"])
        assertEquals(0, parts["rear_view"])

        val unfolded = UnityVehicleParts.fromDashboard(dashboard(mirrorStatus = 0))
        assertEquals(1, unfolded["rear_view"])
    }
}
