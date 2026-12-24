package org.dzrate.app.ui

import android.graphics.Color
import org.dzrate.app.core.Json
import java.io.File

/** Design tokens: warm paper + deep pine green + gold, light and dark. */
object Theme {
    val LIGHT = linkedMapOf(
        "bg" to "#F5F3EE", "surface" to "#FFFFFF", "surface_alt" to "#FAF8F3",
        "surface_high" to "#FFFFFF", "sunken" to "#ECE9E1", "border" to "#E4DFD5",
        "border_strong" to "#D3CDC1", "skeleton" to "#E9E4DA",
        "text" to "#15211D", "text2" to "#4C5B55", "text3" to "#65716B",
        "on_primary" to "#FFFFFF", "primary" to "#0E5B46", "primary_pressed" to "#0A4938",
        "primary_soft" to "#D9EFE6", "on_primary_soft" to "#0A3D2F",
        "gold" to "#B07C20", "gold_text" to "#825812", "gold_soft" to "#F8ECD4",
        "on_gold_soft" to "#5B4110", "up" to "#B93A2F", "up_soft" to "#FBE6E2",
        "down" to "#177350", "down_soft" to "#DCF2E9", "flat" to "#6A7671",
        "flat_soft" to "#ECE9E1", "official" to "#386596", "official_soft" to "#E7EFF8",
        "warning" to "#A66B12", "warning_text" to "#6F4708", "warning_soft" to "#FCEED7",
        "error" to "#B53A30", "error_text" to "#8B241B", "error_soft" to "#FBE5E1",
        "scrim" to "#000000", "ripple" to "#15211D", "on_accent" to "#FFFFFF",
        "chart_grid" to "#EAE5DB", "chart_primary" to "#0E5B46",
        "chart_official" to "#386596", "chart_gold" to "#B07C20",
        "chart_tooltip_bg" to "#15211D", "chart_tooltip_fg" to "#FFFFFF",
        "status_bar" to "#F5F3EE", "nav_bar" to "#FFFFFF", "nav_inactive" to "#65716B"
    )

    val DARK = linkedMapOf(
        "bg" to "#0C1210", "surface" to "#141C19", "surface_alt" to "#18221F",
        "surface_high" to "#1D2925", "sunken" to "#080D0B", "border" to "#273430",
        "border_strong" to "#374741", "skeleton" to "#1E2A26",
        "text" to "#EEF3F0", "text2" to "#AFBDB6", "text3" to "#7E8D87",
        "on_primary" to "#04281D", "primary" to "#70D6AE", "primary_pressed" to "#58BC95",
        "primary_soft" to "#123E31", "on_primary_soft" to "#B9EDD9",
        "gold" to "#E0B45A", "gold_text" to "#F0CC84", "gold_soft" to "#332A16",
        "on_gold_soft" to "#F3D9A3", "up" to "#F09286", "up_soft" to "#42201C",
        "down" to "#63D3A3", "down_soft" to "#113A2B", "flat" to "#94A39C",
        "flat_soft" to "#1E2A26", "official" to "#8DB9F0", "official_soft" to "#1B3148",
        "warning" to "#E0AD55", "warning_text" to "#F2D193", "warning_soft" to "#332713",
        "error" to "#F09286", "error_text" to "#FFC4BD", "error_soft" to "#42201C",
        "scrim" to "#000000", "ripple" to "#EEF3F0", "on_accent" to "#04281D",
        "chart_grid" to "#22302B", "chart_primary" to "#70D6AE",
        "chart_official" to "#8DB9F0", "chart_gold" to "#E0B45A",
        "chart_tooltip_bg" to "#EEF3F0", "chart_tooltip_fg" to "#0C1210",
        "status_bar" to "#0C1210", "nav_bar" to "#141C19", "nav_inactive" to "#7E8D87"
    )

    const val MODE_SYSTEM = "system"
    const val MODE_LIGHT = "light"
    const val MODE_DARK = "dark"

    fun normalizeMode(mode: String?): String =
        if (mode in listOf(MODE_SYSTEM, MODE_LIGHT, MODE_DARK)) mode!! else MODE_SYSTEM

    fun resolveTheme(mode: String?, systemDark: Boolean): String {
        return when (normalizeMode(mode)) {
            MODE_DARK -> "dark"
            MODE_LIGHT -> "light"
            else -> if (systemDark) "dark" else "light"
        }
    }

    fun tokens(dark: Boolean): Map<String, String> = if (dark) DARK else LIGHT

    fun parseHex(hex: String): Int = Color.parseColor(hex)

    fun color(tokens: Map<String, String>, key: String): Int =
        parseHex(tokens[key] ?: "#FF00FF")

    fun withAlpha(hex: String, alpha: Float): Int {
        val c = parseHex(hex)
        return Color.argb((alpha.coerceIn(0f, 1f) * 255f).toInt(), Color.red(c), Color.green(c), Color.blue(c))
    }

    fun blend(a: Int, b: Int, t: Float): Int {
        val u = t.coerceIn(0f, 1f)
        fun mix(x: Int, y: Int) = (x + (y - x) * u).toInt().coerceIn(0, 255)
        return Color.rgb(
            mix(Color.red(a), Color.red(b)),
            mix(Color.green(a), Color.green(b)),
            mix(Color.blue(a), Color.blue(b))
        )
    }

    @Suppress("unused")
    fun themeJson(dark: Boolean): String = Json.stringify(tokens(dark))

    @Synchronized
    fun saveSettings(path: String, settings: Map<String, Any?>) {
        try {
            File(path).parentFile?.mkdirs()
            val tmp = File("$path.tmp")
            tmp.writeText(Json.stringify(settings, pretty = true), Charsets.UTF_8)
            if (!tmp.renameTo(File(path))) {
                tmp.copyTo(File(path), overwrite = true)
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }

    fun loadSettings(path: String): MutableMap<String, Any?> {
        return try {
            val file = File(path)
            if (!file.exists()) linkedMapOf()
            else (Json.parse(file.readText(Charsets.UTF_8)).let { it as? Map<*, *> })
                ?.entries?.associateTo(linkedMapOf()) { it.key.toString() to it.value } ?: linkedMapOf()
        } catch (_: Exception) {
            linkedMapOf()
        }
    }
}
