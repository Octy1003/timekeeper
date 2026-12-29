package io.github.octy1003.timekeeper

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import kotlin.math.max
import kotlin.math.min

enum class ThemeMode { BlackAndWhite, MaterialYou, Custom }

/** Dark, light, or whatever the phone is set to. */
enum class Brightness { System, Light, Dark }

/** A named pair of custom colors the user saved. */
data class SavedPalette(val name: String, val primary: Color, val secondary: Color)

val MintColor = Color(0xFFBFF5C5)

/** True when the phone can offer wallpaper-based colors (Android 12+). */
val MaterialYouAvailable: Boolean get() = Build.VERSION.SDK_INT >= 31

/**
 * The user's look choices. Compose state, so the whole app recolors the moment something changes.
 *
 * primary   = fills: the UTC card, lit pills, the selected nav pill
 * secondary = text and icons drawn on the background
 */
object ThemeSettings {
    private val defaultMode = ThemeMode.BlackAndWhite

    var mode by mutableStateOf(defaultMode)
        private set
    var brightness by mutableStateOf(Brightness.System)
        private set
    val palettes = mutableStateListOf<SavedPalette>()
    var primary by mutableStateOf(MintColor)
        private set
    var secondary by mutableStateOf(MintColor)
        private set
    var pureBlack by mutableStateOf(true)
        private set

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("timekeeper", Context.MODE_PRIVATE)
        prefs = p
        mode = runCatching { ThemeMode.valueOf(p.getString("themeMode", null) ?: defaultMode.name) }
            .getOrDefault(defaultMode)
        brightness = runCatching { Brightness.valueOf(p.getString("themeBrightness", null) ?: "System") }
            .getOrDefault(Brightness.System)
        palettes.clear()
        (p.getString("palettes", "") ?: "").split('\n').forEach { line ->
            val parts = line.split('\t')
            if (parts.size == 3) {
                runCatching { SavedPalette(parts[0], Color(parts[1].toInt()), Color(parts[2].toInt())) }
                    .getOrNull()?.let { palettes.add(it) }
            }
        }
        primary = Color(p.getInt("themePrimary", MintColor.toArgb()))
        secondary = Color(p.getInt("themeSecondary", MintColor.toArgb()))
        pureBlack = p.getBoolean("themePureBlack", true)
        // whoever had picked mint keeps it, now as custom colors
        if (p.getString("themeMode", null) == "Mint") {
            selectMode(ThemeMode.Custom)
            selectPrimary(MintColor)
            selectSecondary(MintColor)
        }
    }

    fun selectMode(value: ThemeMode) {
        mode = value
        prefs?.edit()?.putString("themeMode", value.name)?.apply()
    }

    fun selectBrightness(value: Brightness) {
        brightness = value
        prefs?.edit()?.putString("themeBrightness", value.name)?.apply()
    }

    /** Saves the current custom colors under [name] (an existing palette with that name is replaced). */
    fun savePalette(name: String) {
        val clean = name.trim().replace(Regex("[\\t\\n]"), " ").take(24).ifEmpty { "My palette" }
        palettes.removeAll { it.name == clean }
        palettes.add(SavedPalette(clean, primary, secondary))
        writePalettes()
    }

    fun applyPalette(palette: SavedPalette) {
        selectPrimary(palette.primary)
        selectSecondary(palette.secondary)
    }

    fun deletePalette(palette: SavedPalette) {
        palettes.remove(palette)
        writePalettes()
    }

    private fun writePalettes() {
        val text = palettes.joinToString("\n") { "${it.name}\t${it.primary.toArgb()}\t${it.secondary.toArgb()}" }
        prefs?.edit()?.putString("palettes", text)?.apply()
    }

    fun selectPrimary(color: Color) {
        primary = color
        prefs?.edit()?.putInt("themePrimary", color.toArgb())?.apply()
    }

    fun selectSecondary(color: Color) {
        secondary = color
        prefs?.edit()?.putInt("themeSecondary", color.toArgb())?.apply()
    }

    fun selectPureBlack(value: Boolean) {
        pureBlack = value
        prefs?.edit()?.putBoolean("themePureBlack", value)?.apply()
    }
}

