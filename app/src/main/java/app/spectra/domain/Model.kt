package app.spectra.domain

import app.spectra.updates.UpdateOptions

enum class Access { AUTO, SYSTEM, ROOT, SHIZUKU, DEMO }
enum class Theme { SYSTEM, LIGHT, DARK, AMOLED }
enum class Exit { PREVIOUS, DEFAULT, NEUTRAL }
enum class Lock { KEEP, RESTORE, NEUTRAL }
enum class Symbol { ORIGINAL, VIVID, GAME, CINEMA, READ, MONO }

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

fun defaults() = Symbol.entries.mapIndexed { i, icon ->
    Profile("preset$i", value = listOf(100,120,135,110,30,0)[i], symbol = icon,
        color = listOf(ACID,0xFF5700,0x00F5FF,0xFF1493,0xEFFF00,0xA1A1AA)[i], favorite = i < 3)
}

data class Link(val profile: String, val enabled: Boolean = true)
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
    val access: Access = Access.AUTO, val realtime: Boolean = false,
    val startup: Boolean = false, val boot: Boolean = false,
    val automation: Boolean = false, val lock: Lock = Lock.RESTORE, val exit: Exit = Exit.PREVIOUS,
    val settleMs: Int = 250, val language: String = "",
    val lab: LabSettings = LabSettings(),
    val updates: UpdateOptions = UpdateOptions(),
    val recent: List<Int> = emptyList(), val manualHsl: Hsl? = null
)
data class Catalog(
    val profiles: List<Profile> = defaults(),
    val links: Map<String, Link> = emptyMap(),
    val standard: String? = "preset0", val last: String? = null
) {
    fun find(id: String?) = profiles.find { it.id == id }
    fun remove(id: String) = copy(
        profiles = profiles.filterNot { it.id == id }, links = links.filterValues { it.profile != id },
        standard = standard?.takeUnless { it == id }, last = last?.takeUnless { it == id })
}
