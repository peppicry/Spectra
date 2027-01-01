package app.spectra.domain

/** One undo action. Don't overwrite a later assignment, schedule or default. */
internal class ProfileRemoval(book: Catalog, schedule: List<Daily>, private val profile: Profile) {
    private val id = profile.id
    private val position = book.profiles.indexOf(profile)
    private val groups = book.groups.filter { it.profile == id }
    private val removed = book.links.filterValues { it.profile == id }
    private val slots = schedule.filter { it.profile == id }
    private val standard = book.standard == id
    private val last = book.last == id
    private val manual = book.manual == id

    fun restore(book: Catalog, schedule: List<Daily>): Pair<Catalog,List<Daily>> {
        if (book.find(id) != null) return book to schedule
        val restored = book.copy(
            profiles = book.profiles.toMutableList().apply { add(position.coerceAtMost(size),profile) },
            groups = book.groups.map { g -> if (groups.any { it.copy(profile=null) == g }) g.copy(profile=id) else g },
            links = book.links + removed.filter { (pkg, old) ->
                book.links[pkg] == old.copy(profile=null).takeUnless { it.empty }
            },
            standard = book.standard ?: id.takeIf { standard },
            last = book.last ?: id.takeIf { last },
            manual = book.manual ?: id.takeIf { manual })
        val used = schedule.mapTo(hashSetOf()) { it.minute }
        return restored to (schedule + slots.filterNot { it.minute in used }).sortedBy { it.minute }
    }
}
