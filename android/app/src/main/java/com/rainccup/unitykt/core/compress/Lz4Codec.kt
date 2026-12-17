package com.rainccup.unitykt.core.compress

import com.rainccup.unitykt.core.CompressionException
import net.jpountz.lz4.LZ4Factory

/**
 * UnityFS 使用 LZ4 的 raw block 格式（非 frame），每块独立、无长度前缀。
 * 解压所需的原始长度由块表提供。
 *
 * [CompressionType.Lz4Hc]（flags 值 3）与 [CompressionType.Lz4] 的载荷格式完全一致，
 * 区别只在压缩端所使用的档位，因此复用同一实现，仅以 [type] 区分。
 */
class Lz4Codec @JvmOverloads constructor(
    private val compressionType: CompressionType = CompressionType.Lz4,
) : CompressionCodec {

    override val type: CompressionType get() = compressionType

    override fun decompress(input: ByteArray, expectedSize: Int): ByteArray {
        if (expectedSize < 0) {
            throw CompressionException("LZ4 解压必须提供 expectedSize，实际为 $expectedSize")
        }
        val target = ByteArray(expectedSize)
        try {
            factory.safeDecompressor().decompress(input, 0, input.size, target, 0, expectedSize)
        } catch (e: Exception) {
            throw CompressionException(
                "LZ4 解压失败：输入 ${input.size} 字节，期望输出 $expectedSize 字节",
                e,
            )
        }
        return target
    }

    override fun compress(input: ByteArray): ByteArray {
        val compressor = factory.highCompressor()
        val bound = compressor.maxCompressedLength(input.size)
        val target = ByteArray(bound)
        val written = try {
            compressor.compress(input, 0, input.size, target, 0, bound)
        } catch (e: Exception) {
            throw CompressionException("LZ4 压缩失败：输入 ${input.size} 字节", e)
        }
        return target.copyOf(written)
    }

    private companion object {
        val factory: LZ4Factory = LZ4Factory.fastestInstance()
    }
}
