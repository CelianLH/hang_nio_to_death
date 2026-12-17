package com.rainccup.unitykt.core.typetree

/**
 * Unity 内置公共字符串表（CommonString）的子集。
 *
 * 完整表有数百项且随 Unity 版本变化；这里只收录解包结构最常出现的名字。
 * 未收录的索引返回 null，由调用方回退为占位名——完整覆盖可交由使用者的
 * TypeTreeProvider 实现补齐。
 */
object CommonStrings {

    private val names = listOf(
        "AABB", "AnimationClip", "AnimationCurve", "Animator", "AudioClip",
        "AudioSource", "Base", "Bitmap", "BoxCollider", "Camera",
        "Canvas", "Collider", "Color", "Component", "Cubemap",
        "GameObject", "Light", "Material", "Mesh", "MeshFilter",
        "MeshRenderer", "MonoBehaviour", "Font", "ParticleSystem", "RectTransform",
        "Renderer", "Rigidbody", "Shader", "Sprite", "SpriteRenderer",
        "Terrain", "TerrainData", "TextAsset", "Texture", "Texture2D",
        "Transform", "Vector2", "Vector3", "Vector4", "Quaternion",
        "m_GameObject", "m_Script", "m_Name", "m_Enabled", "m_LocalPosition",
        "m_LocalRotation", "m_LocalScale", "m_LocalEulerAnglesHint", "m_Children",
        "m_Father", "m_Component", "m_SizeDelta", "m_AnchorMin", "m_AnchorMax",
        "m_AnchoredPosition", "m_Pivot", "m_Materials", "m_Mesh", "m_Color",
        "m_Texture", "m_Width", "m_Height", "m_DataSize", "m_VertexData",
        "m_IndexBuffer", "m_BindPose", "m_BoneNameHashes", "m_RootBoneNameHash",
        "m_IsReadable", "m_StreamData", "m_SubMeshes", "m_Shapes",
        "size", "data", "path", "offset", "length",
    )

    @JvmStatic
    fun lookup(index: Int): String? = names.getOrNull(index)

    @JvmStatic
    fun size(): Int = names.size
}
