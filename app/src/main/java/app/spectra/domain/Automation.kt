package app.spectra.domain

/** inFlight describes the destination, while owner and owned describe the last committed frame. */
data class Session(val baseline: Int, val owned: Int,
    val beforeColors: Tuning = Tuning(), val ownedColors: Tuning = Tuning(),
    val owner: String? = null, val inFlight: AppColors? = null,
    val incomingOwner: String? = null, val finishing: Boolean = false) {
    fun checkpoint(frame: AppColors, destination: String?, finish: Boolean) =
        copy(inFlight=frame,incomingOwner=destination,finishing=finish)

    fun completedExit(actual: AppColors) = finishing && actual == inFlight

    fun reconcile(actual: AppColors): Session? = when {
        completedExit(actual) -> null
        actual.value == owned && actual.tuning == ownedColors ->
            copy(inFlight=null,incomingOwner=null,finishing=false)
        actual == inFlight -> copy(owned=actual.value,ownedColors=actual.tuning,owner=incomingOwner ?: owner,
            inFlight=null,incomingOwner=null,finishing=false)
        else -> null
    }
}
