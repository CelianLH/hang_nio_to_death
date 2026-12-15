package com.shuto.happyvalley.niopowerswapassist.core.map

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.shuto.happyvalley.niopowerswapassist.core.domain.LatLon

data class MapTrackPolyline(
    val id: String,
    val label: String,
    val points: List<LatLon>,
    val colorArgb: Long
)

data class MapPin(
    val id: String,
    val title: String,
    val position: LatLon,
    val colorArgb: Long,
    val subtitle: String? = null
)

interface PlatformMapEngine {
    val engineName: String
    val isCommercialKeyConfigured: Boolean

    @Composable
    fun VehicleMapView(
        modifier: Modifier,
        center: LatLon?,
        polylines: List<MapTrackPolyline>,
        pins: List<MapPin>,
        onRecenterClick: (() -> Unit)?
    )
}
