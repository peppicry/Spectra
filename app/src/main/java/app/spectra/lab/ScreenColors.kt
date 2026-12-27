@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.lab

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spectra.MainModel
import app.spectra.R
import app.spectra.data.Records
import app.spectra.domain.*
import app.spectra.problemMessage
import app.spectra.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ScreenColors(model: MainModel, records: Records, fromLab: Boolean, close: () -> Unit) {
    val display by model.display.collectAsStateWithLifecycle()
    display.colors.native?.let {
        if (!fromLab) {
            AndroidFilters(model,display,it,close)
            return
        }
    }
    val current = display.colors.tuning
    val initial = remember { if (fromLab) model.screenDraft ?: records.prefs.lab else current.lab() }
    var levels by rememberSaveable { mutableStateOf(initial.levels) }
    var cells by rememberSaveable { mutableStateOf(initial.cells) }
    var custom by rememberSaveable { mutableStateOf(initial.matrix) }
    var edits by rememberSaveable { mutableStateOf(initial.edits) }
    var reset by remember { mutableIntStateOf(0) }
    var live by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var profiles by remember { mutableStateOf(false) }
    val coefficient = remember(cells) { cells.map(LabSettings::coefficient) }
    val draft = remember(levels,coefficient,custom,edits) {
        if (custom && coefficient.any { it == null }) null
        else Tuning(levels,if (custom) coefficient.filterNotNull() else identity,edits)
    }
    val canWrite = display.connection.usable && display.colors.matrix
    val active = display.trialSeconds > 0
    val pending = draft != current
    val valid = draft?.readable() == true
    val scope = rememberCoroutineScope()
    val saved = records.catalog.profiles.filter { it.tuning != null }
    var previouslyActive by remember { mutableStateOf(false) }
    var finishing by remember { mutableStateOf(false) }
    fun load(lab: LabSettings) {
        levels = lab.levels
        cells = lab.cells
        custom = lab.matrix
        edits = lab.edits
        reset++
        revision++
    }
    fun dismiss() {
        live = false
        if (active || display.applying) model.endTrial(false)
        close()
    }
    LaunchedEffect(active) {
        if (previouslyActive && !active && !finishing) live = false
        previouslyActive = active
    }
    // Slider positions are local and immediate. Only one verified write can run at a time.
    LaunchedEffect(live,revision,display.applying) {
        if (!live || !valid || !pending || !canWrite || display.applying || finishing ||
            display.issue != Problem.NONE) return@LaunchedEffect
        delay(160)
        model.preview(requireNotNull(draft))
    }
    ModalBottomSheet(onDismissRequest = { dismiss() },sheetState = fullSheetState()) {
        val focus = LocalFocusManager.current
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp).imePadding()) {
            Text(s(R.string.screen_colors),style = MaterialTheme.typography.headlineSmall)
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(s(if (canWrite) R.string.trial_help else R.string.matrix_needed),
                    Modifier.padding(vertical=6.dp),color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
                val saturation = display.current ?: 100
                // Once the display has a transform, applying the local filter too would double it.
                val simulated = remember(current,draft) {
                    if (current.neutral && draft != null) ColorMatrix(edits.matrix(draft.levels,draft.mix)) else null
                }
                Preview(saturation,saturation,Modifier.heightIn(max=160.dp),extra=simulated,compact=true)
                if (!current.neutral && pending) Text(s(R.string.active_preview),
                    color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
                if (canWrite) Toggle(R.string.live,live) { live=it }
                ColorFields(levels,cells,custom,coefficient,reset,
                    { levels=it;revision++ },{ cells=it;revision++ },{ custom=it;revision++ })
                MoreColors(edits) { edits=it; revision++ }
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton({ load(records.prefs.lab) }) {
                        Glyph(R.drawable.ic_science,modifier=Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s(R.string.screen_source))
                    }
                    if (saved.isNotEmpty()) Box {
                        OutlinedButton({ profiles=true }) { Text(s(R.string.use_profile_colors)) }
                        DropdownMenu(profiles,{ profiles=false }) {
                            saved.forEach { p ->
                                DropdownMenuItem(text={ Text(p.title()) },onClick={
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
            if (display.applying) LinearProgressIndicator(Modifier.fillMaxWidth())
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
            FooterActions(if (active) R.string.cancel else R.string.close,
                if (keep) R.string.keep_screen else R.string.screen_trial,{ dismiss() },{
                    focus.clearFocus()
                    if (keep) {
                        finishing = true
                        live = false
                        scope.launch {
                            model.endTrial(true).join()
                            if (model.display.value.issue == Problem.NONE) close()
                            else finishing = false
                        }
                    } else draft?.let { model.preview(it) }
                }, primaryEnabled=canWrite && !finishing && !display.applying && valid && (keep || pending))
        }
    }
}
