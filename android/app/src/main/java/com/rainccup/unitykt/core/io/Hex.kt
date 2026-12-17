@file:JvmName("Hex")

package com.rainccup.unitykt.core.io

import com.rainccup.unitykt.core.FormatException

private const val HEX_DIGITS = "0123456789abcdef"

@JvmName("toHexString")
fun ByteArray.toHexString(): String = buildString(size * 2) {
    for (byte in this@toHexString) {
        val value = byte.toInt() and 0xFF
        append(HEX_DIGITS[value ushr 4])
        append(HEX_DIGITS[value and 0x0F])
    }
}

@JvmName("hexToBytes")
fun String.hexToBytes(): ByteArray {
    if (length % 2 != 0) {
        throw FormatException("十六进制字符串长度必须为偶数，实际 $length")
    }
    return ByteArray(length / 2) { index ->
        val high = digitAt(index * 2)
        val low = digitAt(index * 2 + 1)
        ((high shl 4) or low).toByte()
    }
}

private fun String.digitAt(index: Int): Int {
    val value = Character.digit(this[index], 16)
    if (value < 0) {
        throw FormatException("非法十六进制字符 '${this[index]}'，位置 $index")
    }
    return value
}
