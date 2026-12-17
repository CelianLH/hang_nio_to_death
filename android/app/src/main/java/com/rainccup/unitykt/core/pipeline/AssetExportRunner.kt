package com.rainccup.unitykt.core.pipeline

import com.rainccup.unitykt.core.container.UnpackedEntry
import com.rainccup.unitykt.core.log.UnityKtLogger
import com.rainccup.unitykt.core.log.UnityKtLogging
import com.rainccup.unitykt.core.model.AssetObject
import com.rainccup.unitykt.core.model.ExportFailure
import com.rainccup.unitykt.core.serialized.SerializedFileReader
import com.rainccup.unitykt.core.spi.AssetExporter
import com.rainccup.unitykt.core.spi.AssetResources
import com.rainccup.unitykt.core.spi.ExportedFile
import com.rainccup.unitykt.core.spi.PluginRegistry
import com.rainccup.unitykt.core.spi.SimplePluginContext
import java.nio.file.Files
import java.nio.file.Path

/** 导出阶段的结果：本阶段写出的文件与失败项。调用方负责并入自己的报告。 */
data class ExportStageResult(
    val writtenFiles: List<String>,
    val failures: List<ExportFailure>,
    val objectCount: Int,
)

/**
 * 对已解压的条目跑导出器并落盘。
 *
 * 「已解压」指 entries 里的节点字节已是解压后的数据流切片；对象表不在其中，
 * 本类对标记为 SerializedFile 的条目自行解析。非 SerializedFile 条目仅作为外置资源来源。
 *
 * 落盘布局：`<节点路径>.d/<pathId>/<导出器给的文件名>`，与既有 handler 的 `.d/` 约定并存。
 *
 * [formats] 为空表示每个导出器使用其 [AssetExporter.formats] 的首项；
 * 非空时只导出这些格式，某导出器都不支持则静默跳过（不计失败）。
 */
