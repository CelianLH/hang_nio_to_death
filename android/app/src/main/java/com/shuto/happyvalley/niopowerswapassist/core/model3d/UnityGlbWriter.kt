package com.shuto.happyvalley.niopowerswapassist.core.model3d

import com.rainccup.unitykt.export.mesh.UnityMesh
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Small GLB 2.0 writer for the subset produced by [UnitySceneParser].
 * It intentionally emits one PBR material and no textures; the app layer can
 * provide a colour/skin change by overriding the material base colour.
 */
internal object UnityGlbWriter {
    private class MeshBuild(
        val positionAccessor: Int,
        val normalAccessor: Int?,
        val uvAccessor: Int?,
        val indexAccessor: Int,
    )

    fun write(scene: UnityScene): ByteArray {
        val buffer = ByteArrayOutputStream()
        val bufferViews = ArrayList<Pair<Int, Int>>() // offset, length
        val accessors = ArrayList<Accessor>()
        val meshes = LinkedHashMap<Int, Int>()
        val meshBuilds = ArrayList<MeshBuild>()
        val nodeMeshes = HashMap<Long, Int>()
        for (node in scene.nodes) {
            val mesh = node.mesh ?: continue
            val key = System.identityHashCode(mesh)
            val index = meshes[key] ?: run {
                val next = meshes.size
                meshBuilds += writeMesh(mesh, buffer, bufferViews, accessors)
                meshes[key] = next
                next
            }
            nodeMeshes[node.pathId] = index
        }

        val nodeIndex = HashMap<Long, Int>()
        scene.nodes.forEachIndexed { i, n -> nodeIndex[n.pathId] = i }
        val rootIndices = ArrayList<Int>()
        scene.nodes.forEachIndexed { i, node ->
            val hasParent = node.parent?.let { nodeIndex[it] } != null
            if (!hasParent) rootIndices += i
        }
        // Rebuild children arrays with the real indices.
        val children = HashMap<Int, MutableList<Int>>()
        scene.nodes.forEachIndexed { i, n ->
            val p = n.parent?.let { nodeIndex[it] } ?: return@forEachIndexed
            children.getOrPut(p) { ArrayList() } += i
        }
        val nodeJsonFinal = StringBuilder()
        scene.nodes.forEachIndexed { i, node ->
            if (i > 0) nodeJsonFinal.append(',')
            nodeJsonFinal.append('{')
            nodeJsonFinal.append("\"name\":\"").append(escape(node.name)).append("\",")
            nodeJsonFinal.append("\"matrix\":").append(matrixJson(node.transform))
            nodeMeshes[node.pathId]?.let { nodeJsonFinal.append(",\"mesh\":").append(it) }
            val ch = children[i]
            if (!ch.isNullOrEmpty()) nodeJsonFinal.append(",\"children\":").append(ch.joinToString(prefix = "[", postfix = "]"))
            nodeJsonFinal.append('}')
        }

        val bin = align4(buffer.toByteArray())
        val json = buildString {
            append("{\"asset\":{\"version\":\"2.0\"},")
            append("\"scene\":0,\"scenes\":[{\"nodes\":").append(rootIndices.joinToString(prefix = "[", postfix = "]")).append("}],")
            append("\"nodes\":[").append(nodeJsonFinal).append("],")
            append("\"meshes\":[")
            append(meshBuilds.joinToString(",") { b ->
                val attrs = buildString {
                    append("\"POSITION\":").append(b.positionAccessor)
                    b.normalAccessor?.let { append(",\"NORMAL\":").append(it) }
                    b.uvAccessor?.let { append(",\"TEXCOORD_0\":").append(it) }
                }
                "{\"primitives\":[{\"attributes\":{$attrs},\"indices\":${b.indexAccessor},\"material\":0}]}"
            }).append("],")
            append("\"materials\":[{\"name\":\"NIO paint\",\"pbrMetallicRoughness\":{\"baseColorFactor\":[0.52,0.57,0.65,1.0],\"metallicFactor\":0.35,\"roughnessFactor\":0.45}}],")
            append("\"buffers\":[{\"byteLength\":").append(bin.size).append("}],")
            append("\"bufferViews\":[").append(bufferViewsJson(bufferViews)).append("],")
            append("\"accessors\":[").append(accessorsJson(accessors)).append("]}")
        }
        return glb(json, bin)
    }

