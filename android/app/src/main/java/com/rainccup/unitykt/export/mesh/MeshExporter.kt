package com.rainccup.unitykt.export.mesh

import com.rainccup.unitykt.core.model.AssetObject
import com.rainccup.unitykt.core.spi.AssetExporter
import com.rainccup.unitykt.core.spi.AssetResources
import com.rainccup.unitykt.core.spi.ExportedFile
import com.rainccup.unitykt.core.spi.PluginContext

/**
 * 把 Unity `Mesh` 导出为 `.obj`。
 *
 * 布局与自洽校验见 [MeshLayout]；OBJ 文本见 [ObjWriter]。
 *
 * ## 支持范围
 *
 * - Unity **2019+**（本实现验证于 2021.3.39f1）；更早版本的布局分支未实现，判不支持；
 * - 未压缩网格（`m_MeshCompression = 0` 且 `m_CompressedMesh` 各项 `m_NumItems` 全为 0）；
 * - 拓扑为 `GfxPrimitiveType.Triangles`、索引宽度 16 或 32 位；
 * - position（channel 0，维度 3）必需；normal（channel 1，维度 3）与 UV0（channel 4，维度 2）可选；
 * - 顶点分量取浮点族格式（Float / Float16 / UNorm8 / SNorm8 / UNorm16 / SNorm16）；
 *   其它通道（切线、颜色、骨骼权重…）只参与 stride 计算，不导出；
 * - 顶点数据内联或外置（`m_StreamData`，由 `resources` 读 `.resS` / `.resource`）。
 *
 * 其余情形（压缩网格、非三角形拓扑、position 通道缺失或维度不对、索引越界、外置资源读不到…）
 * 一律返回 null，由调用方记 WARN 并计入失败项——不猜、不产出半成品。
 */
class MeshExporter : AssetExporter {

    override val name: String get() = "unity-kt-mesh"

    override val formats: List<String> get() = listOf(FORMAT_OBJ)

    override fun matches(asset: AssetObject): Boolean = asset.typeName == "Mesh"

    override fun export(
        asset: AssetObject,
        data: ByteArray,
        format: String,
        context: PluginContext,
        resources: AssetResources,
    ): List<ExportedFile>? {
        if (format != FORMAT_OBJ) return null

        val parsed = MeshLayout.parse(data, context.unityVersion, resources)
        if (parsed is MeshParseResult.Unsupported) {
            context.logger.warn(parsed.reason, fields = parsed.fields + mapOf("pathId" to asset.pathId))
            return null
        }
        val mesh = (parsed as MeshParseResult.Ok).mesh

        // 自检：由顶点算出的 AABB 必须与文件里的 m_LocalAABB 对得上；
        // 对不上说明某个字段偏移取错了——产物仍写出，但必须留下可追查的痕迹。
        if (mesh.boundsAgree() == false) {
            context.logger.warn(
                "顶点包围盒与 m_LocalAABB 不一致（字段偏移可能取错）",
                fields = mapOf(
                    "pathId" to asset.pathId,
                    "vertexAabb" to mesh.vertexAabb.toList(),
                    "localAabb" to mesh.localAabb?.toList(),
                ),
            )
        }

        val base = sanitize(mesh.name, asset.pathId)
        context.logger.debug(
            "导出网格",
            fields = mapOf(
                "name" to base,
                "vertices" to mesh.vertexCount,
                "faces" to mesh.faceCount,
                "subMeshes" to mesh.subMeshFaceOffsets.size,
                "aabb" to mesh.vertexAabb.toList(),
            ),
        )
        return listOf(ExportedFile("$base.$FORMAT_OBJ", ObjWriter.write(mesh)))
    }

    /** `m_Name` 可能含路径分隔符或 Windows 非法字符；为空时退回 pathId。 */
    private fun sanitize(name: String, pathId: Long): String {
        val cleaned = name.map { if (it in ILLEGAL) '_' else it }.joinToString("").trim()
        return cleaned.ifBlank { pathId.toString() }
    }

    private companion object {
        const val FORMAT_OBJ = "obj"

        val ILLEGAL: Set<Char> = setOf('\\', '/', ':', '*', '?', '"', '<', '>', '|', '\u0000')
    }
}
