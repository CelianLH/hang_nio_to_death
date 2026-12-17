package com.rainccup.unitykt.export.mesh

import com.rainccup.unitykt.core.spi.AssetResources
import com.rainccup.unitykt.export.unity.UnityObjects
import kotlin.math.abs

/**
 * Unity `Mesh`（classId 43）的字段解析。
 *
 * 本实现的版本下界是 **2019**：2019+ 上述分支全部成立，无需再分叉。更早版本的顶点通道枚举
 * （`VertexChannelFormat` / `VertexFormat2017`）与 `m_CurrentChannels`、`m_Skin`、
 * 2017.3.1p1 的 `m_IndexFormat` 修补等分支本实现未写，且无样本可验证，因此直接判不支持——不猜。
 *
 * ## 2021.3 的对象布局（本实现实际读的路径）
 *
 * ```
 * m_Name                          对齐串
 * m_SubMeshes                     i32 数量，每项：u32 firstByte / u32 indexCount / i32 topology
 *                                   / u32 baseVertex / u32 firstVertex / u32 vertexCount / AABB(6×f32)
 * m_Shapes                        BlendShapeData（4.3+ 分支）：顶点、形状、通道、全权重
 * m_BindPose                      i32 数量 × 64B
 * m_BoneNameHashes                i32 数量 × 4B
 * m_RootBoneNameHash              u32
 * m_BonesAABB                     i32 数量 × 24B（2019+）
 * m_VariableBoneCountWeights      i32 数量 × 4B
 * m_MeshCompression               u8
 * m_IsReadable/m_KeepVertices/m_KeepIndices  3×u8 → Align4
 * m_IndexFormat                   i32（0 = UInt16，1 = UInt32）
 * m_IndexBuffer                   i32 字节长度 + 索引（16 位时随后 Align4）
 * m_VertexData.m_VertexCount      u32
 * m_VertexData.m_Channels         i32 数量，每项 4×u8：stream / offset / format / dimension（低 4 位）
 * m_VertexData.m_DataSize         i32 字节长度 + 顶点数据 → Align4
 * m_CompressedMesh                10 个打包向量 + u32 m_UVInfo
 * m_LocalAABB                     6×f32（center + extent）
 * m_MeshUsageFlags                i32
 * [2022.1+] m_CookingOptions      i32
 * m_BakedConvexCollisionMesh      i32 长度 + 字节 → Align4
 * m_BakedTriangleCollisionMesh    i32 长度 + 字节 → Align4
 * m_MeshMetrics                   2×f32
 * Align4
 * m_StreamData                    i64 offset（2020+，之前是 u32）/ u32 size / 对齐串 path
 * ```
 *
 * ## 关键语义
 *
 * - `m_Channels[i].offset` 是**该顶点在所属 stream 内的字节偏移**（`Mesh.ReadVertexData`：
 *   `vertexOffset = m_Stream.offset + m_Channel.offset + m_Stream.stride * v`，
 *   分量再按 `componentByteSize * d` 递增）；`dimension` 只取低 4 位。
 * - `m_Streams` 在 5.0+ **不落盘**，由 `m_Channels` 现算（`VertexData.GetStreams`）：
 *   `streamCount = max(stream) + 1`，`stride[s] = Σ(dimension × 该格式字节数)`（只计 `dimension > 0`
 *   的通道），`offset[0] = 0`、`offset[s+1] = AlignUp(offset[s] + vertexCount × stride[s], 16)`。
 * - `m_IndexBuffer` 的长度字段是**字节数**，`m_SubMeshes[i].indexCount` 是**索引个数**，
 *   `m_SubMeshes[i].firstByte` 又是**字节偏移**（`Mesh.GetTriangles`：`firstIndex = firstByte / 2`，
 *   32 位索引时再 `/2`）。三者单位不同，混用必然错位。
 * - 判断「网格被压缩」看 `m_CompressedMesh` 各项的 `m_NumItems`（AssetStudio 只在 `> 0` 时解压），
 *   而不是看 `m_MeshCompression` 的取值——两者在本实现里都要求为「未压缩」。
 *
 * ## 自洽校验
 *
 * 对象字节序由 SerializedFile 决定而 SPI 未传，因此两种字节序都试，且**必须**通过全部校验才接受：
 * 名称可读、submesh 拓扑为三角形且索引数为 3 的正数倍、索引宽度与长度自洽、通道维度/格式/字节区间
 * 落在顶点数据内、所有用到的索引 `< 顶点数`、顶点分量有限、`m_LocalAABB` 量级可信、
 * `m_StreamData.path` 为空或形如 `archive:/<cab>/<cab>.resS`。
 */
internal object MeshLayout {

    /** 本实现验证过的版本下界；更早的布局分支未实现（无样本可验证）。 */
    private const val MIN_MAJOR = 2019

    private const val MAX_CHANNELS = 64
    private const val MAX_STREAMS = 256
    private const val MAX_SUB_MESHES = 1 shl 16
    private const val MAX_VERTICES = 1 shl 24

