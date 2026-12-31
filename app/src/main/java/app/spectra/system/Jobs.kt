package app.spectra.system

/** All jobs in the application's default JobScheduler namespace must have distinct IDs. */
internal object Jobs {
    const val UPDATE = 52210
    const val BOOT = 52212
    const val RECOVERY = 52213
    const val DAILY = 52214
}
