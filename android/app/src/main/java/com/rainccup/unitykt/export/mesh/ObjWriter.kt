package com.rainccup.unitykt.export.mesh

import java.util.Locale

/**
 * 把 [UnityMesh] 写成 Wavefront OBJ 文本。
 *
 * - `v` / `vt` / `vn` 每行一个顶点，坐标一律 `%.6f`（`Locale.ROOT`，避免某些区域设置用逗号作小数点）；
 * - 法线、UV 存在时**与顶点同序同量**，因此面的三段下标可以共用顶点下标；
 * - `f` 采用 1-based 下标，按 submesh 顺序展开；只有顶点时是 `f v`，有 UV 时 `f v/vt`，
 *   有法线时 `f v/vt/vn`（无 UV 则是 `f v//vn`）——三种写法都是合法 OBJ；
 * - 换行固定 `\n`，不受平台影响。
 */
internal object ObjWriter {

    private const val HEADER = "# unity-kt mesh export\n"

    fun write(mesh: UnityMesh): ByteArray {
        val out = StringBuilder()
        out.append(HEADER)
        out.append("# name: ").append(sanitizeComment(mesh.name)).append('\n')
        out.append("# vertices: ").append(mesh.vertexCount)
        out.append(" faces: ").append(mesh.faceCount)
        out.append(" submeshes: ").append(mesh.subMeshFaceOffsets.size).append('\n')

        val hasNormals = mesh.normals != null
        val hasTexCoords = mesh.texCoords != null

        for (v in 0 until mesh.vertexCount) {
            out.append("v")
            appendFloat(out, mesh.positions[v * 3])
            appendFloat(out, mesh.positions[v * 3 + 1])
            appendFloat(out, mesh.positions[v * 3 + 2])
            out.append('\n')
        }
        mesh.texCoords?.let { texCoords ->
            for (v in 0 until mesh.vertexCount) {
                out.append("vt")
                appendFloat(out, texCoords[v * 2])
                appendFloat(out, texCoords[v * 2 + 1])
                out.append('\n')
            }
        }
        mesh.normals?.let { normals ->
            for (v in 0 until mesh.vertexCount) {
                out.append("vn")
                appendFloat(out, normals[v * 3])
                appendFloat(out, normals[v * 3 + 1])
                appendFloat(out, normals[v * 3 + 2])
                out.append('\n')
            }
        }

        for (face in 0 until mesh.faceCount) {
            out.append('f')
            for (corner in 0 until 3) {
                // OBJ 下标从 1 开始；`v`/`vt`/`vn` 三者同序，故共用同一个下标。
                val index = mesh.triangles[face * 3 + corner] + 1
                out.append(' ').append(index)
                if (hasTexCoords) out.append('/').append(index) else if (hasNormals) out.append('/')
                if (hasNormals) out.append('/').append(index)
            }
            out.append('\n')
        }
        return out.toString().toByteArray(Charsets.UTF_8)
    }

    private fun appendFloat(out: StringBuilder, value: Float) {
        out.append(' ').append(String.format(Locale.ROOT, "%.6f", value))
    }

    /** 注释行里的换行会截断文件结构，直接替换掉。 */
    private fun sanitizeComment(name: String): String = name.replace('\n', ' ').replace('\r', ' ')
}
