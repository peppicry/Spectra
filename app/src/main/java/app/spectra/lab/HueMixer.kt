package app.spectra.lab

import kotlin.math.*

data class HueEdit(val shift: Int = 0, val saturation: Int = 0, val light: Int = 0) {
    init { require(shift in -180..180 && saturation in -100..100 && light in -100..100) }
}
internal val centers = intArrayOf(0,30,60,120,180,240,270,315)
internal val plainBands = List(centers.size) { HueEdit() }

/** Adjacent bands overlap smoothly. The seam between magenta and red is cyclic. */
internal class HueMixer(edits: List<HueEdit>) {
    private val map = FloatArray(361*3)
    init {
        require(edits.size == centers.size)
        for (h in 0..360) {
            val i = centers.indexOfLast { it <= h }
            val a = edits[i]
            val b = edits[(i+1)%edits.size]
            val t = (h-centers[i]).toFloat()/((centers.getOrNull(i+1) ?: 360)-centers[i])
            val w = t*t*(3-2*t)
            map[3*h] = a.shift+(b.shift-a.shift)*w
            map[3*h+1] = (a.saturation+(b.saturation-a.saturation)*w)/100f
            map[3*h+2] = (a.light+(b.light-a.light)*w)/100f
        }
    }
    private fun adjust(n: Float, bias: Float) = n + bias * if (bias < 0f) n else 1f-n
    fun map(rgb: FloatArray) {
        val r=rgb[0].coerceIn(0f,1f)
        val g=rgb[1].coerceIn(0f,1f)
        val b=rgb[2].coerceIn(0f,1f)
        val max=maxOf(r,g,b)
        val min=minOf(r,g,b)
        val delta=max-min
        if (delta < .00001f) return
        val h=(((when (max) {
            r -> (g-b)/delta
            g -> (b-r)/delta+2
            else -> (r-g)/delta+4
        })*60+360)%360)
        val i=h.toInt()*3
        val f=h-h.toInt()
        val shift=map[i]+(map[i+3]-map[i])*f
        val sat=map[i+1]+(map[i+4]-map[i+1])*f
        val light=map[i+2]+(map[i+5]-map[i+2])*f
        if (shift==0f && sat==0f && light==0f) return
        val l=(max+min)/2
        val s=(delta/(1-abs(2*l-1))).coerceIn(0f,1f)
        val weight=(delta*15).coerceAtMost(1f)
        val y=adjust(l,light*weight)
        val c=(1-abs(2*y-1))*adjust(s,sat*weight)
        val a=((h+shift+360)%360)/60
        val x=c*(1-abs(a%2-1))
        val m=y-c/2
        val region=a.toInt()
        rgb[0]=m+when(region){0,5->c;1,4->x;else->0f}
        rgb[1]=m+when(region){1,2->c;0,3->x;else->0f}
        rgb[2]=m+when(region){3,4->c;2,5->x;else->0f}
    }
}
