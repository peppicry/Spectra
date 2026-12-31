package app.spectra.domain

import app.spectra.lab.identity
import kotlin.math.*

/** A profile with no tuning leaves the current display transform alone. */
data class Tuning(val levels: List<Int> = List(4) { 100 }, val mix: List<Float> = identity,
                  val edits: ColorEdits = ColorEdits()) {
    init {
        require(levels.size == 4 && levels.all { it in 0..200 })
        require(mix.size == 9 && mix.all { it in -2f..2f })
    }
    val neutral get() = levels.all { it == 100 } && mix == identity && edits.neutral
    // Keep the selected filter in the editor. Its zero-strength display transform is neutral.
    fun effective(): Tuning = if (edits.amount == 0) copy(edits=edits.copy(effect=Effect.NONE,amount=100)) else this
    fun withContrast(value: Int) = copy(levels = listOf(value) + levels.drop(1))
    fun lab() = LabSettings(levels, mix != identity, mix.map {
        java.math.BigDecimal(it.toString()).stripTrailingZeros().toPlainString().let { numeric ->
            if (numeric.length <= 6) numeric else numeric.replaceFirst("0.",".")
        }
    },edits=edits)
    fun affine(gain: Float): List<Float> {
        val matrix = edits.matrix(levels,mix)
        return List(16) {
            when {
                it == 15 -> 1f
                it >= 12 -> 0f
                it % 4 == 3 -> gain * matrix[it / 4 * 5 + 4] / 255f
                else -> gain * matrix[it / 4 * 5 + it % 4]
            }
        }
    }

    fun readable(base: DisplayBase = DisplayBase(100,1f)) = neutral || Composition(base,this).readable()
}
fun LabSettings.asTuning() = Tuning(levels, if (matrix) cells.map { requireNotNull(LabSettings.coefficient(it)) } else identity, edits)

data class DisplayBase(val saturation: Int, val dim: Float) {
    init { require(saturation in 0..200 && dim > 0f && dim <= 1f) }
}

/** Only an owned, verified matrix can be interpreted as anything other than pure saturation. */
data class Composition(val base: DisplayBase, val tuning: Tuning = Tuning(), val percent: Int = 100,
                       val androidInversion: Boolean = false) {
    init { require(percent in 0..100 && (tuning.neutral || (percent == 100 && !androidInversion))) }
    val factor get() = (base.saturation * percent / 100f).roundToInt()
    val modified get() = !tuning.neutral || percent != 100
    // Sample clipped output, including native dimming and both saturation stages.
    // This estimates tonal separation, not the physical luminance of the panel.
    fun readable(): Boolean {
        if (tuning.affine(base.dim).any { !it.isFinite() || it !in -8f..8f }) return false
        val m = expected()
        fun gray(v: Float): Float {
            fun channel(i: Int) = ((m[i]+m[i+1]+m[i+2])*v+m[i+3]).coerceIn(0f,1f)
            return .213f*channel(0)+.715f*channel(4)+.072f*channel(8)
        }
        val range = gray(1f)-gray(0f)
        if (abs(range) < .12f || (gray(.9f)-gray(.1f))*sign(range) < .08f) return false
        // Strong clipping can reverse the order of grays between two readable endpoints.
        var previous = gray(0f)
        for (i in 1..16) {
            val next = gray(i/16f)
            if ((next-previous)*sign(range) < -.01f) return false
            previous = next
        }
        return true
    }
    fun expected(): List<Float> {
        val p = percent / 100f
        val s = base.saturation / 100f
        // Android inverts luminance and keeps chroma. The Negative preset inverts RGB.
        val display = if (androidInversion) listOf(.402f,-1.174f,-.228f,1f,
            -.598f,-.174f,-.228f,1f, -.599f,-1.175f,.772f,1f, 0f,0f,0f,1f)
            .mapIndexed { i,v -> if (i<12) v*base.dim else v } else tuning.affine(base.dim)
        // The native shell tint and SurfaceFlinger use different red luminance weights.
        val tint = floatArrayOf(.231f,.715f,.072f)
        val weights = floatArrayOf(.213f,.715f,.072f)
        val combined = List(16) { index ->
            val r = index/4
            val c = index%4
            if (r == 3 || c == 3) display[index] else {
                var out = 0f
                for (k in 0..2) {
                    out += display[4*r+k] * ((if (k == c) s else 0f) + (1f-s)*weights[c])
                }
                out
            }
        }
        if (percent == 100) return combined
        return List(16) { i ->
            if (i >= 12) combined[i] else {
                val col = i%4
                val y = tint[0]*combined[col]+tint[1]*combined[4+col]+tint[2]*combined[8+col]
                p*combined[i]+(1f-p)*y
            }
        }
    }
    fun matches(raw: List<Double>?): Boolean {
        if (raw?.size != 16) return false
        val want = expected()
        // Android's native saturation filter can emit a zero bottom row. Only a
        // known reduction can match that form. Keep every RGB and offset check.
        return want.indices.all {
            (it == 15 && percent < 100 && raw[it] == 0.0) || abs(want[it] - raw[it]) <= .00056
        }
    }
}

