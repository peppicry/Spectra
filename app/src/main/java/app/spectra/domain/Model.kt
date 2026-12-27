package app.spectra.domain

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
    val favorite: Boolean = false
) {
    init { require(value in 0..200 && color in 0..0xFFFFFF) }
}

fun defaults() = Symbol.entries.mapIndexed { i, icon ->
    Profile("preset$i", value = listOf(100,120,135,110,30,0)[i], symbol = icon,
        color = listOf(ACID,0xFF5700,0x00F5FF,0xFF1493,0xEFFF00,0xA1A1AA)[i], favorite = i < 3)
}

data class Link(val profile: String, val enabled: Boolean = true)
data class Preferences(
    val theme: Theme = Theme.AMOLED, val accent: Int = ACID,
    val dynamic: Boolean = false, val colors: List<Int> = emptyList(),
    val haptics: Boolean = true, val motion: Boolean = true,
    val access: Access = Access.AUTO, val realtime: Boolean = false,
    val startup: Boolean = false, val boot: Boolean = false,
    val automation: Boolean = false, val lock: Lock = Lock.RESTORE, val exit: Exit = Exit.PREVIOUS,
    val settleMs: Int = 250, val language: String = ""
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
