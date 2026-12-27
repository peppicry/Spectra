package app.spectra

import app.spectra.domain.*
import app.spectra.data.Json
import org.junit.Assert.*
import org.junit.Test

class ColorTest {
    @Test fun rgbRoundTrip() {
        for (c in 0..0xFFFFFF step 251) {
            assertEquals(c,Hsl.fromRgb(c).toRgb())
            assertEquals(c,parseHex(hex(c)))
        }
        for (c in swatches + listOf(0,0xFFFFFF,0x010101,0xFEFEFE)) {
            var h = Hsl.fromRgb(c)
            repeat(80) { h = Hsl.fromRgb(h.toRgb(),h) }
            assertEquals(c,h.toRgb())
        }
        assertEquals(ACID,parseHex("  c1ff00\n"))
        for (input in listOf("#abc","0xFF0000","##00AA33","FFFFFFFF","??0000","")) assertNull(parseHex(input))
    }

    @Test fun achromaticHueAndExtremes() {
        val start = Hsl(274.5f,.78f,.5f)
        for (c in listOf(0,0xFFFFFF,0x7F7F7F)) {
            val x = Hsl.fromRgb(c,start)
            assertEquals(start.hue,x.hue,0f)
            assertEquals(c,x.toRgb())
        }
        assertEquals(0f,Hsl.fromRgb(0x7F7F7F,start).saturation,0f)
        assertEquals(0xFF0000,Hsl(360f,1f,.5f).toRgb())
        assertEquals(Hsl.spectrum.first(),Hsl.spectrum.last())
        assertEquals(listOf(0xff0000,0xffff00,0x00ff00,0x00ffff,0x0000ff,0xff00ff,0xff0000),Hsl.spectrum)
        assertEquals(listOf(0x808080,0x0000ff),Hsl(240f,.9f,.5f).saturationStops())
        assertEquals(listOf(0,0x00ff00,0xffffff),Hsl(120f,1f,.1f).lightnessStops())
    }

    @Test fun historyAndFavorites() {
        var recent = emptyList<Int>()
        for(i in 1..12) recent = rememberColor(recent,i)
        assertEquals((12 downTo 5).toList(),recent)
        recent = rememberColor(recent,7)
        assertEquals(7,recent.first())
        assertEquals(8,recent.distinct().size)
        assertEquals(recent,rememberColor(recent,ACID))
        val model = Preferences(accent=0,manualHsl=Hsl(220f,.4f,0f),recent=recent,colors=listOf(9,8,7))
        assertEquals(model,Json.preferences(Json.encode(model)))
    }
}
