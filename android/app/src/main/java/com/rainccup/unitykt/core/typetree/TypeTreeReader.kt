package com.rainccup.unitykt.core.typetree

import com.rainccup.unitykt.core.FormatException
import com.rainccup.unitykt.core.UnityKtException
import com.rainccup.unitykt.core.io.EndianReader
import java.nio.charset.StandardCharsets

/**
 * TypeTree blob 解析。
 *
 * blob 布局：nodeCount(i32) + stringBufferSize(i32) + 节点区 + 字符串区。
 * 节点中字符串偏移的最高位 0x80000000 置位表示引用内置 CommonString 表，
 * 否则指向本 blob 的字符串区。
 *
 * version >= 19 的节点尾部多出 8 字节 refTypeHash（不同实现在 18/19 上存在分歧，
 * 此处按 19 处理）。
 */
object TypeTreeReader {

    private const val HIGH_BIT_MASK = 0x8000_0000.toInt()
    private const val NODE_SIZE = 24
    private const val NODE_SIZE_WITH_REF_HASH = 32
    private const val V19 = 19

    @JvmStatic
    @Throws(UnityKtException::class)
    fun read(reader: EndianReader, version: Int): TypeTreeBlob {
        val nodeCount = reader.readI32()
        val stringBufferSize = reader.readI32()
        if (nodeCount < 0 || stringBufferSize < 0) {
            throw FormatException("TypeTree blob 长度非法：nodeCount=$nodeCount stringBufferSize=$stringBufferSize")
        }

        val nodeSize = if (version >= V19) NODE_SIZE_WITH_REF_HASH else NODE_SIZE
        val nodeBytesLength = nodeCount.toLong() * nodeSize
        val required = nodeBytesLength + stringBufferSize
        if (required > reader.remaining) {
            throw FormatException(
                "TypeTree blob 超出可用数据：需要 $required 字节，剩余 ${reader.remaining}",
            )
        }
        val nodeBytes = reader.readBytes(nodeBytesLength.toInt())
        val stringBuffer = reader.readBytes(stringBufferSize)

        val nodes = List(nodeCount) { index ->
            parseNode(nodeBytes, index * nodeSize, stringBuffer)
        }
        return TypeTreeBlob(nodes = nodes, stringBufferSize = stringBufferSize)
    }

    private fun parseNode(
        nodeBytes: ByteArray,
        offset: Int,
        stringBuffer: ByteArray,
    ): TypeTreeNode {
        val reader = EndianReader(nodeBytes, position = offset, bigEndian = true)
        val nodeVersion = reader.readU16()
        val level = reader.readU8()
        val typeFlags = reader.readU8()
        val typeOffset = reader.readU32().toInt()
        val nameOffset = reader.readU32().toInt()
        val byteSize = reader.readI32()
        val index = reader.readU32().toInt()
        val metaFlag = reader.readU32().toInt()

        return TypeTreeNode(
            version = nodeVersion,
            level = level,
            typeFlags = typeFlags,
            typeName = resolve(typeOffset, stringBuffer),
            name = resolve(nameOffset, stringBuffer),
            byteSize = byteSize,
            index = index,
            metaFlag = metaFlag,
        )
    }

    private fun resolve(rawOffset: Int, stringBuffer: ByteArray): String {
        if (rawOffset and HIGH_BIT_MASK != 0) {
            val index = rawOffset and HIGH_BIT_MASK.inv()
            return CommonStrings.lookup(index) ?: "CommonString_$index"
        }
        if (rawOffset < 0 || rawOffset >= stringBuffer.size) {
            throw FormatException("TypeTree 字符串偏移越界：$rawOffset，字符串区长度 ${stringBuffer.size}")
        }
        var end = rawOffset
        while (end < stringBuffer.size && stringBuffer[end] != 0.toByte()) {
            end++
        }
        return String(stringBuffer, rawOffset, end - rawOffset, StandardCharsets.UTF_8)
    }
}