    private fun writeMesh(
        mesh: UnityMesh,
        buffer: ByteArrayOutputStream,
        views: MutableList<Pair<Int, Int>>,
        accessors: MutableList<Accessor>,
    ): MeshBuild {
        val posOffset = buffer.size()
        val pos = mesh.positions
        writeFloats(buffer, pos)
        views += posOffset to pos.size * 4
        val posView = views.size - 1
        val posAcc = accessors.size
        accessors += Accessor(posView, 5126, pos.size / 3, "VEC3", views.last().first, views.last().second, minMax(pos))
        var normAcc: Int? = null
        mesh.normals?.takeIf { it.size == mesh.vertexCount * 3 }?.let { normals ->
            val offset = buffer.size(); writeFloats(buffer, normals); views += offset to normals.size * 4
            normAcc = accessors.size
            accessors += Accessor(views.size - 1, 5126, normals.size / 3, "VEC3", views.last().first, views.last().second, null)
        }
        var uvAcc: Int? = null
        mesh.texCoords?.takeIf { it.size == mesh.vertexCount * 2 }?.let { uvs ->
            val offset = buffer.size(); writeFloats(buffer, uvs); views += offset to uvs.size * 4
            uvAcc = accessors.size
            accessors += Accessor(views.size - 1, 5126, uvs.size / 2, "VEC2", views.last().first, views.last().second, null)
        }
        // Unity is left-handed; node matrices mirror Z. Reverse each triangle
        // so glTF/three.js keeps the exterior faces front-facing.
        val sourceIndices = if (mesh.triangles.isNotEmpty()) mesh.triangles else IntArray(0)
        val indices = IntArray(sourceIndices.size)
        var si = 0
        while (si + 2 < sourceIndices.size) {
            indices[si] = sourceIndices[si]
            indices[si + 1] = sourceIndices[si + 2]
            indices[si + 2] = sourceIndices[si + 1]
            si += 3
        }
        val idxOffset = buffer.size()
        val idxBytes = ByteBuffer.allocate(indices.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        indices.forEach { idxBytes.putInt(it) }
        buffer.write(idxBytes.array())
        views += idxOffset to indices.size * 4
        val indexAccessor = accessors.size
        accessors += Accessor(views.size - 1, 5125, indices.size, "SCALAR", views.last().first, views.last().second, null)
        return MeshBuild(posAcc, normAcc, uvAcc, indexAccessor)
    }

    private fun bufferViewsJson(views: List<Pair<Int, Int>>) =
        views.joinToString(",") { "{\"buffer\":0,\"byteOffset\":${it.first},\"byteLength\":${it.second}}" }

    private fun accessorsJson(accessors: List<Accessor>) = accessors.joinToString(",") { a ->
        buildString {
            append("{\"bufferView\":").append(a.viewIndex)
            append(",\"byteOffset\":0,\"componentType\":").append(a.componentType)
            append(",\"count\":").append(a.count).append(",\"type\":\"").append(a.type).append("\"")
            a.minMax?.let { (min, max) ->
                append(",\"min\":[").append(min.joinToString(",")).append("],\"max\":[").append(max.joinToString(",")).append(']')
            }
            append('}')
        }
    }

    private fun matrixJson(t: UnityTransform?): String {
        if (t == null) return "[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]"
        val q = t.rotation
        val x = q.getOrElse(0) { 0f }; val y = q.getOrElse(1) { 0f }
        val z = q.getOrElse(2) { 0f }; val w = q.getOrElse(3) { 1f }
        val xx = x * x; val yy = y * y; val zz = z * z
        val xy = x * y; val xz = x * z; val yz = y * z
        val wx = w * x; val wy = w * y; val wz = w * z
        val r = floatArrayOf(
            1 - 2 * (yy + zz), 2 * (xy - wz), 2 * (xz + wy),
            2 * (xy + wz), 1 - 2 * (xx + zz), 2 * (yz - wx),
            2 * (xz - wy), 2 * (yz + wx), 1 - 2 * (xx + yy),
        )
        val sx = t.scale.getOrElse(0) { 1f }; val sy = t.scale.getOrElse(1) { 1f }; val sz = t.scale.getOrElse(2) { 1f }
        val px = t.position.getOrElse(0) { 0f }; val py = t.position.getOrElse(1) { 0f }; val pz = -(t.position.getOrElse(2) { 0f })
        // column-major: columns are scaled basis vectors, last column translation
        val m = floatArrayOf(
            r[0] * sx, r[1] * sx, r[2] * sx, 0f,
            r[3] * sy, r[4] * sy, r[5] * sy, 0f,
            -r[6] * sz, -r[7] * sz, -r[8] * sz, 0f,
            px, py, pz, 1f,
        )
        return m.joinToString(prefix = "[", postfix = "]")
    }

    private fun minMax(values: FloatArray): Pair<List<Float>, List<Float>> {
        if (values.isEmpty()) return emptyList<Float>() to emptyList()
        val min = floatArrayOf(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
        val max = floatArrayOf(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY)
        for (i in values.indices step 3) {
            for (a in 0 until 3) { min[a] = minOf(min[a], values[i + a]); max[a] = maxOf(max[a], values[i + a]) }
        }
        return min.toList() to max.toList()
    }

    private fun writeFloats(out: ByteArrayOutputStream, values: FloatArray) {
        val b = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        values.forEach { b.putFloat(it) }
        out.write(b.array())
    }

    private fun align4(bytes: ByteArray): ByteArray {
        val n = (bytes.size + 3) and 3.inv()
        return if (n == bytes.size) bytes else bytes.copyOf(n)
    }

    private fun glb(json: String, bin: ByteArray): ByteArray {
        val jsonBytes = json.toByteArray(Charsets.UTF_8)
        val jsonPadded = ByteArray((jsonBytes.size + 3) and 3.inv()) { 0x20 }
        System.arraycopy(jsonBytes, 0, jsonPadded, 0, jsonBytes.size)
        val total = 12 + 8 + jsonPadded.size + 8 + bin.size
        val b = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(0x46546C67); b.putInt(2); b.putInt(total)
        b.putInt(jsonPadded.size); b.putInt(0x4E4F534A); b.put(jsonPadded)
        b.putInt(bin.size); b.putInt(0x004E4942); b.put(bin)
        return b.array()
    }

    private fun escape(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")

    private data class Accessor(
        val viewIndex: Int, val componentType: Int, val count: Int, val type: String,
        val viewOffset: Int, val viewLength: Int, val minMax: Pair<List<Float>, List<Float>>?,
    )
}
