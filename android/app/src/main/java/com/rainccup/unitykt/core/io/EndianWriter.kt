package com.rainccup.unitykt.core.io

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class EndianWriter(private val bigEndian: Boolean = true) {
    private val out = ByteArrayOutputStream()

    val size: Int get() = out.size()

    private fun writeUnsigned(value: Long, count: Int) {
        if (bigEndian) {
            for (i in count - 1 downTo 0) {
                out.write(((value ushr (i * 8)) and 0xFF).toInt())
            }
        } else {
            for (i in 0 until count) {
                out.write(((value ushr (i * 8)) and 0xFF).toInt())
            }
        }
    }

    fun writeU8(value: Int): EndianWriter {
        out.write(value and 0xFF)
        return this
    }

    fun writeU16(value: Int): EndianWriter {
        writeUnsigned(value.toLong() and 0xFFFFL, 2)
        return this
    }

    fun writeU32(value: Long): EndianWriter {
        writeUnsigned(value and 0xFFFFFFFFL, 4)
        return this
    }

    fun writeI32(value: Int): EndianWriter {
        writeUnsigned(value.toLong() and 0xFFFFFFFFL, 4)
        return this
    }

    fun writeI64(value: Long): EndianWriter {
        writeUnsigned(value, 8)
        return this
    }

    fun writeBytes(bytes: ByteArray): EndianWriter {
        out.write(bytes)
        return this
    }

    fun writeCString(value: String): EndianWriter {
        out.write(value.toByteArray(StandardCharsets.UTF_8))
        out.write(0)
        return this
    }

    fun writeZeros(count: Int): EndianWriter {
        repeat(count) { out.write(0) }
        return this
    }

    fun alignTo(alignment: Int): EndianWriter = writeZeros(Alignment.paddingFor(size, alignment))

    fun toByteArray(): ByteArray = out.toByteArray()
}
