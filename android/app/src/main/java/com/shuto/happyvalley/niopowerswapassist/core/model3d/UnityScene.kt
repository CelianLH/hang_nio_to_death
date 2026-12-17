package com.shuto.happyvalley.niopowerswapassist.core.model3d

import com.rainccup.unitykt.core.serialized.ObjectInfo
import com.rainccup.unitykt.core.serialized.SerializedFile
import com.rainccup.unitykt.export.mesh.MeshLayout
import com.rainccup.unitykt.export.mesh.MeshParseResult
import com.rainccup.unitykt.export.mesh.UnityMesh
import java.io.EOFException

/** Minimal PPtr: only same-file object links are used for the car scene. */
data class UnityPtr(val fileId: Int, val pathId: Long)

internal data class UnityTransform(
    val pathId: Long,
    val gameObject: Long,
    val position: FloatArray,
    val rotation: FloatArray,
    val scale: FloatArray,
    val parent: Long?,
)

internal data class UnityGameObject(val pathId: Long, val name: String, val components: List<Long>)
internal data class UnityMeshFilter(val gameObject: Long, val mesh: Long)

internal data class UnitySceneNode(
    val pathId: Long,
    val transformPathId: Long,
    val name: String,
    val parent: Long?,
    val transform: UnityTransform?,
    val mesh: UnityMesh?,
)

internal data class UnityScene(val nodes: List<UnitySceneNode>, val meshes: Map<Long, UnityMesh>) {
    val hasContent get() = meshes.isNotEmpty()

    fun subtree(rootName: String): UnityScene {
        val root = nodes.firstOrNull { it.name == rootName } ?: return this
        val children = nodes.groupBy { it.parent }
        val keep = LinkedHashSet<Long>()
        val queue = ArrayDeque<UnitySceneNode>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            if (!keep.add(n.pathId)) continue
            children[n.pathId]?.forEach(queue::addLast)
        }
        val filtered = nodes.filter { it.pathId in keep }
        val usedMeshes = filtered.mapNotNull { it.mesh }.associateBy { System.identityHashCode(it) }
        return UnityScene(
            filtered,
            meshes.filter { (_, mesh) -> System.identityHashCode(mesh) in usedMeshes },
        )
    }
}

/** Parses the stable Unity 2019+ component layouts needed for the car scene. */
internal object UnitySceneParser {
    fun parse(files: List<SerializedFile>): UnityScene {
        val all = files.flatMap { sf -> sf.objects.map { sf to it } }
        val gameObjects = HashMap<Long, UnityGameObject>()
        val transforms = HashMap<Long, UnityTransform>()
        val meshFilters = HashMap<Long, UnityMeshFilter>()
        val skinnedFilters = HashMap<Long, Long>()
        val skinnedGameObjects = HashMap<Long, Long>()
        val pendingSkinned = ArrayList<Triple<Long, Long, ByteArray>>()
        val meshes = HashMap<Long, UnityMesh>()

        for ((sf, obj) in all) {
            val bytes = sf.objectBytes(obj)
            if (bytes.isEmpty()) continue
            try {
                when (obj.typeName) {
                    "GameObject" -> parseGameObject(sf, obj, bytes)?.let { gameObjects[obj.pathId] = it }
                    "Transform" -> parseTransform(sf, obj.pathId, bytes)?.let { transforms[obj.pathId] = it }
                    "MeshFilter" -> parseMeshFilter(bytes)?.let { meshFilters[obj.pathId] = it }
                    "Mesh" -> {
                        val parsed = MeshLayout.parse(bytes, sf.unityVersion) { _, _, _ -> null }
                        if (parsed is MeshParseResult.Ok) meshes[obj.pathId] = parsed.mesh
                    }
                    "SkinnedMeshRenderer", "ClassID_137" -> {
                        val go = readPPtr(bytes, 0)?.pathId
                        if (go != null) {
                            // The renderer starts with m_GameObject and keeps m_Mesh
                            // in a later field. Find the referenced Mesh path id
                            // without relying on the long renderer header layout.
                            pendingSkinned += Triple(obj.pathId, go, bytes)
                        }
                    }
                }
            } catch (_: Exception) {
                // One malformed object must not abort the whole model.
            }
        }
        for ((component, go, bytes) in pendingSkinned) {
            val meshId = findMeshPointer(bytes, meshes.keys) ?: continue
            skinnedFilters[component] = meshId
            skinnedGameObjects[component] = go
        }
        val transformByGameObject = transforms.values.associateBy { it.gameObject }
        val meshByGameObject = HashMap<Long, Long>()
        for (mf in meshFilters.values) if (mf.mesh != 0L) meshByGameObject[mf.gameObject] = mf.mesh
        // SkinnedMeshRenderer components are referenced from GameObject.m_Component.
        val allComponentMeshes = HashMap<Long, Long>()
        meshFilters.forEach { (component, mf) -> allComponentMeshes[component] = mf.mesh }
        skinnedFilters.forEach { (component, mesh) ->
            allComponentMeshes[component] = mesh
            skinnedGameObjects[component]?.let { go -> meshByGameObject[go] = mesh }
        }

        gameObjects.values.firstOrNull { it.pathId == 368L }?.let { println("GODEBUG ${it.pathId} ${it.name} comps=${it.components}") }
        val nodes = gameObjects.values.mapNotNull { go ->
            val tr = transformByGameObject[go.pathId] ?: return@mapNotNull null
            val meshId = go.components.asSequence().mapNotNull { allComponentMeshes[it] }
                .firstOrNull { it != 0L }
                ?: meshByGameObject[go.pathId]
            UnitySceneNode(
                pathId = go.pathId,
                transformPathId = tr.pathId,
                name = go.name,
                parent = tr.parent?.let { parentTransform -> transformByGameObject.values.firstOrNull { it.pathId == parentTransform }?.gameObject },
                transform = tr,
                mesh = meshId?.let { meshes[it] },
            )
        }
        return UnityScene(nodes, meshes)
    }

