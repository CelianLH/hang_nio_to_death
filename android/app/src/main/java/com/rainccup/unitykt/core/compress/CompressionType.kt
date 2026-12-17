package com.rainccup.unitykt.core.compress

/**
 * 压缩类型，取自包头与块 flags 的低 6 位。
 *
 * 官方 Unity 只定义 0–3。这是一个**开放的值类型而非枚举**——枚举无法被外部
 * 扩展，而部分非标准打包工具会占用其它取值表示自定义编码。使用者可以定义
 * 任意取值，只要实现 [CompressionCodec] 并通过 `META-INF/services` 注册即可。
 */
data class CompressionType(val value: Int) : java.io.Serializable {

    /** 官方定义的类型名；自定义取值返回 null。 */
    val name: String? get() = STANDARD_NAMES[value]

    override fun toString(): String = name ?: "Custom($value)"

    companion object {
        @JvmField
        val None = CompressionType(0)

        @JvmField
        val Lzma = CompressionType(1)

        @JvmField
        val Lz4 = CompressionType(2)

        @JvmField
        val Lz4Hc = CompressionType(3)

        /** 官方定义的类型，按取值排序。自定义类型不在此列表中。 */
        @JvmField
        val standardTypes: List<CompressionType> = listOf(None, Lzma, Lz4, Lz4Hc)

        private val STANDARD_NAMES = mapOf(
            0 to "None",
            1 to "Lzma",
            2 to "Lz4",
            3 to "Lz4Hc",
        )

        /** 任何取值都能构造出类型对象；能否解压取决于注册表中是否有对应实现。 */
        fun fromValue(value: Int): CompressionType = CompressionType(value)
    }
}
