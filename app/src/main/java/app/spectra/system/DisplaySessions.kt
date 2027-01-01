package app.spectra.system

import app.spectra.domain.*
import kotlinx.coroutines.flow.*

/** Operations are serialized by DisplayController's normal display lock. The session itself
 * is device-local. A backup must never authorize restoring an adjustment on another phone. */
internal class DisplaySessions(
    private val store: AdjustmentStore?,
    private val approved: (Tuning) -> Boolean,
    private val current: () -> DisplayState,
    private val write: suspend (Adjustment, Adjustment) -> Boolean,
    private val resumeFade: suspend (Adjustment, Adjustment) -> Boolean
) {
    private val active = MutableStateFlow(store?.pause)
    val session = active.asStateFlow()
    private val held = MutableStateFlow(active.value != null)
    val paused = held.asStateFlow()

    private fun save(next: Pause?) {
        requireNotNull(store).pause = next
        active.value = next
        held.value = next != null
    }

    private fun clear(result: PauseResult): PauseResult {
        save(null)
        return result
    }

    private suspend fun transition(from: Adjustment, to: Adjustment, next: Pause?): Boolean {
        val old = active.value
        // Commit the recovery endpoints before starting a write. If the readback is lost,
        // leave both endpoints available for a later explicit resume.
        if (next != null) save(next.copy(pendingFrom=from))
        if (!write(from,to)) {
            val now = Adjustment.from(current().connection)
            if (next != null && (now == from || current().issue == Problem.EXTERNAL)) save(old)
            return false
        }
        save(next)
        return true
    }

    suspend fun game(reference: Adjustment, value: Int, tuning: Tuning, until: Long,
                     expected: Pause?): Boolean {
        if (store == null || expected != active.value || expected != null &&
            (expected.mode != SessionMode.GAMING || expected.restored != reference)) return false
        val d = current()
        if (reference != Adjustment.from(d.connection) || !d.connection.usable ||
            !approved(reference.tuning) || !approved(tuning)) return false
        val target = reference.target(d.colors,value,tuning) ?: return false
        val next = Pause(expected?.before ?: reference,target,SessionMode.GAMING,until)
        return transition(reference,target,next)
    }

    suspend fun protect(mode: SessionMode, original: Int?): PauseResult {
        val old = active.value
        if (store == null || mode == SessionMode.GAMING ||
            old != null && !(mode == SessionMode.HDR && old.mode == SessionMode.GAMING))
            return PauseResult.FAILED
        val d = current()
        val stamp = Adjustment.from(d.connection)
        if (old != null && (stamp == null || stamp != old.restored)) return PauseResult.FAILED
        if (stamp == null || !d.connection.usable || stamp != store.last && old == null) {
            if (mode != SessionMode.PAUSE && (stamp == null || !d.connection.usable)) return PauseResult.FAILED
            save(Pause(mode=mode))
            return PauseResult.HELD
        }
        // Shell can undo only the reduction relative to the actual system baseline.
        val factor = if (d.colors.relative && mode != SessionMode.PAUSE) stamp.base.saturation
            else original ?: old?.before?.value ?: stamp.value
        val target = stamp.target(d.colors,factor,Tuning()) ?: return PauseResult.FAILED
        val next = Pause(old?.before ?: stamp,target,mode,old?.until ?: 0L,old?.restored)
        return if (transition(stamp,target,next)) PauseResult.RESTORED else PauseResult.FAILED
    }

    suspend fun end(discard: Boolean, now: Long): PauseResult {
        val previous = active.value ?: return PauseResult.FAILED
        if (discard || previous.restored == null) return clear(PauseResult.RESUMED)
        val d = current()
        val stamp = Adjustment.from(d.connection) ?: return PauseResult.FAILED
        if (!d.connection.usable || stamp.access != previous.restored.access) return PauseResult.FAILED
        if (stamp != previous.restored && stamp != previous.pendingFrom) return clear(PauseResult.CHANGED)
        val game = previous.suspendedGame?.takeIf { previous.until == 0L || now < previous.until }
        val prior = game ?: previous.before ?: return PauseResult.FAILED
        if (!approved(prior.tuning)) {
            // An intermediate animation frame must not become a reusable approved profile.
            if (!resumeFade(prior,stamp)) return PauseResult.FAILED
            return clear(PauseResult.RESUMED)
        }
        if (stamp.target(d.colors,prior.value,prior.tuning) != prior) return PauseResult.FAILED
        val next = game?.let { Pause(previous.before,it,SessionMode.GAMING,previous.until) }
        if (transition(stamp,prior,next)) return PauseResult.RESUMED
        if (current().issue == Problem.EXTERNAL) return clear(PauseResult.CHANGED)
        return PauseResult.FAILED
    }
}
