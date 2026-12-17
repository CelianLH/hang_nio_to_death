package com.rainccup.unitykt.export.mesh

import kotlin.math.abs

/**
 * 从 Unity `Mesh` 对象里解出的、导出 OBJ 所需的最小数据。
 *
 * 顶点数为 0 的对象不会走到这里，解析阶段一律判为不支持。
 */
internal class UnityMesh(
    val name: String,
    val vertexCount: Int,
    /** 每顶点 3 个分量。 */
    val positions: FloatArray,
    /** 每顶点 3 个分量；对象没有法线通道时为 null。 */
    val normals: FloatArray?,
    /** 每顶点 2 个分量；对象没有 UV0 通道时为 null。 */
    val texCoords: FloatArray?,
    /** 每面 3 个顶点下标。 */
    val triangles: IntArray,
    /** 每个 submesh 的首个面下标，用于按 submesh 顺序写出面。 */
    val subMeshFaceOffsets: IntArray,
    /** 文件里的 `m_LocalAABB`：center(3) + extent(3)；不可信时为 null。 */
    val localAabb: FloatArray?,
    /** 由实际顶点算出的 AABB：min(3) + max(3)。 */
    val vertexAabb: FloatArray,
) {
    val faceCount: Int get() = triangles.size / 3

    /**
     * 顶点 AABB 与文件里的 `m_LocalAABB` 是否一致（绝对 1e-3 或相对 1% 以内）。
     *
     * 两者不一致说明某个字段偏移取错了——**这是自检信号，必须进日志**。
     * `m_LocalAABB` 不可信时返回 null，表示无法比对。
     */
    fun boundsAgree(): Boolean? {
        val local = localAabb ?: return null
        for (i in 0 until 6) if (!local[i].isFinite()) return null
        for (i in 0 until 3) {
            val lo = vertexAabb[i]
            val hi = vertexAabb[3 + i]
            val expectedLo = local[i] - local[3 + i]
            val expectedHi = local[i] + local[3 + i]
            val scale = maxOf(1f, abs(expectedLo), abs(expectedHi))
            if (abs(lo - expectedLo) > 1e-3f + 0.01f * scale) return false
            if (abs(hi - expectedHi) > 1e-3f + 0.01f * scale) return false
        }
        return true
    }
}

/** 解析结果。失败一律带上可进 WARN 日志的原因，绝不「近似成功」。 */
internal sealed interface MeshParseResult {

    data class Ok(val mesh: UnityMesh) : MeshParseResult

    data class Unsupported(
        val reason: String,
        val fields: Map<String, Any?> = emptyMap(),
    ) : MeshParseResult
}
