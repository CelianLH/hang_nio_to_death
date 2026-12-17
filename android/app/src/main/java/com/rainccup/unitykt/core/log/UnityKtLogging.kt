package com.rainccup.unitykt.core.log

/**
 * 全局 logger 持有者。
 *
 * `core` 内未显式注入 logger 的组件回退到这里。类组件在**该实例首次写日志**时解析并
 * 缓存该值（见各类的 `by lazy`），因此全局实现必须在首次日志发生前设置好；
 * 单例组件每次读取，设置立即生效。
 */
object UnityKtLogging {

    @Volatile
    var logger: UnityKtLogger = NoOpLogger

    /** 恢复默认，供测试隔离。 */
    fun reset() {
        logger = NoOpLogger
    }
}
