package app.spectra.data

import android.content.Context
import app.spectra.domain.*
import app.spectra.system.ColorStore
import org.json.JSONObject

/** Device state is never exported with profiles or preferences. Called on the display IO queue. */
class ScreenJournal(context: Context) : ColorStore {
    private val storage = context.getSharedPreferences("screen_state", Context.MODE_PRIVATE)
    override var owned: Composition?
        get() = storage.getString("owned",null)?.let { Json.composition(it) }
        set(value) { check(storage.edit().putString("owned",value?.let { Json.composition(it) }).commit()) }
    override var trialBase: Tuning?
        get() = storage.getString("trial",null)?.let { Json.tuning(JSONObject(it)) }
        set(value) { check(storage.edit().putString("trial",value?.let { Json.tuning(it).toString() }).commit()) }
    override fun approved(tuning: Tuning) = tuning.neutral ||
        storage.getStringSet("confirmed",emptySet()).orEmpty().contains(Json.tuning(tuning).toString())
    override fun approve(tuning: Tuning) {
        if (approved(tuning)) return
        val entries = storage.getStringSet("confirmed",emptySet()).orEmpty() + Json.tuning(tuning).toString()
        check(storage.edit().putStringSet("confirmed",entries).commit())
    }
}
