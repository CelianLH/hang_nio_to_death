package com.rainccup.unitykt.core.pipeline

import com.rainccup.unitykt.core.UnityKtException
import com.rainccup.unitykt.core.container.UnityFsReader
import com.rainccup.unitykt.core.container.UnpackedEntry
import com.rainccup.unitykt.core.log.LogLevel
import com.rainccup.unitykt.core.log.UnityKtLogger
import com.rainccup.unitykt.core.log.UnityKtLogging
import com.rainccup.unitykt.core.model.AssetObject
import com.rainccup.unitykt.core.model.ContainerManifest
import com.rainccup.unitykt.core.model.ExportFailure
import com.rainccup.unitykt.core.model.ExportReport
import com.rainccup.unitykt.core.serialized.SerializedFile
import com.rainccup.unitykt.core.serialized.SerializedFileReader
import com.rainccup.unitykt.core.spi.ManifestCodec
import com.rainccup.unitykt.core.spi.PluginRegistry
import com.rainccup.unitykt.core.spi.SimplePluginContext
import java.nio.file.Files
import java.nio.file.Path

/**
 * 解包管线：容器解包 → 逐节点落盘 →（SerializedFile 节点）元数据解析 →
 * 汇总 manifest 并由注入的 codec 写出。
 *
 * 单个节点失败只记录到报告，不中断整包处理；容器级错误直接抛出。
 */
