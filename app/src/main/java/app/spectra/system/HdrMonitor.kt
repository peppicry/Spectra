package app.spectra.system

import android.annotation.SuppressLint
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import androidx.core.content.ContextCompat
import app.spectra.Spectra
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import java.util.function.Consumer

// HBM reports whether an HDR layer meets the panel's presentation threshold. Ignore
// format lists, ratio/headroom, brightness settings and historical compositor events.
internal fun hdrPresence(lines: Sequence<String>): Boolean? {
    var found: Boolean? = null
    for (row in lines) {
        val line = row.trim()
        if (!line.startsWith("mIsHdrLayerPresent=")) continue
        if (found != null) return null // Multiple displays, no unique global answer.
        found = line.substringAfter('=').toBooleanStrictOrNull() ?: return null
    }
    return found
}

internal enum class HdrState { CHECKING, WAITING, DETECTED, UNKNOWN, FAILED }

/** Enabled explicitly in LiveService. Brightness callbacks are hints, never proof of HDR. */
internal class HdrMonitor(private val app: Spectra, private val scope: CoroutineScope,
                          private val publish: (HdrState) -> Unit) : DisplayManager.DisplayListener {
    private val manager = app.getSystemService(DisplayManager::class.java)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var running: Job? = null
    private var detach: (() -> Unit)? = null

    fun start() {
        if (running != null) return
        manager.registerDisplayListener(this,Handler(Looper.getMainLooper()))
        // Some displays do not implement ratio notifications. Keep the listener optional.
        detach = runCatching { observeRatio() }.getOrNull()
        publish(HdrState.CHECKING)
        running = scope.launch {
            val ctl = app.controller
            launch {
                combine(ctl.state.map { it.connection.online && !it.connection.busy && it.trialSeconds==0 },
                    ctl.session.map { it?.mode }) { ready, mode -> ready to mode }
                    .distinctUntilChanged().collect { request() }
            }
            var waitForEvent = false
            while (isActive) {
                // A fixed white point can hide a change of content. Only use the slow
                // fallback while the user is watching, with the screen unlocked.
                if (waitForEvent) wake.receive() else withTimeoutOrNull(12_000) { wake.receive() }
                delay(240)
                wake.tryReceive()
                val owner = currentCoroutineContext().job
                val state = try {
                    withContext(Dispatchers.IO) { evaluate { owner.isActive } }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    HdrState.FAILED
                }
                publish(state)
                // A failed command is not an invitation to repeat writes on every heartbeat.
                // Wait for a new display or connection event before trying again.
                waitForEvent = state == HdrState.FAILED
                delay(850)
            }
        }
    }

    private suspend fun evaluate(valid: () -> Boolean): HdrState {
        val ctl = app.controller
        val signal = ctl.hdrPresent() ?: return HdrState.UNKNOWN
        val previous = ctl.session.value
        if (signal && (previous == null || previous.mode == SessionMode.GAMING)) {
            val original = app.repo.ready().original
            val result = withContext(NonCancellable) {
                ctl.protect(SessionMode.HDR,original) { valid() && ctl.session.value == previous }
            }
            if (result == PauseResult.FAILED) return HdrState.FAILED
        } else if (!signal && previous?.mode == SessionMode.HDR) {
            // A title card, player controls or a short gap between scenes can remove HDR briefly.
            delay(1800)
            when (ctl.hdrPresent()) {
                null -> return HdrState.UNKNOWN
                true -> return HdrState.DETECTED
                false -> Unit
            }
            val result = withContext(NonCancellable) { ctl.endSession(previous,valid=valid) }
            if (result == PauseResult.FAILED) return HdrState.FAILED
        }
        return if (signal) HdrState.DETECTED else HdrState.WAITING
    }

    @SuppressLint("NewApi")
    private fun observeRatio(): (() -> Unit)? {
        val display = manager.getDisplay(Display.DEFAULT_DISPLAY) ?: return null
        if (!display.isHdrSdrRatioAvailable) return null
        var boosted = display.hdrSdrRatio > 1f
        val listener = Consumer<Display> { d ->
            val next = runCatching { d.hdrSdrRatio > 1f }.getOrNull()
            if (next != null && boosted != next) {
                boosted = next
                request()
            }
        }
        display.registerHdrSdrRatioChangedListener(ContextCompat.getMainExecutor(app),listener)
        return { display.unregisterHdrSdrRatioChangedListener(listener) }
    }

    fun request() { wake.trySend(Unit) }
    override fun onDisplayAdded(displayId: Int) = request()
    override fun onDisplayRemoved(displayId: Int) = request()
    override fun onDisplayChanged(displayId: Int) {
        if (displayId == Display.DEFAULT_DISPLAY && detach == null) request()
    }
    fun stop() {
        if (running == null) return
        running?.cancel()
        running = null
        manager.unregisterDisplayListener(this)
        runCatching { detach?.invoke() }
        detach = null
    }
}
