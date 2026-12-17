package com.rainccup.unitykt.core.compress

import com.rainccup.unitykt.core.UnityKtException
import com.rainccup.unitykt.core.UnsupportedFormatException

/**
 * 压缩编解码器注册表，按压缩类型的取值索引。
 *
 * 内置实现只覆盖官方 Unity 的 0–3。其它取值由使用者的插件提供，
 * 后注册者会覆盖先注册者，因此插件也能替换掉内置实现。
 */
class CodecRegistry {
    private val codecs = LinkedHashMap<Int, CompressionCodec>()

    fun register(codec: CompressionCodec): CodecRegistry {
        codecs[codec.type.value] = codec
        return this
    }

    @Throws(UnityKtException::class)
    operator fun get(type: CompressionType): CompressionCodec = codecs[type.value]
        ?: throw UnsupportedFormatException(
            "未注册的压缩类型：$type（值 ${type.value}）。" +
                "若这是自定义格式，请实现 CompressionCodec 并通过 META-INF/services 注册。",
        )

    fun types(): Set<CompressionType> = codecs.keys.mapTo(LinkedHashSet()) { CompressionType(it) }

    companion object {
        /** 只包含官方定义的类型；自定义类型完全由插件注册。 */
        @JvmStatic
        fun withBuiltins(): CodecRegistry = CodecRegistry()
            .register(NoneCodec())
            .register(LzmaCodec())
            .register(Lz4Codec())
            .register(Lz4Codec(CompressionType.Lz4Hc))
    }
}
