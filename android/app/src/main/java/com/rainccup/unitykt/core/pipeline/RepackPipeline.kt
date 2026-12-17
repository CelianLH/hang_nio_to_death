package com.rainccup.unitykt.core.pipeline

import com.rainccup.unitykt.core.FormatException
import com.rainccup.unitykt.core.UnityKtException
import com.rainccup.unitykt.core.container.UnityFsReader
import com.rainccup.unitykt.core.container.UnityFsWriter
import com.rainccup.unitykt.core.log.UnityKtLogger
import com.rainccup.unitykt.core.log.UnityKtLogging
import com.rainccup.unitykt.core.model.ContainerManifest
import com.rainccup.unitykt.core.spi.ManifestCodec
import com.rainccup.unitykt.core.spi.PluginRegistry
import java.nio.file.Files
import java.nio.file.Path

data class RepackResult(
    val outputPath: String,
    val byteSize: Long,
    val blockCount: Int,
    val nodeCount: Int,
    val selfCheckPassed: Boolean,
)

/**
 * 重打包管线：读回 manifest → 校验 → 读回各节点当前字节 → 重新分块压缩 → 写盘 → 自检。
 *
 * 使用者可以修改解包目录下的任何资源文件（长度也可变），管线按当前实际字节重建数据流
 * 并同步更新节点偏移。
 */
class RepackPipeline @JvmOverloads constructor(
    private val registry: PluginRegistry = PluginRegistry.empty(),
    private val logger: UnityKtLogger? = null,
    // 默认用「含插件」的注册表构造 reader，保证自检走与写出一致的解码路径
    private val reader: UnityFsReader = UnityFsReader(registry.codecRegistry(), logger),
) {

    /** 管线自身的日志。该实例首次写日志时解析并缓存。 */
    private val log: UnityKtLogger by lazy { (logger ?: UnityKtLogging.logger).named("pipeline.repack") }

    @JvmOverloads
    @Throws(UnityKtException::class)
    fun repack(
        inputDir: Path,
        outputBundle: Path,
        manifestCodec: ManifestCodec,
        manifestFileName: String = UnpackPipeline.DEFAULT_MANIFEST_FILE_NAME,
    ): RepackResult {
        log.info(
            "重打包开始",
            fields = mapOf("input" to inputDir.toString(), "output" to outputBundle.toString()),
        )
        val manifestFile = PipelinePaths.resolveWithin(inputDir, manifestFileName)
        if (!Files.isRegularFile(manifestFile)) {
            log.error("缺少 manifest 文件", fields = mapOf("path" to manifestFile.toString()))
            throw FormatException("缺少 manifest 文件：$manifestFile")
        }
        val manifest = Files.newInputStream(manifestFile).use { manifestCodec.read(it) }
        verify(manifest)

        val entries = manifest.blocksInfo.nodes.map { node ->
            val source = PipelinePaths.resolveWithin(inputDir, node.path)
            if (!Files.isRegularFile(source)) {
                log.error("缺少节点文件", fields = mapOf("path" to node.path, "expected" to source.toString()))
                throw FormatException("缺少节点文件：${node.path}，期望位于 $source")
            }
            UnityFsWriter.Entry(node.path, Files.readAllBytes(source), node.flags)
        }

        val bytes = UnityFsWriter(registry.codecRegistry(), logger).write(
            template = manifest.header,
            compressionType = manifest.compressionType,
            blocksInfoHash = manifest.blocksInfo.hash,
            entries = entries,
        )

        outputBundle.toAbsolutePath().parent?.let { Files.createDirectories(it) }
        Files.write(outputBundle, bytes)

        // 自检：立即回读新产物，避免静默产出可疑文件
        val check = reader.read(bytes)
        val passed = check.entries.size == entries.size && check.blocksInfo.nodes.size == entries.size

        log.info(
            "重打包完成",
            fields = mapOf(
                "bytes" to bytes.size.toLong(),
                "blocks" to check.blocksInfo.blocks.size,
                "nodes" to entries.size,
                "selfCheckPassed" to passed,
            ),
        )

        return RepackResult(
            outputPath = outputBundle.toString(),
            byteSize = bytes.size.toLong(),
            blockCount = check.blocksInfo.blocks.size,
            nodeCount = entries.size,
            selfCheckPassed = passed,
        )
    }

    /** pathId 必须升序且唯一——Unity 侧要求，乱序会导致加载异常。 */
    private fun verify(manifest: ContainerManifest) {
        if (manifest.unityVersion.isBlank()) {
            log.error("manifest 缺少 unityVersion")
            throw FormatException("manifest 缺少 unityVersion，无法确定目标引擎版本")
        }
        if (manifest.blocksInfo.nodes.isEmpty()) {
            log.error("manifest 不包含任何节点")
            throw FormatException("manifest 不包含任何节点，拒绝生成空包")
        }
        val ids = manifest.objects.map { it.pathId }
        if (ids.size != ids.distinct().size) {
            val duplicates = ids.groupingBy { it }.eachCount().filter { it.value > 1 }
            log.error("pathId 存在重复", fields = mapOf("pathId" to duplicates))
            throw FormatException("pathId 存在重复：$duplicates")
        }
        if (ids != ids.sorted()) {
            log.error("pathId 未升序", fields = mapOf("pathId" to ids))
            throw FormatException("pathId 必须升序排列，实际为 $ids")
        }
    }
}
