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

data class Pause(val before: Adjustment? = null, val restored: Adjustment? = null)
interface AdjustmentStore {
    var last: Adjustment?
    var pause: Pause?
}

enum class PauseResult { HELD, RESTORED, RESUMED, CHANGED, FAILED }
