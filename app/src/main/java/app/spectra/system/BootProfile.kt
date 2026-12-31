package app.spectra.system

import app.spectra.data.Records
import app.spectra.domain.Access
import app.spectra.domain.Problem
import app.spectra.domain.Profile
import app.spectra.domain.StartupChoice
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal const val BOOT_WINDOW_MS = 180_000L

private fun Records.preferredProfile() = when (prefs.startupChoice) {
    StartupChoice.LAST -> catalog.find(catalog.last)
    StartupChoice.MANUAL -> catalog.find(catalog.manual) ?: catalog.find(catalog.standard)
    StartupChoice.STANDARD -> catalog.find(catalog.standard)
}

internal fun ColorStatus.profileTuning(profile: Profile) =
    if (relative && !matrix) tuning else profile.tuning?.effective()

internal fun Records.bootProfile(): Profile? {
    if (!ready || !prefs.boot || prefs.access == Access.DEMO) return null
    return preferredProfile() ?: catalog.find(catalog.standard)
}

internal fun Records.startupProfile(display: DisplayState): Profile? {
    if (!prefs.startup) return null
    val profile = preferredProfile() ?: return null
    // Opening the app in the local fallback must not retire a real boot request.
    if (prefs.boot && prefs.access != Access.DEMO && !display.canRestore(profile)) return null
    return profile
}

internal fun DisplayState.canRestore(profile: Profile) =
    connection.online && !connection.local && connection.usable && identified != null &&
        !applying && !inspecting && trialSeconds == 0 &&
        profile.value <= (colors.shellMax ?: 200) &&
        (profile.tuning == null || colors.profileTuning(profile) == colors.tuning || colors.matrix)

/** One boot only. Binder/permission callbacks publish through the normal connection flow.
 * The sparse probes cover a missed callback or a service that is still starting up. */
internal class BootProfileRestore(
    private val records: StateFlow<Records>,
    private val controller: DisplayController,
    private val elapsed: () -> Long,
    private val connect: suspend (Access, () -> Boolean) -> Unit
) {
    suspend fun run(profile: Profile, mode: Access, until: Long): Boolean {
        fun pending() = elapsed() < until && !controller.bootFinished.value &&
            records.value.let { it.prefs.access == mode && it.bootProfile() == profile }
        fun needsAccess() = pending() && !controller.state.value.canRestore(profile)
        val wake = combine(records, controller.state, controller.bootFinished) { _, _, _ -> !needsAccess() }
        val delays = longArrayOf(5_000, 10_000, 30_000, 60_000)
        var probes = 0
        while (pending()) {
            if (controller.state.value.canRestore(profile)) {
                controller.restoreOnBoot(profile, ::pending)?.let { return it }
                continue
            }
            connect(mode, ::needsAccess)
            if (!needsAccess()) continue
            val link = controller.state.value.connection
            val retry = mode != Access.ROOT && link.problem != Problem.PERMISSION && link.problem != Problem.DENIED &&
                (!link.online || link.read.value == null && link.read.problem != Problem.FILTER)
            val remaining = until - elapsed()
            val wait = if (retry) minOf(remaining, delays.getOrNull(probes++) ?: remaining) else remaining
            withTimeoutOrNull(wait) { wake.first { it } }
        }
        return false
    }
}
