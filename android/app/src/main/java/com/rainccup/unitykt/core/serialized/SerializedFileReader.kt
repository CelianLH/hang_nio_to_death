package com.rainccup.unitykt.core.serialized

import com.rainccup.unitykt.core.FormatException
import com.rainccup.unitykt.core.UnityKtException
import com.rainccup.unitykt.core.UnsupportedFormatException
import com.rainccup.unitykt.core.io.EndianReader
import com.rainccup.unitykt.core.io.toHexString
import com.rainccup.unitykt.core.log.LogLevel
import com.rainccup.unitykt.core.log.UnityKtLogger
import com.rainccup.unitykt.core.log.UnityKtLogging

/**
 * SerializedFile 元数据解析。
 *
 * 字段布局按版本分支，各分支的依据集中写在对应位置。支持 version 9 以上；
 * version 22 的头扩展段与类型条目布局已用真实样本验证。
 */
object SerializedFileReader {

    /**
     * 未显式设置时回退到 [UnityKtLogging.logger]。
     *
     * 单例每次读取该成员而非缓存，使设置在任意时刻都立即生效。
     */
    @Volatile
    var logger: UnityKtLogger? = null

    private val log: UnityKtLogger get() = (logger ?: UnityKtLogging.logger).named("serialized.reader")

    private const val HEADER_SIZE_LEGACY = 20
    private const val HEADER_SIZE_V22 = 48
    private const val MIN_SUPPORTED_VERSION = 9

    private const val V7 = 7
    private const val V8 = 8
    private const val V11 = 11
    private const val V13 = 13
    private const val V14 = 14
    private const val V15 = 15
    private const val V16 = 16
    private const val V17 = 17
    private const val V19 = 19
    private const val V20 = 20
    private const val V21 = 21
    private const val V22 = 22

    private const val TYPE_TREE_NODE_SIZE = 24
    private const val TYPE_TREE_NODE_SIZE_HAS_REF_HASH = 32
    private const val SCRIPT_ID_BYTES = 16
    private const val TYPE_HASH_BYTES = 16
    private const val MONO_BEHAVIOUR_CLASS_ID = 114
    private const val SCRIPT_TYPE_INDEX_NONE = 0xFFFF
    private const val UNKNOWN_TYPE_INDEX = -1
    private const val UNKNOWN_CLASS_ID = -1
    private const val OBJECT_ALIGNMENT = 4

    // 各表的最小条目字节数，用于拒绝不合理的超大数量
    private const val MIN_TYPE_ENTRY_BYTES = 1
    private const val MIN_OBJECT_ENTRY_BYTES = 4
    private const val MIN_SCRIPT_ENTRY_BYTES = 8
    private const val MIN_EXTERNAL_ENTRY_BYTES = 1
    private const val MIN_REF_TYPE_ENTRY_BYTES = 1

