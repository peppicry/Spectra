package app.spectra.domain

import app.spectra.lab.transform
import kotlin.math.*

enum class Effect { NONE, GRAY, SEPIA, CINEMA, FADE, NEGATIVE }

/** Signed slider positions are relative adjustments, not a calibrated color temperature. */
data class ColorEdits(
    val warmth: Int = 0, val tint: Int = 0, val hue: Int = 0, val blue: Int = 0,
    val brightness: Int = 0, val black: Int = 0, val white: Int = 0, val dim: Int = 0,
    val effect: Effect = Effect.NONE, val amount: Int = 100,
    val shadows: List<Int> = List(3) { 0 }, val highlights: List<Int> = List(3) { 0 }
) : java.io.Serializable {
    init {
        require(listOf(warmth,tint,brightness,black,white).all { it in -100..100 })
        require(hue in -180..180 && blue in 0..100 && dim in 0..80 && amount in 0..100)
        require(effect != Effect.NONE || amount == 100)
        require(shadows.size == 3 && highlights.size == 3 && (shadows + highlights).all { it in -100..100 })
    }
    val blendable get() = effect != Effect.NONE && effect != Effect.NEGATIVE
    val hasColor get() = warmth != 0 || tint != 0 || hue != 0 || blue != 0
    val hasLight get() = brightness != 0 || black != 0 || white != 0 || dim != 0
    val hasEndpoints get() = shadows.any { it != 0 } || highlights.any { it != 0 }
    val neutral get() = !hasColor && !hasLight && !hasEndpoints && effect == Effect.NONE

    /** Same RGB transformation for an Android image and the physical display. */
    fun matrix(levels: List<Int>, mix: List<Float>): FloatArray {
        var result = transform(levels.first()/100f, levels.drop(1).map { it/100f }, mix)
        if (neutral) return result

        // Append an RGB transform. Compose offsets are in 8-bit units. Alpha passes through.
        fun append(rows: FloatArray, amount: Float = 1f) {
            val src = result
            result = src.copyOf()
            for (r in 0..2) for (c in 0..4) {
                var out = if (c == 4) rows[r*4+3]*255f else 0f
                for (k in 0..2) out += rows[4*r+k] * src[5*k+c]
                result[5*r+c] = (1-amount)*src[5*r+c] + amount*out
            }
        }
        fun scale(r: Float,g: Float,b: Float,offset: Float = 0f) {
            append(floatArrayOf(r,0f,0f,offset, 0f,g,0f,offset, 0f,0f,b,offset))
        }
        if (hue != 0) {
            // W3C Filter Effects hueRotate, preserving the neutral gray axis.
            val radians = Math.toRadians(hue.toDouble())
            val c = cos(radians).toFloat()
            val s = sin(radians).toFloat()
            append(floatArrayOf(
                .213f+.787f*c-.213f*s, .715f-.715f*c-.715f*s, .072f-.072f*c+.928f*s, 0f,
                .213f-.213f*c+.143f*s, .715f+.285f*c+.140f*s, .072f-.072f*c-.283f*s, 0f,
                .213f-.213f*c-.787f*s, .715f-.715f*c+.715f*s, .072f+.928f*c+.072f*s, 0f))
        }
        val warm = warmth.coerceAtLeast(0)/100f
        val cool = (-warmth).coerceAtLeast(0)/100f
        val magenta = tint.coerceAtLeast(0)/100f
        val green = (-tint).coerceAtLeast(0)/100f
        scale((1-.24f*cool)*(1-.14f*green),
            (1-.09f*(warm+cool))*(1-.20f*magenta),
            (1-.33f*warm)*(1-.14f*green)*(1-blue/100f))

        val film = when(effect) {
            Effect.NONE -> null
            Effect.GRAY -> floatArrayOf(.213f,.715f,.072f,0f, .213f,.715f,.072f,0f, .213f,.715f,.072f,0f)
            Effect.SEPIA -> floatArrayOf(.393f,.769f,.189f,0f, .349f,.686f,.168f,0f, .272f,.534f,.131f,0f)
            Effect.CINEMA -> floatArrayOf(1.05f,.02f,-.04f,0f, 0f,.94f,.03f,.025f, -.04f,.04f,.88f,.07f)
            Effect.FADE -> floatArrayOf(.9f,.04f,0f,.04f, .03f,.85f,.02f,.06f, 0f,.04f,.77f,.08f)
            Effect.NEGATIVE -> floatArrayOf(-1f,0f,0f,1f, 0f,-1f,0f,1f, 0f,0f,-1f,1f)
        }
        if (film != null) append(film,amount/100f)

        // Change code values at the two endpoints without writing the hardware brightness setting.
        val attenuate = 1f-dim/100f
        val endpoints = FloatArray(12)
        for (c in 0..2) {
            val floor = (black + shadows[c])/500f
            val ceiling = 1f + (white + highlights[c])/500f
            endpoints[c*4+c] = (ceiling-floor)*attenuate
            endpoints[c*4+3] = (floor+brightness/500f)*attenuate
        }
        append(endpoints)
        return result
    }
}
