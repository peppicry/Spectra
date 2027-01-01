package app.spectra.domain

enum class HomeBlock { PHOTO, ADJUST, COLORS, FAVORITES, TOOLS, CHANNELS, INSPECTOR }
data class HomeLayout(
    val order: List<HomeBlock> = HomeBlock.entries.toList(),
    val hidden: Set<HomeBlock> = setOf(HomeBlock.CHANNELS,HomeBlock.INSPECTOR),
    val compact: Boolean = false
) : java.io.Serializable {
    init { require(order.size == HomeBlock.entries.size && order.distinct().size == order.size &&
        HomeBlock.ADJUST !in hidden) }
    fun move(block: HomeBlock, to: Int): HomeLayout {
        val next = order.toMutableList()
        next.remove(block)
        next.add(to.coerceIn(0,next.size),block)
        return copy(order = next)
    }
}

data class AppGroup(val id: String, val name: String, val profile: String?,
                    val members: Set<String>, val muted: Set<String> = emptySet(), val enabled: Boolean = true) {
    init {
        require(id.matches(Regex("[a-zA-Z0-9_-]{1,64}")))
        require(name.isNotBlank() && name.length <= 48 && name.none(Char::isISOControl))
        require(members.containsAll(muted))
    }
}

// Membership is independent of private app rules. Removing a private rule reveals the group.
fun Catalog.groupFor(pkg: String) = groups.firstOrNull { pkg in it.members }
fun Catalog.putGroup(group: AppGroup): Catalog {
    val others = groups.filterNot { it.id == group.id }
    require(others.none { it.name.equals(group.name,true) || it.members.any(group.members::contains) })
    return copy(groups = others + group)
}
fun Catalog.toggleMember(pkg: String, on: Boolean): Catalog {
    links[pkg]?.let { return setLink(pkg,it.copy(enabled=on,pauseUntil=0)) }
    val g = groupFor(pkg) ?: return this
    return if (!g.enabled) this else putGroup(g.copy(muted=if (on) g.muted-pkg else g.muted+pkg))
}

enum class LightBand { LOW, ROOM, SUN }
data class LightPlan(val profiles: List<String?> = List(3) { null }, val low: Int = 40, val high: Int = 800) {
    init {
        require(profiles.size == 3 && profiles.all { it == null || it.matches(Regex("[a-zA-Z0-9_-]{1,64}")) })
        require(low in 5..200 && high in 300..5000)
    }
    fun band(lux: Float, last: LightBand?): LightBand {
        require(lux.isFinite() && lux >= 0)
        return when {
            lux < low * when(last) { null -> 1f; LightBand.LOW -> 1.15f; else -> .85f } -> LightBand.LOW
            lux >= high * when(last) { null -> 1f; LightBand.SUN -> .85f; else -> 1.15f } -> LightBand.SUN
            else -> LightBand.ROOM
        }
    }
}
