package app.spectra.system

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import app.spectra.Spectra
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Backup for process death. The in-process timer remains the primary deadline. */
class RecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as Spectra
        val result = goAsync()
        app.launchIO {
            try { if (app.journal.hasPending) enqueue(app) }
            finally { result.finish() }
        }
    }

    companion object {
        private const val JOB = Jobs.RECOVERY
        private fun alarm(context: Context) = PendingIntent.getBroadcast(context,0,
            Intent(context,RecoveryReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        fun schedule(context: Context, delayMs: Long = 12_000L) {
            context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,SystemClock.elapsedRealtime()+delayMs,alarm(context))
        }

        fun enqueue(app: Spectra) {
            val accepted = runCatching {
                val info = JobInfo.Builder(JOB,ComponentName(app,RecoveryJob::class.java))
                    .setOverrideDeadline(0)
                    .setBackoffCriteria(30_000,JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                    .build()
                app.getSystemService(JobScheduler::class.java).schedule(info) == JobScheduler.RESULT_SUCCESS
            }.getOrDefault(false)
            if (!accepted) {
                schedule(app,60_000)
                app.launchIO { recoverAttempt({ app.journal.hasPending }) { app.recoverDisplay() } }
            }
        }

        fun cancel(context: Context) {
            context.getSystemService(AlarmManager::class.java).cancel(alarm(context))
        }
    }
}

/** Leave enough room for the probe, several commands and the final readback.
 * The journal, not the number of attempts, determines when to stop. */
internal suspend fun recoverAttempt(pending: () -> Boolean, restore: suspend () -> Unit): Boolean {
    return try {
        if (pending()) withTimeoutOrNull(60_000L) { restore() }
        pending()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        true
    }
}

class RecoveryJob : JobService() {
    private var running: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as Spectra
        running = app.launchIO {
            val retry = recoverAttempt({ app.journal.hasPending }) { app.recoverDisplay() }
            withContext(Dispatchers.Main) {
                running = null
                jobFinished(params,retry)
            }
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean {
        val active = running ?: return false
        running = null
        active.cancel()
        return true
    }
}
