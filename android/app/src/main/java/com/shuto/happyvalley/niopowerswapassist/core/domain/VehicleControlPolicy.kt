package com.shuto.happyvalley.niopowerswapassist.core.domain

/** Capability rules mirrored from the official vehicle control UI. */
object VehicleControlPolicy {
    private val drivingUnsupported = setOf(
        VehicleControlAction.UNLOCK_DOORS,
        VehicleControlAction.UNLOCK_START,
        VehicleControlAction.WINDOW_VENT,
        VehicleControlAction.WINDOW_CLOSE,
        VehicleControlAction.TRUNK_OPEN,
        VehicleControlAction.TRUNK_CLOSE,
        VehicleControlAction.GUARD_ON,
        VehicleControlAction.GUARD_OFF,
        VehicleControlAction.MIRROR_EXPAND,
        VehicleControlAction.MIRROR_FOLD,
        VehicleControlAction.FIND,
        VehicleControlAction.FIND_STOP,
    )

    fun blockedReason(dash: VehicleDashboardUi?, action: VehicleControlAction): String? {
        if (dash?.isDriving == true && action in drivingUnsupported) {
            return "当前车辆处于行驶状态，暂不支持该操作"
        }
        return null
    }

    fun isAvailable(dash: VehicleDashboardUi?, action: VehicleControlAction): Boolean =
        blockedReason(dash, action) == null
}
