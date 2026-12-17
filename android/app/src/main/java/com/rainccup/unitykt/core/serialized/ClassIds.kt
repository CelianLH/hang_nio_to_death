package com.rainccup.unitykt.core.serialized

/**
 * Unity 内置 classID 到类型名的映射。
 *
 * 这里只收录解包场景最常遇到的一部分；未收录的取值回退为 `ClassID_<数字>`。
 * 完整映射可由使用者的 TypeTreeProvider 或后续扩展补齐。
 */
object ClassIds {

    private val names = mapOf(
        1 to "GameObject",
        4 to "Transform",
        20 to "Camera",
        21 to "Material",
        23 to "MeshRenderer",
        28 to "Texture2D",
        33 to "MeshFilter",
        43 to "Mesh",
        48 to "Shader",
        49 to "TextAsset",
        74 to "AnimationClip",
        83 to "AudioClip",
        84 to "AudioListener",
        95 to "Animator",
        114 to "MonoBehaviour",
        115 to "MonoScript",
        128 to "Font",
        142 to "AssetBundle",
        156 to "TerrainData",
        213 to "Sprite",
        222 to "CanvasRenderer",
        223 to "Canvas",
        224 to "RectTransform",
        240 to "SpriteRenderer",
        331 to "SpriteAtlas",
    )

    @JvmStatic
    fun nameOf(classId: Int): String = names[classId] ?: "ClassID_$classId"
}
