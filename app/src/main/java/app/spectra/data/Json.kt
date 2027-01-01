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
        put("expressiveDesign", p.expressiveDesign)
        put("hslBands",JSONArray(p.mixer))
        put("homeOrder",JSONArray(p.home.order.map { it.name }))
        put("homeHidden",JSONArray(p.home.hidden.map { it.name }))
        put("homeCompact",p.home.compact)
        put("lux",JSONArray(listOf(p.light.low,p.light.high)))
        put("lightProfiles",JSONArray(p.light.profiles.map { it.orEmpty() }))
        put("startupChoice",p.startupChoice.name)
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
            bool("haptics"), bool("motion"), Access.valueOf(text("access")), if (has("realtime")) bool("realtime") else true,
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
            } else null,
            expressiveDesign = has("expressiveDesign") && bool("expressiveDesign"),
            startupChoice = ref("startupChoice")?.let(StartupChoice::valueOf) ?: StartupChoice.LAST,
            mixer = if (!has("hslBands")) List(24) { 0 } else getJSONArray("hslBands").let { values ->
                require(values.length()==24)
                List(24) { i -> (values.get(i) as Int).also { require(it in if (i%3==0) -180..180 else -100..100) } }
            },
            home = if (!has("homeOrder")) HomeLayout() else HomeLayout(
                strings("homeOrder").map(HomeBlock::valueOf),strings("homeHidden").map(HomeBlock::valueOf).toSet(),bool("homeCompact")),
            light = if (!has("lightProfiles")) LightPlan() else LightPlan(
                strings("lightProfiles").map { it.ifBlank { null } },getJSONArray("lux").getInt(0),getJSONArray("lux").getInt(1)))
    }

    private fun JSONObject.strings(key: String) = getJSONArray(key).let { array ->
        List(array.length()) { array.get(it) as String }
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
        if (e.hasEndpoints) {
            put("shadows",JSONArray(e.shadows))
            put("highlights",JSONArray(e.highlights))
        }
    }

    private fun readEdits(obj: JSONObject): ColorEdits {
        if (!obj.has("edits")) return ColorEdits()
        return with(obj.getJSONObject("edits")) {
            fun channels(key: String) = if (!has(key)) List(3) { 0 } else getJSONArray(key).let { values ->
                require(values.length() == 3)
                List(3) { values.get(it) as Int }
            }
            ColorEdits(integer("warmth",-100..100),integer("tint",-100..100),integer("hue",-180..180),
                integer("blue",0..100),integer("brightness",-100..100),integer("black",-100..100),
                integer("white",-100..100),integer("dim",0..80),Effect.valueOf(text("effect")),integer("amount",0..100),
                channels("shadows"),channels("highlights"))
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

    // Older builds still understand the base symbol. Explicit choices take
    // precedence over the fallback for Natural profiles saved before the leaf.
    private fun JSONObject.writeIcon(profile: Profile) = apply {
        put("symbol",profile.symbol.family.name)
        if (profile.symbol.family == Symbol.ORIGINAL) put("icon",profile.symbol.name)
    }

    private fun JSONObject.readIcon(name: String): Symbol {
        val base = Symbol.valueOf(text("symbol"))
        if (has("icon")) return Symbol.valueOf(text("icon")).also { require(it.family == base) }
        return if (base == Symbol.ORIGINAL && name.trim().equals("Natural",ignoreCase=true))
            Symbol.NATURAL else base
    }

    fun share(p: Profile, title: String): String = JSONObject().apply {
        put("type","spectra.profile")
        put("name",title); put("value",p.value); put("color",p.color); writeIcon(p)
        p.tuning?.let { put("tuning",tuning(it)) }
    }.toString()

    fun single(raw: String): Profile = with(JSONObject(raw)) {
        requireKind("profile")
        val name = text("name").trim()
        require(name.isNotEmpty() && name.length <= 60 && name.none(Char::isISOControl))
        Profile(java.util.UUID.randomUUID().toString(), name, integer("value",0..200),
            readIcon(name),integer("color",0..0xffffff),
            tuning = if (has("tuning")) tuning(getJSONObject("tuning")) else null)
    }

    // These are the wire codes used by 0.6.0, independent of the order in the picker.
    private val savedFilters = listOf(Effect.NONE,Effect.GRAY,Effect.SEPIA,Effect.CINEMA,Effect.FADE,Effect.NEGATIVE)

    fun link(rule: Link) = JSONObject().apply {
        put("profile", rule.profile)
        put("enabled", rule.enabled)
        put("delayMs", rule.delayMs)
        put("enterMs", rule.enterMs)
        put("leaveMs", rule.leaveMs)
        put("exit", rule.exit?.name)
        put("lock", rule.lock?.name)
        if (rule.rotate) put("rotate", true)
        if (rule.pauseUntil > 0) put("pauseUntil", rule.pauseUntil)
        rule.times?.let { put("day", it.day); put("night", it.night) }
        if (rule.changes.isNotEmpty()) put("changes", JSONObject().apply {
            rule.changes.forEach { (variant, fields) ->
                put(variant.name, JSONObject().apply {
                    fields.forEach { (key, value) ->
                        put(key.name, if (key == Parameter.FILTER) savedFilters.indexOf(Effect.entries[value]).also {
                            require(it >= 0)
                        } else value)
                    }
                })
            }
        })
    }

    fun link(obj: JSONObject): Link = with(obj) {
        fun optional(key: String) = if (has(key)) integer(key,0..10_000) else null
        val groups = if (has("changes")) getJSONObject("changes") else JSONObject()
        val changes = groups.keys().asSequence().associate { name ->
            val fields = groups.getJSONObject(name)
            Variant.valueOf(name) to fields.keys().asSequence().associate { key ->
                val p = Parameter.valueOf(key)
                p to if (p == Parameter.FILTER) savedFilters[fields.integer(key,savedFilters.indices)].ordinal
                    else fields.integer(key,p.range)
            }
        }
        val pause = if (has("pauseUntil")) {
            val n = get("pauseUntil")
            require(n is Long || n is Int)
            (n as Number).toLong().also { require(it in 0..253402300799999L) }
        } else 0L
        Link(ref("profile")?.also { require(id.matches(it)) },bool("enabled"),changes,
            optional("delayMs"),optional("enterMs"),optional("leaveMs"),
            ref("exit")?.let(Exit::valueOf),ref("lock")?.let(Lock::valueOf),
            if (has("day") || has("night")) DayTimes(integer("day",0..1439),integer("night",0..1439)) else null,
            has("rotate") && bool("rotate"),pause)
    }

    const val MAX_PROFILES = 2048
    const val MAX_LINKS = 5000

    // A previous build could exceed either limit. Allow reading, exporting and reducing
    // such local data without silently truncating it or permitting further growth.
    fun encode(c: Catalog, previous: Catalog? = null) = JSONObject().apply {
        require(c.profiles.size <= maxOf(MAX_PROFILES,previous?.profiles?.size ?: 0))
        require(c.links.size <= maxOf(MAX_LINKS,previous?.links?.size ?: 0))
        val ids = c.profiles.mapTo(hashSetOf()) { it.id }
        require(ids.size == c.profiles.size && listOfNotNull(c.last,c.standard,c.manual).all { it in ids })
        require(c.links.all { (key,link) ->
            key.length <= 255 && pkg.matches(key) && !link.empty && (link.profile == null || link.profile in ids)
        })
        validateGroups(c.groups,ids)
        put("groups",JSONArray().apply {
            c.groups.forEach { g -> put(JSONObject().put("id",g.id).put("name",g.name)
                .put("profile",g.profile).put("enabled",g.enabled)
                .put("members",JSONArray(g.members.sorted())).put("muted",JSONArray(g.muted.sorted()))) }
        })
        put("manual",c.manual)
        put("type", "spectra.profiles"); put("default", c.standard); put("last", c.last)
        put("profiles", JSONArray().apply {
            c.profiles.forEach { p ->
                put(JSONObject().put("id", p.id).put("name", p.name).put("value", p.value)
                    .put("color", p.color).writeIcon(p).put("favorite", p.favorite)
                    .put("tuning",p.tuning?.let { tuning(it) }))
            }
        })
        put("links", JSONObject().apply {
            c.links.forEach { (key, l) ->
                put(key, link(l))
            }
        })
    }.toString()

    private fun validateGroups(groups: List<AppGroup>, ids: Set<String>) {
        val members = groups.flatMap { it.members }
        require(groups.size <= 64 && groups.distinctBy { it.id }.size == groups.size &&
            groups.distinctBy { it.name.lowercase() }.size == groups.size)
        require(groups.all { it.profile == null || it.profile in ids })
        require(members.size <= MAX_LINKS && members.toSet().size == members.size &&
            members.all { it.length <= 255 && pkg.matches(it) })
    }

    fun catalog(raw: String) = readCatalog(raw,local=false)
    internal fun localCatalog(raw: String) = readCatalog(raw,local=true)
    private fun readCatalog(raw: String, local: Boolean) = with(JSONObject(raw)) {
        requireKind("profiles")
        val arr = getJSONArray("profiles")
        require(local || arr.length() <= MAX_PROFILES)
        val profiles = List(arr.length()) { i ->
            with(arr.getJSONObject(i)) {
                val key = text("id")
                val name = text("name")
                require(id.matches(key) && name.length <= 60 && name.none(Char::isISOControl))
                require(name.isNotBlank() || key.matches(Regex("preset[0-5]")))
                Profile(key, name, integer("value", 0..200), readIcon(name),
                    integer("color", 0..0xffffff), bool("favorite"),
                    if (has("tuning")) tuning(getJSONObject("tuning")) else null)
            }
        }
        val ids = profiles.map { it.id }.toSet()
        require(ids.size == profiles.size)
        val obj = getJSONObject("links")
        require(local || obj.length() <= MAX_LINKS)
        val links = obj.keys().asSequence().associateWith { key ->
            require(key.length <= 255 && pkg.matches(key))
            link(obj.getJSONObject(key)).also { require(!it.empty && (it.profile == null || it.profile in ids)) }
        }
        val groups = if (!has("groups")) emptyList() else getJSONArray("groups").let { array ->
            List(array.length()) { index -> with(array.getJSONObject(index)) {
                AppGroup(text("id"),text("name"),ref("profile"),strings("members").toSet(),
                    strings("muted").toSet(),bool("enabled"))
            } }
        }
        validateGroups(groups,ids)
        Catalog(profiles, links, ref("default")?.also { require(it in ids) },
            ref("last")?.also { require(it in ids) }, ref("manual")?.also { require(it in ids) },groups)
    }
}
