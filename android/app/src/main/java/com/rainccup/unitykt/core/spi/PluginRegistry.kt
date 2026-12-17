package com.rainccup.unitykt.core.spi

import com.rainccup.unitykt.core.compress.CodecRegistry
import com.rainccup.unitykt.core.compress.CompressionCodec
import com.rainccup.unitykt.core.log.UnityKtLogger
import com.rainccup.unitykt.core.log.UnityKtLogging
import com.rainccup.unitykt.core.model.AssetObject
import com.rainccup.unitykt.core.typetree.TypeTreeBlob
import java.util.ServiceConfigurationError
import java.util.ServiceLoader

/** 装配结果中未能加载的插件记录。 */
data class DiscoveryReport(
    val registry: PluginRegistry,
    val failures: List<String>,
)

/**
 * 扩展点注册表。通过 [ServiceLoader] 发现全部实现，内置实现以最低优先级预置，
 * 插件注册的同类型实现会覆盖内置实现。
 */
class PluginRegistry @JvmOverloads constructor(
    val compressionCodecs: List<CompressionCodec> = emptyList(),
    val manifestCodecs: List<ManifestCodec> = emptyList(),
    val assetHandlers: List<AssetHandler> = emptyList(),
    val typeTreeProviders: List<TypeTreeProvider> = emptyList(),
    val assetFilters: List<AssetFilter> = emptyList(),
    val exporters: List<AssetExporter> = emptyList(),
) {
    /** 内置 codec 打底，插件 codec 覆盖同类型。 */
    fun codecRegistry(): CodecRegistry {
        val registry = CodecRegistry.withBuiltins()
        compressionCodecs.forEach { registry.register(it) }
        return registry
    }

    fun handlerFor(asset: AssetObject): AssetHandler? = assetHandlers.firstOrNull { it.matches(asset) }

    /** 匹配该对象的全部导出器，已按 priority 降序。 */
    fun exportersFor(asset: AssetObject): List<AssetExporter> = exporters.filter { it.matches(asset) }

    fun accepts(asset: AssetObject): Boolean = assetFilters.all { it.accept(asset) }

    fun typeTreeFor(classId: Int, unityVersion: String): TypeTreeBlob? =
        typeTreeProviders.firstNotNullOfOrNull { it.provide(classId, unityVersion) }

    /** [name] 为 null 时取优先级最高的 manifest codec。 */
    fun manifestCodec(name: String?): ManifestCodec? =
        if (name == null) manifestCodecs.firstOrNull() else manifestCodecs.firstOrNull { it.name == name }

    companion object {

        /** 未显式设置时回退到 [UnityKtLogging.logger]；单例每次读取，设置立即生效。 */
        @Volatile
        var logger: UnityKtLogger? = null

        private val log: UnityKtLogger get() = (logger ?: UnityKtLogging.logger).named("plugin.registry")

        @JvmStatic
        fun empty(): PluginRegistry = PluginRegistry()

        @JvmStatic
        @JvmOverloads
        fun of(
            compressionCodecs: List<CompressionCodec> = emptyList(),
            manifestCodecs: List<ManifestCodec> = emptyList(),
            assetHandlers: List<AssetHandler> = emptyList(),
            typeTreeProviders: List<TypeTreeProvider> = emptyList(),
            assetFilters: List<AssetFilter> = emptyList(),
            exporters: List<AssetExporter> = emptyList(),
        ): PluginRegistry = PluginRegistry(
            compressionCodecs = compressionCodecs,
            manifestCodecs = manifestCodecs,
            assetHandlers = assetHandlers.sortedByDescending { it.priority },
            typeTreeProviders = typeTreeProviders.sortedByDescending { it.priority },
            assetFilters = assetFilters,
            exporters = exporters.sortedByDescending { it.priority },
        )

        @JvmStatic
        @JvmOverloads
        fun discover(classLoader: ClassLoader = PluginRegistry::class.java.classLoader): PluginRegistry =
            discoverReport(classLoader).registry

        /**
         * 单个插件装配失败（ServiceConfigurationError 或构造抛错）只记录到
         * [DiscoveryReport.failures]，不影响其余插件与主流程。
         */
        @JvmStatic
        @JvmOverloads
        fun discoverReport(classLoader: ClassLoader = PluginRegistry::class.java.classLoader): DiscoveryReport {
            val failures = mutableListOf<String>()

            fun <T> load(type: Class<T>): List<T> {
                val loaded = mutableListOf<T>()
                val iterator = ServiceLoader.load(type, classLoader).iterator()
                while (true) {
                    val hasNext = try {
                        iterator.hasNext()
                    } catch (e: ServiceConfigurationError) {
                        failures += "${type.name}：${e.message}"
                        false
                    }
                    if (!hasNext) break
                    try {
                        loaded += iterator.next()
                    } catch (e: Throwable) {
                        failures += "${type.name}：${e.message}"
                    }
                }
                return loaded
            }

            val registry = of(
                compressionCodecs = load(CompressionCodec::class.java),
                manifestCodecs = load(ManifestCodec::class.java),
                assetHandlers = load(AssetHandler::class.java),
                typeTreeProviders = load(TypeTreeProvider::class.java),
                assetFilters = load(AssetFilter::class.java),
                exporters = load(AssetExporter::class.java),
            )
            failures.forEach { log.warn("插件装配失败", fields = mapOf("detail" to it)) }
            return DiscoveryReport(registry, failures)
        }
    }
}
