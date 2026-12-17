package com.rainccup.unitykt.core.compress

/**
 * 单个压缩块的编解码器。实现只处理「一块」的载荷，
 * 不涉及 UnityFS 的块表与拼接逻辑。
 */
interface CompressionCodec {

    val type: CompressionType

    /**
     * 解压一个块。[expectedSize] 为解压后的字节数，取 -1 表示长度未知。
     */
    fun decompress(input: ByteArray, expectedSize: Int): ByteArray

    /**
     * 压缩一个块。返回值必须符合 UnityFS 对该压缩类型的载荷约定
     * （例如 LZMA 只保留 5 字节头）。
     */
    fun compress(input: ByteArray): ByteArray
}
