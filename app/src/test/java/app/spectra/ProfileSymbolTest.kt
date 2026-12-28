package app.spectra

import app.spectra.data.Json
import app.spectra.domain.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ProfileSymbolTest {
    private val natural = Profile("natural","Natural",125,favorite=true)

    @Test fun oldNaturalKeepsItsValueAndLinksAndGainsALeaf() {
        val catalog = Catalog(defaults() + natural,mapOf("example.package" to Link(natural.id)),natural.id)
        val old = JSONObject(Json.encode(catalog))
        val rows = old.getJSONArray("profiles")
        repeat(rows.length()) { rows.getJSONObject(it).remove("icon") }
        val loaded = Json.catalog(old.toString())
        assertEquals(catalog.copy(profiles=defaults()+natural.copy(symbol=Symbol.NATURAL)),loaded)
        assertEquals(6,defaults().size)
        assertEquals(Symbol.ORIGINAL,loaded.find("preset0")!!.symbol)
        assertEquals(loaded,Json.catalog(Json.encode(loaded)))
        assertEquals(natural.id,suggestProfile(200f,loaded.profiles.reversed())?.id)
    }

    @Test fun explicitlyPickedIconsSurviveBothFormats() {
        for (symbol in Symbol.entries) {
            val p = natural.copy(symbol=symbol)
            val backup = Catalog(profiles=defaults()+p)
            assertEquals(backup,Json.catalog(Json.encode(backup)))
            val json = Json.share(p,p.name)
            assertEquals(symbol,Json.single(json).symbol)
            assertEquals(symbol.family.name,JSONObject(json).getString("symbol"))
        }
    }

    @Test fun otherNamesAndNonDefaultIconsAreUnchanged() {
        fun legacy(name: String, icon: Symbol) = Json.single(JSONObject(
            Json.share(natural.copy(symbol=icon),name)).apply { remove("icon") }.toString()).symbol
        assertEquals(Symbol.NATURAL,legacy(" natural ",Symbol.ORIGINAL))
        assertEquals(Symbol.CINEMA,legacy("Natural",Symbol.CINEMA))
        assertEquals(Symbol.ORIGINAL,legacy("Natural 2",Symbol.ORIGINAL))
    }
}
