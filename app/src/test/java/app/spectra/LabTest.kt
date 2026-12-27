package app.spectra

import app.spectra.lab.*
import org.junit.Assert.*
import org.junit.Test

class LabTest {
    private val unit = List(3) { 1f }
    @Test fun rgbChannelsAndAlpha() {
        val m = transform(1f,listOf(1f,0f,1.3f),identity)
        assertEquals(1f,m[0]); assertEquals(0f,m[6]); assertEquals(1.3f,m[12])
        assertEquals(1f,m[18]); assertEquals(0f,m[19])
    }
    @Test fun midpointAndSwap() {
        val zero = transform(0f,unit,identity)
        assertEquals(127.5f,zero[4]); assertEquals(0f,zero[0])
        val swap = transform(1f,unit,listOf(0f,0f,1f,0f,1f,0f,1f,0f,0f))
        assertEquals(1f,swap[2]); assertEquals(1f,swap[10])
    }
    @Test(expected = IllegalArgumentException::class) fun rejectNaN() { transform(Float.NaN,unit,identity) }
}
