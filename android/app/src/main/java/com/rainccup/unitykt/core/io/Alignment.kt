package com.rainccup.unitykt.core.io

object Alignment {

    @JvmStatic
    fun paddingFor(currentSize: Int, alignment: Int): Int {
        require(alignment > 0) { "alignment 必须为正数，实际为 $alignment" }
        val remainder = currentSize % alignment
        return if (remainder == 0) 0 else alignment - remainder
    }

    @JvmStatic
    fun alignUp(value: Int, alignment: Int): Int = value + paddingFor(value, alignment)

    @JvmStatic
    fun alignUp(value: Long, alignment: Int): Long {
        require(alignment > 0) { "alignment 必须为正数，实际为 $alignment" }
        val remainder = value % alignment
        return if (remainder == 0L) value else value + (alignment - remainder)
    }
}
