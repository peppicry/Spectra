package app.spectra.system

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import app.spectra.Spectra
import kotlinx.coroutines.withTimeoutOrNull

/** Backup for process death. The in-process timer remains the primary deadline. */
class RecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as Spectra
        val result = goAsync()
        app.launchIO {
            try {
                if (!app.journal.hasPending) return@launchIO
                val next = intent.getIntExtra(ATTEMPT,0) + 1
                if (next in delays.indices) schedule(app,next)
                withTimeoutOrNull(8_000) { app.recoverDisplay() }
            } finally { result.finish() }
        }
    }

    companion object {
        private const val ATTEMPT = "attempt"
        private val delays = longArrayOf(12_000,30_000,120_000)
        private fun alarm(context: Context, index: Int) = PendingIntent.getBroadcast(context,0,
            Intent(context,RecoveryReceiver::class.java).putExtra(ATTEMPT,index),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        fun schedule(context: Context, index: Int = 0) {
            context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,SystemClock.elapsedRealtime()+delays[index],alarm(context,index))
        }

        fun cancel(context: Context) {
            context.getSystemService(AlarmManager::class.java).cancel(alarm(context,0))
        }
    }
}
