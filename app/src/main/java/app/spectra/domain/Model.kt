package app.spectra.domain

import app.spectra.updates.UpdateOptions

enum class Access { AUTO, SYSTEM, ROOT, SHIZUKU, DEMO }
enum class Theme { SYSTEM, LIGHT, DARK, AMOLED }
enum class StartupChoice { LAST, MANUAL, STANDARD }
enum class Exit { PREVIOUS, DEFAULT, NEUTRAL }
enum class Lock { KEEP, RESTORE, NEUTRAL }
enum class Symbol {
    ORIGINAL, VIVID, GAME, CINEMA, READ, MONO, NATURAL;

    // The leaf shares the original profile's ambient-light behavior.
    val family get() = if (this == NATURAL) ORIGINAL else this
}

const val ACID = 0xC1FF00
val swatches = listOf(ACID, 0xFF5700, 0xFF1493, 0x00F5FF, 0xEFFF00, 0xFF00E5, 0x00FF94, 0x8B5CF6)

data class Profile(
    val id: String,
    val name: String = "",
    val value: Int = 100,
    val symbol: Symbol = Symbol.ORIGINAL,
    val color: Int = ACID,
    val favorite: Boolean = false,
    val tuning: Tuning? = null
) {
    init { require(value in 0..200 && color in 0..0xFFFFFF) }
}

fun defaults() = listOf(
    Profile("preset0", favorite = true),
    Profile("preset1", value = 120, symbol = Symbol.VIVID, color = 0xFF5700, favorite = true),
    Profile("preset2", value = 135, symbol = Symbol.GAME, color = 0x00F5FF, favorite = true),
    Profile("preset3", value = 110, symbol = Symbol.CINEMA, color = 0xFF1493),
    Profile("preset4", value = 30, symbol = Symbol.READ, color = 0xEFFF00),
    Profile("preset5", value = 0, symbol = Symbol.MONO, color = 0xA1A1AA)
)

data class LabSettings(
    val levels: List<Int> = List(4) { 100 },
    val matrix: Boolean = false,
    val cells: List<String> = List(9) { if (it % 4 == 0) "1" else "0" },
    val transition: String? = null,
    val image: Int = 0,
    val edits: ColorEdits = ColorEdits()
) {
    init {
        require(levels.size == 4 && levels.all { it in 0..200 })
        require(cells.size == 9 && cells.all { coefficient(it) != null })
        require(transition == null || transition.matches(Regex("[a-zA-Z0-9_-]{1,64}")))
        require(image in 0..6)
    }

    companion object {
        private val numeric = Regex("-?(?:[0-9]+(?:[.,][0-9]*)?|[.,][0-9]+)")
        fun coefficient(text: String): Float? = text.takeIf { it.length <= 6 && it.matches(numeric) }
            ?.replace(',', '.')?.toFloatOrNull()?.takeIf { it in -2f..2f }
    }
}
data class Preferences(
    val theme: Theme = Theme.AMOLED, val accent: Int = ACID,
    val dynamic: Boolean = false, val colors: List<Int> = emptyList(),
    val haptics: Boolean = true, val motion: Boolean = true,
    val access: Access = Access.AUTO, val realtime: Boolean = true,
    val startup: Boolean = false, val boot: Boolean = false,
    val automation: Boolean = false, val lock: Lock = Lock.RESTORE, val exit: Exit = Exit.PREVIOUS,
    val settleMs: Int = 250, val language: String = "",
    val lab: LabSettings = LabSettings(),
    val updates: UpdateOptions = UpdateOptions(),
    val recent: List<Int> = emptyList(), val manualHsl: Hsl? = null,
    val expressiveDesign: Boolean = true,
    val startupChoice: StartupChoice = StartupChoice.LAST,
    val home: HomeLayout = HomeLayout(), val light: LightPlan = LightPlan(),
    val mixer: List<Int> = List(24) { 0 }
)
data class Catalog(
    val profiles: List<Profile> = defaults(),
    val links: Map<String, Link> = emptyMap(),
    val standard: String? = "preset0", val last: String? = null, val manual: String? = null,
    val groups: List<AppGroup> = emptyList()
) {
    val rules by lazy {
        if (groups.isEmpty()) links else buildMap {
            for (g in groups) if (g.profile != null) for (pkg in g.members)
                put(pkg, Link(g.profile, enabled=g.enabled && pkg !in g.muted))
            putAll(links)
        }
    }
    fun find(id: String?) = profiles.find { it.id == id }
    fun remove(id: String) = copy(
        profiles = profiles.filterNot { it.id == id },
        groups = groups.map { if(it.profile == id) it.copy(profile=null) else it },
        links = links.mapValues { (_, rule) -> if (rule.profile == id) rule.copy(profile = null) else rule }
            .filterValues { !it.empty },
        standard = standard?.takeUnless { it == id }, last = last?.takeUnless { it == id },
        manual = manual?.takeUnless { it == id })
}
