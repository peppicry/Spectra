package app.spectra.updates

import android.annotation.SuppressLint
import android.app.*
import android.app.job.*
import android.content.*
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstaller.*
import android.net.Uri
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.NotificationChannelCompat
import androidx.core.content.IntentCompat
import app.spectra.MainActivity
import app.spectra.R
import app.spectra.Spectra
import kotlinx.coroutines.*
import java.io.File

private const val JOB = app.spectra.system.Jobs.UPDATE
private const val NOTICE = 52211
private const val CHANNEL = "spectra.updates"
internal const val PERIOD = 6 * 60 * 60 * 1000L
internal const val SESSION = "session"
internal const val AUTO_ATTEMPT = "autoAttempt"
internal const val CONFIRMATION = "confirmation"

internal fun Context.scheduleChecks(enabled: Boolean) {
    val scheduler = getSystemService(JobScheduler::class.java)
    if (!enabled) {
        scheduler.cancel(JOB)
    } else if (scheduler.getPendingJob(JOB) == null) {
        val work = JobInfo.Builder(JOB,ComponentName(this,UpdateJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(PERIOD)
            .setPersisted(true)
            .build()
        check(scheduler.schedule(work) == JobScheduler.RESULT_SUCCESS)
    }
}

class UpdateJob : JobService() {
    private var running: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as Spectra
        running = app.scope.launch {
            val retry = try { app.updates.check(automatic = true) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { true }
            withContext(Dispatchers.Main) { jobFinished(params, retry) }
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }
}

@SuppressLint("NewApi")
fun Context.mayInstall(): Boolean = try { packageManager.canRequestPackageInstalls() }
    catch (_: NoSuchMethodError) { true } catch (_: SecurityException) { false }

fun Context.openInstallSettings() = startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
    Uri.parse("package:$packageName")))

internal fun Context.clearUpdateNotice() = NotificationManagerCompat.from(this).cancel(NOTICE)

@SuppressLint("MissingPermission")
internal fun Context.notifyUpdate(release: Release, ready: Boolean): Boolean {
    val manager = NotificationManagerCompat.from(this)
    if (!manager.areNotificationsEnabled()) return false
    val title = getString(R.string.updates)
    manager.createNotificationChannel(NotificationChannelCompat.Builder(CHANNEL,NotificationManagerCompat.IMPORTANCE_DEFAULT)
        .setName(title).build())
    val content = Intent(this, MainActivity::class.java).setAction("app.spectra.UPDATES")
    val pending = PendingIntent.getActivity(this,NOTICE,content,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val notice = NotificationCompat.Builder(this,CHANNEL)
        .setSmallIcon(R.drawable.ic_file_download)
        .setContentTitle(getString(R.string.update_version,release.name))
        .setContentText(getString(if (ready) R.string.update_ready else R.string.update_available))
        .setOnlyAlertOnce(true).setContentIntent(pending).setAutoCancel(true).build()
    manager.notify(NOTICE,notice)
    return true
}

internal fun callbackAction(id: Int) = "app.spectra.INSTALL_RESULT.$id"

/** Only the platform installer receives this explicit callback. No Shizuku or su route. */
@SuppressLint("NewApi")
internal suspend fun Context.installSelf(file: File, automatic: Boolean, meta: SharedPreferences,
                                        hash: String, allowed: () -> Boolean) {
    val installer = packageManager.packageInstaller
    val params = SessionParams(SessionParams.MODE_FULL_INSTALL).apply {
        setAppPackageName(packageName)
        setSize(file.length())
        try {
            setRequireUserAction(if (automatic) SessionParams.USER_ACTION_NOT_REQUIRED
                else SessionParams.USER_ACTION_REQUIRED)
        } catch (_: NoSuchMethodError) {
            // The platform will request confirmation using its default policy.
        }
    }
    val previous = meta.getInt(SESSION,-1)
    if (previous != -1) runCatching { installer.abandonSession(previous) }
    val id = installer.createSession(params)
    try {
        installer.openSession(id).use { session ->
            session.openWrite("base.apk",0,file.length()).use { output ->
                file.inputStream().use { input -> input.copyTo(output) }
                session.fsync(output)
            }
            currentCoroutineContext().ensureActive()
            check(allowed())
            val intent = Intent(this,InstallResult::class.java).setAction(callbackAction(id))
            val callback = PendingIntent.getBroadcast(this,id,intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            check(meta.edit().putInt(SESSION,id).remove(CONFIRMATION).putString(AUTO_ATTEMPT,hash).commit())
            session.commit(callback.intentSender)
        }
    } catch (e: Exception) {
        runCatching { installer.abandonSession(id) }
        meta.edit().remove(SESSION).apply()
        throw e
    }
}

class InstallResult : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID,-1)
        if (id < 0 || intent.action != callbackAction(id)) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS,STATUS_FAILURE)
        val confirmation = if (status == STATUS_PENDING_USER_ACTION) {
            IntentCompat.getParcelableExtra(intent,Intent.EXTRA_INTENT,Intent::class.java)
        } else null
        val result = goAsync()
        val app = context.applicationContext as Spectra
        app.scope.launch {
            try { app.updates.onInstallResult(id,status,confirmation) }
            finally { result.finish() }
        }
    }
}
