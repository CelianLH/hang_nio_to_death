package com.rainccup.unitykt.core.container

import com.rainccup.unitykt.core.FormatException
import com.rainccup.unitykt.core.UnityKtException
import com.rainccup.unitykt.core.UnsupportedFormatException
import com.rainccup.unitykt.core.compress.CodecRegistry
import com.rainccup.unitykt.core.compress.CompressionType
import com.rainccup.unitykt.core.io.Alignment
import com.rainccup.unitykt.core.log.LogLevel
import com.rainccup.unitykt.core.log.UnityKtLogger
import com.rainccup.unitykt.core.log.UnityKtLogging
import com.rainccup.unitykt.core.model.BlocksInfo
import com.rainccup.unitykt.core.model.BundleNode
import com.rainccup.unitykt.core.model.StorageBlock
import com.rainccup.unitykt.core.model.UnityFsHeader

/** 解包后的单个节点：节点元数据 + 其解压后的原始字节。 */
data class UnpackedEntry(val node: BundleNode, val data: ByteArray) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as UnpackedEntry

        if (node != other.node) return false
        if (!data.contentEquals(other.data)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = node.hashCode()
        result = 31 * result + data.contentHashCode()
        return result
    }
}

data class ContainerContent(
    val header: UnityFsHeader,
    val compressionType: CompressionType,
    val blocksInfo: BlocksInfo,
    val entries: List<UnpackedEntry>,
    val unityVersion: String,
)

/**
 * UnityFS 容器级解包：头 → BlocksInfo → 逐块解压拼接 → 按节点切分。
 *
 * 头部对齐存在社区分歧（version == 6 但引擎版本较新的包是否按 16 对齐），
 * 因此对 version < 7 的包按候选顺序尝试两种解释。
 */
