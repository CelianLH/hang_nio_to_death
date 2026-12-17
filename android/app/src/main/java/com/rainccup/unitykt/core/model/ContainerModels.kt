package com.rainccup.unitykt.core.model

import java.io.Serializable

/** UnityFS 容器头。全部字段按大端解析。 */
data class UnityFsHeader(
    val signature: String,
    val version: Int,
    val generationVersion: String,
    val engineVersion: String,
    val size: Long,
    val compressedBlocksInfoSize: Long,
    val uncompressedBlocksInfoSize: Long,
    val flags: Int,
) : Serializable {
    val compressionTypeValue: Int get() = flags and COMPRESSION_TYPE_MASK

    val hasDirectoryInfo: Boolean get() = flags and FLAG_HAS_DIRECTORY_INFO != 0

    val blocksInfoAtEnd: Boolean get() = flags and FLAG_BLOCKS_INFO_AT_END != 0

    val needPaddingAtStart: Boolean get() = flags and FLAG_NEED_PADDING_AT_START != 0

    companion object {
        const val SIGNATURE_UNITY_FS = "UnityFS"
        const val COMPRESSION_TYPE_MASK = 0x3F
        const val FLAG_HAS_DIRECTORY_INFO = 0x40
        const val FLAG_BLOCKS_INFO_AT_END = 0x80
        const val FLAG_NEED_PADDING_AT_START = 0x200
    }
}

/** UnityFS 块表中的一项。flags 低 6 位为该块自身的压缩类型。 */
data class StorageBlock(
    val uncompressedSize: Long,
    val compressedSize: Long,
    val flags: Int,
) : Serializable

/** UnityFS 节点表（目录项）中的一项。offset 相对解压后数据流起点。 */
data class BundleNode(
    val path: String,
    val offset: Long,
    val size: Long,
    val flags: Int,
) : Serializable {
    val isDirectory: Boolean get() = flags and NODE_FLAG_DIRECTORY != 0

    val isSerializedFile: Boolean get() = flags and NODE_FLAG_SERIALIZED_FILE != 0

    companion object {
        const val NODE_FLAG_DIRECTORY = 0x01
        const val NODE_FLAG_SERIALIZED_FILE = 0x04
    }
}

/** 解压后的 BlocksInfo：块表 + 节点表。 */
data class BlocksInfo(
    val hash: String,
    val blocks: List<StorageBlock>,
    val nodes: List<BundleNode>,
) : Serializable