    /** `VertexData.GetStreams` 里的 `kVertexStreamAlign`。 */
    private const val STREAM_ALIGN = 16

    /** 顶点通道的语义下标（`Mesh.ReadVertexData`，2018 起）。 */
    private const val CHANNEL_POSITION = 0
    private const val CHANNEL_NORMAL = 1
    private const val CHANNEL_TEX_COORD0 = 4

    private const val DIM_POSITION = 3
    private const val DIM_NORMAL = 3
    private const val DIM_TEX_COORD = 2

    /** `UnityEngine.IndexFormat`。 */
    private const val INDEX_FORMAT_U16 = 0
    private const val INDEX_FORMAT_U32 = 1

    /** `GfxPrimitiveType.Triangles`。 */
    private const val TOPOLOGY_TRIANGLES = 0

    /** `m_VertexData.m_Channels[i].format`（2019+ 直接就是 `VertexAttributeFormat`）。 */
    private const val FORMAT_FLOAT = 0
    private const val FORMAT_FLOAT16 = 1
    private const val FORMAT_UNORM8 = 2
    private const val FORMAT_SNORM8 = 3
    private const val FORMAT_UNORM16 = 4
    private const val FORMAT_SNORM16 = 5
    private const val FORMAT_UINT8 = 6
    private const val FORMAT_SINT8 = 7
    private const val FORMAT_UINT16 = 8
    private const val FORMAT_SINT16 = 9
    private const val FORMAT_UINT32 = 10
    private const val FORMAT_SINT32 = 11

    private const val MAX_AABB_MAGNITUDE = 1e7f
    private const val ARCHIVE_PREFIX = "archive:/"
    private val STREAM_SUFFIXES = listOf(".resS", ".resource")

    /** 尝试两种字节序；都失败时返回小端那次的原因（小端是本样本平台的真实字节序，信息量更大）。 */
    fun parse(data: ByteArray, unityVersion: String, resources: AssetResources): MeshParseResult {
        val version = MeshVersion.parse(unityVersion) ?: return MeshParseResult.Unsupported(
            "无法从 unityVersion 解析版本号",
            mapOf("unityVersion" to unityVersion),
        )
        if (version.major < MIN_MAJOR) return MeshParseResult.Unsupported(
            "Unity ${version.major} 的 Mesh 布局未实现（仅实现 2019+）",
            mapOf("unityVersion" to unityVersion),
        )

        var littleEndianFailure: MeshParseResult.Unsupported? = null
        for (bigEndian in listOf(false, true)) {
            when (val outcome = parseWith(data, version, bigEndian, resources)) {
                is MeshParseResult.Ok -> return outcome
                is MeshParseResult.Unsupported -> if (littleEndianFailure == null) littleEndianFailure = outcome
            }
        }
        return littleEndianFailure ?: MeshParseResult.Unsupported("对象字节无法解析")
    }

    private fun parseWith(
        data: ByteArray,
        version: MeshVersion,
        bigEndian: Boolean,
        resources: AssetResources,
    ): MeshParseResult {
        val cursor = Cursor(data, bigEndian)
        val mesh = readMesh(cursor, version, resources)
        return if (mesh != null) {
            MeshParseResult.Ok(mesh)
        } else {
            cursor.failure ?: MeshParseResult.Unsupported("对象字节不自洽")
        }
    }

