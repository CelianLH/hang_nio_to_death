package com.shuto.happyvalley.niopowerswapassist

import com.shuto.happyvalley.niopowerswapassist.core.domain.BatteryReadinessMapper
import com.shuto.happyvalley.niopowerswapassist.core.domain.BatterySlotStatus
import com.shuto.happyvalley.niopowerswapassist.core.network.StationBatteryReadinessDto
import com.shuto.happyvalley.niopowerswapassist.core.network.StationFeePeriodDto
import com.shuto.happyvalley.niopowerswapassist.core.network.StationLiveResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryReadinessMapperTest {

    @Test
    fun mapsAllNioAndOnvoCapacitiesAndStatuses() {
        val response = StationLiveResponse(
            stationId = "st_1",
            stationName = "示例站",
            batteryReadiness = listOf(
                StationBatteryReadinessDto(slotId = 1, capacityKwh = 60.0, progressPercent = 95.0, batteryOccupied = false),
                StationBatteryReadinessDto(slotId = 2, capacityKwh = 85.0, progressPercent = 70.0, batteryOccupied = false),
                StationBatteryReadinessDto(slotId = 3, capacityKwh = 75.0, progressPercent = 100.0, batteryOccupied = true),
                StationBatteryReadinessDto(slotId = 4, capacityKwh = 102.0, progressPercent = 92.0, batteryOccupied = false)
            )
        )
        val ui = BatteryReadinessMapper.toSnapshotUi(response)
        assertEquals(4, ui.batteries.size)
        assertEquals("60 kWh", ui.batteries[0].groupName)
        assertEquals(BatterySlotStatus.READY, ui.batteries[0].status)
        assertEquals("85 kWh", ui.batteries[1].groupName)
        assertEquals(BatterySlotStatus.CHARGING, ui.batteries[1].status)
        assertEquals("75 kWh", ui.batteries[2].groupName)
        assertEquals(BatterySlotStatus.OCCUPIED, ui.batteries[2].status)
        assertEquals("102 kWh", ui.batteries[3].groupName)
        assertEquals(BatterySlotStatus.READY, ui.batteries[3].status)

        val options = BatteryReadinessMapper.availableFilterOptions(ui.batteries, "全部")
        assertEquals(listOf("全部", "60 kWh", "85 kWh", "75 kWh", "102 kWh"), options)
    }

    @Test
    fun feePeriodSupportsMidnightWraparound() {
        val response = StationLiveResponse(
            stationId = "st_1",
            stationName = "示例站",
            feePeriods = listOf(
                StationFeePeriodDto(timePeriod = "22:00-06:00"),
                StationFeePeriodDto(timePeriod = "06:00-22:00")
            )
        )
        val ui = BatteryReadinessMapper.toSnapshotUi(response)
        val night = ui.feePeriods[1] // sorted by startMinute: 06:00 then 22:00
        assertTrue(night.contains(23 * 60))
        assertTrue(night.contains(2 * 60))
        assertFalse(night.contains(10 * 60))
    }
}
