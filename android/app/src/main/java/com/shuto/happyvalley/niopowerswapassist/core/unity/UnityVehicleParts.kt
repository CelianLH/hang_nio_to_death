package com.shuto.happyvalley.niopowerswapassist.core.unity

import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardUi

/**
 * Maps the app's vehicle state to the part statuses consumed by the official
 * NIO Unity model. Values follow NIO's DoorTspStatus / WindowTspStatus /
 * LightTspStatus / OtherTspStatus semantics.
 */
object UnityVehicleParts {

    /** NIO's window values are positions (0..100); 0/101/127 are closed states. */
    fun windowPosition(position: Int): Int = if (position in 2..100) position else 0

    fun fromDashboard(dash: VehicleDashboardUi): Map<String, Int> {
        val locked = dash.lockStatusCode == 1
        return linkedMapOf(
            "door_front_left" to if (dash.doorFrontLeftOpen) 1 else 0,
            "door_front_right" to if (dash.doorFrontRightOpen) 1 else 0,
            "door_rear_left" to if (dash.doorRearLeftOpen) 1 else 0,
            "door_rear_right" to if (dash.doorRearRightOpen) 1 else 0,
            "window_front_left" to windowPosition(dash.windowFrontLeftPosition),
            "window_front_right" to windowPosition(dash.windowFrontRightPosition),
            "window_rear_left" to windowPosition(dash.windowRearLeftPosition),
            "window_rear_right" to windowPosition(dash.windowRearRightPosition),
            "window_top" to windowPosition(dash.windowTopPosition),
            "trunk" to if (dash.tailgateOpen) 1 else 0,
            "bonnet" to if (dash.engineHoodOpen) 1 else 0,
            "door_lock_front_left" to if (locked) 0 else 1,
            "door_lock_front_right" to if (locked) 0 else 1,
            "door_lock_rear_left" to if (locked) 0 else 1,
            "door_lock_rear_right" to if (locked) 0 else 1,
            "air_condition" to if (dash.isAcOn) 1 else 0,
            "find_car" to if (dash.isFindMeOn) 1 else 0,
            "light_double_dash" to if (dash.isDaytimeRunningLightOn) 1 else 0,
            "hook" to if (dash.isElectricTowHookDeployed) 1 else 0,
            // Official mapping: part status 1 means the mirror is unfolded.
            "rear_view" to if (dash.rearMirrorStatus == 1) 0 else 1,
        )
    }

    /**
     * The landscape garage editor also exposes the two light parts that have
     * no live vehicle-status source in the official Unity status mapping:
     * the side-lamp mode and the rear lamp.
     */
    fun editorInitialParts(dash: VehicleDashboardUi?): Map<String, Int> {
        val base = dash?.let(::fromDashboard).orEmpty()
        return base + mapOf(
            "light_side_lamp" to 0,
            "light_tail_lamp" to 0,
        )
    }
}
