package app.spectra.data

import android.content.Context
import app.spectra.domain.*
import app.spectra.system.ColorStore
import app.spectra.system.NativeColors
import app.spectra.system.NativeTrial
import org.json.JSONObject

/** Device state is never exported with profiles or preferences. Called on the display IO queue. */
class ScreenJournal(context: Context) : ColorStore {
    private val storage = context.getSharedPreferences("screen_state", Context.MODE_PRIVATE)
    override var pendingNative: NativeTrial?
        get() = storage.getString("native_trial",null)?.let { raw ->
            val obj = JSONObject(raw)
            fun state(name: String): NativeColors {
                val part = obj.getJSONObject(name)
                fun number(k: String) = if (part.has(k)) part.getInt(k) else null
                return NativeColors(number("dim"),number("level"),number("inversion"),
                    number("vivid"),number("adaptive"),number("comfort"))
            }
            NativeTrial(state("previous"),state("test"),Json.composition(obj.getString("base")))
        }
        set(value) {
            fun state(s: NativeColors) = JSONObject().put("dim",s.dim).put("level",s.level)
                .put("inversion",s.inversion).put("vivid",s.vivid)
                .put("adaptive",s.adaptive).put("comfort",s.comfort)
            val raw = value?.let { JSONObject().put("previous",state(it.previous)).put("test",state(it.test))
                .put("base",Json.composition(it.base)).toString() }
            check(storage.edit().putString("native_trial",raw).commit())
        }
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
