package app.spectra

import app.spectra.domain.*
import app.spectra.data.Json
import org.junit.Test
import org.junit.Assert.*

class JsonTest {
    private val catalog = Catalog(links = mapOf("com.android.gallery3d" to Link("preset3", false)))
    @Test fun roundTrip() {
        assertEquals(catalog, Json.catalog(Json.encode(catalog)))
        val p = Preferences(language = "de", colors = swatches, access = Access.SYSTEM)
        assertEquals(p, Json.preferences(Json.encode(p)))
    }
    @Test fun rejectDanglingLinks() {
        assertTrue(runCatching { Json.catalog(Json.encode(catalog.copy(profiles = emptyList()))) }.isFailure)
    }
    @Test fun neverCoerceUntrustedValues() {
        for (n in listOf("1.2", "-1", "201", "4294967296", "\"1;exit\"")) {
            val bad = Json.encode(catalog).replace("\"value\":100", "\"value\":$n")
            assertTrue(runCatching { Json.catalog(bad) }.isFailure)
        }
    }
}
