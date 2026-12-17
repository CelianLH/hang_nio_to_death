package com.shuto.happyvalley.niopowerswapassist

import com.rainccup.unitykt.core.container.UnityFsReader
import com.rainccup.unitykt.core.serialized.SerializedFileReader
import com.rainccup.unitykt.export.mesh.MeshLayout
import com.rainccup.unitykt.export.mesh.MeshParseResult
import com.shuto.happyvalley.niopowerswapassist.core.model3d.UnitySceneParser
import com.shuto.happyvalley.niopowerswapassist.core.model3d.UnityGlbWriter
import com.shuto.happyvalley.niopowerswapassist.core.model3d.NioCarModelRepository
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Local integration probe for the vendored UnityFS reader. */
class UnityBundleParserTest {
    @Test
    fun parsesDownloadedOfficialBundle() {
        val file = File("/tmp/nio_car_3d.zip")
        assumeTrue("official bundle fixture not present", file.exists())
        val bundle = java.util.zip.ZipFile(file).use { zip ->
            val entry = zip.entries().asSequence().first { it.name.endsWith("mainscene.ab") }
            zip.getInputStream(entry).readBytes()
        }
        val content = UnityFsReader().read(bundle)
        assertTrue(content.entries.map { it.node.path }.toString(), content.entries.isNotEmpty())
        val objects = content.entries.filter { it.node.path.contains("BuildPlayer-ET5T_2025") }
            .flatMap { SerializedFileReader.read(it.data).objects }
        assertTrue(content.entries.map { it.node.path }.toString(), objects.isNotEmpty())
        assertTrue(objects.map { it.typeName }.distinct().toString(), objects.any { it.typeName == "Mesh" })
        assertTrue(objects.map { it.typeName }.distinct().toString(), objects.any { it.typeName == "AnimationClip" })
        assertTrue(objects.map { it.typeName }.distinct().toString(), objects.any { it.typeName == "Camera" })
        val meshOwner = content.entries.filter { it.node.path.contains("BuildPlayer-ET5T_2025") }
            .map { SerializedFileReader.read(it.data) }.first { sf -> sf.objects.any { it.typeName == "Mesh" } }
        val meshInfo = meshOwner.objects.first { it.typeName == "Mesh" }
        val parsed = MeshLayout.parse(meshOwner.objectBytes(meshInfo), meshOwner.unityVersion) { _, _, _ -> null }
        assertTrue(parsed.toString(), parsed is MeshParseResult.Ok)
        val mesh = (parsed as MeshParseResult.Ok).mesh
        assertTrue("vertices=${mesh.vertexCount}", mesh.vertexCount > 0)
        assertTrue("faces=${mesh.triangles.size}", mesh.triangles.isNotEmpty())
        val sceneFiles = content.entries.filter { it.node.path.contains("BuildPlayer-ET5T_2025") }
            .map { SerializedFileReader.read(it.data) }
        val scene = UnitySceneParser.parse(sceneFiles)
        assertTrue("nodes=${scene.nodes.size} meshes=${scene.meshes.size}", scene.hasContent)
        assertTrue("names=${scene.nodes.map { it.name }.take(20)}", scene.nodes.any { it.name == "Door_LF" || it.name == "Ctrl_Door_LF" })
        val glb = UnityGlbWriter.write(scene)
        java.io.File("/tmp/nio_scene.glb").writeBytes(glb)
        assertTrue("glb=${glb.size}", glb.size > 20)
        assertTrue("magic", glb[0].toInt() == 'g'.code && glb[1].toInt() == 'l'.code)
        val pipelineGlb = NioCarModelRepository().buildGlbFromZip(file.readBytes())
        java.io.File("/tmp/nio_pipeline.glb").writeBytes(pipelineGlb)
        assertTrue("pipeline glb=${pipelineGlb.size}", pipelineGlb.size > 1000)
    }
}