    @JvmStatic
    @Throws(UnityKtException::class)
    fun read(bytes: ByteArray): SerializedFile {
        val header = readHeader(bytes)
        if (header.version < MIN_SUPPORTED_VERSION) {
            log.error(
                "SerializedFile 版本不受支持",
                fields = mapOf("version" to header.version, "minimum" to MIN_SUPPORTED_VERSION),
            )
            throw UnsupportedFormatException(
                "SerializedFile version ${header.version} 暂不支持，最低支持 $MIN_SUPPORTED_VERSION",
            )
        }

        val version = header.version
        val metadataStart = if (version >= V22) HEADER_SIZE_V22 else HEADER_SIZE_LEGACY
        val reader = EndianReader(bytes, position = metadataStart, bigEndian = true)

        val unityVersion = if (version >= V7) reader.readCString() else ""
        // unityVersion 之后，字段字节序由头部的 endian 字节决定
        reader.bigEndian = header.endianBig

        val targetPlatform = if (version >= V8) reader.readI32() else null
        val enableTypeTree = if (version >= V13) reader.readU8() != 0 else true

        val types = readTypes(reader, version, enableTypeTree)

        // version 7–13 在类型表之后带一个 big_id_enabled 标志
        if (version in V7 until V14) {
            reader.readI32()
        }

        val objects = readObjects(reader, version, types)
        readScriptTypes(reader, version)
        val externals = readExternals(reader)
        readRefTypes(reader, version, enableTypeTree)

        if (log.isEnabled(LogLevel.DEBUG)) {
            objects.forEach { info ->
                log.debug(
                    "解析对象",
                    fields = mapOf(
                        "pathId" to info.pathId,
                        "classId" to info.classId,
                        "typeName" to info.typeName,
                        "byteStart" to info.byteStart,
                        "byteSize" to info.byteSize,
                    ),
                )
            }
        }
        log.info(
            "解析 SerializedFile 完成",
            fields = mapOf(
                "version" to version,
                "unityVersion" to unityVersion,
                "endianBig" to header.endianBig,
                "enableTypeTree" to enableTypeTree,
                "objects" to objects.size,
                "externals" to externals.size,
            ),
        )

        return SerializedFile(
            header = header,
            unityVersion = unityVersion,
            targetPlatform = targetPlatform,
            enableTypeTree = enableTypeTree,
            types = types,
            objects = objects,
            externals = externals,
            rawBytes = bytes,
        )
    }

    private fun readHeader(bytes: ByteArray): SerializedFileHeader {
        val reader = EndianReader(bytes, bigEndian = true)
        val firstField = reader.readU32()
        val secondField = reader.readU32()
        val version = reader.readU32().toInt()
        val fourthField = reader.readU32()
        val endianBig = reader.readU8() == 1
        reader.skip(3)

        // version >= 22：前 4 个 u32 写 0,0,22,0，随后才是真实字段
        return if (version >= V22) {
            val metadataSize = reader.readU32()
            val fileSize = reader.readI64()
            val dataOffset = reader.readI64()
            reader.readI64() // 保留字段
            SerializedFileHeader(metadataSize, fileSize, version, dataOffset, endianBig)
        } else {
            SerializedFileHeader(firstField, secondField, version, fourthField, endianBig)
        }
    }

    /**
     * 类型表。每个条目依次为：
     * `class_id(i32)`、`is_stripped(u8, v>=16)`、`script_type_index(i16, v>=17)`、
     * 条件出现的 `script_id(16B)`、`old_type_hash(16B, v>=13)`、类型树、`type_dependencies(v>=21)`。
     */
    private fun readTypes(reader: EndianReader, version: Int, enableTypeTree: Boolean): List<TypeInfo> {
        val count = readCount(reader, "类型表", MIN_TYPE_ENTRY_BYTES)
        return List(count) {
            val classId = reader.readI32()
            val isStripped = if (version >= V16) reader.readU8() != 0 else false
            val scriptTypeIndex = if (version >= V17) reader.readU16() else SCRIPT_TYPE_INDEX_NONE

            if (version >= V13) {
                val hasScriptId = scriptTypeIndex != SCRIPT_TYPE_INDEX_NONE ||
                    (version < V16 && classId < 0) ||
                    (version >= V16 && classId == MONO_BEHAVIOUR_CLASS_ID)
                if (hasScriptId) {
                    reader.skip(SCRIPT_ID_BYTES)
                }
                reader.skip(TYPE_HASH_BYTES)
            }

            val nodes = if (enableTypeTree) readTypeTreeBlob(reader, version) else emptyList()
            if (version >= V21) {
                skipIntArray(reader)
            }

            TypeInfo(
                classId = classId,
                isStripped = isStripped,
                scriptTypeIndex = scriptTypeIndex,
                hasEmbeddedTypeTree = enableTypeTree && nodes.isNotEmpty(),
                typeTreeNodeCount = nodes.size,
                typeTree = nodes,
            )
        }
    }

