package com.shuto.happyvalley.niopowerswapassist.core.unity

import com.unity3d.player.UnityPlayer

/** The single UnityPlayer owned by MainActivity and reused by the vehicle card. */
object UnityPlayerHolder {
    @JvmField var player: UnityPlayer? = null
    @JvmField var entered: Boolean = false
    private var attachedViews = 0

    @Synchronized
    fun onViewAttached() {
        attachedViews++
    }

    /** Returns true only when the last view has been detached. */
    @Synchronized
    fun onViewDetached(): Boolean {
        if (attachedViews > 0) attachedViews--
        return attachedViews == 0
    }

    @Synchronized
    fun claimEnter(): Boolean {
        if (entered) return false
        entered = true
        return true
    }
}
