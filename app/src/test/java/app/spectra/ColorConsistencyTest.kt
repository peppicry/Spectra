package app.spectra

import app.spectra.data.Json
import app.spectra.domain.*
import app.spectra.system.*
import org.junit.Assert.*
import org.junit.Test

class ColorConsistencyTest {
    private val start = AppColors(100,Tuning())
    private fun hue(angle:Int)=AppColors(100,Tuning(edits=ColorEdits(hue=angle)))
    @Test fun fadeTracksTheShorterArcUsedByComparison() {
        val a=hue(179)
        val b=hue(-179)
        val midpoint=AppFade(a,b,4).frame(2)
        val preview=Reference(a.value,a.tuning).mix(Profile("b","Test",b.value,tuning=b.tuning),50)
        val actual=midpoint.tuning.edits.hue
        assertTrue("comparison="+preview.tuning!!.edits.hue+" automation="+actual,kotlin.math.abs(actual)>=179)
    }
    @Test fun hueCrossesTheBoundaryBothWaysAndEndsAtTheExactRequestedValue() {
        for ((start,end) in listOf(179 to -179,-179 to 179,-180 to 180,180 to -180)) {
            val fade = AppFade(hue(start),hue(end),6)
            for (step in 1..5) assertTrue(kotlin.math.abs(fade.frame(step).tuning.edits.hue) >= 179)
            assertEquals(hue(end),fade.frame(6))
        }
    }

    @Test fun unrelatedFieldKeepsNegativeMixFromComparison() {
        val p=Profile("neg","Neg",100,tuning=Tuning(edits=ColorEdits(effect=Effect.NEGATIVE)))
        val blend=Reference(100,Tuning()).mix(p,20)
        val c=Json.catalog(Json.encode(Catalog(profiles=listOf(blend),standard=null)))
        val base=c.profiles.single()
        assertTrue(base.tuning!!.readable())
        assertEquals(20,base.tuning.edits.amount)
        val rule=Link(base.id).withField(Variant.BASE,Parameter.SATURATION,95)
        val resolved=rule.resolve(base,start,listOf(Variant.BASE))
        assertEquals(95,resolved.value)
        assertEquals(20,resolved.tuning.edits.amount)
    }
    @Test fun unrelatedFieldKeepsSepiaMixControl() {
        val p=Profile("sep","Sep",100,tuning=Tuning(edits=ColorEdits(effect=Effect.SEPIA)))
        val base=Reference(100,Tuning()).mix(p,20)
        val rule=Link(base.id).withField(Variant.BASE,Parameter.SATURATION,95)
        assertEquals(20,rule.resolve(base,start,listOf(Variant.BASE)).tuning.edits.amount)
    }
    @Test fun relativeGridRoundTripControl() {
        for (limit in 0..200) for (value in 0..limit) {
            val snapped=RelativeSaturation.snap(value,limit)
            assertTrue(snapped in 0..limit)
            assertEquals(snapped,RelativeSaturation.snap(snapped,limit))
            if (snapped<limit) assertTrue(RelativeSaturation.step(snapped,limit,1)>snapped)
            if (snapped>0) assertTrue(RelativeSaturation.step(snapped,limit,-1)<snapped)
        }
    }
    @Test fun paletteCubeAndGraysControl(){
        val colors=(0..255 step 5).toList()+listOf(1,254)
        for(r in colors) for(g in colors) for(b in colors) {
            val v=(r shl 16) or (g shl 8) or b
            assertEquals(v,Hsl.fromRgb(v).toRgb())
        }
        for(v in 0..255) {
            val rgb=v*0x010101
            val h=Hsl.fromRgb(rgb,Hsl(213f,.75f,.5f))
            assertEquals(213f,h.hue,.01f)
            assertEquals(rgb,h.toRgb())
        }
    }
}
