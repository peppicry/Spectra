package app.spectra.system

import app.spectra.domain.*

/** Evidence of a verified adjustment, scoped to the effective connection and native dim level. */
data class Adjustment(val access: RecoveryAccess, val value: Int, val tuning: Tuning,
                      val base: DisplayBase, val percent: Int) {
    companion object {
        fun from(link: Connection): Adjustment? {
            val route = RecoveryAccess.from(link) ?: return null
            val base = link.colors.base ?: return null
            return Adjustment(route,link.read.value ?: return null,link.colors.tuning,base,link.colors.percent)
        }
    }
}

enum class SessionMode { PAUSE, GAMING, PHOTO, HDR }

/** Before is immutable for the whole session, including overlay edits and an HDR intermission. */
data class Pause(
    val before: Adjustment? = null,
    val restored: Adjustment? = null,
    val mode: SessionMode = SessionMode.PAUSE,
    val until: Long = 0L,
    val suspendedGame: Adjustment? = null,
    // Both endpoints can be ours if Android kills the process between the command and readback.
    val pendingFrom: Adjustment? = null
)

internal fun Adjustment.target(colors: ColorStatus, factor: Int, edits: Tuning): Adjustment? {
    if (factor !in 0..(colors.shellMax ?: 200) || colors.snap(factor) != factor ||
        edits != tuning && !colors.matrix) return null
    return if (colors.relative) copy(value=factor, tuning=edits,
        percent=RelativeSaturation.percent(factor,base.saturation))
    else copy(value=factor, tuning=edits, base=base.copy(saturation=factor))
}
interface AdjustmentStore {
    var last: Adjustment?
    var pause: Pause?
}

enum class PauseResult { HELD, RESTORED, RESUMED, CHANGED, FAILED }