    /**
     * 跳过类型树 blob：`nodeCount(i32)` + `stringBufferSize(i32)` + 节点区 + 字符串区。
     * 返回节点数量。
     */
    private fun readTypeTreeBlob(reader: EndianReader, version: Int): List<TypeTreeNode> {
        val nodeCount = reader.readI32()
        val stringBufferSize = reader.readI32()
        if (nodeCount < 0 || stringBufferSize < 0) {
            throw FormatException(
                "TypeTree blob 长度非法：nodeCount=$nodeCount stringBufferSize=$stringBufferSize",
            )
        }
        val nodeSize = if (version >= V19) TYPE_TREE_NODE_SIZE_HAS_REF_HASH else TYPE_TREE_NODE_SIZE
        val nodeBytes = nodeCount.toLong() * nodeSize
        val required = nodeBytes + stringBufferSize
        if (required > reader.remaining) {
            throw FormatException(
                "TypeTree blob 越界：需要 $required 字节，剩余 ${reader.remaining}",
            )
        }
        data class RawNode(
            val version: Int,
            val level: Int,
            val typeFlags: Int,
            val typeOffset: Long,
            val nameOffset: Long,
            val byteSize: Int,
            val index: Int,
            val metaFlag: Int,
            val refHash: Long,
        )
        val raw = ArrayList<RawNode>(nodeCount)
        repeat(nodeCount) {
            val nVersion = reader.readU16()
            val level = reader.readU8()
            val flags = reader.readU8()
            val typeOffset = reader.readU32()
            val nameOffset = reader.readU32()
            val byteSize = reader.readI32()
            val index = reader.readI32()
            val meta = reader.readI32()
            val refHash = if (version >= V19) reader.readI64() else 0L
            raw += RawNode(nVersion, level, flags, typeOffset, nameOffset, byteSize, index, meta, refHash)
        }
        val strings = reader.readBytes(stringBufferSize)
        fun StringRef(offset: Long): String {
            var i = (offset and 0x7FFFFFFFL).toInt()
            if (i < 0 || i >= strings.size) return ""
            var j = i
            while (j < strings.size && strings[j] != 0.toByte()) j++
            return String(strings, i, j - i, Charsets.UTF_8)
        }
        return raw.map {
            TypeTreeNode(
                version = it.version,
                level = it.level,
                typeFlags = it.typeFlags,
                typeStrOffset = it.typeOffset,
                nameStrOffset = it.nameOffset,
                byteSize = it.byteSize,
                index = it.index,
                metaFlag = it.metaFlag,
                refTypeHash = it.refHash,
                type = StringRef(it.typeOffset),
                name = StringRef(it.nameOffset),
            )
        }
    }

    /**
     * 对象表。`path_id` 在 big_id 模式下为 i64，version < 14 为 i32，
     * 其余情况先按 4 字节对齐再读 i64；`byte_start` 在 version >= 22 为 i64。
     */
    private fun readObjects(reader: EndianReader, version: Int, types: List<TypeInfo>): List<ObjectInfo> {
        val count = readCount(reader, "对象表", MIN_OBJECT_ENTRY_BYTES)
        return List(count) {
            val pathId = when {
                version < V14 -> reader.readU32()
                else -> {
                    reader.alignTo(OBJECT_ALIGNMENT)
                    reader.readI64()
                }
            }
            val byteStart = if (version >= V22) reader.readI64() else reader.readU32()
            val byteSize = reader.readU32()
            val typeId = reader.readI32()

            val typeIndex: Int
            val classId: Int
            if (version < V16) {
                // version < 16 时紧随其后的是 class_id
                classId = reader.readU16()
                typeIndex = UNKNOWN_TYPE_INDEX
            } else {
                typeIndex = typeId
                classId = types.getOrNull(typeIndex)?.classId ?: UNKNOWN_CLASS_ID
            }

            if (version < V11) {
                reader.readU16() // is_destroyed
            }
            if (version in V11 until V17) {
                reader.readU16() // script_type_index
            }
            val isStripped = if (version == V15 || version == V16) reader.readU8() != 0 else false

            ObjectInfo(
                pathId = pathId,
                byteStart = byteStart,
                byteSize = byteSize,
                typeIndex = typeIndex,
                classId = classId,
                typeName = ClassIds.nameOf(classId),
                isStripped = isStripped,
            )
        }
    }

