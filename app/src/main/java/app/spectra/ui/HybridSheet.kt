@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spectra.MainModel
import app.spectra.R
import app.spectra.data.Records
import app.spectra.domain.*
import app.spectra.system.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.spectra.lab.AndroidFilters

@Composable internal fun HybridSheet(model:MainModel,close:()->Unit) {
    val ctx=LocalContext.current
    val hybrid=model.app.hybrid
    var installed by remember { mutableStateOf(ctx.hasCompanion()) }
    var enabled by remember { mutableStateOf(hybrid.enabled) }
    val display by model.display.collectAsStateWithLifecycle()
    var filters by rememberSaveable { mutableStateOf(false) }
    val c=display.colors
    val busy=display.applying || display.inspecting || display.connection.busy || display.trialSeconds!=0
    LifecycleResumeEffect(Unit) {
        installed=ctx.hasCompanion()
        onPauseOrDispose {}
    }
    val needsHelper = model.app.journal.pendingNative?.hybrid == true
    val native=c.native
    if(filters && native!=null && c.hybrid) {
        AndroidFilters(model,display,native) { filters=false }
        return
    }
    StudioSheet(Tool.DUAL,close) {
        Text(s(R.string.dual_note),style=MaterialTheme.typography.bodyMedium,color=cs.onSurfaceVariant)
        if (needsHelper) Text(s(R.string.trial_route),color=cs.error)
        Toggle(R.string.dual_toggle,enabled,enabled=(installed || enabled) && !busy &&
            (!model.app.journal.hasPending || needsHelper && !enabled)) {
            hybrid.enabled=it
            enabled=it
            model.refresh()
        }
        if(busy) LoadingBar()
        Text(s(when {
            !installed -> R.string.dual_missing
            c.hybrid && enabled -> R.string.dual_ready
            else -> R.string.dual_off
        }),color=if(c.hybrid) cs.primary else cs.onSurfaceVariant)
        if(installed) {
            FilledTonalButton({
                if(ctx.hasCompanion()) ctx.packageManager.getLaunchIntentForPackage(SHELL_APP)?.let { intent ->
                    runCatching {ctx.startActivity(intent)}
                }
            },Modifier.fillMaxWidth()) { Text(s(R.string.dual_open)) }
            OutlinedButton({model.refresh()},Modifier.fillMaxWidth(),enabled=!busy && enabled) {Text(s(R.string.reconnect))}
        }
        if(c.hybrid && enabled) {
            if(native!=null) Button({filters=true},Modifier.fillMaxWidth(),enabled=!busy) { Text(s(R.string.dual_filters)) }
            else Text(s(R.string.dual_conflict),style=MaterialTheme.typography.bodySmall)
        }
    }
}
