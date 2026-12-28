package app.spectra.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.spectra.MainModel
import app.spectra.R
import app.spectra.domain.*
import app.spectra.lab.liveColorPreview
import app.spectra.problemMessage
import app.spectra.system.DisplayState
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class HomeContrast {
    var selected by mutableStateOf(false)
    var draft by mutableStateOf<Int?>(null)
    var testing by mutableStateOf(false)
    var demo by mutableIntStateOf(100)

    fun current(state: DisplayState) = if (state.connection.local) demo else state.colors.tuning.levels.first()
    fun value(state: DisplayState) = draft ?: current(state)

    @Composable fun photo(state: DisplayState): ColorMatrix? {
        val value = value(state)
        val local = state.connection.local
        val tuning = state.colors.tuning
        return remember(value,local,tuning,selected) {
            // Only simulate contrast when the display isn't already applying the transform.
            val level = if (selected) value else if (local) demo else 100
            if (level == 100 || !tuning.neutral) null
            else ColorMatrix(tuning.edits.matrix(tuning.withContrast(level).levels,tuning.mix))
        }
    }
}

@Composable
internal fun ContrastControl(model: MainModel, state: DisplayState, control: HomeContrast, realtime: Boolean,
                             entry: MutableState<Boolean>? = null) {
    val scope = rememberCoroutineScope()
    val local = state.connection.local
    val current = state.colors.tuning
    val level = control.value(state)
    val draft = remember(level,current) { current.withContrast(level) }
    val valid = local || state.colors.readable(draft)
    val pending = level != control.current(state)
    val active = control.testing && state.trialSeconds > 0
    val live = realtime && !local
    var finishing by remember { mutableStateOf(false) }
    var lastWrite by remember { mutableStateOf<Job?>(null) }

    fun submit(value: Tuning): Job {
        control.testing = true
        return model.preview(value).also { lastWrite = it }
    }
    fun reset() {
        control.testing = false
        control.draft = null
        lastWrite = null
    }
    fun finish(keep: Boolean) {
        finishing = true
        scope.launch {
            model.endTrial(keep).join()
            reset()
            finishing = false
        }
    }

    val sending = liveColorPreview(model.display,
        live && !local && !finishing && state.issue == Problem.NONE,
        draft.takeIf { valid && control.draft != null },::submit)
    LaunchedEffect(lastWrite,active) {
        val write = lastWrite ?: return@LaunchedEffect
        write.join()
        if (!finishing && model.display.value.trialSeconds == 0) reset()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { control.draft = null }
    LaunchedEffect(state.issue) { if (state.issue != Problem.NONE) control.draft = null }
    DisposableEffect(control) {
        onDispose {
            if (control.testing && !finishing) model.endTrial(false)
            reset()
        }
    }

    FactorControl(level,{ control.draft = it },{},contrast=true,showTitle=false,entry=entry)
    if (!local) Toggle(R.string.live,live,enabled = !finishing &&
        (live || (!state.applying && state.issue == Problem.NONE))) { v -> model.save { it.copy(realtime=v) } }

    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp)) {
        if (!valid || state.issue != Problem.NONE) {
            Text(s(if (!valid) R.string.unsafe_tuning else problemMessage(state.issue)),
                style=MaterialTheme.typography.bodySmall,color=cs.error)
        }
        if (active) Text(s(R.string.trial_note,state.trialSeconds),
            style=MaterialTheme.typography.titleSmall,color=cs.primary)
        val busy = finishing || sending || state.applying || (control.testing && !active)
        val keep = active && !pending
        FooterActions(
            if (control.testing) R.string.cancel else R.string.restore,
            when {
                local -> R.string.apply
                live || keep -> R.string.keep_screen
                else -> R.string.screen_trial
            },
            {
                if (control.testing) finish(false)
                else control.draft = 100
            },
            {
                when {
                    local -> { control.demo = level; control.draft = null }
                    keep -> finish(true)
                    else -> submit(draft)
                }
            },
            secondaryEnabled = !finishing && (control.testing || level != 100),
            primaryEnabled = !busy && state.connection.usable && valid && (keep || (!live && pending))
        )
    }
}
