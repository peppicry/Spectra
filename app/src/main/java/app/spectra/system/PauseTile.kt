package app.spectra.system

import android.service.quicksettings.*
import android.widget.Toast
import app.spectra.Spectra
import app.spectra.R
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex

private val operation = Mutex()
fun Spectra.togglePause(discard: Boolean = false) = launchIO {
    if (!operation.tryLock()) return@launchIO
    try {
        val data = repo.ready()
        val d = controller.state.value
        if (!discard && !d.connection.online && !d.applying && d.trialSeconds == 0) start(false)
        val message = when (controller.togglePause(data.original,discard)) {
            PauseResult.HELD -> R.string.paused_hold
            PauseResult.RESTORED -> R.string.paused_reset
            PauseResult.RESUMED -> R.string.resumed
            PauseResult.CHANGED -> R.string.paused_changed
            PauseResult.FAILED -> R.string.pause_failed
        }
        withContext(Dispatchers.Main) { Toast.makeText(this@togglePause,message,Toast.LENGTH_SHORT).show() }
    } finally { operation.unlock() }
}

class PauseTile : TileService() {
    private var observing: Job? = null
    override fun onStartListening() {
        super.onStartListening()
        val app = application as Spectra
        observing?.cancel()
        observing = app.launchIO {
            app.controller.paused.collect { paused ->
                withContext(Dispatchers.Main) {
                    qsTile?.apply {
                        label = getString(if (paused) R.string.resume_title else R.string.pause_title)
                        contentDescription = label
                        state = if (paused) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                        updateTile()
                    }
                }
            }
        }
    }
    override fun onClick() {
        super.onClick()
        unlockAndRun { (application as Spectra).togglePause() }
    }
    override fun onStopListening() { observing?.cancel(); super.onStopListening() }
}
