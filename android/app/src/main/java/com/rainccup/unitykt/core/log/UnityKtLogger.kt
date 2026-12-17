package com.rainccup.unitykt.core.log

/**
 * 日志口面。
 *
 * 唯一需要实现的成员是 [log]；四个级别方法与 [named] 都有默认实现。
 * `core` 默认不产生任何输出——未注入实现时全部走 [NoOpLogger]。
 */
interface UnityKtLogger {

    fun log(
        level: LogLevel,
        message: String,
        throwable: Throwable? = null,
        fields: Map<String, Any?> = emptyMap(),
    )

    /** 热点埋点可先判断再构造消息与字段，避免未启用时的无谓开销。 */
    fun isEnabled(level: LogLevel): Boolean = true

    /** 返回带来源标注的子 logger；来源写入 [SOURCE_FIELD]。 */
    fun named(name: String): UnityKtLogger = NamedLogger(name, this)

    fun debug(message: String, throwable: Throwable? = null, fields: Map<String, Any?> = emptyMap()) =
        log(LogLevel.DEBUG, message, throwable, fields)

    fun info(message: String, throwable: Throwable? = null, fields: Map<String, Any?> = emptyMap()) =
        log(LogLevel.INFO, message, throwable, fields)

    fun warn(message: String, throwable: Throwable? = null, fields: Map<String, Any?> = emptyMap()) =
        log(LogLevel.WARN, message, throwable, fields)

    fun error(message: String, throwable: Throwable? = null, fields: Map<String, Any?> = emptyMap()) =
        log(LogLevel.ERROR, message, throwable, fields)

    companion object {
        /** 来源标注使用的保留字段键。 */
        const val SOURCE_FIELD: String = "source"
    }
}

/** 把来源并入 `fields`；阈值判断与被包装的 logger 保持一致。 */
internal class NamedLogger(
    private val name: String,
    private val delegate: UnityKtLogger,
) : UnityKtLogger {

    override fun log(level: LogLevel, message: String, throwable: Throwable?, fields: Map<String, Any?>) =
        delegate.log(level, message, throwable, fields + (UnityKtLogger.SOURCE_FIELD to name))

    override fun isEnabled(level: LogLevel): Boolean = delegate.isEnabled(level)

    override fun named(name: String): UnityKtLogger = NamedLogger("${this.name}.$name", delegate)
}
