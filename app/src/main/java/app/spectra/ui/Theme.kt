@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package app.spectra.ui

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.animation.core.snap
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import app.spectra.domain.*

fun rgb(hex: Int) = Color(hex or 0xff000000.toInt())
fun ink(bg: Color) = if (bg.luminance() > .179f) Color.Black else Color.White
fun legible(color: Color, surface: Color, target: Float = 4.6f): Color {
    var c = color
    val y = surface.luminance()
    val foreground = if (y > .179f) Color.Black else Color.White
    repeat(24) {
        val x = c.luminance()
        if ((maxOf(x, y) + .05f) / (minOf(x, y) + .05f) >= target) return c
        c = lerp(c, foreground, .1f)
    }
    return foreground
}

data class UiOptions(val motion: Boolean = true, val haptics: Boolean = true,
                     val colors: List<Int> = emptyList(), val expressiveDesign: Boolean = false)
val LocalOptions = compositionLocalOf { UiOptions() }
private val baseDark by lazy { darkColorScheme() }
private val baseLight by lazy { lightColorScheme() }
private object Instant : MotionScheme {
    override fun <T> defaultSpatialSpec() = snap<T>()
    override fun <T> fastSpatialSpec() = snap<T>()
    override fun <T> slowSpatialSpec() = snap<T>()
    override fun <T> defaultEffectsSpec() = snap<T>()
    override fun <T> fastEffectsSpec() = snap<T>()
    override fun <T> slowEffectsSpec() = snap<T>()
}

@SuppressLint("NewApi", "DiscouragedApi")
fun supportsDynamic(context: Context) =
    context.resources.getIdentifier("system_accent1_500", "color", "android") != 0

@SuppressLint("NewApi")
fun scheme(context: Context, p: Preferences, dark: Boolean): ColorScheme {
    val amoled = p.theme == Theme.AMOLED
    val dynamic = if (p.dynamic && supportsDynamic(context)) runCatching {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }.getOrNull() else null
    if (dynamic != null && !amoled) return dynamic
    val base = if (dark) baseDark else baseLight
    val bg = if (amoled) Color.Black else if (dark) rgb(0x101112) else rgb(0xFAFAF9)
    val fg = ink(bg)
    val surface = if (amoled) rgb(0x101010) else lerp(bg, fg, .025f)
    val high = if (amoled) rgb(0x242424) else lerp(bg, fg, .105f)
    val primary = legible(dynamic?.primary ?: rgb(p.accent), high)
    val secondary = legible(dynamic?.secondary ?: if (p.accent == ACID) rgb(0x00FF94)
        else lerp(primary, fg, .32f), high)
    val pc = lerp(bg, primary, if (dark) .22f else .15f)
    val sc = lerp(high, primary, if (dark) .18f else .12f)
    val secondaryText = if (amoled) rgb(0xA1A1AA) else lerp(fg, bg, .31f)
    return base.copy(primary = primary, onPrimary = ink(primary), primaryContainer = pc,
        onPrimaryContainer = legible(primary, pc), secondary = secondary, onSecondary = ink(secondary),
        secondaryContainer = sc, onSecondaryContainer = legible(primary, sc),
        tertiary = secondary, onTertiary = ink(secondary), tertiaryContainer = pc, onTertiaryContainer = ink(pc),
        background = bg, onBackground = fg, surface = surface, onSurface = fg, surfaceTint = primary,
        surfaceVariant = high, onSurfaceVariant = secondaryText, surfaceDim = bg, surfaceBright = high,
        surfaceContainerLowest = bg, surfaceContainerLow = surface,
        surfaceContainer = if (amoled) rgb(0x141414) else lerp(bg, fg, .047f),
        surfaceContainerHigh = if (amoled) rgb(0x1C1C1C) else lerp(bg, fg, .073f),
        surfaceContainerHighest = high, outline = lerp(bg, fg, .49f), outlineVariant = lerp(bg, fg, .24f),
        inverseSurface = fg, inverseOnSurface = bg, inversePrimary = legible(primary, fg))
}

@Composable
fun SpectraTheme(p: Preferences, content: @Composable () -> Unit) {
    val dark = when (p.theme) {
        Theme.SYSTEM -> isSystemInDarkTheme()
        Theme.LIGHT -> false
        else -> true
    }
    val ctx = LocalContext.current
    val colors = remember(ctx, p.theme, p.accent, p.dynamic, dark) { scheme(ctx, p, dark) }
    val motion = remember(p.motion) { if (p.motion) MotionScheme.expressive() else Instant }
    val options = remember(p.motion,p.haptics,p.colors,p.expressiveDesign) {
        UiOptions(p.motion,p.haptics,p.colors,p.expressiveDesign)
    }
    CompositionLocalProvider(LocalOptions provides options) {
        MaterialExpressiveTheme(colorScheme = colors, motionScheme = motion) {
            SpectraStyle(p.expressiveDesign, content)
        }
    }
}
