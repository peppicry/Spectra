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
    @Test fun labPersistsAndAcceptsOlderPreferences() {
        val lab = LabSettings(listOf(30, 70, 125, 199), true,
            listOf("-0,75","0","0","0","1","0","0","0","1"),"preset2",4)
        val preferences = Preferences(lab = lab)
        val encoded = Json.encode(preferences)
        assertEquals(preferences, Json.preferences(encoded))
        val legacy = org.json.JSONObject(encoded).apply { remove("lab") }
        assertEquals(LabSettings(), Json.preferences(legacy.toString()).lab)
        for (invalid in listOf("NaN","-2.1","3","+","0/0","1e9999")) {
            assertTrue(runCatching { Json.preferences(encoded.replace("-0,75",invalid)) }.isFailure)
        }
    }
    @Test fun neverCoerceUntrustedValues() {
        for (n in listOf("1.2", "-1", "201", "4294967296", "\"1;exit\"")) {
            val bad = Json.encode(catalog).replace("\"value\":100", "\"value\":$n")
            assertTrue(runCatching { Json.catalog(bad) }.isFailure)
        }
    }
}
