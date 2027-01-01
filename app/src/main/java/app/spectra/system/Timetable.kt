package app.spectra.system

import android.app.*
import android.app.job.*
import android.content.*
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import app.spectra.Spectra
import app.spectra.data.Records
import app.spectra.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class Timetable(private val app: Spectra) {
    private val cache = app.getSharedPreferences("daily_state",Context.MODE_PRIVATE)
    private val serial = Mutex()
    @Volatile var focus: String? = null
    @Volatile private var deferred = false

    /** A normal app switch should not enqueue a new Android job for an already handled slot. */
    fun retryDeferred() {
        if (deferred) app.launchIO { evaluate() }
    }
    private val unlock = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_USER_PRESENT) enqueue()
        }
    }

    fun manual() {
        if (app.repo.state.value.schedule.isNotEmpty())
            cache.edit { putLong("manual",System.currentTimeMillis()) }
    }

    fun active(data: Records, now: Long = System.currentTimeMillis()): Profile? {
        val window = data.schedule.window(now) ?: return null
        if (cache.getLong("manual",0L) in window.start..now) return null
        return data.catalog.find(window.entry.profile)
    }

    fun observe() {
        app.launchIO {
            var listening = false
            var previous: List<Daily>? = null
            app.repo.state.filter { it.ready }.map { it.schedule }.distinctUntilChanged().collect { entries ->
                if (listening != entries.isNotEmpty()) {
                    if (listening) app.unregisterReceiver(unlock)
                    else ContextCompat.registerReceiver(app,unlock,IntentFilter(Intent.ACTION_USER_PRESENT),
                        ContextCompat.RECEIVER_NOT_EXPORTED)
                    listening = !listening
                }
                if (previous != null || entries.isNotEmpty()) arm(entries)
                if (previous != null) {
                    cache.edit { clear() }
                    if (entries.isNotEmpty()) enqueue()
                }
                previous = entries
            }
        }
    }

    private fun arm(entries: List<Daily>) {
        val alarm = app.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(app,0,Intent(app,ScheduleReceiver::class.java).setAction("app.spectra.DAILY"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val next = entries.window(System.currentTimeMillis())?.next
        if (next == null) alarm.cancel(intent)
        else alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,next,intent)
    }

    fun enqueue() {
        val job = JobInfo.Builder(Jobs.DAILY,ComponentName(app,ScheduleJob::class.java))
            .setOverrideDeadline(0).build()
        val scheduler = app.getSystemService(JobScheduler::class.java)
        val queued = runCatching {
            scheduler.getPendingJob(job.id) != null || scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS
        }.getOrDefault(false)
        if (!queued) app.launchIO { evaluate() }
    }

    private fun idle(data: Records): Boolean {
        if (app.controller.pinned.value != null || app.controller.paused.value || app.journal.hasPending || data.prefs.access == Access.DEMO ||
            app.getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
            !app.getSystemService(PowerManager::class.java).isInteractive) return false
        val now = System.currentTimeMillis()
        val rule = data.catalog.rules[focus]?.takeIf { data.prefs.automation && it.active(now) } ?: return true
        val state = app.controller.state.value
        val current = AppColors(state.identified ?: return false,state.colors.tuning)
        val landscape = app.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        return !state.colors.supports(rule.colorsAt(data.catalog,current,state.colors,now,landscape),app.journal::approved)
    }

    suspend fun evaluate() = serial.withLock {
        val data = app.repo.ready()
        arm(data.schedule)
        val now = System.currentTimeMillis()
        val slot = data.schedule.window(now)
        if (slot == null || cache.getLong("sent",0) == slot.start || cache.getLong("manual",0L) in slot.start..now) {
            deferred = false
            return@withLock
        }
        val profile = data.catalog.find(slot.entry.profile) ?: return@withLock
        deferred = true
        if (!idle(data) || app.repo.session() != null) return@withLock
        if (!app.controller.state.value.connection.online) app.start(false)
        val display = app.controller.state.value
        if (!display.canRestore(profile)) return@withLock
        val tuning = display.colors.profileTuning(profile)
        if (tuning != null && !app.journal.approved(tuning)) return@withLock
        val applied = app.controller.apply(profile.value,profile.id,expected=display.identified,
            tuning=tuning,expectedColors=display.colors.tuning,automatic=true,guard={
                val current = app.repo.state.value
                current.ready && current.prefs.access == data.prefs.access && idle(current) && active(current) == profile
            })
        // Only a deferred slot may be retried on an idle event. Never replay a refused command.
        deferred = false
        if (applied) cache.edit { putLong("sent",slot.start) }
    }
}

class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "app.spectra.DAILY" && intent.action != Intent.ACTION_TIME_CHANGED &&
            intent.action != Intent.ACTION_TIMEZONE_CHANGED) return
        (context.applicationContext as Spectra).timetable.enqueue()
    }
}

class ScheduleJob : JobService() {
    private var running: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as Spectra
        running = app.launchIO {
            try { app.timetable.evaluate() }
            finally {
                withContext(Dispatchers.Main) {
                    running = null
                    jobFinished(params,false)
                }
            }
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        running = null
        return true
    }
}
