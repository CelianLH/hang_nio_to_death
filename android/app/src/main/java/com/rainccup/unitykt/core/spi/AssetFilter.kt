package com.rainccup.unitykt.core.spi

import com.rainccup.unitykt.core.model.AssetObject

/** 导出过滤。任一 filter 返回 false 即排除该对象。 */
interface AssetFilter {

    val name: String

    fun accept(asset: AssetObject): Boolean
}
