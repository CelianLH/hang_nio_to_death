package com.rainccup.unitykt.core.spi

import com.rainccup.unitykt.core.model.ContainerManifest
import java.io.InputStream
import java.io.OutputStream

/**
 * manifest 的持久化实现。
 *
 * 核心模块不提供任何实现，也不依赖任何序列化框架：使用者可以用 JSON、YAML、
 * 属性文件甚至二进制格式自行实现本接口，并通过 SPI 注册替换默认实现。
 */
interface ManifestCodec {

    /** 实现的标识名，用于日志与 `plugins` 命令展示。 */
    val name: String

    fun write(manifest: ContainerManifest, out: OutputStream)

    fun read(input: InputStream): ContainerManifest
}
