package app.spectra.domain

import app.spectra.lab.identity
import app.spectra.lab.transform
import kotlin.math.*

/** A profile with no tuning leaves the current display transform alone. */
data class Tuning(val levels: List<Int> = List(4) { 100 }, val mix: List<Float> = identity) {
    init {
        require(levels.size == 4 && levels.all { it in 0..200 })
        require(mix.size == 9 && mix.all { it in -2f..2f })
    }
    val neutral get() = levels.all { it == 100 } && mix == identity
    fun lab() = LabSettings(levels, mix != identity, mix.map {
        java.math.BigDecimal(it.toString()).stripTrailingZeros().toPlainString().let { numeric ->
            if (numeric.length <= 6) numeric else numeric.replaceFirst("0.",".")
        }
    })
    fun affine(gain: Float): List<Float> {
        val matrix = transform(levels.first()/100f, levels.drop(1).map { it/100f }, mix)
        return List(16) {
            when {
                it == 15 -> 1f
                it >= 12 -> 0f
                it % 4 == 3 -> gain * matrix[it / 4 * 5 + 4] / 255f
                else -> gain * matrix[it / 4 * 5 + it % 4]
            }
        }
    }

    // Reject transformations that would make the confirmation dialog illegible.
    fun readable(): Boolean {
        val a = affine(1f)
        fun gray(v: Float) = (0..2).sumOf { r ->
            val start = 4*r
            val out = ((a[start]+a[start+1]+a[start+2])*v+a[start+3]).coerceIn(0f,1f)
            out.toDouble() * listOf(.213,.715,.072)[r]
        }
        return abs(gray(1f)-gray(0f)) >= .12
    }
}
fun LabSettings.asTuning() = Tuning(levels, if (matrix) cells.map { requireNotNull(LabSettings.coefficient(it)) } else identity)

data class DisplayBase(val saturation: Int, val dim: Float) {
    init { require(saturation in 0..200 && dim > 0f && dim <= 1f) }
}

/** Only an owned, verified matrix can be interpreted as anything other than pure saturation. */
data class Composition(val base: DisplayBase, val tuning: Tuning = Tuning(), val percent: Int = 100) {
    init { require(percent in 0..100 && (tuning.neutral || percent == 100)) }
    val factor get() = (base.saturation * percent / 100f).roundToInt()
    val modified get() = !tuning.neutral || percent != 100
    fun expected(): List<Float> {
        val p = percent / 100f
        val s = base.saturation / 100f
        val display = tuning.affine(base.dim)
        // The native shell tint and SurfaceFlinger use different red luminance weights.
        val tint = floatArrayOf(.231f,.715f,.072f)
        val weights = floatArrayOf(.213f,.715f,.072f)
        return List(16) { index ->
            val r = index/4
            val c = index%4
            if (r == 3 || c == 3) display[index] else {
                var out = 0f
                for (k in 0..2) {
                    val left = if (percent == 100) display[4*r+k] else
                        base.dim * ((if (r == k) p else 0f) + (1f-p)*tint[k])
                    out += left * ((if (k == c) s else 0f) + (1f-s)*weights[c])
                }
                out
            }
        }
    }
    fun matches(raw: List<Double>?): Boolean {
        if (raw?.size != 16) return false
        val want = expected()
        return want.indices.all { abs(want[it] - raw[it]) <= .00056 }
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

data class TintReport(val active: Boolean?, val strength: Int?, val layers: Map<String,Int>) {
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
            return TintReport(active(global), level, layers)
        }
    }
}

fun dimFactor(strength: Int, coefficients: List<Float>): Float? {
    if (strength !in 0..100 || coefficients.size != 3 || !coefficients.all { it.isFinite() }) return null
    val x = strength / 100f
    return (x*x*coefficients[0]+x*coefficients[1]+coefficients[2]).coerceIn(0f,1f).takeIf { it > 0f }
}
