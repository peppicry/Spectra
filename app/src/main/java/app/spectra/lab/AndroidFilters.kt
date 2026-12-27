@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.lab

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.spectra.MainModel
import app.spectra.R
import app.spectra.domain.Problem
import app.spectra.problemMessage
import app.spectra.system.DisplayState
import app.spectra.system.NativeColors
import app.spectra.ui.*
import kotlinx.coroutines.launch

@Composable
internal fun AndroidFilters(model: MainModel, display: DisplayState, actual: NativeColors, close: () -> Unit) {
    var enabled by rememberSaveable { mutableStateOf(actual.enabled) }
    var level by rememberSaveable { mutableIntStateOf(actual.level ?: 0) }
    var inversion by rememberSaveable { mutableStateOf(actual.inverted) }
    var vivid by rememberSaveable { mutableStateOf(actual.vivid) }
    var adaptive by rememberSaveable { mutableStateOf(actual.adaptive) }
    var comfort by rememberSaveable { mutableStateOf(actual.comfort) }
    var closing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val active = display.trialSeconds > 0
    val editing = !active && !display.applying && !closing
    val draft = NativeColors(
        if (enabled == actual.enabled) actual.dim else if (enabled) 1 else 0,
        if (!enabled || level == (actual.level ?: 0)) actual.level else level,
        if (inversion == actual.inverted) actual.inversion else if (inversion) 1 else 0,
        vivid,adaptive,comfort
    )
    fun dismiss() {
        if (closing) return
        if (active || display.applying) model.endTrial(false)
        close()
    }
    ModalBottomSheet(onDismissRequest = { dismiss() },sheetState=fullSheetState()) {
        Column(Modifier.fillMaxWidth().padding(horizontal=18.dp).imePadding()) {
            Text(s(R.string.android_filters),style=MaterialTheme.typography.headlineSmall)
            Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())) {
                Text(s(R.string.native_hint),Modifier.padding(vertical=10.dp),
                    color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
                val saturation = display.current ?: 100
                Preview(saturation,saturation,Modifier.heightIn(max=156.dp),compact=true)
                if (actual.vivid != null) {
                    Section(R.string.panel_vivid)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal=8.dp)) {
                        for (index in 0..2) SegmentedButton(selected=vivid == index,
                            onClick={ vivid=index },enabled=editing,shape=SegmentedButtonDefaults.itemShape(index,3)) {
                            Text(index.toString())
                        }
                    }
                }
                if (actual.adaptive != null) Toggle(R.string.panel_adaptive,adaptive == 1,enabled=editing) {
                    adaptive = if (it) 1 else 0
                }
                if (actual.comfort != null) Toggle(R.string.panel_comfort,comfort == 1,
                    note=s(R.string.panel_schedule), enabled=editing) { comfort = if (it) 1 else 0 }
                Toggle(R.string.extra_dim,enabled,enabled=editing) { enabled=it }
                if (enabled && editing) {
                    Adjustment(R.string.native_level,level,Scale.INTENSITY) { level=it }
                }
                Toggle(R.string.native_inversion,inversion,enabled=editing) { inversion=it }
                if (display.issue != Problem.NONE) Text(s(problemMessage(display.issue)),
                    style=MaterialTheme.typography.bodySmall,color=cs.error)
            }
            if (display.applying) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (active) Text(s(R.string.trial_note,display.trialSeconds),color=cs.primary,
                style=MaterialTheme.typography.titleSmall)
            FooterActions(if (active) R.string.cancel else R.string.close,
                if (active) R.string.keep_screen else R.string.screen_trial,{dismiss()},{
                    if (active) {
                        closing=true
                        scope.launch {
                            model.endTrial(true).join()
                            if (model.display.value.issue == Problem.NONE) close() else closing=false
                        }
                    } else model.previewNative(draft)
                },primaryEnabled=!display.applying && !closing && (active || actual != draft))
        }
    }
}
