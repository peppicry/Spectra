package app.spectra.system

import app.spectra.domain.*

enum class ColorSource { OBSERVED, MANUAL, PROFILE, APP, AUTOMATIC, LIGHT, PIN, RESTORE, HISTORY }
data class ColorPoint(val adjustment: Adjustment, val source: ColorSource,
                      val time: Long = System.currentTimeMillis())
data class ColorTimeline(val points: List<ColorPoint> = emptyList(), val index: Int = -1,
                         private val drag: Long? = null) {
    val current get() = points.getOrNull(index)?.adjustment
    fun move(to: Int) = copy(index=to,drag=null)
    fun record(before: Adjustment?, after: Adjustment?, source: ColorSource, gesture: Long? = null): ColorTimeline {
        if (before == null || after == null || before.access != after.access || before == after) return this
        // Never join snapshots across an outside change or an access switch.
        val trail = when {
            current != before -> listOf(ColorPoint(before,ColorSource.OBSERVED))
            gesture != null && drag == gesture -> points.take(index)
            else -> points.take(index+1)
        }
        val duplicate = trail.lastOrNull()?.adjustment == after
        val next = (if (duplicate) trail else trail + ColorPoint(after,source)).takeLast(32)
        return ColorTimeline(next,next.lastIndex,gesture.takeUnless { duplicate })
    }
}