class UnityFsReader @JvmOverloads constructor(
    private val codecs: CodecRegistry = CodecRegistry.withBuiltins(),
    private val logger: UnityKtLogger? = null,
) {

    /** 该实例首次写日志时解析并缓存：全局实现须在此前设置好。 */
    private val log: UnityKtLogger by lazy { (logger ?: UnityKtLogging.logger).named("container.reader") }

    @Throws(UnityKtException::class)
    fun read(bytes: ByteArray): ContainerContent {
        val header = UnityFsHeaderCodec.read(bytes)
        if (header.signature != UnityFsHeader.SIGNATURE_UNITY_FS) {
            log.error(
                "容器签名不受支持",
                fields = mapOf("signature" to header.signature, "version" to header.version),
            )
            throw UnsupportedFormatException("仅支持 UnityFS 容器，实际 signature=\"${header.signature}\"")
        }
        // 类型值本身总是可表示的；是否存在对应实现由注册表在使用时判定
        val compressionType = CompressionType.fromValue(header.compressionTypeValue)

        val candidates = when {
            header.blocksInfoAtEnd -> listOf(false)
            header.version >= 7 -> listOf(true)
            else -> listOf(false, true)
        }

        var lastError: Exception? = null
        for (forceAlign16 in candidates) {
            try {
                val content = parse(bytes, header, compressionType, forceAlign16)
                if (lastError != null) {
                    log.warn(
                        "按 16 字节对齐回退解析成功",
                        throwable = lastError,
                        fields = mapOf("align16" to forceAlign16, "version" to header.version),
                    )
                }
                log.info(
                    "解析 UnityFS 容器完成",
                    fields = mapOf(
                        "containerVersion" to header.version,
                        "generationVersion" to header.generationVersion,
                        "engineVersion" to header.engineVersion,
                        "compressionType" to compressionType.toString(),
                        "blocksInfoAtEnd" to header.blocksInfoAtEnd,
                        "blocks" to content.blocksInfo.blocks.size,
                        "nodes" to content.blocksInfo.nodes.size,
                        "entries" to content.entries.size,
                    ),
                )
                return content
            } catch (e: Exception) {
                if (log.isEnabled(LogLevel.DEBUG)) {
                    log.debug("候选对齐解析失败", throwable = e, fields = mapOf("align16" to forceAlign16))
                }
                lastError = e
            }
        }
        log.error(
            "无法解析 UnityFS 容器",
            throwable = lastError,
            fields = mapOf("containerVersion" to header.version, "size" to bytes.size),
        )
        throw FormatException("无法解析 UnityFS 容器：${lastError?.message}", lastError)
    }

    private fun parse(
        bytes: ByteArray,
        header: UnityFsHeader,
        compressionType: CompressionType,
        forceAlign16: Boolean,
    ): ContainerContent {
        val headerLength = UnityFsHeaderCodec.headerLength(bytes, forceAlign16)
        val totalSize = if (header.size > 0L) header.size.toInt() else bytes.size

        val blocksInfoStart = if (header.blocksInfoAtEnd) {
            totalSize - header.compressedBlocksInfoSize.toInt()
        } else {
            headerLength
        }
        val blocksInfoEnd = blocksInfoStart + header.compressedBlocksInfoSize.toInt()
        if (blocksInfoStart < 0 || blocksInfoEnd > bytes.size) {
            throw FormatException(
                "BlocksInfo 区间越界：[$blocksInfoStart, $blocksInfoEnd)，文件长度 ${bytes.size}",
            )
        }

        val rawBlocksInfo = decompressPayload(
            compressionType,
            bytes.copyOfRange(blocksInfoStart, blocksInfoEnd),
            header.uncompressedBlocksInfoSize.toInt(),
        )
        val blocksInfo = BlocksInfoCodec.read(rawBlocksInfo)

        // flags 0x200（BlockInfoNeedPaddingAtStart）：块数据起点需要 16 字节对齐。
        // 实测 Unity 2021.3 产物依赖这一点——漏掉会导致块数据整体偏移、解压失败。
        val rawDataStart = if (header.blocksInfoAtEnd) headerLength else blocksInfoEnd
        val dataStart = if (header.needPaddingAtStart) {
            Alignment.alignUp(rawDataStart, BLOCK_DATA_ALIGNMENT)
        } else {
            rawDataStart
        }
        val stream = decompressBlocks(bytes, blocksInfo, dataStart)

        val entries = blocksInfo.nodes
            .filterNot { it.isDirectory }
            .map { node -> UnpackedEntry(node, sliceNode(stream, node)) }

        return ContainerContent(
            header = header,
            compressionType = compressionType,
            blocksInfo = blocksInfo,
            entries = entries,
            unityVersion = header.engineVersion,
        )
    }

    private fun sliceNode(stream: ByteArray, node: BundleNode): ByteArray {
        val from = node.offset.toInt()
        val to = from + node.size.toInt()
        if (from < 0 || to > stream.size) {
            throw FormatException(
                "节点 ${node.path} 的数据区间越界：[$from, $to)，数据流长度 ${stream.size}",
            )
        }
        return stream.copyOfRange(from, to)
    }

    private fun decompressBlocks(
        bytes: ByteArray,
        blocksInfo: BlocksInfo,
        dataStart: Int,
    ): ByteArray {
        val total = blocksInfo.blocks.sumOf { it.uncompressedSize }
        if (total > Int.MAX_VALUE) {
            throw UnsupportedFormatException("解压后数据流过大：$total 字节")
        }
        val out = ByteArray(total.toInt())
        var source = dataStart
        var target = 0
        blocksInfo.blocks.forEachIndexed { index, block ->
            val compressedSize = block.compressedSize.toInt()
            val uncompressedSize = block.uncompressedSize.toInt()
            if (source + compressedSize > bytes.size) {
                throw FormatException(
                    "块数据越界：偏移 $source，长度 $compressedSize，文件长度 ${bytes.size}",
                )
            }
            val payload = bytes.copyOfRange(source, source + compressedSize)
            source += compressedSize
            val declared = CompressionType.fromValue(block.flags and UnityFsHeader.COMPRESSION_TYPE_MASK)
            val decoded = decodeBlock(payload, block)
            if (decoded.size != uncompressedSize) {
                throw FormatException("块解压长度不符：期望 $uncompressedSize，实际 ${decoded.size}")
            }
            if (log.isEnabled(LogLevel.DEBUG)) {
                log.debug(
                    "解压块",
                    fields = mapOf(
                        "index" to index,
                        "blockType" to declared.toString(),
                        "compressed" to compressedSize,
                        "uncompressed" to uncompressedSize,
                        "stored" to (declared == CompressionType.None),
                    ),
                )
            }
            System.arraycopy(decoded, 0, out, target, uncompressedSize)
            target += uncompressedSize
        }
        return out
    }

    /**
     * 按**块自身** flags 的低 6 位决定解压方式。
     *
     * 值 0 表示该块未压缩。其余取值若不在注册表中，会由 [CodecRegistry.get]
     * 抛出带提示的异常——自定义格式应通过插件注册对应的 [CompressionCodec]。
     */
    private fun decodeBlock(payload: ByteArray, block: StorageBlock): ByteArray {
        val declared = CompressionType.fromValue(block.flags and UnityFsHeader.COMPRESSION_TYPE_MASK)
        if (declared == CompressionType.None) {
            return payload
        }
        return codecs[declared].decompress(payload, block.uncompressedSize.toInt())
    }

    private fun decompressPayload(
        compressionType: CompressionType,
        payload: ByteArray,
        expectedSize: Int,
    ): ByteArray {
        if (compressionType == CompressionType.None) {
            return payload
        }
        return codecs[compressionType].decompress(payload, expectedSize)
    }

    private companion object {
        const val BLOCK_DATA_ALIGNMENT = 16
    }
}
