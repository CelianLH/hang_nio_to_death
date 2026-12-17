package com.rainccup.unitykt.core.io

import com.rainccup.unitykt.core.FormatException
import java.nio.charset.StandardCharsets

/**
 * 基于字节数组的游标式读取器。UnityFS 头与 BlocksInfo 一律使用大端，
 * SerializedFile 则按自身 endian 字段切换。
 */
class EndianReader(
    private val data: ByteArray,
    var position: Int = 0,
    var bigEndian: Boolean = true,
) {
    val remaining: Int get() = data.size - position

    fun seek(offset: Int) {
        position = offset
    }

    fun skip(count: Int) {
        requireOffset(count)
        position += count
    }

    /** 把游标推进到 [alignment] 的下一个整数倍。 */
    fun alignTo(alignment: Int) {
        skip(Alignment.paddingFor(position, alignment))
    }

    private fun requireOffset(count: Int): Int {
        val start = position
        if (start < 0 || count < 0 || start + count > data.size) {
            throw FormatException("读取越界：需要 $count 字节，偏移 $start，数据总长 ${data.size}")
        }
        return start
    }

    private fun readUnsigned(count: Int): Long {
        val offset = requireOffset(count)
        var value = 0L
        if (bigEndian) {
            for (i in 0 until count) {
                value = (value shl 8) or (data[offset + i].toLong() and 0xFF)
            }
        } else {
            for (i in count - 1 downTo 0) {
                value = (value shl 8) or (data[offset + i].toLong() and 0xFF)
            }
        }
        position = offset + count
        return value
    }

    fun readU8(): Int = readUnsigned(1).toInt()

    fun readU16(): Int = readUnsigned(2).toInt()

    fun readU32(): Long = readUnsigned(4)

    fun readI32(): Int = readUnsigned(4).toInt()

    fun readU64(): Long = readUnsigned(8)

    fun readI64(): Long = readUnsigned(8)

    fun readBytes(count: Int): ByteArray {
        val offset = requireOffset(count)
        position = offset + count
        return data.copyOfRange(offset, offset + count)
    }

    /** 读取以 0x00 结尾的 UTF-8 字符串，并消费终结符。 */
    fun readCString(): String {
        val start = position
        var end = start
        while (end < data.size && data[end] != 0.toByte()) {
            end++
        }
        if (end >= data.size) {
            throw FormatException("字符串缺少 0x00 终结符，起始偏移 $start")
        }
        position = end + 1
        return String(data, start, end - start, StandardCharsets.UTF_8)
    }
}
