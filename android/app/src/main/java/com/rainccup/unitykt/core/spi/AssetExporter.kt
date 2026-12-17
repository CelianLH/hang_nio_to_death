package com.rainccup.unitykt.core.spi

import com.rainccup.unitykt.core.model.AssetObject

/** 导出产物：文件名（相对该对象的导出目录）+ 内容。 */
data class ExportedFile(
    val name: String,
    val content: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as ExportedFile

        if (name != other.name) return false
        if (!content.contentEquals(other.content)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + content.contentHashCode()
        return result
    }
}

/**
 * 外置资源访问。
 *
 * `m_StreamData.path` 形如 `archive:/<cab>/<cab>.resS`，数据本体在 bundle 的另一个节点里，
 * exporter 自己读不到，因此由 `core` 侧把「全部节点」包装成该接口注入。
 *
 * 声明为 `fun interface` 以便用 lambda 实现（SAM 转换）。
 */
fun interface AssetResources {

    /** 按 StreamData 的 path / offset / size 读取；节点缺失或区间越界时返回 null。 */
    fun read(path: String, offset: Long, size: Long): ByteArray?
}

/**
 * 把一个 asset 对象导出为通用格式。一个对象可产出多个文件。
 *
 * 具体支持哪些格式由实现声明；`core` 不认识任何具体格式。
 * 与 [AssetHandler] 并列：handler 产出原始载荷、每个对象一个文件；
 * exporter 产出转换结果、每个对象可有多个文件。
 */
interface AssetExporter {

    val name: String

    val priority: Int get() = 0

    /** 支持的格式 id，顺序即默认优先级，首个为默认格式。格式 id 是开放字符串值。 */
    val formats: List<String>

    fun matches(asset: AssetObject): Boolean

    /** 不支持该格式或其子格式时返回 null，调用方记 WARN 并计入报告失败项。 */
    fun export(
        asset: AssetObject,
        data: ByteArray,
        format: String,
        context: PluginContext,
        resources: AssetResources,
    ): List<ExportedFile>?
}
