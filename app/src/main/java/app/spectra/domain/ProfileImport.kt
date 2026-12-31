package app.spectra.domain

/** The selected backup and the local slots reviewed by the user form a single import. */
internal class ProfileImport(val incoming: Catalog, val schedule: List<Daily>) {
    private val ids = incoming.profiles.mapTo(hashSetOf()) { it.id }
    val missing = schedule.filterNot { it.profile in ids }
    val kept = schedule.size - missing.size

    /** Missing slots require an explicit choice. A null destination removes just that slot. */
    fun resolve(current: List<Daily>, replacements: Map<Int,String?>): List<Daily> {
        require(current == schedule)
        require(replacements.keys == missing.mapTo(hashSetOf()) { it.minute })
        return current.mapNotNull { slot ->
            if (slot.profile in ids) slot else replacements[slot.minute]?.let { id ->
                require(id in ids)
                slot.copy(profile=id)
            }
        }
    }
}
