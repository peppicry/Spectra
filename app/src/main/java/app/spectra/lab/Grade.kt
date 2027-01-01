package app.spectra.lab

import app.spectra.domain.*
import kotlin.math.*
import kotlinx.coroutines.*

data class Grade(val gamma: Int = 100,val vibrance: Int = 0,
                 val low: Int = 0,val middle: Int = 0,val high: Int = 0,val cube: Cube? = null,
                 val bands: List<HueEdit> = plainBands) {
    init { require(gamma in 50..200 && listOf(vibrance,low,middle,high).all { it in -100..100 }) }
    val curves get() = gamma != 100 || low != 0 || middle != 0 || high != 0
    val clear get() = bands == plainBands && !curves && vibrance == 0 && cube == null

    /** Preserve black and white. Interpolate through the three user-defined control points. */
    fun response(x: Float): Float {
        val v = x.coerceIn(0f,1f).pow(100f/gamma)
        val a = .25f+low/500f
        val b = .50f+middle/500f
        val c = .75f+high/500f
        return when {
            v <= .25f -> a*4*v
            v <= .5f -> a+(b-a)*(4*v-1)
            v <= .75f -> b+(c-b)*(4*v-2)
            else -> c+(1-c)*(4*v-3)
        }
    }
}

data class Proof(val pixels: IntArray,val dark: Int,val bright: Int)

/** Estimates RGB clipping in the SDR sample, before clamping. No file or display writes. */
suspend fun renderProof(source: IntArray,width: Int,reference: Reference,grade: Grade,mark: Boolean): Proof {
    require(width > 0 && source.size % width == 0)
    val m = Composition(DisplayBase(reference.value,1f),reference.tuning).expected().toFloatArray()
    val response = if (grade.curves) FloatArray(4097) { grade.response(it/4096f) } else null
    val mixer = if (grade.bands==plainBands) null else HueMixer(grade.bands)
    val output = IntArray(source.size)
    val rgb = FloatArray(3)
    var dark = 0
    var bright = 0
    val context = currentCoroutineContext()
    for (i in source.indices) {
        if (i%4096 == 0) context.ensureActive()
        val p = source[i]
        val r = (p ushr 16 and 255)/255f
        val g = (p ushr 8 and 255)/255f
        val b = (p and 255)/255f
        for (c in 0..2) {
            val j = c*4
            rgb[c] = m[j]*r+m[j+1]*g+m[j+2]*b+m[j+3]
        }
        if (grade.vibrance != 0) {
            val chroma = maxOf(rgb[0],rgb[1],rgb[2])-minOf(rgb[0],rgb[1],rgb[2])
            val blend = (1-chroma.coerceIn(0f,1f))*grade.vibrance/100f
            val luma = rgb[0]*.213f+rgb[1]*.715f+rgb[2]*.072f
            for (c in 0..2) rgb[c] += (rgb[c]-luma)*blend
        }
        var under = minOf(rgb[0],rgb[1],rgb[2]) < -.000001f
        var over = maxOf(rgb[0],rgb[1],rgb[2]) > 1.000001f
        if (response != null) for (c in 0..2) rgb[c] = response[(rgb[c].coerceIn(0f,1f)*4096).roundToInt()]
        mixer?.map(rgb)
        if (grade.cube != null) {
            grade.cube.map(rgb)
            under = under || minOf(rgb[0],rgb[1],rgb[2]) < -.000001f
            over = over || maxOf(rgb[0],rgb[1],rgb[2]) > 1.000001f
        }
        if (under) dark++
        if (over) bright++
        val stripe = (i%width+i/width)%12
        val color = when {
            mark && under && stripe < 6 -> 0x00F5FF
            mark && over && stripe >= 6 -> 0xFF1493
            else -> ((rgb[0]*255).roundToInt().coerceIn(0,255) shl 16) or
                ((rgb[1]*255).roundToInt().coerceIn(0,255) shl 8) or (rgb[2]*255).roundToInt().coerceIn(0,255)
        }
        output[i] = (p and -0x1000000) or color
    }
    return Proof(output,dark,bright)
}
