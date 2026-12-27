package app.spectra.domain

import kotlin.math.*
import java.util.Locale

/** HSL stays in floating point until a pixel or a HEX value is needed. */
data class Hsl(val hue: Float, val saturation: Float, val lightness: Float) {
    init { require(hue in 0f..360f && saturation in 0f..1f && lightness in 0f..1f) }

    fun toRgb(): Int {
        val chroma = (1f - abs(2f * lightness - 1f)) * saturation
        val h = hue / 60f
        val x = chroma * (1f - abs(h % 2f - 1f))
        val m = lightness - chroma / 2f
        fun byte(channel: Float) = ((channel + m) * 255f).roundToInt().coerceIn(0,255)
        fun rgb(r: Float,g: Float,b: Float) = (byte(r) shl 16) or (byte(g) shl 8) or byte(b)
        return when (h.toInt() % 6) {
            0 -> rgb(chroma,x,0f)
            1 -> rgb(x,chroma,0f)
            2 -> rgb(0f,chroma,x)
            3 -> rgb(0f,x,chroma)
            4 -> rgb(x,0f,chroma)
            else -> rgb(chroma,0f,x)
        }
    }

    companion object {
        val spectrum = (0..6).map { Hsl(it * 60f,1f,.5f).toRgb() }

        fun fromRgb(value: Int, previous: Hsl? = null): Hsl {
            require(value in 0..0xFFFFFF)
            if (previous != null && previous.toRgb() == value) return previous
            val r = (value shr 16) / 255f
            val g = ((value shr 8) and 255) / 255f
            val b = (value and 255) / 255f
            val high = maxOf(r,g,b)
            val low = minOf(r,g,b)
            val delta = high - low
            val l = (high + low) / 2f
            if (delta == 0f) {
                val s = if (l == 0f || l == 1f) previous?.saturation ?: 0f else 0f
                return Hsl(previous?.hue ?: 0f,s,l)
            }
            val h = when (high) {
                r -> (g-b)/delta
                g -> (b-r)/delta + 2f
                else -> (r-g)/delta + 4f
            }
            val s = delta / (1f - abs(2f * l - 1f))
            return Hsl((h * 60f + 360f) % 360f,s.coerceIn(0f,1f),l)
        }
    }
}

private val hexCode = Regex("#?[0-9a-fA-F]{6}")
fun parseHex(value: String): Int? = value.trim().takeIf { hexCode.matches(it) }?.removePrefix("#")?.toInt(16)
fun hex(value: Int): String = "#" + value.toString(16).padStart(6,'0').uppercase(Locale.ROOT)

fun rememberColor(history: List<Int>, chosen: Int): List<Int> =
    if (chosen in swatches) history else (listOf(chosen) + history).distinct().take(8)

fun Hsl.saturationStops() = listOf(copy(saturation = 0f).toRgb(),copy(saturation = 1f).toRgb())
fun Hsl.lightnessStops() = listOf(0,copy(lightness = .5f).toRgb(),0xFFFFFF)