    private fun parseGameObject(sf: SerializedFile, obj: ObjectInfo, bytes: ByteArray): UnityGameObject? {
        val c = Cursor(bytes, sf.header.endianBig)
        val count = c.i32()
        if (count !in 0..10000) return null
        val components = ArrayList<Long>(count)
        repeat(count) {
            c.i32()
            components += c.i64()
        }
        c.i32() // m_Layer, before the aligned name
        return UnityGameObject(obj.pathId, c.string(), components)
    }

    private fun parseTransform(sf: SerializedFile, pathId: Long, bytes: ByteArray): UnityTransform? {
        val c = Cursor(bytes, sf.header.endianBig)
        val go = c.pptr().pathId
        val rot = c.floats(4)
        val pos = c.floats(3)
        val scale = c.floats(3)
        val childCount = c.i32()
        if (childCount !in 0..10000) return null
        repeat(childCount) { c.pptr() }
        val parent = c.pptr().pathId.takeIf { it != 0L }
        return UnityTransform(pathId, go, pos, rot, scale, parent)
    }

    private fun parseMeshFilter(bytes: ByteArray): UnityMeshFilter? {
        val c = Cursor(bytes, false)
        return UnityMeshFilter(c.pptr().pathId, c.pptr().pathId)
    }

    private fun readPPtr(data: ByteArray, offset: Int): UnityPtr? {
        if (offset + 12 > data.size) return null
        val file = (data[offset].toInt() and 255) or ((data[offset + 1].toInt() and 255) shl 8) or
            ((data[offset + 2].toInt() and 255) shl 16) or ((data[offset + 3].toInt() and 255) shl 24)
        var path = 0L
        for (i in 0 until 8) path = path or ((data[offset + 4 + i].toLong() and 255L) shl (8 * i))
        return UnityPtr(file, path)
    }

    private fun findMeshPointer(data: ByteArray, meshIds: Set<Long>): Long? {
        // PPtr layout is fileId: i32 followed by pathId: i64. Scan for a
        // pathId belonging to a successfully parsed Mesh object.
        if (meshIds.isEmpty()) return null
        var i = 4
        while (i + 8 <= data.size) {
            var path = 0L
            for (j in 0 until 8) path = path or ((data[i + j].toLong() and 255L) shl (8 * j))
            if (path in meshIds) return path
            i += 4
        }
        return null
    }

    private class Cursor(private val data: ByteArray, private val big: Boolean) {
        private var pos = 0
        fun i32(): Int {
            if (pos + 4 > data.size) throw EOFException()
            val v = if (big) {
                ((data[pos].toInt() and 255) shl 24) or ((data[pos + 1].toInt() and 255) shl 16) or
                    ((data[pos + 2].toInt() and 255) shl 8) or (data[pos + 3].toInt() and 255)
            } else {
                (data[pos].toInt() and 255) or ((data[pos + 1].toInt() and 255) shl 8) or
                    ((data[pos + 2].toInt() and 255) shl 16) or ((data[pos + 3].toInt() and 255) shl 24)
            }
            pos += 4
            return v
        }
        fun i64(): Long {
            val lo = i32().toLong() and 0xFFFFFFFFL
            val hi = i32().toLong() and 0xFFFFFFFFL
            return if (big) (lo shl 32) or hi else (hi shl 32) or lo
        }
        fun f32(): Float = Float.fromBits(i32())
        fun floats(n: Int) = FloatArray(n) { f32() }
        fun pptr(): UnityPtr {
            val file = i32()
            return UnityPtr(file, i64())
        }
        fun string(): String {
            val n = i32()
            if (n < 0 || pos + n > data.size) throw EOFException()
            val s = String(data, pos, n, Charsets.UTF_8)
            pos += n
            pos = (pos + 3) and 3.inv()
            return s
        }
    }
}
