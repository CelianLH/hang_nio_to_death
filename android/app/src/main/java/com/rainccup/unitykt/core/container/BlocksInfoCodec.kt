package com.rainccup.unitykt.core.container

import com.rainccup.unitykt.core.UnityKtException
import com.rainccup.unitykt.core.io.EndianReader
import com.rainccup.unitykt.core.io.EndianWriter
import com.rainccup.unitykt.core.io.hexToBytes
import com.rainccup.unitykt.core.io.toHexString
import com.rainccup.unitykt.core.model.BlocksInfo
import com.rainccup.unitykt.core.model.BundleNode
import com.rainccup.unitykt.core.model.StorageBlock

/** 解压后的 BlocksInfo（16 字节 hash + 块表 + 节点表）编解码，全部大端。 */
object BlocksInfoCodec {

    private const val HASH_BYTES = 16

    @JvmStatic
    @Throws(UnityKtException::class)
    fun read(bytes: ByteArray): BlocksInfo {
        val reader = EndianReader(bytes, bigEndian = true)
        val hash = reader.readBytes(HASH_BYTES).toHexString()

        val blocks = List(reader.readI32()) {
            StorageBlock(
                uncompressedSize = reader.readU32(),
                compressedSize = reader.readU32(),
                flags = reader.readU16(),
            )
        }

        val nodes = List(reader.readI32()) {
            BundleNode(
                offset = reader.readI64(),
                size = reader.readI64(),
                flags = reader.readU32().toInt(),
                path = reader.readCString(),
            )
        }

        return BlocksInfo(hash = hash, blocks = blocks, nodes = nodes)
    }

    @JvmStatic
    fun write(blocksInfo: BlocksInfo): ByteArray {
        val writer = EndianWriter(bigEndian = true)
        writer.writeBytes(blocksInfo.hash.hexToBytes())
        writer.writeI32(blocksInfo.blocks.size)
        for ((uncompressedSize, compressedSize, flags) in blocksInfo.blocks) {
            writer.writeU32(uncompressedSize)
            writer.writeU32(compressedSize)
            writer.writeU16(flags)
        }
        writer.writeI32(blocksInfo.nodes.size)
        for ((path, offset, size, flags) in blocksInfo.nodes) {
            writer.writeI64(offset)
            writer.writeI64(size)
            writer.writeU32(flags.toLong())
            writer.writeCString(path)
        }
        return writer.toByteArray()
    }
}