    /** 读取全部字段并解出顶点/索引。任何一步不自洽都返回 null（原因记在 [Cursor.failure]）。 */
    private fun readMesh(c: Cursor, version: MeshVersion, resources: AssetResources): UnityMesh? {
        val name = UnityObjects.readName(c.data, c.bigEndian)
            ?: return c.unsupported("m_Name 不是对齐串（长度或边界不自洽）")
        c.pos = name.nextOffset

        // --- m_SubMeshes ---
        val subMeshCount = c.i32("m_SubMeshes 数量越界") ?: return null
        if (subMeshCount !in 1..MAX_SUB_MESHES) {
            return c.unsupported("submesh 数量不合理", mapOf("count" to subMeshCount))
        }
        val subMeshes = ArrayList<SubMesh>(subMeshCount)
        for (i in 0 until subMeshCount) {
            val firstByte = c.u32("submesh[$i].firstByte 越界") ?: return null
            val indexCount = c.u32("submesh[$i].indexCount 越界") ?: return null
            val topology = c.i32("submesh[$i].topology 越界") ?: return null
            // 2017.3+ 的 baseVertex 与 3.0+ 的 firstVertex/vertexCount/localAABB 在 2019+ 恒存在；
            // AssetStudio 也不用它们定位索引，因此这里只做边界检查、不使用取值。
            c.u32("submesh[$i].baseVertex 越界") ?: return null
            c.u32("submesh[$i].firstVertex 越界") ?: return null
            c.u32("submesh[$i].vertexCount 越界") ?: return null
            c.floats(6, "submesh[$i].localAABB 越界") ?: return null
            if (topology != TOPOLOGY_TRIANGLES) {
                return c.unsupported("submesh 拓扑不是三角形", mapOf("topology" to topology, "submesh" to i))
            }
            if (indexCount <= 0L || indexCount % 3L != 0L) {
                return c.unsupported("submesh 索引数不是 3 的正数倍", mapOf("indexCount" to indexCount, "submesh" to i))
            }
            subMeshes += SubMesh(firstByte, indexCount)
        }

        // --- m_Shapes（BlendShapeData，4.3+ 分支）---
        val shapeVertexCount = c.i32("m_Shapes.vertices 数量越界") ?: return null
        // 每个 BlendShapeVertex = 3×Vector3 + u32 = 40 字节
        c.skipBytes(shapeVertexCount.toLong() * 40L, "m_Shapes.vertices 越界") ?: return null
        val shapeCount = c.i32("m_Shapes.shapes 数量越界") ?: return null
        for (i in 0 until maxOf(shapeCount, 0)) {
            c.skipBytes(8L, "m_Shapes.shapes[$i] 越界") ?: return null      // firstVertex + vertexCount
            c.skipBytes(2L, "m_Shapes.shapes[$i] 标志越界") ?: return null  // hasNormals + hasTangents
            if (!c.align()) return null
        }
        val shapeChannelCount = c.i32("m_Shapes.channels 数量越界") ?: return null
        for (i in 0 until maxOf(shapeChannelCount, 0)) {
            c.alignedString("m_Shapes.channels[$i].name 越界") ?: return null
            c.skipBytes(12L, "m_Shapes.channels[$i] 越界") ?: return null   // nameHash + frameIndex + frameCount
        }
        val fullWeightCount = c.i32("m_Shapes.fullWeights 数量越界") ?: return null
        c.skipBytes(fullWeightCount.toLong() * 4L, "m_Shapes.fullWeights 越界") ?: return null

        // --- m_BindPose / m_BoneNameHashes / m_RootBoneNameHash（4.3+）---
        val bindPoseCount = c.i32("m_BindPose 数量越界") ?: return null
        c.skipBytes(bindPoseCount.toLong() * 64L, "m_BindPose 越界") ?: return null
        val boneHashCount = c.i32("m_BoneNameHashes 数量越界") ?: return null
        c.skipBytes(boneHashCount.toLong() * 4L, "m_BoneNameHashes 越界") ?: return null
        c.u32("m_RootBoneNameHash 越界") ?: return null

        // --- m_BonesAABB / m_VariableBoneCountWeights（2019+）---
        val boneAabbCount = c.i32("m_BonesAABB 数量越界") ?: return null
        c.skipBytes(boneAabbCount.toLong() * 24L, "m_BonesAABB 越界") ?: return null
        val variableWeightCount = c.i32("m_VariableBoneCountWeights 数量越界") ?: return null
        c.skipBytes(variableWeightCount.toLong() * 4L, "m_VariableBoneCountWeights 越界") ?: return null

        // --- 压缩标志 + 索引 ---
        val meshCompression = c.u8("m_MeshCompression 越界") ?: return null
        c.skipBytes(3L, "m_IsReadable/m_KeepVertices/m_KeepIndices 越界") ?: return null
        if (!c.align()) return null

        val indexFormat = c.i32("m_IndexFormat 越界") ?: return null
        val indexWidth = when (indexFormat) {
            INDEX_FORMAT_U16 -> 2
            INDEX_FORMAT_U32 -> 4
            else -> return c.unsupported("m_IndexFormat 不是 16/32 位索引", mapOf("m_IndexFormat" to indexFormat))
        }
        val indexByteSize = c.i32("m_IndexBuffer 长度越界") ?: return null
        if (indexByteSize <= 0 || indexByteSize % indexWidth != 0) {
            return c.unsupported(
                "m_IndexBuffer 字节长度与索引宽度不自洽",
                mapOf("bytes" to indexByteSize, "width" to indexWidth),
            )
        }
        // 先确认整段索引真的在对象字节内，再按声明长度分配（否则损坏的长度字段会撑爆内存）。
        if (!c.hasBytes(indexByteSize.toLong())) {
            return c.unsupported("m_IndexBuffer 越过对象末尾", mapOf("bytes" to indexByteSize))
        }
        val indices = IntArray(indexByteSize / indexWidth)
        for (i in indices.indices) {
            indices[i] = if (indexWidth == 2) {
                c.u16("m_IndexBuffer 越界") ?: return null
            } else {
                c.i32("m_IndexBuffer 越界") ?: return null
            }
        }
        if (!c.align()) return null

        // --- m_VertexData ---
        val vertexCount = c.i32("m_VertexData.m_VertexCount 越界") ?: return null
        if (vertexCount !in 1..MAX_VERTICES) {
            return c.unsupported("顶点数不合理", mapOf("vertexCount" to vertexCount))
        }
        val channelCount = c.i32("m_VertexData.m_Channels 数量越界") ?: return null
        if (channelCount !in 0..MAX_CHANNELS) {
            return c.unsupported("顶点通道数不合理", mapOf("channels" to channelCount))
        }
        val channels = ArrayList<Channel>(channelCount)
        for (i in 0 until channelCount) {
            val stream = c.u8("channel[$i].stream 越界") ?: return null
            val offset = c.u8("channel[$i].offset 越界") ?: return null
            val format = c.u8("channel[$i].format 越界") ?: return null
            val dimension = (c.u8("channel[$i].dimension 越界") ?: return null) and 0x0F
            channels += Channel(stream, offset, format, dimension)
        }
        val dataSize = c.i32("m_VertexData.m_DataSize 越界") ?: return null
        if (dataSize < 0) return c.unsupported("m_VertexData.m_DataSize 为负")
        val inlineDataOffset = c.pos
        c.skipBytes(dataSize.toLong(), "m_VertexData.m_DataSize 越界") ?: return null
        if (!c.align()) return null

        // --- m_CompressedMesh：读出来只为判「是否压缩」，绝不在这里解压 ---
        // 顺序同 AssetStudio 的 CompressedMesh：vertices / uv / normals / tangents（浮点打包），
        // weights / normalSigns / tangentSigns（整数打包），floatColors（浮点，5.0+），
        // boneIndices / triangles（整数打包），m_UVInfo（u32，5.0+）。
        val compressedVertices = c.packedFloatVector("m_CompressedMesh.m_Vertices 越界") ?: return null
        val compressedUv = c.packedFloatVector("m_CompressedMesh.m_UV 越界") ?: return null
        val compressedNormals = c.packedFloatVector("m_CompressedMesh.m_Normals 越界") ?: return null
        val compressedTangents = c.packedFloatVector("m_CompressedMesh.m_Tangents 越界") ?: return null
        val compressedWeights = c.packedIntVector("m_CompressedMesh.m_Weights 越界") ?: return null
        val compressedNormalSigns = c.packedIntVector("m_CompressedMesh.m_NormalSigns 越界") ?: return null
        val compressedTangentSigns = c.packedIntVector("m_CompressedMesh.m_TangentSigns 越界") ?: return null
        val compressedFloatColors = c.packedFloatVector("m_CompressedMesh.m_FloatColors 越界") ?: return null
        val compressedBoneIndices = c.packedIntVector("m_CompressedMesh.m_BoneIndices 越界") ?: return null
        val compressedTriangles = c.packedIntVector("m_CompressedMesh.m_Triangles 越界") ?: return null
        val compressedUvInfo = c.u32("m_CompressedMesh.m_UVInfo 越界") ?: return null

        val compressedItems = listOf(
            compressedVertices, compressedUv, compressedNormals, compressedTangents, compressedWeights,
            compressedNormalSigns, compressedTangentSigns, compressedFloatColors, compressedBoneIndices,
            compressedTriangles,
        ).sumOf { it.numItems }
        if (compressedItems > 0L) {
            val positions = unpackFloats(compressedVertices)
            if (positions.size < 3) return c.unsupported("压缩顶点数为空")
            val vertexCount = positions.size / 3
            val rawTriangles = if (compressedTriangles.numItems > 0L) unpackInts(compressedTriangles) else IntArray(0)
            val triangles = rawTriangles.filter { it in 0 until vertexCount }.toIntArray()
            if (triangles.isEmpty() || triangles.size % 3 != 0) {
                return c.unsupported("压缩网格三角形索引无效", mapOf("triangles" to rawTriangles.size))
            }
            val normals = if (compressedNormals.numItems >= vertexCount * 2L) {
                val raw = unpackFloats(compressedNormals)
                val signs = unpackInts(compressedNormalSigns)
                FloatArray(vertexCount * 3).also { out ->
                    for (v in 0 until vertexCount) {
                        val x = raw.getOrElse(v * 2) { 0f }
                        val y = raw.getOrElse(v * 2 + 1) { 0f }
                        val zsq = (1f - x * x - y * y).coerceAtLeast(0f)
                        var z = kotlin.math.sqrt(zsq)
                        if (signs.getOrElse(v) { 0 } == 0) z = -z
                        out[v * 3] = x; out[v * 3 + 1] = y; out[v * 3 + 2] = z
                    }
                }
            } else null
            val uvs = if (compressedUv.numItems >= vertexCount * 2L) {
                unpackFloats(compressedUv).copyOf(vertexCount * 2)
            } else null
            // Only the fixed fields after m_LocalAABB are needed to advance the
            // cursor when callers reuse it; for mesh output the compressed data
            // is sufficient.
            return UnityMesh(
                name = name.name,
                vertexCount = vertexCount,
                positions = positions,
                normals = normals,
                texCoords = uvs,
                triangles = triangles,
                subMeshFaceOffsets = intArrayOf(0),
                localAabb = null,
                vertexAabb = aabb(positions),
            )
        }

        // --- m_LocalAABB 及其后的固定字段 ---
        val localAabb = c.floats(6, "m_LocalAABB 越界") ?: return null
        if (localAabb.any { !it.isFinite() || abs(it) > MAX_AABB_MAGNITUDE }) {
            return c.unsupported("m_LocalAABB 不是可信的包围盒", mapOf("localAABB" to localAabb.toList()))
        }
        c.i32("m_MeshUsageFlags 越界") ?: return null
        if (version.atLeast(2022, 1)) c.i32("m_CookingOptions 越界") ?: return null
        for (i in 0 until 2) {
            val bakedSize = c.i32("碰撞网格[$i] 长度越界") ?: return null
            c.skipBytes(bakedSize.toLong(), "碰撞网格[$i] 越界") ?: return null
            if (!c.align()) return null
        }
        c.floats(2, "m_MeshMetrics 越界") ?: return null
        if (!c.align()) return null

        val streamOffset = if (version.major >= 2020) {
            c.i64("m_StreamData.offset 越界") ?: return null
        } else {
            c.u32("m_StreamData.offset 越界") ?: return null
        }
        val streamSize = c.u32("m_StreamData.size 越界") ?: return null
        val streamPath = c.alignedString("m_StreamData.path 越界") ?: return null
        if (!isPlausibleStreamPath(streamPath)) {
            return c.unsupported("m_StreamData.path 不是 Unity 写的外置资源路径", mapOf("path" to streamPath))
        }

        // --- 顶点数据：内联切片 或 外置资源 ---
        // AssetStudio：path 非空且顶点数 > 0 时用资源内容替换 m_DataSize。
        val vertexData = if (streamPath.isEmpty()) {
            c.data.copyOfRange(inlineDataOffset, inlineDataOffset + dataSize)
        } else {
            if (streamSize <= 0L || streamOffset < 0L) {
                return c.unsupported(
                    "m_StreamData 声明了外置路径但 offset/size 不合理",
                    mapOf("offset" to streamOffset, "size" to streamSize),
                )
            }
            resources.read(streamPath, streamOffset, streamSize) ?: return c.unsupported(
                "外置顶点数据读不到（节点缺失或区间越界）",
                mapOf("path" to streamPath, "offset" to streamOffset, "size" to streamSize),
            )
        }

        val streams = StreamLayout.of(channels, vertexCount)
            ?: return c.unsupported("顶点 stream / 通道布局不自洽", mapOf("channels" to channels.map { "$it" }))

        val positionRead = readAttribute(
            c, streams, channels, CHANNEL_POSITION, DIM_POSITION, vertexData,
        )
        val positions = when (positionRead) {
            is Attribute.Present -> positionRead.values
            Attribute.Absent -> return c.unsupported(
                "无法定位 position 通道（channel[$CHANNEL_POSITION] 缺失或 dimension=0）",
                mapOf("channels" to channels.map { "$it" }),
            )
            Attribute.Broken -> return null
        }
        val normalRead = readAttribute(c, streams, channels, CHANNEL_NORMAL, DIM_NORMAL, vertexData)
        val normals = when (normalRead) {
            is Attribute.Present -> normalRead.values
            Attribute.Absent -> null
            Attribute.Broken -> return null
        }
        val texCoordRead = readAttribute(
            c, streams, channels, CHANNEL_TEX_COORD0, DIM_TEX_COORD, vertexData,
        )
        val texCoords = when (texCoordRead) {
            is Attribute.Present -> texCoordRead.values
            Attribute.Absent -> null
            Attribute.Broken -> return null
        }

        // --- 索引 → 三角形 ---
        var faceTotal = 0
        val subMeshFaceOffsets = IntArray(subMeshes.size)
        for ((i, subMesh) in subMeshes.withIndex()) {
            subMeshFaceOffsets[i] = faceTotal
            faceTotal += (subMesh.indexCount / 3L).toInt()
        }
        val triangles = IntArray(faceTotal * 3)
        var written = 0
        for ((firstByte, indexCount) in subMeshes) {
            val start = firstByte / indexWidth
            if (firstByte % indexWidth != 0L || start + indexCount > indices.size) {
                return c.unsupported(
                    "submesh 索引区间越界",
                    mapOf(
                        "firstByte" to firstByte,
                        "indexCount" to indexCount,
                        "available" to indices.size,
                        "width" to indexWidth,
                    ),
                )
            }
            for (i in 0 until indexCount.toInt()) {
                val index = indices[(start + i).toInt()]
                if (index !in 0 ..< vertexCount) {
                    return c.unsupported("索引越界", mapOf("index" to index, "vertexCount" to vertexCount))
                }
                triangles[written++] = index
            }
        }
        if (written != triangles.size) return c.unsupported("面数与 submesh 声明不一致")

        return UnityMesh(
            name = name.name,
            vertexCount = vertexCount,
            positions = positions,
            normals = normals,
            texCoords = texCoords,
            triangles = triangles,
            subMeshFaceOffsets = subMeshFaceOffsets,
            localAabb = localAabb,
            vertexAabb = aabb(positions),
        )
    }

