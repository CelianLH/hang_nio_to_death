package com.rainccup.unitykt.core.container

import com.rainccup.unitykt.core.compress.CodecRegistry
import com.rainccup.unitykt.core.UnityKtException
import com.rainccup.unitykt.core.compress.CompressionType
import com.rainccup.unitykt.core.io.Alignment
import com.rainccup.unitykt.core.log.LogLevel
import com.rainccup.unitykt.core.log.UnityKtLogger
import com.rainccup.unitykt.core.log.UnityKtLogging
import com.rainccup.unitykt.core.model.BlocksInfo
import com.rainccup.unitykt.core.model.BundleNode
import com.rainccup.unitykt.core.model.StorageBlock
import com.rainccup.unitykt.core.model.UnityFsHeader
import java.io.ByteArrayOutputStream

/**
 * 把资源数据组装为 UnityFS 容器。
 *
 * 分块策略与 Unity 一致：压缩后不小于原始长度的块，按原始数据存储并把该块
 * flags 的低 6 位置 0；解包端据此判定该块未压缩。
 */
class UnityFsWriter @JvmOverloads constructor(
    private val codecs: CodecRegistry = CodecRegistry.withBuiltins(),
    private val logger: UnityKtLogger? = null,
) {

    /** 该实例首次写日志时解析并缓存：全局实现须在此前设置好。 */
    private val log: UnityKtLogger by lazy { (logger ?: UnityKtLogging.logger).named("container.writer") }

    data class Entry(val path: String, val data: ByteArray, val flags: Int) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false

            other as Entry

            if (flags != other.flags) return false
            if (path != other.path) return false
            if (!data.contentEquals(other.data)) return false

            return true
        }

        override fun hashCode(): Int {
            var result = flags
            result = 31 * result + path.hashCode()
            result = 31 * result + data.contentHashCode()
            return result
        }
    }

    @JvmOverloads
    @Throws(UnityKtException::class)
    fun write(
        template: UnityFsHeader,
        compressionType: CompressionType,
        blocksInfoHash: String,
        entries: List<Entry>,
        blockSize: Int = DEFAULT_BLOCK_SIZE,
        blocksInfoAtEnd: Boolean = template.blocksInfoAtEnd,
    ): ByteArray {
        require(blockSize > 0) { "blockSize 必须为正数，实际为 $blockSize" }
        val codec = if (compressionType == CompressionType.None) null else codecs[compressionType]

        val stream = ByteArrayOutputStream()
        val nodes = ArrayList<BundleNode>(entries.size)
        for ((path, data, flags) in entries) {
            val offset = stream.size().toLong()
            stream.write(data)
            nodes += BundleNode(path, offset, data.size.toLong(), flags)
        }
        val data = stream.toByteArray()

        val blocks = ArrayList<StorageBlock>()
        val payloads = ArrayList<ByteArray>()
        var cursor = 0
        var blockIndex = 0
        var rawStoredBlocks = 0
        while (cursor < data.size) {
            val end = minOf(cursor + blockSize, data.size)
            val chunk = data.copyOfRange(cursor, end)
            cursor = end

            val payload: ByteArray
            val flags: Int
            if (codec == null) {
                payload = chunk
                flags = 0
            } else {
                val compressed = codec.compress(chunk)
                if (compressed.size >= chunk.size) {
                    // 压缩无收益：按原始数据存储，块 flags 低 6 位置 0
                    payload = chunk
                    flags = 0
                    rawStoredBlocks++
                } else {
                    payload = compressed
                    flags = compressionType.value
                }
            }

            if (log.isEnabled(LogLevel.DEBUG)) {
                log.debug(
                    "压缩块",
                    fields = mapOf(
                        "index" to blockIndex,
                        "compressed" to payload.size,
                        "uncompressed" to chunk.size,
                        "flags" to flags,
                    ),
                )
            }

            blocks += StorageBlock(
                uncompressedSize = chunk.size.toLong(),
                compressedSize = payload.size.toLong(),
                flags = flags,
            )
            payloads += payload
            blockIndex++
        }

        // 逐块 WARN 会对不可压缩数据刷屏，因此合并为一条汇总
        if (rawStoredBlocks > 0) {
            log.warn(
                "部分块压缩无收益，按原始数据存储",
                fields = mapOf("blocks" to rawStoredBlocks, "total" to blocks.size),
            )
        }

        val rawBlocksInfo = BlocksInfoCodec.write(BlocksInfo(blocksInfoHash, blocks, nodes))
        val compressedBlocksInfo = codec?.compress(rawBlocksInfo) ?: rawBlocksInfo

        val flags = resolveFlags(template, compressionType, blocksInfoAtEnd)
        val headerWithSize = template.copy(
            flags = flags,
            compressedBlocksInfoSize = compressedBlocksInfo.size.toLong(),
            uncompressedBlocksInfoSize = rawBlocksInfo.size.toLong(),
            size = 0L,
        )
        // header 长度与 size 取值无关，因此可先写一遍求总长，再回填 size 重写。
        val headerLength = UnityFsHeaderCodec.write(headerWithSize).size
        val dataLength = payloads.sumOf { it.size }

        // flags 0x200（BlockInfoNeedPaddingAtStart）：块数据起点需按 16 字节对齐。
        // 读取端严格按此对齐定位数据起点，因此写出时必须补上同样的填充，否则产物错位。
        val needsPadding = flags and UnityFsHeader.FLAG_NEED_PADDING_AT_START != 0
        val paddingBeforeData = if (!needsPadding) {
            0
        } else {
            val offsetBeforeData = if (blocksInfoAtEnd) headerLength else headerLength + compressedBlocksInfo.size
            Alignment.paddingFor(offsetBeforeData, BLOCK_DATA_ALIGNMENT)
        }
        val totalSize = headerLength.toLong() + compressedBlocksInfo.size + paddingBeforeData + dataLength

        val headerBytes = UnityFsHeaderCodec.write(headerWithSize.copy(size = totalSize))

        val out = ByteArrayOutputStream()
        out.write(headerBytes)
        if (!blocksInfoAtEnd) {
            out.write(compressedBlocksInfo)
        }
        if (paddingBeforeData > 0) {
            out.write(ByteArray(paddingBeforeData))
        }
        payloads.forEach { out.write(it) }
        if (blocksInfoAtEnd) {
            out.write(compressedBlocksInfo)
        }
        val result = out.toByteArray()
        log.info(
            "写出 UnityFS 容器完成",
            fields = mapOf(
                "bytes" to result.size,
                "blocks" to blocks.size,
                "nodes" to nodes.size,
                "compressionType" to compressionType.toString(),
            ),
        )
        return result
    }

    /** 低 6 位写入压缩类型，其余高位（0x40 等）原样保留；0x80 由 [blocksInfoAtEnd] 决定。 */
    private fun resolveFlags(
        template: UnityFsHeader,
        compressionType: CompressionType,
        blocksInfoAtEnd: Boolean,
    ): Int {
        val preserved = template.flags and HIGH_FLAGS_MASK
        val withType = preserved or compressionType.value
        return if (blocksInfoAtEnd) {
            withType or UnityFsHeader.FLAG_BLOCKS_INFO_AT_END
        } else {
            withType and UnityFsHeader.FLAG_BLOCKS_INFO_AT_END.inv()
        }
    }

    companion object {
        const val DEFAULT_BLOCK_SIZE = 128 * 1024
        private const val BLOCK_DATA_ALIGNMENT = 16
        private const val HIGH_FLAGS_MASK = 0xFFFFFFC0.toInt()
    }
}
