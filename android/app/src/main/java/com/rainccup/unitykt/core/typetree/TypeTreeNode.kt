package com.rainccup.unitykt.core.typetree

/** TypeTree 中的一个节点。 */
data class TypeTreeNode(
    val version: Int,
    val level: Int,
    val typeFlags: Int,
    val typeName: String,
    val name: String,
    val byteSize: Int,
    val index: Int,
    val metaFlag: Int,
) {
    val isArray: Boolean get() = typeFlags and TYPE_FLAG_ARRAY != 0

    companion object {
        const val TYPE_FLAG_ARRAY = 0x01
    }
}

data class TypeTreeBlob(
    val nodes: List<TypeTreeNode>,
    val stringBufferSize: Int,
)
