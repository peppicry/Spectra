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
    val issue: Problem = Problem.NONE, val uncertain: Int? = null
) {
    val identified get() = connection.read.value
    val current get() = if (connection.local) confirmed ?: 100 else identified ?: uncertain ?: confirmed
}

class DisplayController(
    private val scope: CoroutineScope,
    private val capture: suspend (Int) -> Unit,
    private val onApplied: suspend (String) -> Unit,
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
    private val lock = Mutex()
    private val generation = AtomicLong()
    private val sequence = AtomicLong()
    private var transport: Transport = Demo
    @Volatile private var realtimeBase: Int? = null
    private data class Request(val value: Int, val token: Long, val epoch: Long, val baseline: Int?)
    private val latest = Channel<Request>(Channel.CONFLATED)

    init {
        scope.launch {
            for (item in latest) {
                lock.withLock {
                    if (item.epoch == generation.get() && item.token == sequence.get()) {
                        perform(item.value, null, item.epoch, item.baseline)
                    }
                }
                delay(100)
            }
        }
    }

    fun disconnect() {
        generation.incrementAndGet()
        sequence.incrementAndGet()
        changes.update { it.copy(connection = it.connection.copy(online = false, busy = false,
            read = Reading(), write = Write.UNKNOWN, problem = Problem.LOST), applying = false,
            active = null, issue = Problem.LOST) }
    }

    suspend fun connect(mode: Access, tryRoot: Boolean = false) {
        val reuseRoot = state.value.connection.let { it.online && it.method == Access.ROOT }
        val epoch = generation.incrementAndGet()
        sequence.incrementAndGet()
        changes.update { it.copy(connection = it.connection.copy(busy = true), applying = false) }
        lock.withLock {
            if (epoch != generation.get()) return
            var candidate = factory(mode)
            var found = safely { candidate.probe() } ?: Connection(mode, problem = Problem.LOST)
            if (mode == Access.AUTO && (tryRoot || reuseRoot) && (!found.online || found.uid == 2000)) {
                val root = factory(Access.ROOT)
                val result = safely { root.probe() }
                if (result?.online == true) { candidate = root; found = result }
            }
            if (mode == Access.AUTO && !found.online) {
                candidate = Demo
                found = Demo.probe().copy(problem = found.problem, canRequest = found.canRequest)
            }
            if (epoch != generation.get()) return
            transport = candidate
            realtimeBase = null
            changes.update { old ->
                val same = old.connection.method == found.method && old.connection.uid == found.uid
                val keep = same && (found.read.value == null || found.read.value == old.confirmed)
                val status = if (keep && found.online) found.copy(write = old.connection.write) else found
                DisplayState(status, selected = if (same && (!old.connection.busy || old.selected != 100))
                    old.selected else found.read.value ?: old.selected,
                    confirmed = old.confirmed.takeIf { same }, previous = old.previous.takeIf { same },
                    active = old.active.takeIf { keep }, requested = old.requested.takeIf { same },
                    uncertain = old.uncertain.takeIf { same && found.read.value == null })
            }
        }
    }

    fun select(value: Int, live: Boolean) {
        require(value in 0..200)
        changes.update { it.copy(selected = value) }
        if (!live || !state.value.connection.usable) return
        if (realtimeBase == null) realtimeBase = state.value.current
        latest.trySend(Request(value, sequence.incrementAndGet(), generation.get(), realtimeBase))
    }
    fun finishGesture() { realtimeBase = null }
    fun stopRealtime() { sequence.incrementAndGet(); finishGesture() }

    suspend fun apply(value: Int, profile: String? = null, expected: Int? = null): Boolean {
        require(value in 0..200)
        val token = sequence.incrementAndGet()
        val epoch = generation.get()
        finishGesture()
        return lock.withLock {
            if (epoch != generation.get() || token != sequence.get()) return@withLock false
            changes.update { it.copy(selected = value) }
            perform(value, profile, epoch, null, expected)
        }
    }

    private suspend fun perform(value: Int, profile: String?, epoch: Long, baseline: Int?,
                                expected: Int? = null): Boolean {
        val old = state.value
        val link = old.connection
        if (!link.usable || generation.get() != epoch) return false
        changes.update { it.copy(applying = true, requested = value, issue = Problem.NONE) }
        try {
            val before = if (link.local) Reading(old.current, Problem.NONE) else transport.read()
            if (before.problem == Problem.FILTER || expected != null && expected != before.value) {
                changes.update { it.copy(connection = link.copy(read = before), active = null,
                    issue = if (before.problem == Problem.FILTER) Problem.FILTER else Problem.EXTERNAL) }
                return false
            }
            if (!link.local && before.value != null && before.value != value) capture(before.value)
            currentCoroutineContext().ensureActive()
            if (generation.get() != epoch) return false
            val changed = before.value != value
            if (changed || link.local) transport.send(value)
            if (!link.local && changed) delay(55)
            if (generation.get() != epoch) return false
            val actual = transport.read()
            if (generation.get() != epoch) return false
            val success = link.local || actual.value == value
            val status = when {
                link.local -> Write.LOCAL
                success && !changed -> link.write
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
            changes.update { it.copy(connection = link.copy(read = actual, write = status),
                confirmed = if (success) value else old.confirmed,
                uncertain = value.takeIf { status == Write.UNVERIFIED },
                previous = (baseline ?: before.value)?.takeIf { v -> v != value } ?: old.previous,
                active = profile.takeIf { success }, issue = issue) }
            if (profile != null && success) onApplied(profile)
            if (!success) stopRealtime()
            return success
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (generation.get() == epoch) {
                stopRealtime()
                changes.update { it.copy(connection = link.copy(online = false, write = Write.REFUSED,
                    problem = Problem.DENIED, read = Reading()), active = null, issue = Problem.DENIED) }
            }
            return false
        } finally {
            if (generation.get() == epoch) changes.update { it.copy(applying = false) }
        }
    }
}
