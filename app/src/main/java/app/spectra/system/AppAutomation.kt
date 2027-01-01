package app.spectra.system

import app.spectra.domain.*
import kotlin.math.roundToInt

internal data class AppPlan(
    val target: AppColors,
    val profile: String? = null,
    val owner: String? = null,
    val finish: Boolean = false,
    val duration: Int = 0
)

/** A shell connection may still apply the saturation part of a mixed profile. */
internal fun ColorStatus.project(request: AppColors, origin: Tuning): AppColors =
    request.copy(tuning=if (matrix) request.tuning.effective() else origin)

internal fun Link.colorsAt(catalog: Catalog, origin: AppColors, status: ColorStatus, now: Long, landscape: Boolean) =
    status.project(resolve(catalog.find(profile),origin,layers(now,landscape)),origin.tuning)

/** Only one anonymous outcome is kept in memory. Never include a package, profile or window title. */
internal enum class RuleResult { LIMIT, UNAVAILABLE, UNCONFIRMED, UNSAFE, PAUSED, APPLIED, MATCHED, FAILED }
internal data class RuleDecision(val result: RuleResult, val reading: Int?, val limit: Int? = null)

internal fun ColorStatus.restriction(value: AppColors, approved: (Tuning) -> Boolean): RuleResult? {
    if (relative && shellMax == null) return RuleResult.UNAVAILABLE
    if (value.value > (shellMax ?: 200)) return RuleResult.LIMIT
    if (value.tuning == tuning && value.tuning.neutral) return null
    if (!matrix || base == null) return RuleResult.UNAVAILABLE
    if (!approved(value.tuning)) return RuleResult.UNCONFIRMED
    if (!value.tuning.readable(base) || !value.tuning.readable(base.copy(saturation=value.value)))
        return RuleResult.UNSAFE
    return null
}

internal fun ColorStatus.supports(value: AppColors, approved: (Tuning) -> Boolean) =
    restriction(value,approved) == null

/** A direct A -> B handoff inherits the pre-A display. Never build B on A's matrix. */
internal fun appPlan(
    pkg: String?, locked: Boolean, prefs: Preferences, catalog: Catalog, session: Session?,
    current: AppColors, status: ColorStatus, now: Long, landscape: Boolean,
    scheduled: Profile?, skipped: (RuleResult) -> Unit = {}, approved: (Tuning) -> Boolean
): AppPlan? {
    val origin = session?.let { AppColors(it.baseline,it.beforeColors) } ?: current
    val outgoing = catalog.rules[session?.owner]?.takeIf { it.active(now) }
    fun duration(ms: Int?) = if (prefs.motion) ms ?: 0 else 0
    fun finish() = AppPlan(origin,finish=true)
    if (!prefs.automation) return session?.let { finish() }
    if (locked) {
        if (session == null) return null
        return when (outgoing?.lock ?: prefs.lock) {
            Lock.KEEP -> null
            Lock.RESTORE -> AppPlan(origin,owner=session.owner)
            Lock.NEUTRAL -> AppPlan(origin.copy(value=100.coerceAtMost(status.shellMax ?: 200)),owner=session.owner)
        }
    }
    val configured = catalog.rules[pkg]?.takeIf { it.enabled }
    val link = configured?.takeIf { it.active(now) }
    if (link == null && configured != null) skipped(RuleResult.PAUSED)
    if (link != null) {
        val base = catalog.find(link.profile)
        val target = link.colorsAt(catalog,origin,status,now,landscape)
        val issue = status.restriction(target,approved)
        if (issue == null) {
            val label = base?.id?.takeIf { target == AppColors(base.value,base.tuning ?: origin.tuning) }
            return AppPlan(target,label,pkg,duration=duration(link.enterMs))
        }
        skipped(issue)
        // Never start an untested matrix or leave the previous app's colors on this app.
        if (scheduled == null) return session?.let { finish() }
    }
    if (session == null) return null
    val exit = outgoing?.exit ?: prefs.exit
    val next = scheduled ?: catalog.find(catalog.standard)?.takeIf { exit == Exit.DEFAULT }
    val target = when {
        next != null -> status.project(AppColors(next.value,next.tuning ?: origin.tuning),origin.tuning)
        exit == Exit.NEUTRAL -> origin.copy(value=100)
        else -> origin
    }
    if (!status.supports(target,approved)) return finish()
    return AppPlan(target,next?.id,finish=true,duration=duration(outgoing?.leaveMs))
}

/** Bounded, absolute steps. Filters and custom matrices switch only at a verified endpoint. */
internal data class AppFade(val start: AppColors, val end: AppColors, val count: Int) {
    init { require(count in 1..6) }
    fun frame(step: Int): AppColors {
        require(step in 1..count)
        if (step == count) return end
        val ratio = step.toFloat() / count
        fun mix(a: Int,b: Int) = (a + (b-a)*ratio).roundToInt()
        val a = start.tuning
        val b = end.tuning
        val fields = Parameter.entries.filterNot { it == Parameter.FILTER || it == Parameter.AMOUNT }
            .associateWith {
                if (it == Parameter.HUE) interpolateHue(start[it],end[it],step.toDouble()/count)
                else mix(start[it],end[it])
            }
        val colors = Link(changes=mapOf(Variant.BASE to fields)).resolve(null,start,listOf(Variant.BASE))
        if (a.mix != b.mix || a.edits.effect == Effect.NEGATIVE || b.edits.effect == Effect.NEGATIVE)
            return colors.copy(tuning = a)
        val from = a.edits
        val to = b.edits
        val amount = when {
            from.effect == to.effect -> mix(from.amount,to.amount)
            from.effect == Effect.NONE -> mix(0,to.amount)
            to.effect == Effect.NONE -> mix(from.amount,0)
            else -> return colors.copy(tuning=a)
        }
        val effect = if (from.effect == Effect.NONE) to.effect else from.effect
        return colors.copy(tuning=colors.tuning.copy(edits=colors.tuning.edits.copy(effect=effect,amount=amount)))
    }
}

internal fun fadeSteps(duration: Int, latency: Long): Int =
    (duration / (latency + 150L).coerceAtLeast(450L)).toInt().coerceIn(1,6)