    /** 单个顶点属性的读取结果。 */
    private sealed interface Attribute {
        /** 通道不存在或 `dimension = 0`：对象里没有这个属性。 */
        data object Absent : Attribute

        /** 存在且可读，每顶点 [dimension][aspect] 个分量。 */
        class Present(val values: FloatArray) : Attribute

        /** 存在但不可用（维度/格式/区间不自洽）；原因已记在 [Cursor.failure]。 */
        data object Broken : Attribute
    }

    /**
     * 取某个语义通道的分量。
     *
     * 维度、格式、字节区间任一不自洽都判 [Attribute.Broken]——不猜、不截断、不补零。
     */
    private fun readAttribute(
        c: Cursor,
        streams: StreamLayout,
        channels: List<Channel>,
        channelIndex: Int,
        expectedDimension: Int,
        vertexData: ByteArray,
    ): Attribute {
        val channel = channels.getOrNull(channelIndex) ?: return Attribute.Absent
        if (channel.dimension == 0) return Attribute.Absent
        if (channel.dimension != expectedDimension) {
            c.unsupported(
                "顶点通道维度不是期望值",
                mapOf("channel" to channelIndex, "dimension" to channel.dimension, "expected" to expectedDimension),
            )
            return Attribute.Broken
        }
        val componentSize = componentSize(channel.format)
        if (componentSize == 0) {
            c.unsupported(
                "顶点通道格式不是本实现支持的浮点族",
                mapOf("channel" to channelIndex, "format" to channel.format),
            )
            return Attribute.Broken
        }
        val stride = streams.stride(channel.stream)
        if (channel.offset + channel.dimension * componentSize > stride) {
            c.unsupported(
                "顶点通道在 stream 内越界",
                mapOf("channel" to channelIndex, "offset" to channel.offset, "stride" to stride),
            )
            return Attribute.Broken
        }
        val end = streams.offset(channel.stream).toLong() +
            (streams.vertexCount - 1).toLong() * stride +
            channel.offset + channel.dimension * componentSize
        if (end > vertexData.size) {
            c.unsupported(
                "顶点通道区间超出顶点数据",
                mapOf("channel" to channelIndex, "end" to end, "dataSize" to vertexData.size),
            )
            return Attribute.Broken
        }

        val out = FloatArray(streams.vertexCount * channel.dimension)
        val base = streams.offset(channel.stream) + channel.offset
        for (v in 0 until streams.vertexCount) {
            val vertexOffset = base + v * stride
            for (d in 0 until channel.dimension) {
                val value = component(channel.format, vertexData, vertexOffset + d * componentSize, c.bigEndian)
                if (!value.isFinite()) {
                    c.unsupported(
                        "顶点通道含非有限值",
                        mapOf("channel" to channelIndex, "vertex" to v, "component" to d, "value" to value),
                    )
                    return Attribute.Broken
                }
                out[v * channel.dimension + d] = value
            }
        }
        return Attribute.Present(out)
    }

