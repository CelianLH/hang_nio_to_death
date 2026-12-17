package com.rainccup.unitykt.core.serialized

/** SerializedFile 头。前 20 字节恒为大端；version >= 22 时头长 48。 */
data class SerializedFileHeader(
    val metadataSize: Long,
    val fileSize: Long,
    val version: Int,
    val dataOffset: Long,
    val endianBig: Boolean,
)

data class TypeTreeNode(
    val version: Int,
    val level: Int,
    val typeFlags: Int,
    val typeStrOffset: Long,
    val nameStrOffset: Long,
    val byteSize: Int,
    val index: Int,
    val metaFlag: Int,
    val refTypeHash: Long,
    val type: String,
    val name: String,
)

data class TypeInfo(
    val classId: Int,
    val isStripped: Boolean,
    val scriptTypeIndex: Int,
    val hasEmbeddedTypeTree: Boolean,
    val typeTreeNodeCount: Int,
    val typeTree: List<TypeTreeNode> = emptyList(),
)

/** 对象表中的一项。[byteStart] 相对 [SerializedFileHeader.dataOffset]。 */
data class ObjectInfo(
    val pathId: Long,
    val byteStart: Long,
    val byteSize: Long,
    val typeIndex: Int,
    val classId: Int,
    val typeName: String,
    val isStripped: Boolean,
)

data class ExternalRef(
    val path: String,
    val guid: String,
    val type: Int,
)

data class SerializedFile(
    val header: SerializedFileHeader,
    val unityVersion: String,
    val targetPlatform: Int?,
    val enableTypeTree: Boolean,
    val types: List<TypeInfo>,
    val objects: List<ObjectInfo>,
    val externals: List<ExternalRef>,
    val rawBytes: ByteArray = ByteArray(0),
) {
    fun objectBytes(objectInfo: ObjectInfo): ByteArray {
        val start = (header.dataOffset + objectInfo.byteStart).toInt()
        val end = start + objectInfo.byteSize.toInt()
        if (start < 0 || end > rawBytes.size) return ByteArray(0)
        return rawBytes.copyOfRange(start, end)
    }
}
