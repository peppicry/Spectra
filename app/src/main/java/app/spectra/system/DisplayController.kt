package app.spectra.system

import app.spectra.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

data class DisplayState(
    val connection: Connection = Connection(busy = true),
    val selected: Int = 100, val requested: Int? = null, val confirmed: Int? = null,
    val previous: Int? = null, val active: String? = null, val applying: Boolean = false,
    val issue: Problem = Problem.NONE, val uncertain: Int? = null,
    val trialSeconds: Int = 0,
    val inspecting: Boolean = false, val checkedAt: Long? = null,
    val saturationWrite: Write = Write.UNKNOWN, val previousRestore: Write = Write.UNKNOWN
) {
    val identified get() = connection.read.value
    val current get() = if (connection.local) confirmed ?: 100 else identified ?: uncertain ?: confirmed
    val colors get() = connection.colors
}

class DisplayController(
    private val scope: CoroutineScope,
    private val capture: suspend (Int) -> Unit,
    private val onApplied: suspend (String) -> Unit,
    private val journal: ColorStore? = null,
    private val user: Int = 0,
    private val profileColors: (String) -> Tuning? = { null },
    private val cancelBoot: () -> Unit = {},
    private val manualChange: () -> Unit = {},
    private val onAutoApplied: suspend (String) -> Unit = onApplied,
    private val onHistoryFailure: () -> Unit = {},
    private val onResumeFade: suspend (Adjustment, Adjustment) -> Unit = { _,_ -> },
    private val auxiliary: (suspend (Connection,Transport) -> ShellColors?)? = null,
    private val factory: (Access) -> Transport = {
        when (it) {
            Access.ROOT -> RootAccess()
            Access.SYSTEM -> SystemAccess()
            Access.DEMO -> Demo
            else -> ShizukuAccess()
        }
    }
) {
    private val changes = MutableStateFlow(DisplayState())
    val state = changes.asStateFlow()
    private val receipts = journal as? AdjustmentStore
    private val sessions = DisplaySessions(receipts, { journal?.approved(it) == true },
        { state.value }, ::writeSession, ::resumeInterruptedFade)
    val session = sessions.session
    val paused = sessions.paused
    private val held get() = paused
    private val pin = MutableStateFlow<String?>(null)
    val pinned = pin.asStateFlow()
    private val trail = MutableStateFlow(ColorTimeline())
    val timeline = trail.asStateFlow()
    private val origin = MutableStateFlow(ColorSource.OBSERVED)
    val source = origin.asStateFlow()
    private val gesture = AtomicLong()
    private var trialStart: Adjustment? = null
    fun releasePin() { pin.value = null }
    suspend fun pinProfile(profile: Profile) = applyChecked(profile.value,profile.id,null,profile.tuning,null,
        false,null,null,ColorSource.PIN)

    suspend fun recall(index: Int, snapshot: ColorTimeline): Boolean {
        supersedeBoot()
        stopRealtime()
        return lock.withLock {
            val current = snapshot.current ?: return@withLock false
            val target = snapshot.points.getOrNull(index)?.adjustment ?: return@withLock false
            if (snapshot !== trail.value || held.value || target.access != current.access ||
                current != Adjustment.from(state.value.connection) || trialOrigin != null ||
                state.value.colors.snap(target.value) != target.value) return@withLock false
            val ok = perform(target.value,null,generation.get(),null,current.value,target.tuning,current.tuning,
                sourceHint=ColorSource.HISTORY, reference=current)
            if (ok) {
                trail.value = snapshot.move(index)
                changes.update { it.copy(selected=target.value) }
            }
            ok
        }
    }
    private val history = MutableStateFlow<List<DisplayEvent>>(emptyList())
    val events = history.asStateFlow()
    private fun record(kind: EventKind, value: Int? = null) {
        val event = DisplayEvent(System.currentTimeMillis(),kind,value)
        history.update { listOf(event) + it.take(19) }
    }
    private val lock = Mutex()
    // A boot request is valid only until the first newer adjustment in this process.
    // Connection probes and read-only diagnostics do not supersede it.
    private val bootClosed = MutableStateFlow(false)
    internal val bootFinished = bootClosed.asStateFlow()
    private fun supersedeBoot() {
        if (bootClosed.compareAndSet(false,true)) cancelBoot()
    }
    private val generation = AtomicLong()
    private val sequence = AtomicLong()
    private var transport: Transport = Demo
    private var countdown: Job? = null
    private var trialOrigin: Tuning? = null
    private val pipeline get() = transport as? ColorPipeline
    private fun port(mode: Access): Transport {
        val raw = factory(mode)
        return if (raw is ColorPort && journal != null) ColorPipeline(raw,raw,journal,user,auxiliary) else raw
    }
    private fun Connection.observed(r: Reading) = copy(read = r,colors = pipeline?.status ?: colors)
    @Volatile private var realtimeBase: Int? = null
    private data class Request(val value: Int, val token: Long, val epoch: Long, val baseline: Int?, val gesture: Long)
    private val latest = Channel<Request>(Channel.CONFLATED)

    init {
        scope.launch {
            for (item in latest) {
                lock.withLock {
                    if (item.epoch == generation.get() && item.token == sequence.get()) {
                        perform(item.value, null, item.epoch, item.baseline, drag=item.gesture)
                    }
                }
                delay(100)
            }
        }
    }

    fun disconnect() {
        releasePin()
        origin.value = ColorSource.OBSERVED
        countdown?.cancel()
        generation.incrementAndGet()
        sequence.incrementAndGet()
        changes.update { it.copy(connection = it.connection.copy(online = false, busy = false, readAttempt = 0,
            recoveryPending = it.connection.recoveryPending || it.trialSeconds > 0,
            read = Reading(), write = Write.UNKNOWN, problem = Problem.LOST), applying = false,
            active = null, issue = Problem.LOST, trialSeconds = 0, inspecting = false,
            saturationWrite = Write.UNKNOWN, previousRestore = Write.UNKNOWN) }
        record(EventKind.LOST)
    }

    /** Called under the display lock. Rebuild only the active Shizuku route, without running
     * connect(), starting su, asking for permission or replaying a display change. */
    private suspend fun recoverReading(failed: Connection, epoch: Long): Connection {
        if (!failed.online || failed.local || failed.read.value != null || failed.recoveryPending ||
            generation.get() != epoch || state.value.trialSeconds > 0 || journal?.hasPending == true) return failed

        fun unavailable(problem: Problem) = Connection(failed.method,problem = problem,
            canRequest = problem == Problem.PERMISSION)
        suspend fun checkAccess(route: Transport) = try { route.accessIssue() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { Problem.LOST }
        if (failed.uid == null || failed.method != Access.SYSTEM && failed.method != Access.SHIZUKU)
            return checkAccess(transport)?.let(::unavailable) ?: failed

        var last = failed
        val initial = state.value.connection
        try {
            return withTimeoutOrNull(7_500L) {
                val issue = checkAccess(transport)
                if (issue == Problem.PERMISSION || issue == Problem.WRONG_UID)
                    return@withTimeoutOrNull unavailable(issue)
                if (generation.get() != epoch) return@withTimeoutOrNull failed
                if (issue != null) last = unavailable(issue)
                record(EventKind.READ_RETRY)
                for ((index, pause) in READ_RETRY_DELAYS.withIndex()) {
                    if (generation.get() != epoch) break
                    changes.update { d ->
                        if (generation.get() != epoch) d
                        else d.copy(connection = failed.copy(busy = true, readAttempt = index + 1))
                    }
                    delay(pause)
                    if (generation.get() != epoch || journal?.hasPending == true) break
                    val candidate = port(failed.method)
                    val found = safely {
                        if (candidate is ColorPipeline) candidate.probe(readOnly = true) else candidate.probe()
                    } ?: continue
                    if (generation.get() != epoch) break
                    if (!found.online) {
                        last = unavailable(found.problem)
                        if (found.problem == Problem.PERMISSION || found.problem == Problem.WRONG_UID ||
                            found.problem == Problem.NO_COMPOSITOR) break
                        continue
                    }
                    if (found.uid != failed.uid || found.method != failed.method)
                        return@withTimeoutOrNull unavailable(Problem.LOST)
                    if (found.recoveryPending || journal?.hasPending == true) break
                    val changed = checkAccess(candidate)
                    if (changed != null) {
                        last = unavailable(changed)
                        if (changed == Problem.PERMISSION || changed == Problem.WRONG_UID) break
                        continue
                    }
                    last = found.copy(write = failed.write)
                    if (found.read.value != null && generation.get() == epoch) {
                        transport = candidate
                        record(EventKind.READ_RECOVERED,found.read.value)
                        break
                    }
                }
                last
            } ?: last
        } finally {
            changes.update { d ->
                if (d.connection.readAttempt == 0 || generation.get() != epoch) d
                else d.copy(connection = initial)
            }
        }
    }

    /** Inspect the current access method. Never run a rollback or request a new permission. */
    suspend fun inspect(): Boolean {
        if (!lock.tryLock()) return false
        val epoch = generation.get()
        try {
            val old = state.value
            val link = old.connection
            if (link.busy || old.applying || old.trialSeconds > 0) return false
            changes.update { it.copy(inspecting = true) }
            val result = if (link.online && !link.local) safely {
                pipeline?.inspect() ?: transport.read()
            } else null
            val actual = recoverReading(link.observed(result ?: Reading()),epoch)
            if (generation.get() != epoch) return false
            val read = actual.read
            val lost = link.online && !actual.online
            if (lost || !link.local && read.value != null &&
                (read.value != old.identified || actual.colors.tuning != old.colors.tuning)) {
                releasePin()
                origin.value = ColorSource.OBSERVED
            }
            changes.update {
                if (generation.get() != epoch) return@update it
                val follow = it.selected == (old.current ?: 100) && read.value != null
                it.copy(connection=actual, checkedAt=System.currentTimeMillis(),
                    issue=if (read.value != null && (it.issue == Problem.FILTER || it.issue == Problem.UNREADABLE))
                        Problem.NONE else it.issue,
                    active=it.active.takeIf { !lost && (link.local ||
                        read.value != null && read.value == old.identified && actual.colors.tuning == old.colors.tuning) },
                    saturationWrite=if (lost) Write.UNKNOWN else it.saturationWrite,
                    previousRestore=if (lost) Write.UNKNOWN else it.previousRestore,
                    selected=if (follow) actual.colors.snap(requireNotNull(read.value)) else it.selected)
            }
            if (lost) record(EventKind.LOST)
            if (link.online && read.value == null) record(EventKind.READ_FAILED)
            return read.value != null
        } finally {
            changes.update { it.copy(inspecting=false) }
            lock.unlock()
        }
    }

    suspend fun connect(mode: Access, tryRoot: Boolean = false, recoveryOnly: Boolean = false,
                        serviceEvent: Boolean = false, bootPending: (() -> Boolean)? = null) = lock.withLock {
        // A duplicate provider callback must not cancel an in-progress display test.
        if (serviceEvent) {
            val current = state.value
            if (current.trialSeconds > 0) return@withLock
            // Startup, a manual retry and the provider can observe the same new session.
            if (current.connection.online && current.connection.usable && journal?.hasPending != true &&
                current.connection.method in listOf(Access.SYSTEM, Access.SHIZUKU) &&
                safely { transport.accessIssue() == null } == true) return@withLock
        }
        if (bootPending != null && (bootClosed.value || !bootPending())) return@withLock
        if (recoveryOnly && (state.value.trialSeconds > 0 || journal?.hasPending != true)) return@withLock
        if (state.value.checkedAt != null) record(EventKind.RECONNECT)
        val prior = state.value
        val reuseRoot = prior.connection.let { it.online && it.method == Access.ROOT }
        val epoch = generation.incrementAndGet()
        sequence.incrementAndGet()
        changes.update { it.copy(connection = it.connection.copy(busy = true), applying = false) }
        try {
            if (epoch != generation.get()) return@withLock
            val origin = journal?.recoveryAccess
            // Preserve explicit choices, including Demo. Auto can retry the original route.
            val route = if (mode == Access.AUTO && origin != null) origin.method else mode
            var candidate = port(route)
            var found = safely { candidate.probe() } ?: Connection(mode, problem = Problem.LOST)
            if (route == Access.AUTO && (tryRoot || reuseRoot) && (!found.online || found.uid == 2000)) {
                val root = port(Access.ROOT)
                val result = safely { root.probe() }
                if (result?.online == true) { candidate = root; found = result }
            }
            if (mode == Access.AUTO && !found.online) {
                candidate = Demo
                found = Demo.probe().copy(problem = found.problem, canRequest = found.canRequest)
            }
            if (epoch != generation.get()) return@withLock
            transport = candidate
            realtimeBase = null
            countdown?.cancel()
            trialOrigin = null
            val interrupted = journal?.trialBase
            if (origin != null && !origin.matches(found)) {
                found = found.copy(recoveryPending=true,problem=if (found.online) Problem.WRONG_UID else found.problem)
            } else if (journal?.pendingChange != null && found.colors.matrix) {
                val backend = candidate as ColorPipeline
                val recovered = safely { backend.rollback() }
                found = found.observed(recovered ?: Reading(problem=Problem.FILTER))
            } else if (interrupted != null && found.colors.matrix) {
                val backend = candidate as ColorPipeline
                val recovered = safely {
                    if (journal.owned != null) backend.setTuning(interrupted,restoring=true)
                    val read = backend.read()
                    check(read.value != null && (journal.owned == null || backend.status.tuning == interrupted))
                    journal.finishTrial()
                    found.observed(read)
                }
                found = recovered ?: found.copy(problem = Problem.MISMATCH,read = Reading(problem=Problem.FILTER))
            }
            if (generation.get() != epoch) return@withLock
            if (journal?.hasPending == true) {
                found = found.copy(recoveryPending=true,problem=if (found.online && found.problem == Problem.NONE)
                    Problem.MISMATCH else found.problem)
            }
            if (!recoveryOnly) found = recoverReading(found,epoch)
            if (generation.get() != epoch) return@withLock
            changes.update { old ->
                if (generation.get() != epoch) return@update old
                val same = prior.connection.method == found.method && prior.connection.uid == found.uid
                val keep = same && found.colors.tuning == prior.colors.tuning &&
                    (found.local || found.read.value != null && found.read.value == old.confirmed)
                // A new connection can read successfully after a refused command. Never
                // report the refusal as a property of that new session, or infer write access.
                if (!keep && !recoveryOnly) { releasePin(); this@DisplayController.origin.value=ColorSource.OBSERVED }
                val resetFailure = !serviceEvent && prior.connection.write == Write.REFUSED && found.online && found.usable
                val status = if (keep && found.online && !resetFailure) found.copy(write = prior.connection.write) else found
                val draft = old.selected != prior.selected || same && old.selected != prior.current &&
                    (prior.current != null || old.selected != 100)
                DisplayState(status, selected = status.colors.snap(if (draft) old.selected else found.read.value ?: old.selected),
                    confirmed = old.confirmed.takeIf { same }, previous = old.previous.takeIf { same },
                    active = old.active.takeIf { keep }, requested = old.requested.takeIf { same },
                    uncertain = old.uncertain.takeIf { same && found.read.value == null },
                    checkedAt = System.currentTimeMillis(),
                    saturationWrite = if (same && found.online && !resetFailure) old.saturationWrite else Write.UNKNOWN,
                    previousRestore = if (same && found.online && !resetFailure) old.previousRestore else Write.UNKNOWN)
            }
            record(when {
                found.online && found.sessionRenewed -> EventKind.SESSION_RENEWED
                found.online -> EventKind.CONNECTED
                found.problem == Problem.SESSION_EXPIRED -> EventKind.SESSION_EXPIRED
                found.problem == Problem.SESSION_TIMEOUT -> EventKind.SESSION_TIMEOUT
                found.local && found.problem == Problem.NONE -> EventKind.DEMO
                else -> EventKind.OFFLINE
            })
            if (found.online && found.read.value == null) record(EventKind.READ_FAILED)
        } finally {
            if (generation.get() == epoch) changes.update {
                if (!it.connection.busy) it else it.copy(connection=Connection(mode,problem=Problem.LOST))
            }
        }
    }

    fun select(request: Int, live: Boolean) {
        require(request in 0..200)
        if (held.value) return
        supersedeBoot()
        val value = state.value.colors.snap(request)
        changes.update { it.copy(selected = value) }
        if (!live || !state.value.connection.usable) return
        if (realtimeBase == null) realtimeBase = state.value.current
        latest.trySend(Request(value, sequence.incrementAndGet(), generation.get(), realtimeBase, gesture.get()))
    }
    fun finishGesture() { realtimeBase = null; gesture.incrementAndGet() }
    fun stopRealtime() { sequence.incrementAndGet(); finishGesture() }

    internal suspend fun windowFocus(display: Int?): WindowFocus = lock.withLock {
        val link = state.value.connection
        if (!link.online || !link.usable || link.local) return@withLock WindowFocus.Changing
        val epoch = generation.get()
        val records = withTimeoutOrNull(1_200) { safely { transport.focusReport() } }
        if (generation.get() != epoch) WindowFocus.Changing else parseFocus(records, user, display)
    }

    // A read-only snapshot on the existing route. Do not monopolize the write queue for monitoring.
    internal suspend fun hdrPresent(): Boolean? {
        val probe = lock.withLock {
            val link = state.value.connection
            if (!link.online || link.busy || link.local) return null
            transport to generation.get()
        }
        return withTimeoutOrNull(2500) { safely { probe.first.hdrPresent() } }
            ?.takeIf { generation.get() == probe.second }
    }

    suspend fun apply(value: Int, profile: String? = null, expected: Int? = null,
                      tuning: Tuning? = null, expectedColors: Tuning? = null,
                      automatic: Boolean = false, guard: (() -> Boolean)? = null): Boolean =
        applyChecked(value,profile,expected,tuning,expectedColors,automatic,guard,null)

    internal suspend fun applyLight(profile: Profile, reference: Adjustment, valid: () -> Boolean) =
        applyChecked(profile.value,profile.id,reference.value,profile.tuning,reference.tuning,true,
            { valid() && pin.value == null },null,ColorSource.LIGHT,reference)

    // Only the two confirmed endpoints belong in history. Interpolated frames are never replayable.
    internal suspend fun finishRule(target: AppColors, profile: String?, previous: AppColors,
                                    start: Adjustment?, valid: () -> Boolean) =
        applyChecked(target.value, profile, previous.value, target.tuning, previous.tuning, true, valid,
            null, ColorSource.APP, historyStart=start)

    internal suspend fun applyStep(fade: AppFade, step: Int, previous: AppColors,
                                   guard: () -> Boolean): Boolean {
        val frame = fade.frame(step)
        return applyChecked(frame.value,null,previous.value,frame.tuning,previous.tuning,true,guard,fade)
    }

    private suspend fun applyChecked(value: Int, profile: String?, expected: Int?, tuning: Tuning?,
                                      expectedColors: Tuning?, automatic: Boolean, guard: (() -> Boolean)?,
                                      fade: AppFade?, sourceHint: ColorSource? = null, reference: Adjustment? = null,
                                      historyStart: Adjustment? = null): Boolean {
        require(value in 0..200)
        supersedeBoot()
        val token = sequence.incrementAndGet()
        val epoch = generation.get()
        finishGesture()
        return lock.withLock {
            if (held.value || automatic && pin.value != null || epoch != generation.get() || token != sequence.get() || guard?.invoke() == false)
                return@withLock false
            val colors = state.value.colors
            if (value > (colors.shellMax ?: 200)) {
                changes.update { it.copy(issue = Problem.SHELL_RANGE) }
                return@withLock false
            }
            val target = colors.snap(value)
            changes.update { it.copy(selected = target) }
            val requested = tuning ?: profile?.let(profileColors)
            val actualTuning = if (profile != null && tuning == null && colors.relative && !colors.matrix)
                colors.tuning else requested?.effective()
            perform(target,profile,epoch,null,expected,actualTuning,expectedColors,
                automatic=automatic,guard=guard,fade=fade,sourceHint=sourceHint,reference=reference,
                historyStart=historyStart)
        }
    }

    /** A lost connection before taking the lock can be retried. Never replay a submitted write. */
    internal suspend fun restoreOnBoot(profile: Profile, pending: () -> Boolean): Boolean? = lock.withLock {
        fun valid() = pin.value == null && !bootClosed.value && pending()
        if (!valid()) return@withLock false
        val epoch = generation.get()
        val current = state.value
        if (!current.canRestore(profile)) return@withLock null
        val job = currentCoroutineContext().job
        try {
            // Once sent, finish verification and any rollback even if Android stops the job.
            withContext(NonCancellable) {
                perform(current.colors.snap(profile.value), profile.id, epoch, null, expected = current.identified,
                    tuning = current.colors.profileTuning(profile), expectedColors = current.colors.tuning,
                    bootPending = { job.isActive && valid() })
            }
        } finally {
            bootClosed.value = true
        }
    }

    private suspend fun perform(value: Int, profile: String?, epoch: Long, baseline: Int?,
                                expected: Int? = null, tuning: Tuning? = null,
                                expectedColors: Tuning? = null, bootPending: (() -> Boolean)? = null,
                                automatic: Boolean = false, pausing: Adjustment? = null,
                                guard: (() -> Boolean)? = null, fade: AppFade? = null,
                                sourceHint: ColorSource? = null, reference: Adjustment? = null, drag: Long? = null,
                                historyStart: Adjustment? = null): Boolean {
        val old = state.value
        val link = old.connection
        if (held.value && pausing == null || !link.usable || generation.get() != epoch ||
            trialOrigin != null || !link.local && journal?.hasPending == true) return false
        var attempted = false
        var rollback: ColorPipeline? = null
        fun writeEvidence(result: Write) {
            if (!attempted || generation.get() != epoch) return
            changes.update { it.copy(saturationWrite=result,
                previousRestore=if (old.previous == value) result else it.previousRestore) }
            record(if (result == Write.VERIFIED) EventKind.CONFIRMED else EventKind.WRITE_FAILED,value)
        }
        changes.update { it.copy(applying = true, requested = value, issue = Problem.NONE) }
        try {
            val before = if (link.local) Reading(old.current, Problem.NONE) else safely { transport.read() } ?: Reading()
            val updated = link.observed(before)
            if (!link.local && before.value == null) {
                // A failed preflight invalidates this request. A later successful read only
                // makes the controls available for a new, explicit adjustment.
                val checked = recoverReading(updated,epoch)
                changes.update { if (generation.get() != epoch) it else
                    it.copy(connection=checked,active=null,checkedAt=System.currentTimeMillis(),
                        issue=if (checked.online) checked.read.problem else checked.problem) }
                if (checked.read.value == null) record(EventKind.READ_FAILED)
                return false
            }
            if (reference != null && reference != Adjustment.from(updated) ||
                pausing != null && Adjustment.from(updated) != pausing ||
                expected != null && expected != before.value ||
                expectedColors != null && expectedColors != updated.colors.tuning || updated.colors.tuning != link.colors.tuning ||
                updated.colors.shellMax != link.colors.shellMax) {
                if (Adjustment.from(updated) != Adjustment.from(link)) {
                    releasePin()
                    origin.value = ColorSource.OBSERVED
                }
                changes.update { it.copy(connection = updated, active = null, issue = Problem.EXTERNAL) }
                return false
            }
            val adjust = !link.local && tuning != null && tuning != updated.colors.tuning
            if (adjust) {
                if (!updated.colors.matrix) throw ColorFailure(Problem.NEEDS_MATRIX)
                // Only applyStep can supply an interpolated frame. Never persist its approval.
                val between = fade != null && journal?.approved(fade.start.tuning) == true &&
                    journal.approved(fade.end.tuning)
                if (!between && journal?.approved(requireNotNull(tuning)) != true) throw ColorFailure(Problem.REVIEW)
            }
            if (bootPending != null && !bootPending()) return false
            if (!link.local && before.value != null && before.value != value) capture(before.value)
            currentCoroutineContext().ensureActive()
            if (generation.get() != epoch || bootPending != null && !bootPending() || guard?.invoke() == false) return false
            val changed = before.value != value
            if (adjust) {
                val surface = requireNotNull(pipeline)
                surface.beginChange(requireNotNull(tuning),value)
                rollback = surface
                surface.setTuning(tuning)
            }
            if (changed && !link.local) {
                attempted = true
                record(EventKind.REQUESTED,value)
            }
            if (changed || link.local) transport.send(value)
            if (!link.local && changed) delay(55)
            if (generation.get() != epoch) return false
            val after = link.observed(safely { transport.read() } ?: Reading())
            val checked = if (rollback == null) recoverReading(after,epoch) else after
            val actual = checked.read
            if (generation.get() != epoch) return false
            val success = link.local || (actual.value == value &&
                (!adjust || pipeline?.status?.tuning == tuning))
            if (success && !link.local && (changed || adjust)) receipts?.last = Adjustment.from(checked)
            if (success && !automatic && bootPending == null && !link.local && pausing == null) manualChange()
            if (success && adjust) {
                journal!!.finishTrial()
                rollback = null
            }
            val status = when {
                link.local -> Write.LOCAL
                success && !changed && !adjust -> link.write
                success -> Write.VERIFIED
                actual.value == null -> Write.UNVERIFIED
                else -> Write.REFUSED
            }
            val issue = when {
                success -> Problem.NONE
                actual.problem == Problem.FILTER -> Problem.FILTER
                actual.value == null -> Problem.UNREADABLE
                else -> Problem.MISMATCH
            }
            changes.update { it.copy(connection = checked.copy(write = status),
                selected = if (success && bootPending != null && !bootClosed.value) value else it.selected,
                confirmed = if (success) value else old.confirmed,
                uncertain = value.takeIf { status == Write.UNVERIFIED },
                previous = (baseline ?: before.value)?.takeIf { v -> success && v != value } ?: old.previous,
                active = profile.takeIf { success }, issue = issue) }
            if (success && !link.local && pausing == null) {
                val cause = sourceHint ?: when {
                    bootPending != null -> ColorSource.RESTORE
                    fade != null || automatic && profile == null -> ColorSource.APP
                    automatic -> ColorSource.AUTOMATIC
                    profile != null -> ColorSource.PROFILE
                    else -> ColorSource.MANUAL
                }
                origin.value = cause
                if (!automatic && bootPending == null) pin.value = profile.takeIf { cause == ColorSource.PIN }
                if (cause != ColorSource.HISTORY && fade == null) {
                    val start = historyStart ?: Adjustment.from(updated)
                    if (start != null && (start.tuning.neutral || journal?.approved(start.tuning) == true))
                        trail.value = trail.value.record(start, Adjustment.from(checked), cause, drag)
                }
            }
            writeEvidence(status)
            if (success && profile != null) {
                // Screen verification and its recovery record have already completed.
                // A failed history update must never disconnect the transport or replay the write.
                try {
                    if (automatic || bootPending != null) onAutoApplied(profile) else onApplied(profile)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { onHistoryFailure() }
            }
            if (profile != null && success && expected != null && bootPending == null) record(EventKind.AUTOMATION)
            if (!success) stopRealtime()
            return success
        } catch (e: ColorFailure) {
            writeEvidence(Write.REFUSED)
            val observed = if (rollback == null) safely { transport.read() } ?: Reading() else Reading()
            val checked = if (rollback == null) recoverReading(link.observed(observed),epoch)
                else link.observed(observed)
            if (generation.get() == epoch)
                changes.update { it.copy(connection = checked,issue=e.reason, active=null) }
            stopRealtime()
            return false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (generation.get() == epoch) {
                writeEvidence(Write.REFUSED)
                stopRealtime()
                changes.update { it.copy(connection = link.copy(online = false, write = Write.REFUSED,
                    problem = Problem.DENIED, read = Reading()), active = null, issue = Problem.DENIED) }
            }
            return false
        } finally {
            rollback?.let { surface ->
                withContext(NonCancellable) {
                    val restored = safely { surface.rollback() }
                    if (generation.get() == epoch) changes.update {
                        it.copy(connection=link.observed(restored ?: Reading(problem=Problem.FILTER)).copy(
                            write=Write.REFUSED,recoveryPending=journal?.hasPending == true),
                            uncertain=null, active=old.active.takeIf { restored != null },
                            issue=if (restored == null) Problem.MISMATCH else it.issue)
                    }
                }
            }
            if (generation.get() == epoch) changes.update { it.copy(applying = false) }
        }
    }

    private suspend fun writeSession(stamp: Adjustment, target: Adjustment): Boolean {
        val ok = perform(target.value,null,generation.get(),null,stamp.value,target.tuning,stamp.tuning,
            pausing=stamp)
        if (ok) changes.update { it.copy(selected=target.value) }
        return ok
    }

    private suspend fun resumeInterruptedFade(prior: Adjustment, stamp: Adjustment): Boolean {
        val epoch = generation.get()
        val link = state.value.connection
        val fresh = link.observed(safely { transport.read() } ?: return false)
        if (generation.get() != epoch || fresh.read.value == null) return false
        changes.update { it.copy(connection=fresh) }
        if (Adjustment.from(fresh) != stamp) return false
        onResumeFade(prior,stamp)
        return true
    }

    private fun sessionReady() = state.value.trialSeconds == 0 && journal?.hasPending != true

    internal suspend fun game(reference: Adjustment, value: Int, tuning: Tuning,
                              until: Long, expected: Pause?): Boolean = lock.withLock {
        if (!sessionReady() || until != 0L && until <= System.currentTimeMillis() ||
            session.value != expected) return@withLock false
        if (journal?.approved(tuning) != true) {
            changes.update { it.copy(issue=Problem.REVIEW) }
            return@withLock false
        }
        supersedeBoot()
        stopRealtime()
        sessions.game(reference,value,tuning.effective(),until,expected)
    }

    internal suspend fun protect(mode: SessionMode, original: Int?,
                                 valid: () -> Boolean = { true }): PauseResult = lock.withLock {
        if (!sessionReady() || !valid()) return@withLock PauseResult.FAILED
        supersedeBoot()
        stopRealtime()
        sessions.protect(mode,original)
    }

    internal suspend fun endSession(expected: Pause, discard: Boolean = false,
                                    valid: () -> Boolean = { true }): PauseResult = lock.withLock {
        if (!sessionReady() || session.value != expected || !valid()) return@withLock PauseResult.FAILED
        sessions.end(discard,System.currentTimeMillis())
    }

    // Take the snapshot after any in-flight HDR change has finished writing its receipt.
    internal suspend fun stopHdr(valid: () -> Boolean): PauseResult = lock.withLock {
        if (!valid() || session.value?.mode != SessionMode.HDR) return@withLock PauseResult.RESUMED
        if (!sessionReady()) return@withLock PauseResult.FAILED
        sessions.end(false,System.currentTimeMillis())
    }

    suspend fun togglePause(original: Int?, discard: Boolean = false): PauseResult = lock.withLock {
        if (!sessionReady()) return@withLock PauseResult.FAILED
        supersedeBoot()
        stopRealtime()
        if (held.value) sessions.end(discard,System.currentTimeMillis())
        else if (discard) PauseResult.FAILED else sessions.protect(SessionMode.PAUSE,original)
    }

    private suspend fun colorAction(block: suspend (ColorPipeline) -> Unit): Boolean = lock.withLock {
        if (held.value) return@withLock false
        val surface = pipeline ?: return@withLock false
        val link = state.value.connection
        if (!link.online || link.busy) return@withLock false
        val epoch = generation.get()
        changes.update { it.copy(applying = true) }
        try {
            block(surface)
            if (epoch != generation.get()) return@withLock false
            changes.update { it.copy(connection = it.connection.copy(colors = surface.status), issue = Problem.NONE) }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val check = safely { surface.read() } ?: Reading()
            val checked = recoverReading(link.observed(check),epoch)
            if (epoch == generation.get()) changes.update {
                val pending = it.trialSeconds == 0 && journal?.hasPending == true
                it.copy(connection = checked.copy(recoveryPending=pending),
                    issue = (e as? ColorFailure)?.reason ?: Problem.DENIED)
            }
            false
        } finally {
            if (epoch == generation.get()) changes.update { it.copy(applying = false) }
        }
    }

    suspend fun setLayer(pkg: String, percent: Int) = colorAction {
        if (journal?.hasPending == true) throw ColorFailure(Problem.EXTERNAL)
        it.setLayer(pkg,percent)
    }

    suspend fun previewNative(settings: NativeColors): Boolean {
        supersedeBoot()
        stopRealtime()
        return colorAction { surface ->
            if (journal?.hasPending == true) throw ColorFailure(Problem.EXTERNAL)
            beginTrial(surface.previewNative(settings))
        }
    }

    suspend fun preview(tuning: Tuning, saturation: Int? = null, reference: Adjustment? = null): Boolean {
        supersedeBoot()
        stopRealtime()
        return colorAction { surface ->
            if (trialOrigin == null && journal?.hasPending == true) throw ColorFailure(Problem.EXTERNAL)
            val old = state.value.colors.tuning
            val read = surface.read()
            if (old != surface.status.tuning || read.value == null) throw ColorFailure(Problem.EXTERNAL)
            if (!surface.status.matrix) throw ColorFailure(Problem.NEEDS_MATRIX)
            if (trialOrigin == null) trialStart = Adjustment.from(state.value.connection.observed(read))
            val origin = trialOrigin ?: old
            val target = saturation ?: read.value
            if (saturation != null && (trialOrigin != null || reference == null ||
                    reference != Adjustment.from(state.value.connection.observed(read)))) throw ColorFailure(Problem.EXTERNAL)
            val effective = tuning.effective()
            surface.beginChange(effective,target,trial=true)
            try {
                surface.setTuning(effective)
                if (target != read.value) surface.send(target)
                if (surface.read().value != target || surface.status.tuning != effective)
                    throw ColorFailure(Problem.MISMATCH)
            } catch (e: Exception) {
                withContext(NonCancellable) { safely { surface.rollback() } }
                clearTrial()
                throw e
            }
            trialOrigin = origin
            beginTrial(Reading(target,Problem.NONE))
        }
    }

    private fun beginTrial(read: Reading) {
        changes.update { it.copy(connection = it.connection.observed(read),
            active = null, trialSeconds = 12) }
        countdown?.cancel()
        countdown = scope.launch {
            for (n in 11 downTo 1) {
                delay(1000)
                changes.update { it.copy(trialSeconds = n) }
            }
            delay(1000)
            endTrial(false)
        }
    }

    private fun clearTrial() {
        countdown?.cancel()
        countdown = null
        trialOrigin = null
        changes.update { it.copy(trialSeconds = 0) }
    }

    suspend fun endTrial(keep: Boolean, restoreAfterApproval: Boolean = false): Boolean = colorAction { surface ->
        val origin = trialOrigin
        if (origin == null && journal?.pendingNative == null) return@colorAction
        val applied = state.value.colors.tuning
        try {
            if (origin == null) {
                val read = surface.endNative(keep)
                changes.update { it.copy(connection=it.connection.observed(read)) }
                return@colorAction
            }
            if (!keep) {
                val restored = surface.rollback()
                changes.update { it.copy(connection=it.connection.observed(restored)) }
                return@colorAction
            }
            val read = surface.read()
            val change = journal?.pendingChange
            if (read.value == null || surface.status.tuning != applied ||
                change != null && read.value != change.target.factor) throw ColorFailure(Problem.EXTERNAL)
            if (restoreAfterApproval) {
                if (change == null) throw ColorFailure(Problem.EXTERNAL)
                val restored = surface.rollback()
                changes.update { it.copy(connection=it.connection.observed(restored)) }
                journal.approve(applied)
                return@colorAction
            }
            if (change != null && read.value != change.original.factor) capture(change.original.factor)
            journal!!.approve(applied)
            receipts?.last = Adjustment.from(state.value.connection.observed(read))
            journal.finishTrial()
            trail.value = trail.value.record(trialStart,Adjustment.from(state.value.connection.observed(read)),ColorSource.MANUAL)
            this.origin.value = ColorSource.MANUAL
            releasePin()
            manualChange()
            changes.update { d ->
                val old = change?.original?.factor
                if (old == null || old == read.value) d.copy(connection=d.connection.observed(read))
                else d.copy(connection=d.connection.observed(read),selected=read.value,confirmed=read.value,
                    previous=old,requested=read.value,uncertain=null,saturationWrite=Write.VERIFIED)
            }
        } finally {
            if (countdown == currentCoroutineContext()[Job]) countdown = null
            clearTrial()
        }
    }
}
