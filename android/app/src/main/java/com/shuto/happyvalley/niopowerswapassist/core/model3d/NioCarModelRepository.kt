package com.shuto.happyvalley.niopowerswapassist.core.model3d

import android.util.Log
import com.rainccup.unitykt.core.container.UnityFsReader
import com.rainccup.unitykt.core.serialized.SerializedFileReader
import com.shuto.happyvalley.niopowerswapassist.core.network.NioCarModelClient
import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * End-to-end on-device pipeline:
 * NIO cloud bundle -> UnityFS -> SerializedFile -> scene -> GLB.
 */
class NioCarModelRepository(
    private val client: NioCarModelClient = NioCarModelClient(),
    private val fsReader: UnityFsReader = UnityFsReader(),
) {
    suspend fun buildGlb(config: NioDirectConfig): ByteArray = withContext(Dispatchers.IO) {
        buildGlbFromZip(client.download(config))
    }

    fun buildGlbFromZip(zip: ByteArray): ByteArray {
        val content = fsReader.read(unzipMainScene(zip))
        val files = content.entries.mapNotNull { entry ->
            runCatching { SerializedFileReader.read(entry.data) }
                .onFailure { Log.w(TAG, "serialized entry skipped: ${entry.node.path}", it) }
                .getOrNull()
        }
        val scene = UnitySceneParser.parse(files).subtree("ET5T_2025")
        if (!scene.hasContent) error("车模场景中没有可渲染 Mesh")
        val glb = UnityGlbWriter.write(scene)
        Log.i(TAG, "3D model ready: nodes=${scene.nodes.size} meshes=${scene.meshes.size} glb=${glb.size}")
        return glb
    }

    private fun unzipMainScene(zip: ByteArray): ByteArray {
        ZipInputStream(ByteArrayInputStream(zip)).use { input ->
            var entry = input.nextEntry
            while (entry != null) {
                if (entry.name.endsWith("mainscene.ab")) return input.readBytes()
                entry = input.nextEntry
            }
        }
        error("车模资源中没有 mainscene.ab")
    }

    private companion object { const val TAG = "NioCar3D" }
}
