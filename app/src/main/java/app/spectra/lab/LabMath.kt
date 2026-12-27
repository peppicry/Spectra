package app.spectra.lab

val identity = List(9) { if (it % 4 == 0) 1f else 0f }

/** Compose uses RGB in 0..255. Scale around mid-gray, preserving the alpha channel. */
fun transform(contrast: Float, gain: List<Float>, coefficients: List<Float>): FloatArray {
    require(contrast in 0f..2f && gain.size == 3 && gain.all { it in 0f..2f })
    require(coefficients.size == 9 && coefficients.all { it in -2f..2f })
    return FloatArray(20).also { m ->
        for (r in 0..2) {
            for (c in 0..2) m[r*5+c] = coefficients[r*3+c] * gain[r] * contrast
            m[r*5+4] = 127.5f * (1f - contrast)
        }
        m[18] = 1f
    }
}
