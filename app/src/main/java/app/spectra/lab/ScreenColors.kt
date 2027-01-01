@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.lab

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spectra.MainModel
import app.spectra.R
import app.spectra.data.Records
import app.spectra.domain.*
import app.spectra.problemMessage
import app.spectra.system.DisplayState
import app.spectra.ui.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

@Composable
fun ScreenColors(model: MainModel, records: Records, fromLab: Boolean, close: () -> Unit) {
    val display by model.display.collectAsStateWithLifecycle()
    display.colors.native?.let {
        if (!fromLab && !display.colors.hybrid) {
            AndroidFilters(model,display,it,close)
            return
        }
    }
    val initial = remember { if (fromLab) model.screenDraft ?: records.prefs.lab else display.colors.tuning.lab() }
    ScreenColorEditor(model.display, initial, records, model::preview, model::endTrial, close,
        saveLive={ v -> model.save { it.copy(realtime=v) } })
}

@Composable
internal fun ScreenColorEditor(
    state: StateFlow<DisplayState>, initial: LabSettings, records: Records,
    preview: (Tuning) -> Job, endTrial: (Boolean) -> Job, close: () -> Unit,
    saveLive: (Boolean) -> Unit = {}
) {
    val display by state.collectAsStateWithLifecycle()
    val current = display.colors.tuning
    var levels by rememberSaveable { mutableStateOf(initial.levels) }
    var cells by rememberSaveable { mutableStateOf(initial.cells) }
    var custom by rememberSaveable { mutableStateOf(initial.matrix) }
    var edits by rememberSaveable { mutableStateOf(initial.edits) }
    var reset by remember { mutableIntStateOf(0) }
    var live by remember { mutableStateOf(records.prefs.realtime) }
    // Loading a draft, rotating or reconnecting must never start a display test.
    var interacting by remember { mutableStateOf(false) }
    var profiles by remember { mutableStateOf(false) }
    val coefficient = remember(cells) { cells.map(LabSettings::coefficient) }
    val draft = remember(levels,coefficient,custom,edits) {
        if (custom && coefficient.any { it == null }) null
        else Tuning(levels,if (custom) coefficient.filterNotNull() else identity,edits).effective()
    }
    val canWrite = display.connection.usable && display.colors.matrix
    val active = display.trialSeconds > 0
    val pending = draft != current
    val valid = draft?.let(display.colors::readable) == true
    val scope = rememberCoroutineScope()
    val saved = remember(records.catalog) { records.catalog.profiles.filter { it.tuning != null } }
    var previouslyActive by remember { mutableStateOf(false) }
    var finishing by remember { mutableStateOf(false) }
    val sending = liveColorPreview(state,live && interacting && canWrite && !finishing && display.issue == Problem.NONE,
        draft.takeIf { valid },preview)
    fun load(lab: LabSettings) {
        interacting = false
        levels = lab.levels
        cells = lab.cells
        custom = lab.matrix
        edits = lab.edits
        reset++
    }
    fun dismiss() {
        interacting = false
        if (active || display.applying || sending) endTrial(false)
        close()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { interacting = false }
    LaunchedEffect(active,canWrite,display.issue) {
        if ((previouslyActive && !active) || !canWrite || display.issue != Problem.NONE) interacting = false
        previouslyActive = active
    }
    SpectraSheet(Facet.GENERAL, onDismissRequest = { dismiss() },sheetState = fullSheetState()) {
        val focus = LocalFocusManager.current
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp).imePadding()) {
            val pulse = feedback()
            FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
                itemVerticalAlignment=Alignment.CenterVertically) {
                SheetTitle(R.string.screen_colors,R.drawable.ic_tune,Facet.GENERAL,Modifier.padding(end=8.dp))
                if (canWrite) {
                    val enabled = !finishing && (live || (!display.applying && display.issue == Problem.NONE))
                    Row(Modifier.heightIn(min=48.dp).testTag("liveScreenColors")
                        .toggleable(live,enabled,Role.Switch) { pulse(); live=it; interacting=it; saveLive(it) },
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text(s(R.string.screen_live),style=MaterialTheme.typography.labelLarge,
                            color=if (live) cs.primary else cs.onSurfaceVariant)
                        SpectraSwitch(live,null,enabled=enabled)
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(s(when {
                    !canWrite -> R.string.matrix_needed
                    live -> R.string.screen_live_help
                    else -> R.string.trial_help
                }),
                    Modifier.padding(vertical=6.dp),color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
                val saturation = display.current ?: 100
                // Once the display has a transform, applying the local filter too would double it.
                val simulated = remember(current,draft) {
                    if (current.neutral && draft != null) ColorMatrix(edits.matrix(draft.levels,draft.mix)) else null
                }
                Preview(saturation,saturation,Modifier.heightIn(max=160.dp),extra=simulated,compact=true)
                ColorFields(levels,cells,custom,coefficient,reset,
                    { levels=it; interacting=true },{ cells=it; interacting=true },{ custom=it; interacting=true })
                MoreColors(edits) { edits=it; interacting=true }
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton({ load(records.prefs.lab) }) {
                        Glyph(R.drawable.ic_science,modifier=Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s(R.string.screen_source))
                    }
                    if (saved.isNotEmpty()) Box {
                        OutlinedButton({ profiles=true }) { Text(s(R.string.use_profile_colors)) }
                        SpectraMenu(profiles,{ profiles=false }) {
                            saved.forEach { p ->
                                SpectraItem(text={ Text(p.title()) },
                                    leadingIcon=if(expressive) ({ ProfileMark(p) }) else null,onClick={
                                    load(requireNotNull(p.tuning).lab())
                                    profiles=false
                                })
                            }
                        }
                    }
                }
                OutlinedButton({ focus.clearFocus(); load(LabSettings()) },Modifier.fillMaxWidth(),
                    enabled = draft?.neutral != true || custom) {
                    Glyph(R.drawable.ic_restart_alt,modifier=Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(s(R.string.screen_reset))
                }
            }
            Box(Modifier.fillMaxWidth().height(4.dp)) {
                if (display.applying && !live) LoadingBar()
            }
            val issue = when {
                !valid && draft != null -> R.string.unsafe_tuning
                display.issue != Problem.NONE -> problemMessage(display.issue)
                display.connection.read.problem == Problem.FILTER -> R.string.filter
                else -> null
            }
            if (issue != null) Text(s(issue),color=cs.error,style=MaterialTheme.typography.bodySmall)
            if (active) Text(s(R.string.trial_note,display.trialSeconds),
                Modifier.testTag("trialTimer"),color=cs.primary,style=MaterialTheme.typography.titleSmall)
            val keep = active && !pending
            FooterActions(if (active || sending || display.applying) R.string.cancel else R.string.close,
                if (live && interacting || keep) R.string.keep_screen else R.string.screen_trial,{ dismiss() },{
                    focus.clearFocus()
                    if (keep) {
                        finishing = true
                        interacting = false
                        scope.launch {
                            endTrial(true).join()
                            if (state.value.issue == Problem.NONE) close()
                            else finishing = false
                        }
                    } else draft?.let { preview(it) }
                }, secondaryEnabled=!finishing, primaryEnabled=canWrite && !finishing && !sending &&
                    !display.applying && valid && (keep || ((!live || !interacting) && pending)))
        }
    }
}

// Keep only the latest draft while Android verifies a write, even if it returns to neutral.
@Composable
internal fun liveColorPreview(
    state: StateFlow<DisplayState>, enabled: Boolean, draft: Tuning?, preview: (Tuning) -> Job
): Boolean {
    var sending by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(draft.takeIf { enabled })
    val submit by rememberUpdatedState(preview)
    LaunchedEffect(state,enabled) {
        if (!enabled) return@LaunchedEffect
        snapshotFlow { latest }.conflate().collect { target ->
            val now = state.value
            if (target == null || target != latest || target == now.colors.tuning || now.applying ||
                !now.connection.usable || !now.colors.matrix || now.issue != Problem.NONE) return@collect
            sending = true
            try { submit(target).join() } finally { sending = false }
        }
    }
    return sending
}
