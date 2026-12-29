package app.spectra.domain

data class Session(val baseline: Int, val owned: Int,
    val beforeColors: Tuning = Tuning(), val ownedColors: Tuning = Tuning(),
    val owner: String? = null, val inFlight: AppColors? = null) {
    fun reconcile(actual: AppColors): Session? = when {
        actual.value == owned && actual.tuning == ownedColors -> copy(inFlight=null)
        actual == inFlight -> copy(owned=actual.value,ownedColors=actual.tuning,inFlight=null)
        else -> null
    }
}
data class Plan(val value: Int, val profile: String? = null, val done: Boolean = false)

object Automation {
    fun target(packageName: String?, locked: Boolean, prefs: Preferences, catalog: Catalog,
               session: Session?): Plan? {
        val link = catalog.links[packageName]
        val profile = link?.takeIf { it.enabled }?.let { catalog.find(it.profile) }
        if (prefs.automation && locked) {
            if (session == null) return null
            return when (prefs.lock) {
                Lock.KEEP -> null
                Lock.NEUTRAL -> Plan(100)
                Lock.RESTORE -> Plan(session.baseline)
            }
        }
        if (prefs.automation && profile != null) return Plan(profile.value, profile.id)
        if (session == null) return null
        if (!prefs.automation) return Plan(session.baseline, done = true)
        val fallback = catalog.find(catalog.standard)
        return when (prefs.exit) {
            Exit.PREVIOUS -> Plan(session.baseline, done = true)
            Exit.NEUTRAL -> Plan(100, done = true)
            Exit.DEFAULT -> Plan(fallback?.value ?: session.baseline, fallback?.id, true)
        }
    }
}
