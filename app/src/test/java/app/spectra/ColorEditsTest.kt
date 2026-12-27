package app.spectra

import app.spectra.data.Json
import app.spectra.domain.*
import app.spectra.lab.identity
import app.spectra.lab.transform
import app.spectra.system.*
import app.spectra.ui.Scale
import org.junit.Assert.*
import org.junit.Test

class ColorEditsTest {
    private val base = DisplayBase(120,.8680144f)

    @Test fun changingContrastPreservesGainsMatrixAndEffects() {
        val colors = Tuning(listOf(112,91,104,97),identity.toMutableList().apply { set(2,.05f) },
            ColorEdits(warmth=25,black=15,effect=Effect.CINEMA))
        val adjusted = colors.withContrast(137)
        assertEquals(listOf(137,91,104,97),adjusted.levels)
        assertEquals(colors,adjusted.withContrast(112))
        assertEquals(colors.edits,adjusted.edits)
        assertEquals(colors.mix,adjusted.mix)
        assertFalse(colors.withContrast(0).readable())
    }

    @Test fun physicalReadbacks() {
        // Independent, single-effect probes with Extra dim and saturation already applied.
        fun checkDisplay(tuning: Tuning, reading: String) {
            assertTrue(tuning.toString(), tuning.readable())
            assertTrue(tuning.toString(), Composition(base,tuning).matches(
                MatrixReader.raw("colorTransformMatrix="+reading)))
        }
        checkDisplay(Tuning(edits=ColorEdits(warmth=100)),
            "[[1.005,-0.124,-0.012,0.000][-0.034,0.835,-0.011,0.000][-0.025,-0.083,0.690,0.000][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(edits=ColorEdits(warmth=-100)),
            "[[0.764,-0.094,-0.009,0.000][-0.034,0.835,-0.011,0.000][-0.037,-0.124,1.029,0.000][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(edits=ColorEdits(tint=100)),
            "[[1.005,-0.124,-0.012,0.000][-0.030,0.734,-0.010,0.000][-0.037,-0.124,1.029,0.000][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(edits=ColorEdits(tint=-100)),
            "[[0.864,-0.107,-0.011,0.000][-0.037,0.917,-0.012,0.000][-0.032,-0.107,0.885,0.000][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(listOf(100,88,95,100)),
            "[[0.884,-0.109,-0.011,0.000][-0.035,0.872,-0.012,0.000][-0.037,-0.124,1.029,0.000][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(edits=ColorEdits(hue=45)),
            "[[0.608,-0.433,0.693,0.000][0.133,0.934,-0.199,0.000][-0.552,0.621,0.799,0.000][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(edits=ColorEdits(hue=-60)),
            "[[0.787,0.893,-0.812,0.000][-0.055,0.643,0.280,0.000][0.784,-0.397,0.481,0.000][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(edits=ColorEdits(hue=180)),
            "[[-0.635,1.365,0.137,0.000][0.407,0.324,0.137,0.000][0.407,1.365,-0.904,0.000][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(edits=ColorEdits(brightness=40)),
            "[[1.005,-0.124,-0.012,0.069][-0.037,0.917,-0.012,0.069][-0.037,-0.124,1.029,0.069][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(edits=ColorEdits(brightness=-40)),
            "[[1.005,-0.124,-0.012,-0.069][-0.037,0.917,-0.012,-0.069][-0.037,-0.124,1.029,-0.069][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(edits=ColorEdits(dim=40)),
            "[[0.603,-0.074,-0.007,0.000][-0.022,0.550,-0.007,0.000][-0.022,-0.074,0.617,0.000][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(edits=ColorEdits(black=50)),
            "[[0.904,-0.112,-0.011,0.087][-0.033,0.826,-0.011,0.087][-0.033,-0.112,0.926,0.087][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(edits=ColorEdits(black=-50)),
            "[[1.105,-0.137,-0.014,-0.087][-0.041,1.009,-0.014,-0.087][-0.041,-0.137,1.132,-0.087][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(edits=ColorEdits(white=-75)),
            "[[0.854,-0.106,-0.011,0.000][-0.031,0.780,-0.011,0.000][-0.031,-0.106,0.875,0.000][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(edits=ColorEdits(blue=40)),
            "[[1.005,-0.124,-0.012,0.000][-0.037,0.917,-0.012,0.000][-0.022,-0.074,0.617,0.000][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(edits=ColorEdits(effect=Effect.GRAY)),
            "[[0.185,0.621,0.062,0.000][0.185,0.621,0.062,0.000][0.185,0.621,0.062,0.000][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(edits=ColorEdits(effect=Effect.SEPIA)),
            "[[0.359,0.633,0.180,0.000][0.319,0.565,0.160,0.000][0.249,0.440,0.125,0.000][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(edits=ColorEdits(effect=Effect.CINEMA)),
            "[[1.056,-0.107,-0.055,0.000][-0.036,0.859,0.019,0.022][-0.074,-0.068,0.906,0.061][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(edits=ColorEdits(effect=Effect.FADE)),
            "[[0.903,-0.075,-0.012,0.035][-0.002,0.774,0.010,0.052][-0.030,-0.059,0.792,0.069][0.000,0.000,0.000,1.000]]")
        checkDisplay(Tuning(edits=ColorEdits(effect=Effect.NEGATIVE)),
            "[[-1.005,0.124,0.012,0.868][0.037,-0.917,0.012,0.868][0.037,0.124,-1.029,0.868][0.000,0.000,0.000,1.000]]")
    }

