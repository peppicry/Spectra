package app.spectra.lab

import app.spectra.domain.*
import java.io.Reader
import kotlin.math.abs
import kotlin.math.roundToInt

/** Standard RGB .cube order, red varies fastest. Only normalized input domains are supported. */
class Cube private constructor(val size: Int, private val data: FloatArray) {
    private val last = size-1
    private fun index(r: Int,g: Int,b: Int) = ((b*size+g)*size+r)*3

    fun map(rgb: FloatArray) {
        val x = rgb[0].coerceIn(0f,1f)*last
        val y = rgb[1].coerceIn(0f,1f)*last
        val z = rgb[2].coerceIn(0f,1f)*last
        val r = minOf(x.toInt(),last-1)
        val g = minOf(y.toInt(),last-1)
        val b = minOf(z.toInt(),last-1)
        val dx = x-r
        val dy = y-g
        val dz = z-b
        val offset = index(r,g,b)
        fun row(i: Int) = data[i]*(1-dx)+data[i+3]*dx
        fun plane(i: Int) = row(i)*(1-dy)+row(i+size*3)*dy
        for (c in 0..2) rgb[c] = plane(offset+c)*(1-dz)+plane(offset+c+size*size*3)*dz
    }

    /** Test every node against the actual editable transform. Trilinear interpolation
     * reproduces an affine function inside the normalized cube. Never fit a curve. */
    fun equivalent(): Tuning? {
        val axes = intArrayOf(index(last,0,0),index(0,last,0),index(0,0,last))
        val mix = List(9) { i ->
            val coefficient = data[axes[i%3]+i/3]-data[i/3]
            if (coefficient !in -2f..2f) return null
            editableCoefficient(coefficient.toDouble())
        }
        val offsets = List(3) { (data[it]*500f).roundToInt().also { n -> if (n !in -100..100) return null } }
        val tuning = Tuning(mix=mix,edits=ColorEdits(shadows=offsets,highlights=offsets))
        val m = tuning.affine(1f)
        for (b in 0..last) for (g in 0..last) for (r in 0..last) for (c in 0..2) {
            val p = c*4
            val v = (m[p]*r+m[p+1]*g+m[p+2]*b)/last+m[p+3]
            if (abs(v-data[index(r,g,b)+c]) > .000001f) return null
        }
        return tuning.takeIf { it.readable() }
    }

    companion object {
        fun read(input: Reader): Cube {
            var n = 0
            var data = FloatArray(0)
            var cursor = 0
            val spaces = Regex("\\s+")
            val headers = mutableSetOf<String>()
            input.buffered().forEachLine { raw ->
                require(raw.length <= 2048)
                val line = raw.trimStart('\uFEFF').substringBefore('#').trim()
                if (line.isEmpty()) return@forEachLine
                val fields = line.split(spaces)
                val key = fields[0]
                when (key) {
                    "TITLE" -> require(cursor == 0 && headers.add(key))
                    "DOMAIN_MIN","DOMAIN_MAX" -> {
                        val expected = if (key == "DOMAIN_MIN") 0f else 1f
                        require(cursor == 0 && headers.add(key) && fields.size == 4 &&
                            fields.drop(1).all { it.toFloat() == expected })
                    }
                    "LUT_3D_SIZE" -> {
                        require(n == 0 && fields.size == 2)
                        n = fields[1].toInt()
                        require(n in 2..65)
                        data = FloatArray(n*n*n*3)
                    }
                    else -> {
                        require(fields.size == 3 && cursor < data.size)
                        for (v in fields) data[cursor++] = v.toFloat().also { require(it in -8f..8f) }
                    }
                }
            }
            require(n > 0 && cursor == data.size)
            return Cube(n,data)
        }
    }
}
