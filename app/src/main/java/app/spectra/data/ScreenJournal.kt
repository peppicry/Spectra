package app.spectra.data

import android.content.Context
import app.spectra.domain.*
import app.spectra.system.ColorStore
import app.spectra.system.NativeColors
import app.spectra.system.NativeTrial
import app.spectra.system.DisplayChange
import app.spectra.system.RecoveryReceiver
import app.spectra.system.RecoveryAccess
import app.spectra.system.Adjustment
import app.spectra.system.AdjustmentStore
import app.spectra.system.Pause
import app.spectra.system.SessionMode
import org.json.JSONObject

/** Device state is never exported with profiles or preferences. Called on the display IO queue. */
class ScreenJournal(private val context: Context) : ColorStore, AdjustmentStore {
    private val storage = context.getSharedPreferences("screen_state", Context.MODE_PRIVATE)
    // Older entries have no route. New entries commit the route and the restore data together.
    private fun JSONObject.route(): RecoveryAccess? {
        if (!has("method") && !has("uid")) return null
        return RecoveryAccess(Access.valueOf(getString("method")),getInt("uid"))
    }
    private fun JSONObject.route(access: RecoveryAccess?) = apply {
        if (access != null) put("method",access.method.name).put("uid",access.uid)
    }
    private fun Adjustment.json() = JSONObject().route(access).put("value",value)
        .put("base",base.saturation).put("dim",base.dim.toDouble()).put("percent",percent)
        .put("tuning",Json.tuning(tuning))
    private fun JSONObject.adjustment() = Adjustment(requireNotNull(route()),getInt("value"),
        Json.tuning(getJSONObject("tuning")),DisplayBase(getInt("base"),getDouble("dim").toFloat()),getInt("percent"))
    override var last: Adjustment?
        get() = storage.getString("last_write",null)?.let { JSONObject(it).adjustment() }
        set(value) { check(storage.edit().putString("last_write",value?.json()?.toString()).commit()) }
    override var pause: Pause?
        get() = storage.getString("pause",null)?.let { raw ->
            val obj = JSONObject(raw)
            Pause(obj.optJSONObject("before")?.adjustment(),obj.optJSONObject("restored")?.adjustment(),
                SessionMode.valueOf(obj.optString("mode",SessionMode.PAUSE.name)),obj.optLong("until",0),
                obj.optJSONObject("game")?.adjustment(),obj.optJSONObject("pendingFrom")?.adjustment())
        }
        set(value) {
            val raw = value?.let { JSONObject().put("before",it.before?.json())
                .put("restored",it.restored?.json()).put("mode",it.mode.name).put("until",it.until)
                .put("game",it.suspendedGame?.json()).put("pendingFrom",it.pendingFrom?.json()).toString() }
            check(storage.edit().putString("pause",raw).commit())
        }
    private fun pending(key: String, raw: String?) {
        // Arm before the first write. A stale alarm is harmless, as the receiver
        // rechecks the journal under the display lock.
        if (raw != null) RecoveryReceiver.schedule(context)
        check(storage.edit().putString(key,raw).commit())
        if (raw == null && !hasPending) RecoveryReceiver.cancel(context)
    }
    override var pendingChange: DisplayChange?
        get() = storage.getString("change",null)?.let { raw ->
            val obj = JSONObject(raw)
            DisplayChange(Json.composition(obj.getString("original")),Json.composition(obj.getString("start")),
                Json.composition(obj.getString("target")),obj.route())
        }
        set(value) {
            pending("change",value?.let { JSONObject().put("original",Json.composition(it.original))
                .put("start",Json.composition(it.start)).put("target",Json.composition(it.target))
                .route(it.access).toString() })
        }
    override var pendingNative: NativeTrial?
        get() = storage.getString("native_trial",null)?.let { raw ->
            val obj = JSONObject(raw)
            fun state(name: String): NativeColors {
                val part = obj.getJSONObject(name)
                fun number(k: String) = if (part.has(k)) part.getInt(k) else null
                return NativeColors(number("dim"),number("level"),number("inversion"),
                    number("vivid"),number("adaptive"),number("comfort"))
            }
            NativeTrial(state("previous"),state("test"),Json.composition(obj.getString("base")),obj.route(),obj.optBoolean("hybrid",false))
        }
        set(value) {
            fun state(s: NativeColors) = JSONObject().put("dim",s.dim).put("level",s.level)
                .put("inversion",s.inversion).put("vivid",s.vivid)
                .put("adaptive",s.adaptive).put("comfort",s.comfort)
            val raw = value?.let { JSONObject().put("previous",state(it.previous)).put("test",state(it.test))
                .put("base",Json.composition(it.base)).put("hybrid",it.hybrid).route(it.access).toString() }
            pending("native_trial",raw)
        }
    override var owned: Composition?
        get() = storage.getString("owned",null)?.let { Json.composition(it) }
        set(value) { check(storage.edit().putString("owned",value?.let { Json.composition(it) }).commit()) }
    override var trialBase: Tuning?
        get() = storage.getString("trial",null)?.let { Json.tuning(JSONObject(it)) }
        set(value) { check(storage.edit().putString("trial",value?.let { Json.tuning(it).toString() }).commit()) }
    override fun approved(tuning: Tuning): Boolean {
        val effective = tuning.effective()
        return effective.neutral || storage.getStringSet("confirmed",emptySet()).orEmpty()
            .contains(Json.tuning(effective).toString())
    }
    override fun approve(tuning: Tuning) {
        if (approved(tuning)) return
        val entries = storage.getStringSet("confirmed",emptySet()).orEmpty() + Json.tuning(tuning.effective()).toString()
        check(storage.edit().putStringSet("confirmed",entries).commit())
    }
}
