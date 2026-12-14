package space.nbtca.app.core.config

import android.content.Context
import android.content.SharedPreferences

enum class ThemeMode(val key: String, val label: String) {
    System("system", "跟随系统"),
    Light("light", "浅色"),
    Dark("dark", "深色")
}

enum class ThemePalette(val key: String, val label: String) {
    NbtcaBlue("nbtca_blue", "协会蓝"),
    Forest("forest", "青松绿"),
    Lilac("lilac", "暮藤紫"),
    Amber("amber", "琥珀橙"),
    Rose("rose", "山茶红"),
    Graphite("graphite", "石墨灰"),
    Frog("frog", "奶蛙色")
}

enum class AppFontSize(val key: String, val label: String, val multiplier: Float) {
    ExtraSmall("extra_small", "特小", 0.85f),
    Small("small", "小", 0.90f),
    Standard("standard", "标准", 1f),
    Large("large", "大", 1.10f),
    ExtraLarge("extra_large", "特大", 1.20f)
}

data class AppearanceSettings(
    val mode: ThemeMode = ThemeMode.System,
    val palette: ThemePalette = ThemePalette.NbtcaBlue,
    val dynamicColor: Boolean = false,
    val fontSize: AppFontSize = AppFontSize.Standard,
    val wrapBlogCode: Boolean = false
)

class AppSettings private constructor(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    internal var frogIconUnlocked: Boolean
        get() = prefs.getBoolean(KEY_FROG_ICON_UNLOCKED, false)
        set(value) = prefs.edit().putBoolean(KEY_FROG_ICON_UNLOCKED, value).apply()

    internal var widgetGuideShown: Boolean
        get() = prefs.getBoolean(KEY_WIDGET_GUIDE_SHOWN, false)
        set(value) = prefs.edit().putBoolean(KEY_WIDGET_GUIDE_SHOWN, value).apply()

    var appearance: AppearanceSettings
        get() {
            val mode = prefs.getString(KEY_THEME_MODE, null)
            val palette = prefs.getString(KEY_PALETTE, null)
            val fontSize = prefs.getString(KEY_FONT_SIZE, null)
            return AppearanceSettings(
                mode = ThemeMode.entries.firstOrNull { it.key == mode } ?: ThemeMode.System,
                palette = ThemePalette.entries.firstOrNull { it.key == palette } ?: ThemePalette.NbtcaBlue,
                dynamicColor = prefs.getBoolean(KEY_DYNAMIC_COLOR, false),
                fontSize = AppFontSize.entries.firstOrNull { it.key == fontSize } ?: AppFontSize.Standard,
                wrapBlogCode = prefs.getBoolean(KEY_WRAP_BLOG_CODE, false)
            )
        }
        set(value) {
            prefs.edit()
                .putString(KEY_THEME_MODE, value.mode.key)
                .putString(KEY_PALETTE, value.palette.key)
                .putBoolean(KEY_DYNAMIC_COLOR, value.dynamicColor)
                .putString(KEY_FONT_SIZE, value.fontSize.key)
                .putBoolean(KEY_WRAP_BLOG_CODE, value.wrapBlogCode)
                .apply()
        }

    companion object {
        private const val KEY_THEME_MODE = "settings.theme_mode"
        private const val KEY_PALETTE = "settings.theme_palette"
        private const val KEY_DYNAMIC_COLOR = "settings.dynamic_color"
        private const val KEY_FONT_SIZE = "settings.font_size"
        private const val KEY_WRAP_BLOG_CODE = "settings.wrap_blog_code"
        private const val KEY_FROG_ICON_UNLOCKED = "settings.frog_icon_unlocked"
        private const val KEY_WIDGET_GUIDE_SHOWN = "settings.academic_widget_guide_shown"

        @Volatile
        private var instance: AppSettings? = null

        fun getInstance(context: Context): AppSettings =
            instance ?: synchronized(this) {
                instance ?: AppSettings(context.applicationContext).also { instance = it }
            }
    }
}