class AssetExportRunner @JvmOverloads constructor(
    private val registry: PluginRegistry = PluginRegistry.empty(),
    private val logger: UnityKtLogger? = null,
) {

    private val log: UnityKtLogger by lazy { (logger ?: UnityKtLogging.logger).named("export.runner") }

    fun export(
        entries: List<UnpackedEntry>,
        outputDir: Path,
        formats: List<String> = emptyList(),
    ): ExportStageResult {
        if (registry.exporters.isEmpty()) {
            return ExportStageResult(emptyList(), emptyList(), 0)
        }

        val resources = of(entries)
        val written = mutableListOf<String>()
        val failures = mutableListOf<ExportFailure>()
        var objectCount = 0

        for (entry in entries.filter { it.node.isSerializedFile }) {
            val serialized = try {
                SerializedFileReader.read(entry.data)
            } catch (e: Exception) {
                log.warn(
                    "导出前解析 SerializedFile 失败",
                    throwable = e,
                    fields = mapOf("path" to entry.node.path),
                )
                failures += ExportFailure("serialized", entry.node.path, e.message ?: e.toString())
                continue
            }

            val context = SimplePluginContext(serialized.unityVersion, entry.node.path, logger = log)
            for ((pathId, byteStart, byteSize, _, classId, typeName) in serialized.objects) {
                val asset = AssetObject(
                    path = entry.node.path,
                    pathId = pathId,
                    classId = classId,
                    typeName = typeName,
                    byteStart = byteStart,
                    byteSize = byteSize,
                )
                val exporters = registry.exportersFor(asset)
                if (exporters.isEmpty()) continue

                val offset = (serialized.header.dataOffset + asset.byteStart).toInt()
                val end = offset + asset.byteSize.toInt()
                if (offset < 0 || end > entry.data.size) {
                    failures += ExportFailure(
                        "export",
                        "${asset.path}#${asset.pathId}",
                        "对象字节区间越界：[$offset,$end)",
                    )
                    continue
                }
                objectCount++
                val bytes = entry.data.copyOfRange(offset, end)
                for (exporter in exporters) {
                    val candidates = requestedFormats(exporter, formats)
                    if (candidates.isEmpty()) continue
                    if (formats.isEmpty()) {
                        // 自动模式：依次尝试该导出器声明的各格式，首个成功即止。
                        // 容器往往取决于载荷本身（例如音频：Vorbis→ogg、PCM→wav），
                        // 因此不能只试声明的首个，否则 PCM 音频在默认路径下永远导不出来。
                        val ok = candidates.any { candidate ->
                            writeExported(
                                entry, asset, exporter, bytes, candidate, context, resources,
                                outputDir, written, failures, recordFailure = false,
                            )
                        }
                        if (!ok) {
                            val subject = "${asset.path}#${asset.pathId}"
                            log.warn(
                                "导出器无法产出任何声明的格式",
                                fields = mapOf(
                                    "exporter" to exporter.name,
                                    "pathId" to asset.pathId,
                                    "typeName" to asset.typeName,
                                    "formats" to candidates,
                                ),
                            )
                            failures += ExportFailure(
                                "export",
                                subject,
                                "导出器 ${exporter.name} 无法为 ${asset.typeName} 产出任何声明的格式" +
                                    "（${candidates.joinToString()}），该对象的子格式或所需依赖暂不支持",
                            )
                        }
                    } else {
                        // 显式模式：逐个请求的格式严格导出，失败的逐个记入报告。
                        candidates.forEach { requested ->
                            writeExported(
                                entry, asset, exporter, bytes, requested, context, resources,
                                outputDir, written, failures, recordFailure = true,
                            )
                        }
                    }
                }
            }
        }

        log.info(
            "导出阶段完成",
            fields = mapOf("objects" to objectCount, "written" to written.size, "failures" to failures.size),
        )
        return ExportStageResult(written, failures, objectCount)
    }

    /** 空请求（自动）→ 导出器声明的全部格式，按声明顺序；非空 → 与请求的交集。 */
    private fun requestedFormats(exporter: AssetExporter, formats: List<String>): List<String> =
        if (formats.isEmpty()) exporter.formats else formats.filter { it in exporter.formats }

    private fun writeExported(
        entry: UnpackedEntry,
        asset: AssetObject,
        exporter: AssetExporter,
        bytes: ByteArray,
        format: String,
        context: SimplePluginContext,
        resources: AssetResources,
        outputDir: Path,
        written: MutableList<String>,
        failures: MutableList<ExportFailure>,
        recordFailure: Boolean,
    ): Boolean {
        val subject = "${asset.path}#${asset.pathId}"
        val files: List<ExportedFile> = try {
            exporter.export(asset, bytes, format, context, resources) ?: run {
                // 自动模式下不记失败：导出器自己已记 WARN，稍后由调用方汇总一条。
                if (recordFailure) {
                    log.warn(
                        "导出器放弃该格式",
                        fields = mapOf(
                            "exporter" to exporter.name,
                            "pathId" to asset.pathId,
                            "typeName" to asset.typeName,
                            "format" to format,
                        ),
                    )
                    failures += ExportFailure(
                        "export",
                        subject,
                        "导出器 ${exporter.name} 放弃导出（格式 $format；该对象的子格式或所需依赖暂不支持）",
                    )
                }
                return false
            }
        } catch (e: Exception) {
            if (recordFailure) {
                log.warn(
                    "导出器执行失败",
                    throwable = e,
                    fields = mapOf("exporter" to exporter.name, "pathId" to asset.pathId, "format" to format),
                )
                failures += ExportFailure("export", subject, e.message ?: e.toString())
            }
            return false
        }

        for ((name, content) in files) {
            val relative = "${entry.node.path}.d/${asset.pathId}/$name"
            try {
                val target = PipelinePaths.resolveWithin(outputDir, relative)
                Files.createDirectories(target.parent)
                Files.write(target, content)
                written += relative
            } catch (e: Exception) {
                failures += ExportFailure("export", relative, e.message ?: e.toString())
            }
        }
        return true
    }

    companion object {

        /**
         * 把「全部节点」包装为外置资源访问。
         *
         * StreamData 的 path 形如 `archive:/<cab>/<cab>.resS`，取最后一段即 bundle 节点名；
         * 节点缺失或区间越界返回 null，由调用方判为不支持。
         */
        @JvmStatic
        fun of(entries: List<UnpackedEntry>): AssetResources {
            val byName = entries.associateBy { it.node.path }
            return AssetResources { path, offset, size ->
                val name = path.substringAfterLast('/')
                val data = byName[name]?.data
                val from = offset.toInt()
                val to = from + size.toInt()
                if (data == null || offset < 0 || size < 0 || from < 0 || to > data.size) {
                    null
                } else {
                    data.copyOfRange(from, to)
                }
            }
        }
    }
}
