package com.rainccup.unitykt.core.model

import com.rainccup.unitykt.core.compress.CompressionType
import java.io.Serializable

/** SerializedFile 中的一个对象。 */
data class AssetObject(
    val path: String,
    val pathId: Long,
    val classId: Int,
    val typeName: String,
    val byteStart: Long,
    val byteSize: Long,
) : Serializable

/**
 * 解包与重打包之间的唯一契约。纯数据类，不含任何序列化注解；
 * 具体以何种格式持久化由 [com.rainccup.unitykt.core.spi.ManifestCodec] 决定。
 */
data class ContainerManifest(
    val header: UnityFsHeader,
    val compressionType: CompressionType,
    val blocksInfo: BlocksInfo,
    val objects: List<AssetObject>,
    val unityVersion: String,
    val dataEndianBig: Boolean,
) : Serializable
