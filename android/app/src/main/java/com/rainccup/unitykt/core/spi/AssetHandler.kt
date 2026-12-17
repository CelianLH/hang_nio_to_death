package com.rainccup.unitykt.core.spi

import com.rainccup.unitykt.core.model.AssetObject

/** handler 产出的可读产物。 */
data class HandledAsset(
    val suggestedFileName: String,
    val content: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as HandledAsset

        if (suggestedFileName != other.suggestedFileName) return false
        if (!content.contentEquals(other.content)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = suggestedFileName.hashCode()
        result = 31 * result + content.contentHashCode()
        return result
    }
}

/**
 * 处理某一类 asset 对象。同一对象有多个 handler 匹配时，priority 大者胜出。
 */
interface AssetHandler {

    val name: String

    val priority: Int get() = 0

    fun matches(asset: AssetObject): Boolean

    /** 返回 null 表示放弃处理，调用方会退回原始字节输出。 */
    fun handle(asset: AssetObject, data: ByteArray, context: PluginContext): HandledAsset?
}