    private fun unpackInts(p: PackedVector, count: Int = p.numItems.toInt()): IntArray {
        if (p.bitSize <= 0 || p.data.isEmpty()) return IntArray(count)
        val out = IntArray(count)
        var indexPos = 0
        var bitPos = 0
        for (i in 0 until count) {
            var bits = 0
            var value = 0
            while (bits < p.bitSize) {
                value = value or ((p.data.getOrElse(indexPos) { 0 }.toInt() ushr bitPos) shl bits)
                val num = minOf(p.bitSize - bits, 8 - bitPos)
                bitPos += num
                bits += num
                if (bitPos == 8) { indexPos++; bitPos = 0 }
            }
            out[i] = value and ((1 shl p.bitSize) - 1)
        }
        return out
    }

    private fun unpackFloats(p: PackedVector): FloatArray {
        val ints = unpackInts(p)
        if (p.bitSize == 0) return FloatArray(p.numItems.toInt()) { p.start }
        val scale = p.range / ((1 shl p.bitSize) - 1).toFloat()
        return FloatArray(ints.size) { ints[it] * scale + p.start }
    }

    private fun aabb(positions: FloatArray): FloatArray {
        val min = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
        val max = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (v in positions.indices step 3) {
            for (axis in 0 until 3) {
                val value = positions[v + axis]
                if (value < min[axis]) min[axis] = value
                if (value > max[axis]) max[axis] = value
            }
        }
        return floatArrayOf(min[0], min[1], min[2], max[0], max[1], max[2])
    }

