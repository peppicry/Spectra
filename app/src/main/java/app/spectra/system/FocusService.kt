package app.spectra.system

import android.accessibilityservice.*
import android.app.KeyguardManager
import android.content.*
import android.content.res.Configuration
import android.os.PowerManager
import android.os.SystemClock
import android.animation.ValueAnimator
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import app.spectra.Spectra
import app.spectra.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Window events trigger a focus check. No nodes, screenshots, usage log or polling. */
class FocusService : AccessibilityService() {
    private val app get() = application as Spectra
    private var observing: Job? = null
    private var settling: Job? = null
    private var boundary: Job? = null
    private var latency = 300L
    private var orientation = Configuration.ORIENTATION_UNDEFINED
    private var registered = false
    private var hint: WindowHint? = null
    private var burst: FocusBurst? = null
    private val serial = Mutex()
    @Volatile private var revision = 0L
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            schedule(immediate = intent.action == Intent.ACTION_SCREEN_OFF)
        }
    }
    private fun locked() = !getSystemService(PowerManager::class.java).isInteractive ||
        getSystemService(KeyguardManager::class.java).isKeyguardLocked

    override fun onServiceConnected() {
        super.onServiceConnected()
        connected.value = true
        observing?.cancel()
        observing = app.launchIO {
            app.repo.state.first { it.ready }
            if (app.repo.state.value.prefs.automation) app.start(false)
            // A read-only retry is not a focus change. Keep the current app until the final result.
            combine(app.repo.state, app.controller.state.filter {
                !it.inspecting && it.connection.readAttempt == 0
            }.map {
                it.connection.online && !it.connection.busy && it.identified != null &&
                    it.connection.write != Write.REFUSED
            }.distinctUntilChanged(),app.controller.paused,app.controller.pinned) { data, ready, paused, pin ->
                Triple(data.prefs, data.catalog, ready && data.ready && !paused && pin == null)
            }
                .distinctUntilChangedBy { (p, catalog, ready) ->
                    listOf(p.automation, p.exit, p.lock, p.settleMs, p.motion, catalog.rules,
                        catalog.profiles, catalog.standard, ready)
                }.collect { (prefs, _, ready) ->
                    withContext(Dispatchers.Main.immediate) {
                        listen(prefs.automation && ready)
                        if (ready) schedule(immediate = !prefs.automation)
                    }
                }
        }
    }

    private fun listen(on: Boolean) {
        if (on != registered) {
            if (on) {
                orientation = resources.configuration.orientation
                val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                    addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED)
                    addAction(Intent.ACTION_DATE_CHANGED)
                }
                ContextCompat.registerReceiver(this, screen, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            } else {
                unregisterReceiver(screen)
                revision++
                settling?.cancel()
                boundary?.cancel()
                hint = null
                app.timetable.focus = null
            }
            registered = on
        }
        val events = if (on) AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED else 0
        serviceInfo?.let { if (it.eventTypes != events) { it.eventTypes = events; serviceInfo = it } }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (orientation == newConfig.orientation) return
        orientation = newConfig.orientation
        if (registered && !locked() && app.repo.state.value.catalog.rules[app.timetable.focus]?.rotate == true)
            schedule()
    }

    @android.annotation.SuppressLint("NewApi")
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!registered || event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val window = event.className?.toString().orEmpty()
        if (pkg == "android" || pkg == "com.android.systemui" ||
            window.contains("InputMethod") || window.contains("SoftInputWindow") ||
            window.startsWith("android.widget.") || window.contains("Dialog")) return
        if (locked()) return
        val display = try { event.displayId.takeIf { it >= 0 } } catch (_: NoSuchMethodError) { null }
        val next = WindowHint(pkg, window, display)
        if (next == hint && (settling?.isActive == true || pkg == app.timetable.focus)) return
        hint = next
        if (settling?.isActive == true && burst?.accept(next) == true) return
        schedule(windowEvent = true)
    }

    @Suppress("DEPRECATION")
    private suspend fun isDeclaredActivity(candidate: WindowHint): Boolean = safely {
        boundedIo(450) {
            val component = ComponentName(candidate.pkg, candidate.activity)
            packageManager.getActivityInfo(component, 0).packageName == candidate.pkg
        }
    } == true

    private fun schedule(immediate: Boolean = false, windowEvent: Boolean = false) {
        settling?.cancel()
        val candidate = hint
        val mine = ++revision
        val off = locked()
        val batch = if (windowEvent && !off && candidate != null) FocusBurst(candidate) else null
        burst = batch
        val started = SystemClock.elapsedRealtime()
        settling = app.launchIO {
            val initial = app.repo.ready()
            if (!immediate) {
                val rule = initial.catalog.rules[candidate?.pkg]
                val wait = rule?.activeDelay(System.currentTimeMillis()) ?: initial.prefs.settleMs
                delay(remainingSettleMs(wait,started,SystemClock.elapsedRealtime()))
            }
            serial.withLock {
                fun valid() = mine == revision && app.controller.pinned.value == null && !app.controller.paused.value && off == locked()
                if (!valid()) return@withLock
                val data = app.repo.ready()
                val saved = app.repo.session()
                val observed = batch?.latest ?: candidate
                val target = when {
                    off || !data.prefs.automation || data.catalog.rules.values.none { it.enabled } -> null
                    else -> {
                        val owner = confirmedFocus(app.timetable.focus, saved != null, observed,
                            read = { app.controller.windowFocus(observed?.display) },
                            isActivity = ::isDeclaredActivity)
                        // If the event was an overlay or ownership was unsettled, don't lose
                        // a newer activity event received while the focus read was in flight.
                        if (batch != null && observed != null && owner != observed.pkg) {
                            withContext(Dispatchers.Main.immediate) {
                                if (mine == revision) {
                                    burst = null
                                    if (batch.needsRetry(observed,owner)) schedule(windowEvent = true)
                                }
                            }
                        }
                        owner ?: return@withLock
                    }
                }
                val rule = data.catalog.rules[target]
                val targetDelay = rule?.activeDelay(System.currentTimeMillis())
                if (!off && !immediate && targetDelay != null && target != candidate?.pkg) {
                    delay(remainingSettleMs(targetDelay,started,SystemClock.elapsedRealtime()))
                }
                currentCoroutineContext().ensureActive()
                if (!valid()) return@withLock
                val now = System.currentTimeMillis()
                if (!off) app.timetable.focus = target
                withContext(Dispatchers.Main.immediate) {
                    if (mine != revision) return@withContext
                    boundary?.cancel()
                    // One wake-up at the next relevant time, only while this app has focus.
                    boundary = rule?.nextBoundary(now)?.let { next ->
                        app.launchIO {
                            delay((next - System.currentTimeMillis()).coerceAtLeast(1L))
                            withContext(Dispatchers.Main.immediate) {
                                if (registered && !locked() && app.timetable.focus == target) schedule(true)
                            }
                        }
                    }
                }
                val display = app.controller.state.value
                val actual = AppColors(display.identified ?: return@withLock,display.colors.tuning)
                if (!valid() || !display.connection.online || !display.connection.usable ||
                    display.trialSeconds > 0) return@withLock
                val session = saved?.reconcile(actual)
                if (saved != null && session == null) {
                    app.repo.session(null)
                    if (!saved.completedExit(actual)) return@withLock
                }
                val plan = appPlan(target,off,data.prefs,data.catalog,session,actual,display.colors,now,
                    resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
                    if (!off && session != null && data.prefs.automation) app.timetable.active(data,now) else null,
                    skipped = { reason ->
                        if (valid()) app.lastRule.value = RuleDecision(reason,actual.value,display.colors.shellMax)
                    }, approved = app.journal::approved)
                if (plan == null) {
                    // A rule with no supported target must not suppress a missed daily slot.
                    if (session == null && !off && data.schedule.isNotEmpty()) app.timetable.retryDeferred()
                    return@withLock
                }
                execute(plan,actual,session,display.colors,Adjustment.from(display.connection),::valid)
            }
        }
    }

    @android.annotation.SuppressLint("NewApi")
    private fun motionAllowed() = try { ValueAnimator.areAnimatorsEnabled() } catch (_: NoSuchMethodError) { true }

    private suspend fun execute(plan: AppPlan, start: AppColors, original: Session?, status: ColorStatus,
                                initial: Adjustment?, valid: () -> Boolean) {
        // A superseded fade can leave us at an intermediate, unapproved point.
        // Go straight to the next verified endpoint in that case.
        val duration = if (plan.duration > 0 && motionAllowed() &&
            app.journal.approved(start.tuning)) plan.duration else 0
        val goal = plan.target.copy(value=status.snap(plan.target.value))
        val fade = AppFade(start,goal,fadeSteps(duration,latency))
        var previous = start
        var session = original
        val base = original ?: Session(start.value,start.value,start.tuning,start.tuning)
        val began = SystemClock.elapsedRealtime()
        var lastWrite = 0L
        for (i in 1..fade.count) {
            val final = i == fade.count
            val frame = fade.frame(i).let { it.copy(value=status.snap(it.value)) }
            if (!final && (frame == previous || frame == goal ||
                    !frame.tuning.readable(DisplayBase(frame.value,status.base?.dim ?: 1f)))) continue
            if (previous != frame && fade.count > 1) {
                val due = began + duration * i / fade.count - latency
                val now = SystemClock.elapsedRealtime()
                if (!final && (now > due + 120 || lastWrite + 300 > due)) continue
                delay(maxOf(due,lastWrite + 300) - now)
            }
            currentCoroutineContext().ensureActive()
            if (!valid()) return
            val next = base.copy(owned=frame.value,ownedColors=frame.tuning,owner=plan.owner ?: base.owner)
            val committed = if (final && plan.finish) null else next
            if (frame == previous) {
                if (session != committed) app.repo.session(committed)
                if (plan.owner != null && !plan.finish && !locked() && valid())
                    app.lastRule.value = RuleDecision(RuleResult.MATCHED,frame.value)
                return
            }
            // After dispatch, finish readback and the checkpoint even when a newer event arrives.
            val done = withContext(NonCancellable) {
                if (!valid()) return@withContext false
                val checkpoint = (session ?: base).checkpoint(frame,next.owner,committed == null)
                app.repo.session(checkpoint)
                lastWrite = SystemClock.elapsedRealtime()
                val ok = if (final) app.controller.finishRule(frame,plan.profile,previous,initial,valid)
                else app.controller.applyStep(fade,i,previous,valid)
                latency = (SystemClock.elapsedRealtime()-lastWrite).coerceIn(150,3000)
                val display = app.controller.state.value
                if (plan.owner != null && !plan.finish && (final || !ok) && valid() && !locked()) {
                    app.lastRule.value = RuleDecision(when {
                        !ok -> RuleResult.FAILED
                        display.identified == frame.value && display.colors.tuning == frame.tuning -> RuleResult.APPLIED
                        else -> RuleResult.UNCONFIRMED
                    },display.identified)
                }
                if (ok) app.repo.session(committed)
                else if (display.identified == previous.value && display.colors.tuning == previous.tuning) {
                    // A failed handoff may have rolled back only its last step. Release any
                    // earlier frames we still own, using a fresh read and the original snapshot.
                    val held = session
                    val restore = held != null && display.connection.usable && valid() &&
                        display.issue != Problem.EXTERNAL &&
                        (held.baseline != previous.value || held.beforeColors != previous.tuning) &&
                        app.controller.apply(held.baseline,expected=previous.value,tuning=held.beforeColors,
                            expectedColors=previous.tuning,automatic=true,guard=valid)
                    if (restore) app.repo.session(null)
                    else if (held == null || !app.journal.hasPending) app.repo.session(held)
                }
                ok
            }
            if (!done) return
            previous = frame
            session = committed
        }
    }
    override fun onInterrupt() { revision++; settling?.cancel(); boundary?.cancel() }
    override fun onUnbind(intent: Intent?): Boolean {
        app.timetable.focus = null
        connected.value = false
        // A manual switch-off revokes our local opt-in. A force stop terminates the process.
        app.accessibilityRecovery.configure(false)
        observing?.cancel()
        settling?.cancel()
        listen(false)
        app.launchIO {
            serial.withLock {
                val session = app.repo.session() ?: return@withLock
                val d = app.controller.state.value
                val held = session.reconcile(AppColors(d.identified ?: return@withLock,d.colors.tuning))
                if (held == null) {
                    app.repo.session(null)
                    return@withLock
                }
                if (app.controller.apply(session.baseline, expected = held.owned,
                    tuning = session.beforeColors,expectedColors = held.ownedColors,automatic=true)) app.repo.session(null)
            }
        }
        return super.onUnbind(intent)
    }
    companion object { val connected = MutableStateFlow(false) }
}
