package com.rainccup.unitykt.export.unity

/**
 * Unity 对象的通用读取原语。
 *
 * 对象字节序由所属 SerializedFile 决定，而 SPI 未把它传给导出器，
 * 因此调用方必须「两种都试 + 严格自洽校验」，不得凭猜测取值。
 */
internal object UnityObjects {

    /** 名字长度上限：超过即判为长度字段不可信。 */
    private const val MAX_NAME_LENGTH = 4096

    data class NameRef(val name: String, val nextOffset: Int)

    fun readI32(data: ByteArray, offset: Int, bigEndian: Boolean): Int {
        var value = 0
        for (i in 0 until 4) {
            val shift = if (bigEndian) 24 - i * 8 else i * 8
            value = value or ((data[offset + i].toInt() and 0xFF) shl shift)
        }
        return value
    }

    fun alignUp(value: Int, alignment: Int): Int {
        val remainder = value % alignment
        return if (remainder == 0) value else value + (alignment - remainder)
    }

    fun readI64(data: ByteArray, offset: Int, bigEndian: Boolean): Long {
        var value = 0L
        for (i in 0 until 8) {
            val shift = if (bigEndian) 56 - i * 8 else i * 8
            value = value or ((data[offset + i].toLong() and 0xFF) shl shift)
        }
        return value
    }

    /** 读取 `i32` 长度前缀的字符串；越界或长度不合理时返回 null。 */
    fun readLengthPrefixedString(data: ByteArray, offset: Int, bigEndian: Boolean): String? {
        if (offset + 4 > data.size) return null
        val length = readI32(data, offset, bigEndian)
        if (length !in 0 .. MAX_NAME_LENGTH) return null
        if (offset + 4 + length > data.size) return null
        return String(data, offset + 4, length, Charsets.UTF_8)
    }

    /**
     * 读取 `m_Name`（`i32` 长度 + 字节，随后补齐到 4 字节倍数）。
     * 长度不合理或越界时返回 null。
     */
    fun readName(data: ByteArray, bigEndian: Boolean): NameRef? {
        if (data.size < 8) return null
        val length = readI32(data, 0, bigEndian)
        if (length !in 0 .. MAX_NAME_LENGTH) return null
        if (4 + length > data.size) return null
        val name = String(data, 4, length, Charsets.UTF_8)
        return NameRef(name, alignUp(4 + length, 4))
    }

    /** 依次尝试小端、大端，返回首个自洽结果。 */
    fun <T> tryBothEndianness(data: ByteArray, parse: (ByteArray, Boolean) -> T?): T? =
        parse(data, false) ?: parse(data, true)
}