    /** `MeshHelper.GetFormatSize`：按 `VertexAttributeFormat` 给出单个分量的字节数；未知格式返回 0。 */
    private fun componentSize(format: Int): Int = when (format) {
        FORMAT_FLOAT, FORMAT_UINT32, FORMAT_SINT32 -> 4
        FORMAT_FLOAT16, FORMAT_UNORM16, FORMAT_SNORM16, FORMAT_UINT16, FORMAT_SINT16 -> 2
        FORMAT_UNORM8, FORMAT_SNORM8, FORMAT_UINT8, FORMAT_SINT8 -> 1
        else -> 0
    }

    /**
     * `MeshHelper.BytesToFloatArray` 的等价实现。
     *
     * 只实现浮点族（`Float` / `Float16` / `UNorm8` / `SNorm8` / `UNorm16` / `SNorm16`）；
     * 整数格式走 [Float.NaN]——该格式在 [readAttribute] 里已按「不支持」拒掉，
     * 因为 AssetStudio 自己也只用 `BytesToIntArray` 取它们，无法当作坐标/法线/UV 的浮点分量。
     */
    private fun component(format: Int, data: ByteArray, offset: Int, bigEndian: Boolean): Float = when (format) {
        FORMAT_FLOAT -> Float.fromBits(UnityObjects.readI32(data, offset, bigEndian))
        FORMAT_FLOAT16 -> halfToFloat(readU16(data, offset, bigEndian))
        FORMAT_UNORM8 -> (data[offset].toInt() and 0xFF) / 255f
        FORMAT_SNORM8 -> maxOf(data[offset] / 127f, -1f)
        FORMAT_UNORM16 -> readU16(data, offset, bigEndian) / 65535f
        FORMAT_SNORM16 -> maxOf(readI16(data, offset, bigEndian) / 32767f, -1f)
        else -> Float.NaN
    }

