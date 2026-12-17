package com.shuto.happyvalley.niopowerswapassist.core.domain

import com.shuto.happyvalley.niopowerswapassist.core.network.SendRoutePoiInput
import kotlinx.serialization.Serializable

/** A user-saved route composition, mirroring iOS `SavedRoutePreset`. */
@Serializable
data class SavedRoutePreset(
    val id: String,
    val name: String,
    val origin: SendRoutePoiInput? = null,
    val waypoints: List<SendRoutePoiInput> = emptyList(),
    val destination: SendRoutePoiInput,
    val includeChargeStops: Boolean = true,
    val createdAtMs: Long = 0L,
    val lastUsedAtMs: Long = 0L
) {
    val waypointCount: Int get() = waypoints.size
    val subtitle: String
        get() = buildString {
            if (waypointCount > 0) append("经 $waypointCount 点 → ")
            append(destination.name)
        }
}
