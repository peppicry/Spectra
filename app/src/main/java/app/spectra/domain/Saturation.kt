package app.spectra.domain

import kotlin.math.*

fun parseFactor(text: String): Int? {
    val normalized = text.trim().replace(',', '.')
    if (!Regex("(?:[0-2](?:\\.\\d{0,2})?|\\.\\d{1,2})").matches(normalized)) return null
    return (normalized.toDouble() * 100).roundToInt().takeIf { it in 0..200 }
}

enum class Problem { NONE, NO_SERVICE, PERMISSION, WRONG_UID, NO_COMPOSITOR, NO_SU, LOST, DENIED, MISMATCH, FILTER, UNREADABLE, EXTERNAL,
    SHELL_RANGE, NEEDS_MATRIX, UNSAFE, REVIEW, SESSION_EXPIRED, SESSION_TIMEOUT }
data class Reading(val value: Int? = null, val problem: Problem = Problem.UNREADABLE)
enum class Write { UNKNOWN, VERIFIED, UNVERIFIED, REFUSED, LOCAL }

object MatrixReader {
    private val pattern = Regex("""colorTransformMatrix\s*=\s*\[\s*((?:\[[^\]]{1,200}]\s*,?\s*){4})]""")
    private val weights = doubleArrayOf(.213, .715, .072)

    fun raw(text: String): List<Double>? {
        val matrices = pattern.findAll(text).take(2).toList()
        if (matrices.size != 1) return null
        return matrices.first().groupValues[1].split('[',']',',',' ','\t','\n')
            .filter { it.isNotBlank() }.map { it.toDoubleOrNull()?.takeIf(Double::isFinite) ?: return null }
            .takeIf { it.size == 16 }
    }

    /** Only a pure saturation matrix, optionally multiplied by a common dimming gain, is identifiable. */
    fun read(text: String): Reading {
        val conflict = Reading(problem = Problem.FILTER)
        val values = raw(text) ?: return if (pattern.containsMatchIn(text)) conflict else Reading()
        val gain = (0..2).sumOf { r -> (0..2).sumOf { c -> values[4*r+c] } } / 3.0
        if (gain !in .15..1.004) return conflict
        val trace = values[0] + values[5] + values[10]
        val saturation = (trace / gain - 1) / 2
        if (saturation !in -.004..2.004) return conflict
        values.forEachIndexed { index, v ->
            val r = index / 4
            val c = index % 4
            val expected = when {
                r == 3 || c == 3 -> if (r == c) 1.0 else 0.0
                else -> gain * (weights[c] * (1-saturation) + if (c == r) saturation else 0.0)
            }
            if (abs(expected - v) > .0035) return conflict
        }
        return Reading((100*saturation).roundToInt().coerceIn(0,200), Problem.NONE)
    }
}

/** Compensate in the photo only. A zero compositor factor cannot be inverted. */
fun previewFactor(selected: Int, global: Int?, before: Boolean): Float {
    if (global == 0) return 1f
    return (if (before) 100 else selected).toFloat() / (global ?: 100)
}
