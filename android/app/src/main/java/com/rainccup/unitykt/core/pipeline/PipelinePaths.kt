package com.rainccup.unitykt.core.pipeline

import com.rainccup.unitykt.core.FormatException
import com.rainccup.unitykt.core.UnityKtException
import java.nio.file.Path

/**
 * 落盘路径的唯一入口。
 *
 * `.ab` 内的节点 path 是不可信输入，必须防止 `../` 穿越、绝对路径与
 * Windows 盘符逃逸。任何越界都抛 [FormatException]。
 */
object PipelinePaths {

    @JvmStatic
    @Throws(UnityKtException::class)
    fun resolveWithin(root: Path, relative: String): Path {
        if (relative.isBlank()) {
            throw FormatException("节点路径为空")
        }
        val normalizedRelative = relative.replace('\\', '/')
        if (normalizedRelative.startsWith("/") || normalizedRelative.contains(':')) {
            throw FormatException("节点路径不得为绝对路径或包含盘符：$relative")
        }
        val base = root.toAbsolutePath().normalize()
        val target = base.resolve(normalizedRelative).normalize()
        if (target != base && !target.startsWith(base)) {
            throw FormatException("节点路径越界，拒绝写出：$relative")
        }
        return target
    }
}
