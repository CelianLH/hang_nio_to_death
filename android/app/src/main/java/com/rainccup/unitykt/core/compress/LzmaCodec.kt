package com.rainccup.unitykt.core.compress

import com.rainccup.unitykt.core.CompressionException
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.LZMAInputStream
import org.tukaani.xz.LZMAOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * UnityFS 的 LZMA 载荷 = 5 字节头（1 字节 props + 4 字节小端 dictSize）+ LZMA1 raw 流。
 * 与标准 LZMA_ALONE 的 13 字节头不同，UnityFS 不带那 8 字节未压缩长度字段。
 */
class LzmaCodec : CompressionCodec {

    override val type = CompressionType.Lzma

    override fun decompress(input: ByteArray, expectedSize: Int): ByteArray {
        if (input.size < HEADER_SIZE) {
            throw CompressionException("LZMA 载荷过短：${input.size} 字节，至少需要 $HEADER_SIZE 字节")
        }
        if (expectedSize < 0) {
            throw CompressionException("LZMA 解压必须提供 expectedSize，实际为 $expectedSize")
        }
        val propertiesByte = input[0]
        val dictionarySize = (input[1].toLong() and 0xFF) or
            ((input[2].toLong() and 0xFF) shl 8) or
            ((input[3].toLong() and 0xFF) shl 16) or
            ((input[4].toLong() and 0xFF) shl 24)
        val body = input.copyOfRange(HEADER_SIZE, input.size)
        return try {
            LZMAInputStream(
                ByteArrayInputStream(body),
                expectedSize.toLong(),
                propertiesByte,
                dictionarySize.toInt(),
            ).use { it.readBytes() }
        } catch (e: Exception) {
            throw CompressionException(
                "LZMA 解压失败：输入 ${input.size} 字节，期望输出 $expectedSize 字节",
                e,
            )
        }
    }

    override fun compress(input: ByteArray): ByteArray {
        val buffer = ByteArrayOutputStream()
        try {
            LZMAOutputStream(
                buffer,
                LZMA2Options(LZMA2Options.PRESET_DEFAULT).apply { dictSize = DICTIONARY_SIZE },
                input.size.toLong(),
            ).use { it.write(input) }
        } catch (e: Exception) {
            throw CompressionException("LZMA 压缩失败：输入 ${input.size} 字节", e)
        }
        val produced = buffer.toByteArray()
        // LZMAOutputStream 写出 5 字节 props/dictSize + 8 字节未压缩长度。
        // UnityFS 只保留前 5 字节，因此丢弃第 5..12 字节。
        if (produced.size < LZMA_ALONE_HEADER_SIZE) {
            throw CompressionException("LZMA 输出异常过短：${produced.size} 字节")
        }
        val header = produced.copyOfRange(0, HEADER_SIZE)
        val body = produced.copyOfRange(LZMA_ALONE_HEADER_SIZE, produced.size)
        return header + body
    }

    private companion object {
        const val HEADER_SIZE = 5
        const val LZMA_ALONE_HEADER_SIZE = 13
        const val DICTIONARY_SIZE = 1 shl 23
    }
}
