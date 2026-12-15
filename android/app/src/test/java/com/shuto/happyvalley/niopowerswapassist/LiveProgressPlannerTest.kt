package com.shuto.happyvalley.niopowerswapassist

import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleBrand
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardUi
import com.shuto.happyvalley.niopowerswapassist.core.network.ActiveServiceOrder
import com.shuto.happyvalley.niopowerswapassist.core.notifications.LiveProgressMode
import com.shuto.happyvalley.niopowerswapassist.core.notifications.LiveProgressPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveProgressPlannerTest {

    private fun baseDashboard(
        chargeStateCode: Int? = 0,
        isSwapping: Boolean = false
    ) = VehicleDashboardUi(
        vehicleId = "v_demo",
        title = "乐道L90",
        brand = VehicleBrand.ONVO,
        modelType = "L90",
        colorLabel = "云白",
        isConnected = true,
        vehicleStateCode = 0,
        mileageKm = 1200.0,
        socPercent = 72.0,
        remainingRangeKm = 400.0,
        remainingActualRangeKm = 350.0,
        chargeStateCode = chargeStateCode,
        chargingPowerKw = 11.2,
        chargingVoltage = 720.0,
        chargingCurrent = 15.5,
        chargeLimitPercent = 90.0,
        lockStatusCode = 1,
        insideTempC = 22.0,
        outsideTempC = 14.0,
        location = null,
        isSwapping = isSwapping,
        isRepairing = false,
        fotaStatusCode = null,
        isSvtActive = false,
        serverTimeEpochSec = 1796800000,
        imageAvailable = false,
        imageSha256 = null
    )

    @Test
    fun swapQueueTakesPriorityOverCharging() {
        val order = ActiveServiceOrder(
            orderNo = "ord_01",
            orderType = "power_swap",
            stationName = "科技园区换电站",
            vehiclesAhead = 1,
            estimatedWaitMinutes = 5
        )
        val plan = LiveProgressPlanner.plan(baseDashboard(chargeStateCode = 1), listOf(order))
        assertNotNull(plan)
        assertEquals(LiveProgressMode.SWAP_QUEUE, plan!!.mode)
        assertTrue(plan.subtitle.contains("前方 1 辆"))
        assertEquals(75, plan.progressPercent)
    }

    @Test
    fun swappingTakesPriorityWhenNoOrderPresent() {
        val plan = LiveProgressPlanner.plan(baseDashboard(chargeStateCode = 0, isSwapping = true), emptyList())
        assertNotNull(plan)
        assertEquals(LiveProgressMode.SWAPPING, plan!!.mode)
        assertEquals(90, plan.progressPercent)
    }

    @Test
    fun chargingFormatsPowerAndSocProgress() {
        val plan = LiveProgressPlanner.plan(
            baseDashboard(chargeStateCode = 1, isSwapping = false),
            emptyList(),
            chargedEnergyKwh = 14.5
        )
        assertNotNull(plan)
        assertEquals(LiveProgressMode.CHARGING, plan!!.mode)
        assertEquals(72, plan.progressPercent)
        assertTrue(plan.subtitle.contains("11.2 kW"))
        assertTrue(plan.subtitle.contains("上限 90%"))
        assertTrue(plan.subtitle.contains("14.5 kWh"))
    }

    @Test
    fun idleStateCancelsNotification() {
        val plan = LiveProgressPlanner.plan(baseDashboard(chargeStateCode = 0, isSwapping = false), emptyList())
        assertNull(plan)
    }
}
