package app.spectra.system

import android.accessibilityservice.*
import android.app.KeyguardManager
import android.content.*
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import app.spectra.Spectra
import app.spectra.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Uses package metadata from window events only. No nodes, screenshots, usage log or polling. */
class FocusService : AccessibilityService() {
    private val app get() = application as Spectra
    private var observing: Job? = null
    private var settling: Job? = null
    private var registered = false
    private var last: String? = null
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
            }.distinctUntilChanged()) { data, ready -> Triple(data.prefs, data.catalog, ready && data.ready) }
                .distinctUntilChangedBy { (p, catalog, ready) ->
                    listOf(p.automation, p.exit, p.lock, p.settleMs, catalog, ready)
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
                val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                    addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_SCREEN_ON)
                }
                ContextCompat.registerReceiver(this, screen, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            } else {
                unregisterReceiver(screen)
                last = null
                app.timetable.focus = null
            }
            registered = on
        }
        val events = if (on) AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED else 0
        serviceInfo?.let { if (it.eventTypes != events) { it.eventTypes = events; serviceInfo = it } }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!registered || event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val window = event.className?.toString().orEmpty()
        if (pkg == "android" || pkg == "com.android.systemui" ||
            window.contains("InputMethod") || window.contains("SoftInputWindow") ||
            window.startsWith("android.widget.") || window.contains("Dialog")) return
        if (pkg == last || locked()) return
        last = pkg
        app.timetable.focus = pkg
        schedule()
    }

    private fun schedule(immediate: Boolean = false) {
        settling?.cancel()
        val target = last
        val mine = ++revision
        val off = locked()
        settling = app.launchIO {
            if (!immediate) delay(app.repo.ready().prefs.settleMs.toLong())
            currentCoroutineContext().ensureActive()
            // Once sent, always complete readback and journal before dispatching the next focus.
            withContext(NonCancellable) {
                serial.withLock {
                    if (mine != revision) return@withLock
                    val data = app.repo.ready()
                    if (app.controller.paused.value) return@withLock
                    val original = app.repo.session()
                    val fallback = Automation.target(target, off, data.prefs, data.catalog, original)
                    val timed = if (!off && fallback?.done == true) app.timetable.active(data) else null
                    val plan = timed?.let { Plan(it.value,it.id,done=true) } ?: fallback ?: return@withLock
                    val display = app.controller.state.value
                    val actual = display.identified ?: return@withLock
                    if (!display.connection.online || !display.connection.usable) return@withLock
                    if (display.trialSeconds > 0) return@withLock
                    if (original != null && (original.owned != actual || original.ownedColors != display.colors.tuning)) {
                        app.repo.session(null)
                        return@withLock
                    }
                    val previous = original?.baseline ?: actual
                    val before = original?.beforeColors ?: display.colors.tuning
                    val colors = data.catalog.find(plan.profile)?.tuning ?: before
                    val pending = Session(previous, display.colors.snap(plan.value),before,colors)
                    if (actual != pending.owned || display.colors.tuning != colors) {
                        app.repo.session(pending)
                        if (!app.controller.apply(plan.value, plan.profile, expected = actual,
                            tuning = colors, expectedColors = display.colors.tuning,automatic=true)) {
                            if (app.controller.state.value.identified == actual) app.repo.session(original)
                            return@withLock
                        }
                    }
                    app.repo.session(if (plan.done) null else pending)
                }
            }
        }
    }
    override fun onInterrupt() { settling?.cancel() }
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
                if (app.controller.apply(session.baseline, expected = session.owned,
                    tuning = session.beforeColors,expectedColors = session.ownedColors,automatic=true)) app.repo.session(null)
            }
        }
        return super.onUnbind(intent)
    }
    companion object { val connected = MutableStateFlow(false) }
}
