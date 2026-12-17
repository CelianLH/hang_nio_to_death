package com.rainccup.unitykt.core.log

/** 什么都不做的实现：`core` 未注入 logger 时的回退目标。 */
object NoOpLogger : UnityKtLogger {

    override fun log(level: LogLevel, message: String, throwable: Throwable?, fields: Map<String, Any?>) = Unit

    override fun isEnabled(level: LogLevel): Boolean = false
}
