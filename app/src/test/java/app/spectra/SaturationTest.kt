package app.spectra

import app.spectra.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class SaturationTest {
    private fun matrix(value: Int, gain: Double) = "colorTransformMatrix=[" + (0..3).joinToString("") { r ->
        (0..3).joinToString(",", "[", "]") { c ->
            val x = value / 100.0
            val v = if (r == 3 || c == 3) (if (r == c) 1.0 else 0.0)
                else gain * ((if (r == c) x else 0.0) + doubleArrayOf(.213,.715,.072)[c] * (1-x))
            String.format(Locale.US, "%.3f", v)
        }
    } + "]"
    @Test fun android17CompositorCapture() {
        val lines = requireNotNull(javaClass.getResourceAsStream("/surface-android17.txt"))
            .bufferedReader().use { it.readLines() }
        var measured = 0
        lines.forEachIndexed { index, line ->
            if (line.startsWith("root ")) {
                val expected = parseFactor(line.split(' ')[1])
                assertEquals(expected, MatrixReader.read(lines[index + 1]).value)
                measured++
            }
        }
        assertEquals(8, measured)
        assertEquals("Restored: True", lines.last())
    }
    @Test fun allSteps() {
        for (i in 0..200) for (g in listOf(1.0, .52)) assertEquals(i, MatrixReader.read(matrix(i,g)).value)
    }
    @Test fun rejectOtherFilters() {
        assertEquals(Problem.FILTER, MatrixReader.read(matrix(100,1.0).replaceFirst("1.000","0.750")).problem)
        assertNull(MatrixReader.read(matrix(100,1.0) + matrix(110,1.0)).value)
        assertNull(MatrixReader.read("no data").value)
    }
    @Test fun compare() {
        assertEquals(1f, previewFactor(120,120,false))
        assertEquals(.5f, previewFactor(0,200,true))
        assertEquals(1f, previewFactor(120,0,false))
    }
    @Test fun observedBinderReplies() {
        app.spectra.system.verifyReply("Result: Parcel(NULL)\n")
        for (msg in listOf("Result: Parcel(Error: 0xffffffffffffffff \"Operation not permitted\")", "No service", "")) {
            assertTrue(runCatching { app.spectra.system.verifyReply(msg) }.isFailure)
        }
    }
    @Test fun parser() {
        assertEquals(1, parseFactor("0,01"))
        assertEquals(135, parseFactor("1.35"))
        for (bad in listOf("1;id","NaN","-1","2.01","1.223","")) assertNull(parseFactor(bad))
    }
}
