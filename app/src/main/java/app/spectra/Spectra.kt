package app.spectra

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import app.spectra.data.*
import app.spectra.domain.*
import app.spectra.system.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import rikka.shizuku.Shizuku

class Spectra : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val repo by lazy { Repository(this, scope) }
    val journal by lazy { ScreenJournal(this) }
    val timetable by lazy { Timetable(this) }
    internal val accessibilityRecovery by lazy { AccessibilityRecovery(this) }
    val updates by lazy { app.spectra.updates.UpdateController(this) }
    val controller by lazy {
        DisplayController(scope, { value ->
            if (repo.ready().original == null) repo.capture(value)
        }, { id -> recordProfile(id,manual=true) }, journal = journal,
            onAutoApplied = { id -> recordProfile(id,manual=false) },
            onHistoryFailure = { notices.tryEmit(R.string.history_failed) },
            onResumeFade = { frame,restored ->
                repo.resumeFade(AppColors(frame.value,frame.tuning),AppColors(restored.value,restored.tuning))
            },
            auxiliary = { link, main -> LegacyShellRecovery(this).open(link,main) },
            user = android.os.Process.myUserHandle().hashCode(),
            cancelBoot = { launchIO { cancelBootProfile() } },
            manualChange = { timetable.manual() },
            profileColors = { repo.state.value.catalog.find(it)?.tuning })
    }
    private suspend fun recordProfile(id: String, manual: Boolean) {
        repo.catalog { book ->
            if (book.find(id) == null) book else book.copy(last=id, manual=if (manual) id else book.manual)
        }
    }

    @Volatile private var started = false
    private val firstLaunch = java.util.concurrent.atomic.AtomicBoolean(true)
    internal val lastRule = MutableStateFlow<RuleDecision?>(null)
    val notices = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    fun launchIO(action: suspend () -> Unit) = scope.launch {
        try { action() } catch (e: CancellationException) { throw e }
        catch (_: Exception) { notices.tryEmit(R.string.error_data) }
    }

    override fun onCreate() {
        super.onCreate()
        integrations()
        timetable.observe()
        // A single deadline, also checked on reconnect and after process recreation.
        // A protected game is resumed only if its deadline hasn't passed.
        launchIO {
            combine(controller.session,controller.state.map { it.connection.usable && it.connection.online }
                .distinctUntilChanged()) { session, online -> session?.takeIf {
                    online && it.mode == SessionMode.GAMING && it.until > 0 && it.pendingFrom == null
                } }.distinctUntilChanged().collectLatest { game ->
                if (game == null) return@collectLatest
                delay((game.until - System.currentTimeMillis()).coerceAtLeast(0))
                withContext(NonCancellable) {
                    if (controller.endSession(game) == PauseResult.FAILED) notices.tryEmit(R.string.pause_failed)
                }
            }
        }
        // Stop holding a profile that was removed, including during a backup import.
        launchIO {
            controller.pinned.collectLatest { id ->
                if (id == null) return@collectLatest
                repo.state.first { it.ready && it.catalog.find(id) == null }
                if (controller.pinned.value == id) controller.releasePin()
            }
        }
        updates.start()
        Shizuku.addBinderDeadListener {
            // A replacement may have arrived before this main-thread notification.
            if (Shizuku.getBinder() == null &&
                controller.state.value.connection.method in listOf(Access.SYSTEM, Access.SHIZUKU)) controller.disconnect()
        }
        ShizukuSession.observe(scope) {
            if (!started && !journal.hasPending) return@observe
            controller.state.first { it.trialSeconds == 0 && !it.applying }
            val mode = repo.ready().prefs.access
            if (mode in listOf(Access.AUTO, Access.SHIZUKU, Access.SYSTEM))
                controller.connect(mode, recoveryOnly = !started, serviceEvent = true)
        }
        Shizuku.addBinderReceivedListener { ShizukuSession.changed() }
        Shizuku.addRequestPermissionResultListener { _, _ -> ShizukuSession.changed() }
    }

    suspend fun recoverDisplay() {
        if (!journal.hasPending) return
        val mode = repo.ready().prefs.access
        if (mode != Access.DEMO) controller.connect(mode,recoveryOnly=true)
        if (!journal.hasPending && repo.state.value.schedule.isNotEmpty()) timetable.enqueue()
    }

    internal suspend fun connectForBoot(mode: Access, pending: () -> Boolean) {
        started = true // Binder and permission callbacks can now reconnect while the job waits.
        controller.connect(mode, bootPending = pending)
    }

    suspend fun start(fromActivity: Boolean) {
        val records = repo.ready()
        val initial = !started
        started = true
        if (initial || !controller.state.value.applying) controller.connect(records.prefs.access)
        if (fromActivity && firstLaunch.getAndSet(false) && !controller.paused.value) {
            if (records.schedule.isEmpty())
                records.startupProfile(controller.state.value)?.let { controller.apply(it.value, it.id,automatic=true) }
            else timetable.evaluate()
        }
    }
}