    private fun readScriptTypes(reader: EndianReader, version: Int) {
        if (version < V11) return
        val count = readCount(reader, "脚本类型表", MIN_SCRIPT_ENTRY_BYTES)
        repeat(count) {
            reader.readI32()  // fileIndex
            reader.alignTo(OBJECT_ALIGNMENT)
            reader.readI64()  // pathId
        }
    }

    /**
     * 外部引用表。每个条目的顺序为：前导字符串（v>=6）、`guid(16B)`、`type(i32)`、
     * 路径字符串。注意路径位于**最后**，不是开头。
     */
    private fun readExternals(reader: EndianReader): List<ExternalRef> {
        val count = readCount(reader, "外部引用表", MIN_EXTERNAL_ENTRY_BYTES)
        return List(count) {
            reader.readCString() // 前导占位字符串（v >= 6）
            val guid = reader.readBytes(TYPE_HASH_BYTES).toHexString()
            val type = reader.readI32()
            val path = reader.readCString()
            ExternalRef(path = path, guid = guid, type = type)
        }
    }

    private fun readRefTypes(reader: EndianReader, version: Int, enableTypeTree: Boolean) {
        if (version < V20) return
        val count = readCount(reader, "引用类型表", MIN_REF_TYPE_ENTRY_BYTES)
        repeat(count) {
            readRefTypeEntry(reader, version, enableTypeTree)
        }
    }

    /** 引用类型条目：类型条目布局，随后附带三个类名字符串。 */
    private fun readRefTypeEntry(reader: EndianReader, version: Int, enableTypeTree: Boolean) {
        val classId = reader.readI32()
        if (version >= V16) {
            reader.readU8() // isStripped
        }
        val scriptTypeIndex = if (version >= V17) reader.readU16() else SCRIPT_TYPE_INDEX_NONE

        if (version >= V13) {
            val hasScriptId = scriptTypeIndex != SCRIPT_TYPE_INDEX_NONE ||
                (version < V16 && classId < 0) ||
                (version >= V16 && classId == MONO_BEHAVIOUR_CLASS_ID)
            if (hasScriptId) {
                reader.skip(SCRIPT_ID_BYTES)
            }
            reader.skip(TYPE_HASH_BYTES)
        }

        if (enableTypeTree) {
            readTypeTreeBlob(reader, version)
            if (version >= V21) {
                reader.readCString() // className
                reader.readCString() // nameSpace
                reader.readCString() // assemblyName
            }
        }
    }

    /** 读取 `count(i32)` + count 个 i32 的数组并丢弃。 */
    private fun skipIntArray(reader: EndianReader) {
        val count = readCount(reader, "整型数组", 4)
        repeat(count) { reader.readI32() }
    }

    /**
     * 读取数量字段并做合理性校验：数量必须能被剩余字节容纳。
     *
     * `.ab` 是不可信输入，未校验的 count 会直接变成超大的集合分配
     * （内存耗尽 / DoS），因此这里的上限检查是必需的。
     */
    private fun readCount(reader: EndianReader, label: String, minEntryBytes: Int): Int {
        val count = reader.readI32()
        if (count < 0) {
            throw FormatException("$label 数量非法（负数）：$count")
        }
        val upperBound = if (minEntryBytes > 0) reader.remaining / minEntryBytes else Int.MAX_VALUE
        if (count > upperBound) {
            throw FormatException("$label 数量超出剩余数据可容纳的上限：$count > $upperBound")
        }
        return count
    }
}
