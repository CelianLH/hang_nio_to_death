package com.rainccup.unitykt.core

/** 本工具所有可预期失败的基类。 */
open class UnityKtException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** 字节流不符合格式预期：魔数错误、字段越界、对齐异常。 */
class FormatException(message: String, cause: Throwable? = null) : UnityKtException(message, cause)

/** 格式合法但当前不支持：非 UnityFS 容器、未知压缩类型、未知 SerializedFile 版本。 */
class UnsupportedFormatException(message: String, cause: Throwable? = null) : UnityKtException(message, cause)

/** 解压或压缩失败。 */
class CompressionException(message: String, cause: Throwable? = null) : UnityKtException(message, cause)

/** 插件装配或执行失败。 */
class PluginException(message: String, cause: Throwable? = null) : UnityKtException(message, cause)
