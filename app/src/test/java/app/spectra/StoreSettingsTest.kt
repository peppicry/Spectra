package app.spectra

import app.spectra.data.Json
import app.spectra.domain.Preferences
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class StoreSettingsTest {
    @Test fun legacyUpdaterOptionsDoNotCarryOver() {
        val prefs = Preferences(language = "pt-BR", motion = false)
        val saved = JSONObject(Json.encode(prefs))
        saved.put("updates", JSONObject().put("automatic", true).put("install", true))
        val restored = Json.preferences(saved.toString())
        assertEquals(prefs, restored)
        assertFalse(JSONObject(Json.encode(restored)).has("updates"))
    }

    @Test fun defaultSettingsRoundTripWithoutAnUpdater() {
        val prefs = Preferences()
        assertEquals(prefs, Json.preferences(Json.encode(prefs)))
    }
}
