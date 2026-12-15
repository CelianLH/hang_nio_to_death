package com.shuto.happyvalley.niopowerswapassist.core.designsystem

enum class AppDesignStyle(val key: String, val label: String, val description: String) {
    CLASSIC(
        key = "classic",
        label = "经典质感",
        description = "1:1 复刻原作者 iOS 高密度卡片、1dp 极细描边与柔和光影"
    ),
    MATERIAL_YOU(
        key = "material_you",
        label = "Material You",
        description = "Android 12+ 动态壁纸取色、大圆角 tonal 容器与现代大标题排印"
    );

    companion object {
        fun fromKey(key: String?): AppDesignStyle =
            entries.firstOrNull { it.key == key } ?: CLASSIC
    }
}

enum class ThemeMode(val key: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色");

    companion object {
        fun fromKey(key: String?): ThemeMode =
            entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}
