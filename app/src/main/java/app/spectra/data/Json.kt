package app.spectra.data

import app.spectra.domain.*
import app.spectra.updates.UpdateOptions
import org.json.JSONArray
import org.json.JSONObject

/** Explicit schema. Never deserialize executable types, file paths or privileged commands. */
object Json {
    private fun JSONObject.integer(key: String, range: IntRange): Int {
        val n = get(key) as Number
        return n.toInt().also { require(it in range && n.toDouble() == it.toDouble()) }
    }
    private fun JSONObject.bool(key: String) = get(key) as Boolean
    private fun JSONObject.text(key: String) = get(key) as String
    private fun JSONObject.ref(key: String) = if (isNull(key)) null else text(key)
    private fun JSONObject.requireKind(kind: String) = require(text("type") == "spectra.$kind")
    private val id = Regex("[a-zA-Z0-9_-]{1,64}")
    private val pkg = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)*")

    fun encode(p: Preferences) = JSONObject().apply {
        put("type", "spectra.settings")
        put("theme", p.theme.name); put("accent", p.accent); put("dynamic", p.dynamic)
        put("colors", JSONArray(p.colors)); put("haptics", p.haptics); put("motion", p.motion)
        put("access", p.access.name); put("realtime", p.realtime)
        put("startup", p.startup); put("boot", p.boot); put("automation", p.automation)
        put("lock", p.lock.name); put("exit", p.exit.name); put("settleMs", p.settleMs)
        put("language", p.language)
        put("recent",JSONArray(p.recent))
        p.manualHsl?.let { put("hsl",JSONArray(listOf(it.hue,it.saturation,it.lightness))) }
        put("updates", JSONObject().apply {
            put("automatic", p.updates.automatic)
            put("download", p.updates.download)
            put("wifiOnly", p.updates.wifiOnly)
            put("install", p.updates.install)
            put("beta", p.updates.beta)
        })
        put("lab", JSONObject().apply {
            put("levels", JSONArray(p.lab.levels))
            put("matrix", p.lab.matrix)
            put("cells", JSONArray(p.lab.cells))
            put("transition", p.lab.transition)
            put("image", p.lab.image)
            if (!p.lab.edits.neutral) put("edits", edits(p.lab.edits))
        })
    }.toString()

    fun preferences(raw: String) = with(JSONObject(raw)) {
        requireKind("settings")
        val saved = getJSONArray("colors")
        require(saved.length() <= 32)
        Preferences(Theme.valueOf(text("theme")), integer("accent", 0..0xFFFFFF), bool("dynamic"),
            List(saved.length()) { (saved.get(it) as Int).also { x -> require(x in 0..0xFFFFFF) } }.distinct(),
            bool("haptics"), bool("motion"), Access.valueOf(text("access")), bool("realtime"),
            bool("startup"), bool("boot"), bool("automation"), Lock.valueOf(text("lock")),
            Exit.valueOf(text("exit")), integer("settleMs", 80..1500),
            text("language").also { require(it in listOf("", "pt-BR", "de", "en")) },
            if (has("lab")) lab(getJSONObject("lab")) else LabSettings(),
            if (has("updates")) updates(getJSONObject("updates")) else UpdateOptions(),
            if (has("recent")) getJSONArray("recent").let { recent ->
                require(recent.length() <= 8)
                List(recent.length()) { (recent.get(it) as Int).also { x -> require(x in 0..0xffffff) } }.distinct()
            } else emptyList(),
            if (has("hsl")) getJSONArray("hsl").let { data ->
                require(data.length() == 3)
                fun number(i: Int) = (data.get(i) as Number).toFloat()
                Hsl(number(0),number(1),number(2)).takeIf { it.toRgb() == getInt("accent") }
            } else null)
    }

    private fun updates(obj: JSONObject): UpdateOptions = with(obj) {
        UpdateOptions(bool("automatic"),bool("download"),bool("wifiOnly"),bool("install"),bool("beta"))
    }

    private fun lab(obj: JSONObject): LabSettings = with(obj) {
        val levels = getJSONArray("levels")
        val cells = getJSONArray("cells")
        require(levels.length() == 4 && cells.length() == 9)
        LabSettings(List(4) { levels.get(it) as Int }, bool("matrix"),
            List(9) { cells.get(it) as String }, ref("transition"), integer("image", 0..6), readEdits(obj))
    }

    private fun edits(e: ColorEdits) = JSONObject().apply {
        put("warmth",e.warmth)
        put("tint",e.tint)
        put("hue",e.hue)
        put("blue",e.blue)
        put("brightness",e.brightness)
        put("black",e.black)
        put("white",e.white)
        put("dim",e.dim)
        put("effect",e.effect.name)
        put("amount",e.amount)
    }

    private fun readEdits(obj: JSONObject): ColorEdits {
        if (!obj.has("edits")) return ColorEdits()
        return with(obj.getJSONObject("edits")) {
            ColorEdits(integer("warmth",-100..100),integer("tint",-100..100),integer("hue",-180..180),
                integer("blue",0..100),integer("brightness",-100..100),integer("black",-100..100),
                integer("white",-100..100),integer("dim",0..80),Effect.valueOf(text("effect")),integer("amount",0..100))
        }
    }

    fun tuning(t: Tuning) = JSONObject().put("levels", JSONArray(t.levels)).put("mix", JSONArray(t.mix)).apply {
        if (!t.edits.neutral) put("edits", edits(t.edits))
    }
    fun tuning(obj: JSONObject): Tuning {
        val levels = obj.getJSONArray("levels")
        val mix = obj.getJSONArray("mix")
        require(levels.length() == 4 && mix.length() == 9)
        val t = Tuning(List(4) { levels.get(it) as Int }, List(9) { (mix.get(it) as Number).toFloat() }, readEdits(obj))
        t.lab() // Ensure each coefficient can be edited in the existing Lab fields.
        return t
    }

    fun composition(c: Composition): String = tuning(c.tuning).put("base",c.base.saturation)
        .put("dim",c.base.dim.toDouble()).put("percent",c.percent)
        .put("androidInversion",c.androidInversion).toString()
    fun composition(text: String): Composition = with(JSONObject(text)) {
        Composition(DisplayBase(integer("base",0..200),getDouble("dim").toFloat()),tuning(this),
            integer("percent",0..100),optBoolean("androidInversion",false))
    }

    fun encode(c: Catalog) = JSONObject().apply {
        put("type", "spectra.profiles"); put("default", c.standard); put("last", c.last)
        put("profiles", JSONArray().apply {
            c.profiles.forEach { p ->
                put(JSONObject().put("id", p.id).put("name", p.name).put("value", p.value)
                    .put("color", p.color).put("symbol", p.symbol.name).put("favorite", p.favorite)
                    .put("tuning",p.tuning?.let { tuning(it) }))
            }
        })
        put("links", JSONObject().apply {
            c.links.forEach { (key, l) ->
                put(key, JSONObject().put("profile", l.profile).put("enabled", l.enabled))
            }
        })
    }.toString()

    fun catalog(raw: String) = with(JSONObject(raw)) {
        requireKind("profiles")
        val arr = getJSONArray("profiles")
        require(arr.length() <= 2048)
        val profiles = List(arr.length()) { i ->
            with(arr.getJSONObject(i)) {
                val key = text("id")
                val name = text("name")
                require(id.matches(key) && name.length <= 60 && name.none(Char::isISOControl))
                require(name.isNotBlank() || key.matches(Regex("preset[0-5]")))
                Profile(key, name, integer("value", 0..200), Symbol.valueOf(text("symbol")),
                    integer("color", 0..0xffffff), bool("favorite"),
                    if (has("tuning")) tuning(getJSONObject("tuning")) else null)
            }
        }
        val ids = profiles.map { it.id }.toSet()
        require(ids.size == profiles.size)
        val obj = getJSONObject("links")
        require(obj.length() <= 5000)
        val links = obj.keys().asSequence().associateWith { key ->
            require(key.length <= 255 && pkg.matches(key))
            val l = obj.getJSONObject(key)
            Link(l.text("profile").also { require(it in ids) }, l.bool("enabled"))
        }
        Catalog(profiles, links, ref("default")?.also { require(it in ids) },
            ref("last")?.also { require(it in ids) })
    }
}