class MainModel(application: Application) : AndroidViewModel(application) {
    val app = application as Spectra
    val data = app.repo.state
    val display = app.controller.state
    val notices = app.notices
    val draft = MutableStateFlow<Preferences?>(null)
    var screenDraft: LabSettings? = null
    private val reconnecting = java.util.concurrent.atomic.AtomicBoolean()
    fun refresh(tryRoot: Boolean = false) = app.launchIO {
        if (!reconnecting.compareAndSet(false,true)) return@launchIO
        try {
            val current = display.value
            if (!current.connection.busy && !current.inspecting && !current.applying && current.trialSeconds == 0)
                app.controller.connect(app.repo.ready().prefs.access, tryRoot)
        } finally { reconnecting.set(false) }
    }
    fun inspect() = app.launchIO { app.controller.inspect() }
    fun request() {
        app.launchIO {
            if (safely { boundedIo { Shizuku.requestPermission(11) } } == null) refresh()
        }
    }
    fun save(edit: (Preferences) -> Preferences) = app.launchIO {
        val before = app.repo.ready().prefs
        app.repo.preferences(edit)
        val p = edit(before)
        if (before.automation && !p.automation) app.accessibilityRecovery.configure(false)
        if (before.realtime && !p.realtime) app.controller.stopRealtime()
        if (p.access != before.access) app.controller.connect(p.access, p.access == Access.AUTO)
    }
    fun profiles(edit: (Catalog) -> Catalog) = app.launchIO { app.repo.catalog(edit) }
    fun select(value: Int, end: Boolean = false) {
        app.controller.select(value, data.value.prefs.realtime)
        if (end) finish()
    }
    fun finish() = app.controller.finishGesture()
    fun apply(value: Int, profile: String? = null, restore: Boolean = false) = app.launchIO {
        if (app.controller.apply(value, profile)) {
            if (restore && !display.value.connection.local) app.repo.capture(null)
            notices.tryEmit(if (display.value.connection.local) R.string.demo_applied else R.string.applied)
        } else notices.tryEmit(problemMessage(display.value.issue))
    }
    // Close or background can arrive before the first write has started its timer.
    private var previewJob: Job? = null
    private fun startPreview(action: suspend () -> Boolean): Job {
        val previous = previewJob
        return app.launchIO {
            previous?.join()
            if (!action()) notices.tryEmit(problemMessage(display.value.issue))
        }.also { previewJob = it }
    }
    fun preview(tuning: Tuning) = startPreview { app.controller.preview(tuning) }
    fun previewMix(tuning: Tuning,value: Int,reference: Adjustment) =
        startPreview { app.controller.preview(tuning,value,reference) }
    fun endTrial(keep: Boolean, restoreAfterApproval: Boolean = false): Job {
        val write = previewJob
        return app.launchIO {
            write?.join()
            if (!app.controller.endTrial(keep,restoreAfterApproval)) notices.tryEmit(problemMessage(display.value.issue))
        }
    }
    fun cancelTrialOnStop() {
        if (display.value.trialSeconds > 0 || previewJob?.isActive == true) endTrial(false)
    }
    fun previewNative(options: NativeColors) = startPreview { app.controller.previewNative(options) }
    fun setLayer(pkg: String, percent: Int) = app.launchIO {
        notices.tryEmit(if (app.controller.setLayer(pkg,percent)) R.string.layer_changed else problemMessage(display.value.issue))
    }
    internal val profileImport = MutableStateFlow<ProfileImport?>(null)
    internal fun finishImport(review: ProfileImport, choices: Map<Int,String?>?) {
        if (!profileImport.compareAndSet(review,null) || choices == null) return
        app.launchIO {
            app.repo.importProfiles(review,choices)
            notices.tryEmit(R.string.ok)
        }
    }

    fun transfer(uri: Uri, importing: Boolean, profiles: Boolean) = app.launchIO {
        if (importing && profiles) {
            profileImport.value = app.repo.reviewProfiles(uri)
            return@launchIO
        }
        app.repo.transfer(uri, importing, profiles)
        if (importing && !profiles) refresh()
        notices.tryEmit(R.string.ok)
    }
}

fun problemMessage(problem: Problem) = when (problem) {
    Problem.SHELL_RANGE -> R.string.shell_range
    Problem.NEEDS_MATRIX -> R.string.matrix_needed
    Problem.REVIEW -> R.string.review_tuning
    Problem.UNSAFE -> R.string.unsafe_tuning
    Problem.EXTERNAL -> R.string.external
    Problem.FILTER -> R.string.filter
    Problem.MISMATCH -> R.string.mismatch
    Problem.DENIED -> R.string.denied
    else -> R.string.unavailable
}