    @Test fun shellNativeFiltersAreComposedInAndroidOrder() {
        val raw = MatrixReader.raw("colorTransformMatrix=[[0.293,-0.954,-0.211,0.871][-0.540,-0.120,-0.211,0.871][-0.541,-0.954,0.623,0.871][0.000,0.000,0.000,1.000]]")
        assertTrue(Composition(base,percent=80,androidInversion=true).matches(raw))
        assertFalse(Composition(base,percent=80).matches(raw))
        val inverted = MatrixReader.raw("colorTransformMatrix=[[0.456,-1.099,-0.225,0.868][-0.586,-0.057,-0.225,0.868][-0.587,-1.100,0.817,0.868][0.000,0.000,0.000,1.000]]")
        assertTrue(Composition(base,androidInversion=true).matches(inverted))
        val gray = MatrixReader.raw("colorTransformMatrix=[[0.203,0.618,0.062,0.000][0.203,0.618,0.062,0.000][0.203,0.618,0.062,0.000][0.000,0.000,0.000,1.000]]")
        assertTrue(Composition(base,percent=0).matches(gray))
    }

    @Test fun neutralSettingsMatchOldProfilesAndProtectUnreadableOutput() {
        val levels = listOf(128,87,108,115)
        assertArrayEquals(transform(1.28f,listOf(.87f,1.08f,1.15f),identity),
            ColorEdits().matrix(levels,identity),0f)
        for (degrees in -180..180) {
            val m = Tuning(edits=ColorEdits(hue=degrees)).affine(1f)
            for (row in 0..2) assertEquals(1f,m.subList(row*4,row*4+3).sum(),.00001f)
        }
        assertFalse(Tuning(listOf(5,100,100,100),edits=ColorEdits(dim=80)).readable())
        assertTrue(Tuning(edits=ColorEdits()).neutral)
        val original = Json.encode(Preferences())
        assertFalse(original.contains("\"edits\""))
        assertEquals(ColorEdits(),Json.preferences(original).lab.edits)
        val combined = ColorEdits(warmth=30,hue=-30,tint=12,blue=11,black=10,white=4,
            brightness=-10,dim=20,effect=Effect.SEPIA,amount=43)
        val settings = Preferences(lab=LabSettings(levels,edits=combined))
        assertEquals(settings,Json.preferences(Json.encode(settings)))
        val tuning=settings.lab.asTuning()
        val p=Profile("special","Custom",120,tuning=tuning)
        val catalog=Catalog(listOf(p),standard=null)
        assertEquals(catalog,Json.catalog(Json.encode(catalog)))
        assertEquals(tuning,tuning.lab().asTuning())
        assertEquals(tuning,Json.composition(Json.composition(Composition(base,tuning))).tuning)
    }

    @Test fun sliderLimitsAndSettingsValidation() {
        assertEquals(-180,Scale.ROTATE.parse("−180"))
        assertEquals(100,Scale.ADJUST.parse("+100"))
        assertNull(Scale.ADJUST.parse("-101"))
        assertNull(Scale.DIM.parse("81"))
        assertNull(Scale.FACTOR.parse("-0.4"))
        assertTrue(runCatching { ColorEdits(blue=-1) }.isFailure)
        assertTrue(runCatching { ColorEdits(hue=181) }.isFailure)
        assertTrue(runCatching { DisplaySetting.DIM.arguments(0,true,2) }.isFailure)
        assertTrue(runCatching { DisplaySetting.LEVEL.arguments(-1,true,1) }.isFailure)
        assertEquals("delete",DisplaySetting.INVERSION.arguments(0,true,null)[3])
    }
}
