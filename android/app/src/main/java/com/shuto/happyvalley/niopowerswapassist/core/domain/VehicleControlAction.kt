package com.shuto.happyvalley.niopowerswapassist.core.domain

import com.shuto.happyvalley.niopowerswapassist.core.network.ActionInput

/**
 * Exact confirmation phrases from `backend/src/vehicle_control.rs`.
 */
enum class VehicleControlAction(
    val apiAction: String,
    val title: String,
    val confirmation: String,
    val isHighRisk: Boolean = false
) {
    LOCK("lock", "锁定车辆", "LOCK VEHICLE"),
    UNLOCK_DOORS("unlock-doors", "仅解锁车门", "UNLOCK DOORS", isHighRisk = true),
    UNLOCK_START("unlock-start", "解锁并启动", "UNLOCK AND START", isHighRisk = true),
    AC_ON("ac-on", "开启空调", "START AC"),
    AC_OFF("ac-off", "关闭空调", "STOP AC"),
    SEAT_HEAT_OFF("seat-heat-off", "关闭座椅加热", "STOP SEAT HEATING"),
    GUARD_ON("guard-on", "开启守卫模式", "ENABLE GUARD MODE"),
    GUARD_OFF("guard-off", "关闭守卫模式", "DISABLE GUARD MODE"),
    MIRROR_EXPAND("mirror-expand", "展开后视镜", "EXPAND MIRRORS"),
    FIND("find", "开始寻车", "FIND VEHICLE"),
    FIND_STOP("find-stop", "停止寻车", "STOP FINDING");

    companion object {
        const val SWAP_ORDER_CONFIRMATION = "CREATE SWAP ORDER"
        const val MIN_AC_TEMP = 16.0
        const val MAX_AC_TEMP = 30.0

        fun buildActionInput(
            action: VehicleControlAction,
            expandMirrors: Boolean = false,
            acTemperatureCelsius: Double? = null,
            acRecirculation: Int? = null
        ): ActionInput {
            if (acTemperatureCelsius != null) {
                require(action == AC_ON) { "仅在开启空调时可设置温度" }
                require(acTemperatureCelsius in MIN_AC_TEMP..MAX_AC_TEMP) { "空调温度须在 16–30 °C 之间" }
            }
            if (acRecirculation != null) {
                require(action == AC_ON) { "仅在开启空调时可设置内循环" }
                require(acRecirculation == 0 || acRecirculation == 1) { "循环模式仅支持 0 或 1" }
            }
            val allowMirrorExpand = (action == GUARD_ON || action == GUARD_OFF) && expandMirrors
            return ActionInput(
                action = action.apiAction,
                confirmation = action.confirmation,
                expandMirrors = if (allowMirrorExpand) true else null,
                mirrorConfirmation = if (allowMirrorExpand) MIRROR_EXPAND.confirmation else null,
                temperature = if (action == AC_ON) acTemperatureCelsius else null,
                recirculation = if (action == AC_ON) acRecirculation else null
            )
        }
    }
}
