package com.rainccup.unitykt.core.container

import com.rainccup.unitykt.core.UnityKtException
import com.rainccup.unitykt.core.io.Alignment
import com.rainccup.unitykt.core.io.EndianReader
import com.rainccup.unitykt.core.io.EndianWriter
import com.rainccup.unitykt.core.model.UnityFsHeader

/**
 * UnityFS 头编解码。头与 BlocksInfo 一律大端。
 *
 * [headerLength] 的 version < 7 分支在社区实现之间存在分歧：有说法称部分
 * version == 6 但引擎版本较新的包也按 16 字节对齐，但未被普遍印证。
 * 因此暴露 [headerLength] forceAlign16 参数，由调用方按候选顺序尝试。
 */
object UnityFsHeaderCodec {

    @JvmStatic
    @Throws(UnityKtException::class)
    fun read(bytes: ByteArray): UnityFsHeader {
        val reader = EndianReader(bytes, bigEndian = true)
        return UnityFsHeader(
            signature = reader.readCString(),
            version = reader.readU32().toInt(),
            generationVersion = reader.readCString(),
            engineVersion = reader.readCString(),
            size = reader.readI64(),
            compressedBlocksInfoSize = reader.readU32(),
            uncompressedBlocksInfoSize = reader.readU32(),
            flags = reader.readU32().toInt(),
        )
    }

    /** 头部（含对齐填充）占用的总字节数，即 BlocksInfo 在文件中的起始偏移。 */
    @JvmStatic
    @Throws(UnityKtException::class)
    fun headerLength(bytes: ByteArray, forceAlign16: Boolean): Int {
        val reader = EndianReader(bytes, bigEndian = true)
        reader.readCString()
        val version = reader.readU32().toInt()
        reader.readCString()
        reader.readCString()
        reader.readI64()
        reader.readU32()
        reader.readU32()
        reader.readU32()
        return if (version >= 7 || forceAlign16) Alignment.alignUp(reader.position, 16) else reader.position
    }

    @JvmStatic
    fun write(header: UnityFsHeader): ByteArray {
        val writer = EndianWriter(bigEndian = true)
        writer.writeCString(header.signature)
        writer.writeU32(header.version.toLong())
        writer.writeCString(header.generationVersion)
        writer.writeCString(header.engineVersion)
        writer.writeI64(header.size)
        writer.writeU32(header.compressedBlocksInfoSize)
        writer.writeU32(header.uncompressedBlocksInfoSize)
        writer.writeU32(header.flags.toLong())
        if (header.version >= 7) {
            writer.alignTo(16)
        }
        return writer.toByteArray()
    }
}