class UnpackPipeline @JvmOverloads constructor(
    private val registry: PluginRegistry = PluginRegistry.empty(),
    private val logger: UnityKtLogger? = null,
    // 默认用「含插件」的注册表构造 reader，否则插件提供的自定义压缩类型不会被使用
    private val reader: UnityFsReader = UnityFsReader(registry.codecRegistry(), logger),
) {

    // 原样传入的 logger 先解析一次，再由各自的需要派生命名变体：
    // 子组件（reader / writer）拿未命名的 logger 自行命名，避免来源被串成 pipeline.unpack.container.reader。
    private val baseLog: UnityKtLogger by lazy { logger ?: UnityKtLogging.logger }

    /** 管线自身的日志。该实例首次写日志时解析并缓存。 */
    private val log: UnityKtLogger by lazy { baseLog.named("pipeline.unpack") }

    /** 传给插件的日志：独立命名，不与管线来源串接。 */
    private val pluginLog: UnityKtLogger by lazy { baseLog.named("plugin") }

    @JvmOverloads
    @Throws(UnityKtException::class)
    fun unpack(
        bundlePath: Path,
        outputDir: Path,
        manifestCodec: ManifestCodec,
        manifestFileName: String = DEFAULT_MANIFEST_FILE_NAME,
        exportFormats: List<String> = emptyList(),
    ): ExportReport {
        val bytes = Files.readAllBytes(bundlePath)
        log.info(
            "解包开始",
            fields = mapOf(
                "bundle" to bundlePath.toString(),
                "bytes" to bytes.size,
                "output" to outputDir.toString(),
            ),
        )
        val content = reader.read(bytes)
        Files.createDirectories(outputDir)

        val failures = mutableListOf<ExportFailure>()
        val written = mutableListOf<String>()
        val objects = mutableListOf<AssetObject>()
        val context = SimplePluginContext(
            content.unityVersion,
            bundlePath.toString(),
            logger = pluginLog,
        )

        for (entry in content.entries) {
            try {
                val target = PipelinePaths.resolveWithin(outputDir, entry.node.path)
                Files.createDirectories(target.parent)
                Files.write(target, entry.data)
                written += entry.node.path
                if (log.isEnabled(LogLevel.DEBUG)) {
                    log.debug("落盘节点", fields = mapOf("path" to entry.node.path, "size" to entry.data.size))
                }
            } catch (e: Exception) {
                log.warn(
                    "节点落盘失败",
                    throwable = e,
                    fields = mapOf("path" to entry.node.path),
                )
                failures += ExportFailure("write", entry.node.path, e.message ?: e.toString())
                continue
            }

            if (entry.node.isSerializedFile) {
                parseObjects(entry, context, outputDir, written, objects, failures)
            }
        }

        val manifest = ContainerManifest(
            header = content.header,
            compressionType = content.compressionType,
            blocksInfo = content.blocksInfo,
            objects = objects,
            unityVersion = content.unityVersion,
            dataEndianBig = false,
        )
        writeManifest(manifest, outputDir, manifestCodec, manifestFileName, failures)

        val exportStage = AssetExportRunner(registry, logger)
            .export(content.entries, outputDir, exportFormats)
        written += exportStage.writtenFiles
        failures += exportStage.failures

        log.info(
            "解包完成",
            fields = mapOf(
                "blocks" to content.blocksInfo.blocks.size,
                "nodes" to content.entries.size,
                "objects" to objects.size,
                "exported" to exportStage.objectCount,
                "written" to written.size,
                "failures" to failures.size,
            ),
        )

        return ExportReport(
            bundlePath = bundlePath.toString(),
            blockCount = content.blocksInfo.blocks.size,
            nodeCount = content.entries.size,
            objectCount = objects.size,
            writtenFiles = written,
            failures = failures,
        )
    }

    private fun parseObjects(
        entry: UnpackedEntry,
        context: SimplePluginContext,
        outputDir: Path,
        written: MutableList<String>,
        objects: MutableList<AssetObject>,
        failures: MutableList<ExportFailure>,
    ) {
        val serialized: SerializedFile = try {
            SerializedFileReader.read(entry.data)
        } catch (e: Exception) {
            log.warn(
                "SerializedFile 解析失败",
                throwable = e,
                fields = mapOf("path" to entry.node.path),
            )
            failures += ExportFailure("serialized", entry.node.path, e.message ?: e.toString())
            return
        }
        for (info in serialized.objects) {
            val asset = AssetObject(
                path = entry.node.path,
                pathId = info.pathId,
                classId = info.classId,
                typeName = info.typeName,
                byteStart = info.byteStart,
                byteSize = info.byteSize,
            )
            if (!registry.accepts(asset)) continue
            objects += asset
            runHandlers(entry, asset, serialized, context, outputDir, written, failures)
        }
    }

    /** 对象字节相对 [SerializedFile.header.dataOffset] 定位；handler 产物写回解包目录。 */
    private fun runHandlers(
        entry: UnpackedEntry,
        asset: AssetObject,
        serialized: SerializedFile,
        context: SimplePluginContext,
        outputDir: Path,
        written: MutableList<String>,
        failures: MutableList<ExportFailure>,
    ) {
        val handler = registry.handlerFor(asset)
        if (handler == null) {
            if (log.isEnabled(LogLevel.DEBUG)) {
                log.debug(
                    "无匹配 handler",
                    fields = mapOf("path" to asset.path, "pathId" to asset.pathId, "typeName" to asset.typeName),
                )
            }
            return
        }
        if (log.isEnabled(LogLevel.DEBUG)) {
            log.debug(
                "命中 handler",
                fields = mapOf(
                    "handler" to handler.name,
                    "pathId" to asset.pathId,
                    "typeName" to asset.typeName,
                    "byteStart" to asset.byteStart,
                    "byteSize" to asset.byteSize,
                ),
            )
        }
        val offset = (serialized.header.dataOffset + asset.byteStart).toInt()
        val end = offset + asset.byteSize.toInt()
        if (offset < 0 || end > entry.data.size) {
            failures += ExportFailure("handler", "${asset.path}#${asset.pathId}", "对象字节区间越界：[$offset,$end)")
            return
        }
        val handled = try {
            handler.handle(asset, entry.data.copyOfRange(offset, end), context)
        } catch (e: Exception) {
            log.warn(
                "handler 执行失败",
                throwable = e,
                fields = mapOf("handler" to handler.name, "pathId" to asset.pathId),
            )
            failures += ExportFailure("handler", "${asset.path}#${asset.pathId}", e.message ?: e.toString())
            return
        } ?: return

        // 用伴生目录承接 handler 产物：节点 path 本身是一个文件，不能在其下再建文件
        val relative = "${entry.node.path}.d/${handled.suggestedFileName}"
        try {
            val target = PipelinePaths.resolveWithin(outputDir, relative)
            Files.createDirectories(target.parent)
            Files.write(target, handled.content)
            written += relative
        } catch (e: Exception) {
            failures += ExportFailure("handler", relative, e.message ?: e.toString())
        }
    }

    private fun writeManifest(
        manifest: ContainerManifest,
        outputDir: Path,
        manifestCodec: ManifestCodec,
        manifestFileName: String,
        failures: MutableList<ExportFailure>,
    ) {
        try {
            val target = PipelinePaths.resolveWithin(outputDir, manifestFileName)
            Files.newOutputStream(target).use { manifestCodec.write(manifest, it) }
        } catch (e: Exception) {
            failures += ExportFailure("manifest", manifestFileName, e.message ?: e.toString())
        }
    }

    companion object {
        const val DEFAULT_MANIFEST_FILE_NAME = "manifest.ktm"
    }
}