    private fun readU16(data: ByteArray, offset: Int, bigEndian: Boolean): Int =
        if (bigEndian) {
            ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
        } else {
            (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
        }

    private fun readI16(data: ByteArray, offset: Int, bigEndian: Boolean): Int {
        val raw = readU16(data, offset, bigEndian)
        return if (raw and 0x8000 != 0) raw - 0x10000 else raw
    }

    /**
     * IEEE 754 binary16 → binary32。
     *
     * 与 AssetStudio 的 `Half.ToHalf` + `HalfHelper.HalfToSingle` 同语义（标准半精度转换）：
     * 非规格化数按 `m × 2^-24` 规格化，指数 31 保留给 Inf/NaN。
     */
    private fun halfToFloat(bits: Int): Float {
        val sign = (bits and 0x8000) shl 16
        val exponent = (bits ushr 10) and 0x1F
        var mantissa = bits and 0x3FF
        if (exponent == 0) {
            if (mantissa == 0) return Float.fromBits(sign)
            var shifts = 0
            while (mantissa and 0x400 == 0) {
                mantissa = mantissa shl 1
                shifts++
            }
            val biased = 113 - shifts      // 127 + (-14 - shifts)
            return Float.fromBits(sign or (biased shl 23) or ((mantissa and 0x3FF) shl 13))
        }
        if (exponent == 0x1F) return Float.fromBits(sign or 0x7F80_0000 or (mantissa shl 13))
        return Float.fromBits(sign or ((exponent - 15 + 127) shl 23) or ((mantissa and 0x3FF) shl 13))
    }

    /** 外置路径要么是空串（内联），要么是 Unity 写的 `archive:/<cab>/<cab>.resS` / `.resource`。 */
    private fun isPlausibleStreamPath(path: String): Boolean {
        if (path.isEmpty()) return true
        if (!path.startsWith(ARCHIVE_PREFIX)) return false
        val last = path.substringAfterLast('/')
        return last.isNotEmpty() && STREAM_SUFFIXES.any { last.endsWith(it) }
    }

    private data class SubMesh(val firstByte: Long, val indexCount: Long)

    private data class Channel(val stream: Int, val offset: Int, val format: Int, val dimension: Int) {
        override fun toString(): String = "stream=$stream offset=$offset format=$format dim=$dimension"
    }

    private class PackedVector(
        val numItems: Long,
        val range: Float = 0f,
        val start: Float = 0f,
        val data: ByteArray = ByteArray(0),
        val bitSize: Int = 0,
    )

    /** `VertexData.GetStreams` 的等价实现：5.0+ 的 stream 不落盘，由通道现算。 */
    private class StreamLayout private constructor(
        private val offsets: IntArray,
        private val strides: IntArray,
        val vertexCount: Int,
    ) {
        fun offset(stream: Int): Int = offsets[stream]

        fun stride(stream: Int): Int = strides[stream]

        companion object {
            fun of(channels: List<Channel>, vertexCount: Int): StreamLayout? {
                val streamCount = (channels.maxOfOrNull { it.stream } ?: return null) + 1
                if (streamCount > MAX_STREAMS) return null
                val strides = IntArray(streamCount)
                for ((stream, _, format, dimension) in channels) {
                    if (dimension <= 0) continue
                    val size = componentSize(format)
                    if (size == 0) return null
                    strides[stream] += dimension * size
                }
                val offsets = IntArray(streamCount)
                var accumulated = 0L
                for (stream in 0 until streamCount) {
                    offsets[stream] = accumulated.toInt()
                    accumulated += vertexCount.toLong() * strides[stream]
                    accumulated = (accumulated + (STREAM_ALIGN - 1)) / STREAM_ALIGN * STREAM_ALIGN
                }
                if (accumulated > Int.MAX_VALUE) return null
                return StreamLayout(offsets, strides, vertexCount)
            }
        }
    }

    /**
     * 带失败原因的对象字节游标。
     *
     * 所有读取都做边界检查；越界即记录**首个**失败原因并返回 null（或 [unsupported]）。
     */
    private class Cursor(val data: ByteArray, val bigEndian: Boolean) {

        var pos = 0
        var failure: MeshParseResult.Unsupported? = null

        fun unsupported(reason: String, fields: Map<String, Any?> = emptyMap()): Nothing? {
            if (failure == null) failure = MeshParseResult.Unsupported(reason, fields)
            return null
        }

        /** 剩余字节是否够 [count] 个；不移动游标。 */
        fun hasBytes(count: Long): Boolean = count >= 0L && pos >= 0 && pos.toLong() + count <= data.size

        private fun available(count: Long): Boolean = hasBytes(count)

        fun u8(reason: String): Int? {
            if (!available(1L)) return unsupported(reason)
            return data[pos++].toInt() and 0xFF
        }

        fun u16(reason: String): Int? {
            if (!available(2L)) return unsupported(reason)
            val value = readU16(data, pos, bigEndian)
            pos += 2
            return value
        }

        fun i32(reason: String): Int? {
            if (!available(4L)) return unsupported(reason)
            val value = UnityObjects.readI32(data, pos, bigEndian)
            pos += 4
            return value
        }

        fun u32(reason: String): Long? = i32(reason)?.toLong()?.and(0xFFFFFFFFL)

        fun i64(reason: String): Long? {
            if (!available(8L)) return unsupported(reason)
            val value = UnityObjects.readI64(data, pos, bigEndian)
            pos += 8
            return value
        }

        fun f32(reason: String): Float? {
            if (!available(4L)) return unsupported(reason)
            val value = Float.fromBits(UnityObjects.readI32(data, pos, bigEndian))
            pos += 4
            return value
        }

        fun floats(count: Int, reason: String): FloatArray? {
            val out = FloatArray(count)
            for (i in 0 until count) {
                out[i] = f32(reason) ?: return null
            }
            return out
        }

        fun skipBytes(count: Long, reason: String): Boolean? {
            if (!available(count)) return unsupported(reason)
            pos += count.toInt()
            return true
        }

        fun align(): Boolean {
            val aligned = UnityObjects.alignUp(pos, 4)
            if (!available((aligned - pos).toLong())) {
                unsupported("对齐后越过对象末尾", mapOf("pos" to pos, "aligned" to aligned))
                return false
            }
            pos = aligned
            return true
        }

        /** `m_StreamData.path` / BlendShape 通道名这类对齐串；长度不合理或越界即失败。 */
        fun alignedString(reason: String): String? {
            if (!available(4L)) return unsupported(reason)
            val length = UnityObjects.readI32(data, pos, bigEndian)
            val text = UnityObjects.readLengthPrefixedString(data, pos, bigEndian) ?: return unsupported(reason)
            val next = UnityObjects.alignUp(pos + 4 + length, 4)
            if (next > data.size) return unsupported(reason, mapOf("length" to length))
            pos = next
            return text
        }

        /** `PackedFloatVector`（`AssetStudio/Classes/AnimationClip.cs`）。 */
        fun packedFloatVector(reason: String): PackedVector? {
            val numItems = u32(reason) ?: return null
            val range = f32(reason) ?: return null      // m_Range
            val start = f32(reason) ?: return null      // m_Start
            return packedBody(numItems, reason, range, start)
        }

        /** `PackedIntVector`（同上）。 */
        fun packedIntVector(reason: String): PackedVector? {
            val numItems = u32(reason) ?: return null
            return packedBody(numItems, reason, 0f, 0f)
        }

        private fun packedBody(
            numItems: Long,
            reason: String,
            range: Float,
            start: Float,
        ): PackedVector? {
            val size = i32(reason) ?: return null   // m_Data 的字节数
            if (size < 0) return unsupported(reason, mapOf("size" to size))
            if (!hasBytes(size.toLong())) return unsupported(reason)
            val data = copyBytes(size)
            if (!align()) return null
            val bitSize = u8(reason) ?: return null   // m_BitSize
            if (!align()) return null
            return PackedVector(numItems, range, start, data, bitSize)
        }

        private fun copyBytes(count: Int): ByteArray {
            val result = data.copyOfRange(pos, pos + count)
            pos += count
            return result
        }
    }
}

/**
 * `major.minor`（`f1` / `c1` 之类后缀无关紧要）；`5.x.x` 这类解析不出数字的返回 null。
 *
 * 只用主次版本：2019+ 全部字段分支与 patch 无关
 * （AssetStudio 里按 patch 分叉的只有 2017.3.1p1 那一处，本实现的版本下界已是 2019）。
 */
internal data class MeshVersion(val major: Int, val minor: Int) {

    fun atLeast(major: Int, minor: Int): Boolean = this.major > major || (this.major == major && this.minor >= minor)

    companion object {
        fun parse(text: String): MeshVersion? {
            val parts = text.trim().split('.')
            if (parts.size < 2) return null
            val major = parts[0].toIntOrNull() ?: return null
            val minor = parts[1].toIntOrNull() ?: return null
            if (major < 1 || minor < 0) return null
            return MeshVersion(major, minor)
        }
    }
}
