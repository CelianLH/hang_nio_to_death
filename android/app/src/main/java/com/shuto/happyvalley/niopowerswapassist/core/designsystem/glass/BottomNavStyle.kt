package com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass

/** Visual treatment for the floating bottom navigation bar only. */
enum class BottomNavStyle(
    val key: String,
    val title: String
) {
    LIQUID_GLASS("liquid_glass", "液态玻璃"),
    BACKGROUND_BLUR("background_blur", "背景模糊"),
    TRANSLUCENT("translucent", "半透明");

    companion object {
        fun fromKey(key: String?): BottomNavStyle =
            entries.firstOrNull { it.key == key } ?: LIQUID_GLASS
    }
}
