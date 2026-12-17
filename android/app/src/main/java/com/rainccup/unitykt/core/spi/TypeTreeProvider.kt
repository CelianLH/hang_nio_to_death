package com.rainccup.unitykt.core.spi

import com.rainccup.unitykt.core.typetree.TypeTreeBlob

/**
 * 为未内嵌 TypeTree 的包补充类型树（旧版本 Unity 的 Release/Player 构建常见）。
 */
interface TypeTreeProvider {

    val name: String

    val priority: Int get() = 0

    /** 返回 null 表示本 provider 无法提供该类型的类型树。 */
    fun provide(classId: Int, unityVersion: String): TypeTreeBlob?
}