/** WCAG contrast ratio between two colors: 1 (identical) to 21 (black on white). */
fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
}

/** Black or white, whichever is easier to read on [color]. */
fun readableOn(color: Color): Color =
    if (contrastRatio(color, Color.Black) >= contrastRatio(color, Color.White)) Color.Black else Color.White

/** Moves [color] toward [toward] until it reaches [ratio] contrast against [bg]. */
private fun ensureContrast(color: Color, bg: Color, ratio: Float, toward: Color): Color {
    var t = 0f
    var c = color
    while (contrastRatio(c, bg) < ratio && t < 1f) {
        t += 0.05f
        c = lerp(color, toward, t)
    }
    return c
}

// Everything in the UI reads color ROLES (primary, onPrimary, onSurface...), never raw hex,
// so one scheme builder is all it takes to recolor the app.
private fun clockScheme(primary0: Color, text0: Color, pure: Boolean, light: Boolean): ColorScheme {
    // "pure" = true black / true white; otherwise a soft gray (dark: #171717, light: #F1F1F1)
    val bg = when {
        light -> if (pure) Color.White else Color(0xFFF1F1F1)
        else -> if (pure) Color.Black else Color(0xFF171717)
    }
    // the colors are moved just enough (darker on light, lighter on dark) to stay readable on the background
    val toward = if (light) Color.Black else Color.White
    val primary = ensureContrast(primary0, bg, 3f, toward)
    val text = ensureContrast(text0, bg, 4.5f, toward)
    val onPrimary = readableOn(primary)
    val container = lerp(bg, primary, 0.12f)
    val muted = lerp(bg, text, 0.75f)
    val border = lerp(bg, text, 0.5f)
    return if (light) {
        lightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            secondary = text,
            onSecondary = readableOn(text),
            secondaryContainer = primary,
            onSecondaryContainer = onPrimary,
            background = bg,
            onBackground = text,
            surface = bg,
            onSurface = text,
            surfaceContainer = bg,
            surfaceContainerHigh = container,
            onSurfaceVariant = muted,
            outline = border,
        )
    } else {
        darkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            secondary = text,
            onSecondary = readableOn(text),
            secondaryContainer = primary,                    // selected nav pill
            onSecondaryContainer = onPrimary,
            background = bg,
            onBackground = text,
            surface = bg,
            onSurface = text,
            surfaceContainer = bg,                           // nav bar background
            surfaceContainerHigh = container,                // edit button, dialogs
            onSurfaceVariant = muted,                        // muted: unselected nav items, secondary text
            outline = border,                                // borders
        )
    }
}

@Composable
fun ClockTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val mode = ThemeSettings.mode
    val pure = ThemeSettings.pureBlack
    val dark = when (ThemeSettings.brightness) {
        Brightness.System -> isSystemInDarkTheme()
        Brightness.Light -> false
        Brightness.Dark -> true
    }
    val scheme = when {
        mode == ThemeMode.MaterialYou && Build.VERSION.SDK_INT >= 31 -> {
            // wallpaper colors: one accent for fills and text, like the mint look
            val dynamic = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            clockScheme(dynamic.primary, dynamic.primary, pure, !dark)
        }
        mode == ThemeMode.Custom -> clockScheme(ThemeSettings.primary, ThemeSettings.secondary, pure, !dark)
        else -> {
            val ink = if (dark) Color.White else Color.Black
            clockScheme(ink, ink, pure, !dark)
        }
    }

    // status bar and navigation bar icons must follow the app's brightness, not the phone's
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            var ctx = view.context
            while (ctx is ContextWrapper && ctx !is Activity) ctx = ctx.baseContext
            (ctx as? Activity)?.window?.let { window ->
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
