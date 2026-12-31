package app.spectra.system

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.os.PersistableBundle
import android.os.SystemClock
import app.spectra.Spectra
import app.spectra.data.Json
import app.spectra.domain.Access
import app.spectra.domain.Profile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext

private const val JOB = Jobs.BOOT
private const val EXPIRES = "expires"
private const val PROFILE = "profile"
private const val MODE = "access"
private const val FACTOR = "factor"
private const val TUNING = "tuning"

private fun Profile.tuningKey() = tuning?.let { Json.tuning(it).toString() }

internal fun Spectra.cancelBootProfile() {
    getSystemService(JobScheduler::class.java).cancel(JOB)
}

private suspend fun Spectra.restoreBootProfile(profile: Profile, mode: Access, until: Long) =
    BootProfileRestore(repo.state, controller, SystemClock::elapsedRealtime, ::connectForBoot)
        .run(profile, mode, until)

/** The receiver must finish promptly even when Shizuku starts after the first unlock. */
internal suspend fun Spectra.scheduleBootProfile(profile: Profile, mode: Access) {
    if (controller.bootFinished.value) return
    val until = SystemClock.elapsedRealtime() + BOOT_WINDOW_MS
    val scheduled = runCatching {
        val extras = PersistableBundle().apply {
            putLong(EXPIRES, until)
            putString(PROFILE, profile.id)
            putString(MODE, mode.name)
            putInt(FACTOR, profile.value)
            putString(TUNING, profile.tuningKey())
        }
        val job = JobInfo.Builder(JOB, ComponentName(this, BootProfileJob::class.java))
            .setExtras(extras)
            .setOverrideDeadline(0)
            .build()
        getSystemService(JobScheduler::class.java).schedule(job) == JobScheduler.RESULT_SUCCESS
    }.getOrDefault(false)
    if (controller.bootFinished.value) {
        if (scheduled) cancelBootProfile()
    } else if (!scheduled) {
        // Keep listening in the app process if the scheduler declines the job.
        launchIO { restoreBootProfile(profile, mode, until) }.join()
    }
}

class BootProfileJob : JobService() {
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as Spectra
        val extras = params.extras
        val until = extras.getLong(EXPIRES)
        if (SystemClock.elapsedRealtime() >= until || app.controller.bootFinished.value) return false
        running = app.launchIO {
            try {
                val data = app.repo.ready()
                val profile = data.bootProfile() ?: return@launchIO
                if (profile.id != extras.getString(PROFILE) || data.prefs.access.name != extras.getString(MODE) ||
                    profile.value != extras.getInt(FACTOR,-1) || profile.tuningKey() != extras.getString(TUNING))
                    return@launchIO
                app.restoreBootProfile(profile, data.prefs.access, until)
            } finally {
                withContext(Dispatchers.Main) {
                    running = null
                    jobFinished(params, false)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        running = null
        return !(application as Spectra).controller.bootFinished.value &&
            SystemClock.elapsedRealtime() < params.extras.getLong(EXPIRES)
    }
}