object RelativeSaturation {
    fun percent(value: Int, base: Int) = if (base <= 0) 100 else
        (value * 100f/base).roundToInt().coerceIn(0,100)
    fun snap(value: Int, base: Int) = (percent(value,base) * base/100f).roundToInt()
    fun step(value: Int, base: Int, direction: Int): Int {
        require(direction == -1 || direction == 1)
        var v = value
        while (v+direction in 0..base) {
            v += direction
            val next = snap(v,base)
            if (next != value) return next
        }
        return value
    }
}

data class TintReport(val active: Boolean?, val strength: Int?, val layers: Map<String,Int>,
                      val globalUnavailable: Boolean = false) {
    /** An unavailable status contributes no evidence. An explicit contradiction still vetoes a match. */
    fun confirms(expected: Composition, raw: List<Double>?) =
        (globalUnavailable || active == (expected.percent < 100)) && expected.matches(raw)

    companion object {
        const val OWNER = "app.spectra"
        val packageName = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)*")
        private fun ownedLevel(row: String): Int? {
            val entries = row.substringAfter('{',"").substringBefore('}',"")
            return entries.splitToSequence(',').map(String::trim)
                .firstOrNull { it.substringBefore('=') == OWNER }
                ?.substringAfter('=')?.toIntOrNull()
        }
        fun parse(source: String, user: Int): TintReport {
            fun section(title: String) = source.lineSequence().dropWhile { it.trim() != title }
                .drop(1).takeWhile { it.startsWith(" ") || it.startsWith("\t") }.map { it.trim() }.toList()
            val global = section("Global saturation:")
            val dim = section("Reduce bright colors:")
            fun active(rows: List<String>): Boolean? = when {
                "Activated: true" in rows -> true
                "Activated: false" in rows || "Not available" in rows -> false
                else -> null
            }
            val level = when(active(dim)) {
                true -> dim.firstOrNull { it.startsWith("mStrength =") }?.substringAfter("=")?.trim()
                    ?.toIntOrNull()?.takeIf { it in 0..100 }
                false -> -1
                null -> null
            }
            val layers = mutableMapOf<String,Int>()
            var pkg: String? = null
            var mine = false
            for (row in section("App Saturation:")) {
                when {
                    row.endsWith(":") && row.dropLast(1).toIntOrNull() != null -> mine = row == "$user:"
                    row.endsWith(":") -> {
                        pkg = row.dropLast(1).takeIf { packageName.matches(it) }
                        mine = false
                    }
                    mine && row.startsWith("mSaturationLevels:") -> {
                        val value = ownedLevel(row)
                        if (pkg != null && value != null && value in 0..99) layers[pkg] = value
                    }
                }
            }
            return TintReport(active(global),level,layers,global.singleOrNull() == "Not available")
        }
    }
}

fun dimFactor(strength: Int, coefficients: List<Float>): Float? {
    if (strength !in 0..100 || coefficients.size != 3 || !coefficients.all { it.isFinite() }) return null
    val x = strength / 100f
    return (x*x*coefficients[0]+x*coefficients[1]+coefficients[2]).coerceIn(0f,1f).takeIf { it > 0f }
}
