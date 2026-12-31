package app.spectra

import app.spectra.data.Json
import app.spectra.domain.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ExpressiveDesignTest {
    private val saved = Preferences(accent=0x9c6afd, colors=swatches,recent=listOf(0x9c6afd),
        language="de",automation=true,access=Access.SYSTEM,realtime=false,motion=false,
        lab=LabSettings(levels=listOf(121,109,91,100)),expressiveDesign=true)

    @Test fun newInstallUsesExpressiveAndLegacyBackupsStayClassic() {
        assertTrue(Preferences().expressiveDesign)
        val old = JSONObject(Json.encode(saved)).apply { remove("expressiveDesign") }
        assertEquals(saved.copy(expressiveDesign=false), Json.preferences(old.toString()))
    }

    @Test fun onlyTheStyleChanges() {
        Theme.entries.forEach { theme ->
            for (dynamic in listOf(false,true)) {
                val value = saved.copy(theme=theme,dynamic=dynamic)
                val restored = Json.preferences(Json.encode(value))
                assertEquals(value,restored)
                val classic = restored.copy(expressiveDesign=false)
                assertEquals(classic,Json.preferences(Json.encode(classic)))
                assertEquals(value,classic.copy(expressiveDesign=true))
            }
        }
        assertFalse(Json.encode(Catalog()).contains("expressiveDesign"))
    }

    @Test fun rejectInvalidStyleTypes() {
        for (invalid in listOf("true",0,JSONObject.NULL,JSONObject())) {
            val raw = JSONObject(Json.encode(saved)).put("expressiveDesign",invalid)
            assertTrue(runCatching { Json.preferences(raw.toString()) }.isFailure)
        }
    }
}
