package com.shuto.happyvalley.niopowerswapassist.core.domain

enum class RangeDisplayMode(val key: String, val label: String) {
    STANDARD("standard", "标准续航"),
    ESTIMATED("estimated", "预计可行驶");

    companion object {
        fun fromKey(key: String?): RangeDisplayMode =
            entries.firstOrNull { it.key == key } ?: STANDARD
    }
}
