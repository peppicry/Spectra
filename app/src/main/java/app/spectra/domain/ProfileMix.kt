package app.spectra.domain

import kotlin.math.roundToInt

/** The starting point is immutable for the lifetime of a comparison. */
data class Reference(val value: Int, val tuning: Tuning) {
    init { require(value in 0..200) }
    fun mix(target: Profile, intensity: Int): Profile {
        require(intensity in 0..100)
        if (intensity == 100) return target
        val t = intensity / 100.0
        fun step(a: Int,b: Int) = (a+(b-a)*t).roundToInt()
        fun steps(a: List<Int>, b: List<Int>) = a.indices.map { step(a[it],b[it]) }
        val value = step(value,target.value)
        val end = target.tuning ?: return target.copy(value=value)
        if (intensity == 0 || tuning == end) return target.copy(value=value,tuning=tuning)
        val a = tuning.edits
        val b = end.edits
        // Different film presets fade through the unfiltered image.
        val (film,strength) = when {
            a.effect == b.effect -> a.effect to step(a.amount,b.amount)
            a.effect == Effect.NONE -> b.effect to step(0,b.amount)
            b.effect == Effect.NONE -> a.effect to step(a.amount,0)
            intensity < 50 -> a.effect to (a.amount*(1-2*t)).roundToInt()
            else -> b.effect to (b.amount*(2*t-1)).roundToInt()
        }
        val angle = interpolateHue(a.hue,b.hue,t)
        val edits = ColorEdits(step(a.warmth,b.warmth),step(a.tint,b.tint),
            angle,step(a.blue,b.blue),step(a.brightness,b.brightness),
            step(a.black,b.black),step(a.white,b.white),step(a.dim,b.dim),
            if (strength == 0) Effect.NONE else film, if (strength == 0) 100 else strength,
            steps(a.shadows,b.shadows),steps(a.highlights,b.highlights))
        val mix = tuning.mix.mapIndexed { i, old ->
            editableCoefficient(old+(end.mix[i]-old)*t)
        }
        return target.copy(value=value,tuning=Tuning(steps(tuning.levels,end.levels),mix,edits))
    }
}

internal fun interpolateHue(start: Int, end: Int, fraction: Double): Int {
    val delta = (end - start + 540) % 360 - 180
    return (start + (delta * fraction).roundToInt() + 540) % 360 - 180
}

/** Precision supported by the six-character matrix fields, including the sign. */
internal fun editableCoefficient(value: Double): Float {
    val precision = if (value <= -.99995) 1000 else 10000
    return (value*precision).roundToInt().toFloat()/precision
}
