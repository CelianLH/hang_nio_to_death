package com.rainccup.unitykt.core.spi

import com.rainccup.unitykt.core.log.NoOpLogger
import com.rainccup.unitykt.core.log.UnityKtLogger

/** 暴露给插件的只读上下文。插件不得借此改动画线状态。 */
interface PluginContext {

    val unityVersion: String

    val bundlePath: String

    /** 插件专属 logger；来源已由管线标注。 */
    val logger: UnityKtLogger

    fun log(message: String)
}

class SimplePluginContext @JvmOverloads constructor(
    override val unityVersion: String,
    override val bundlePath: String,
    private val logSink: (String) -> Unit = {},
    override val logger: UnityKtLogger = NoOpLogger,
) : PluginContext {

    override fun log(message: String) {
        logSink(message)
        logger.info(message)
    }
}
