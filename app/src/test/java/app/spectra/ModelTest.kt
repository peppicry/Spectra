package app.spectra

import app.spectra.domain.*
import org.junit.Assert.*
import org.junit.Test

class ModelTest {
    @Test fun baseline() {
        assertEquals(listOf(100,120,135,110,30,0), defaults().map { it.value })
        val c = Catalog(links = mapOf("a.b" to Link("preset0"))).remove("preset0")
        assertTrue(c.links.isEmpty())
        assertNull(c.standard)
    }
    @Test(expected = IllegalArgumentException::class) fun rejectOverflow() { Profile("a", value = 201) }
}
