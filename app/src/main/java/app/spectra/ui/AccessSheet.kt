package app.spectra.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spectra.MainModel
import app.spectra.R
import app.spectra.domain.*
import app.spectra.system.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

internal val LinkState.label get() = when (this) {
    LinkState.ONLINE -> R.string.access_connected
    LinkState.CHECKING -> R.string.access_connecting
    LinkState.LIMITED -> R.string.access_limited
    LinkState.OFFLINE -> R.string.access_offline
    LinkState.FAILED -> R.string.access_failed
    LinkState.DEMO -> R.string.access_local
}

internal val Check.label get() = when (this) {
    Check.AVAILABLE -> R.string.access_available
    Check.UNTESTED -> R.string.untested
    Check.UNAVAILABLE -> R.string.unknown
    Check.INCONCLUSIVE -> R.string.access_inconclusive
    Check.INCOMPATIBLE -> R.string.access_incompatible
    Check.FAILED -> R.string.access_failed
    Check.CHECKING -> R.string.access_check
}

@Composable
internal fun Connection.activeName(): String = when {
    local -> s(R.string.demo)
    !online -> "—"
    method == Access.SYSTEM -> s(R.string.system_name)
    method == Access.SHIZUKU && uid == 2000 -> "Shizuku · Shell"
    else -> s(method.label)
}

@Composable
internal fun accessSummary(c: Connection): String = when {
    c.busy -> s(R.string.access_connecting)
    c.online -> c.activeName() + " · " + s(c.linkState.label)
    c.local && c.problem == Problem.NONE -> s(R.string.demo)
    else -> s(c.linkState.label)
}

@Composable
internal fun checkColor(check: Check): Color {
    val dark = cs.surface.luminance() < .5f
    return when (check) {
        Check.AVAILABLE -> if (dark) Color(0xff62dfa1) else Color(0xff066334)
        Check.UNTESTED,Check.INCONCLUSIVE,Check.INCOMPATIBLE -> if (dark) Color(0xffffcc70) else Color(0xff814b00)
        Check.UNAVAILABLE -> cs.onSurfaceVariant
        Check.FAILED -> cs.error
        Check.CHECKING -> cs.primary
    }
}

@Composable
internal fun CheckLabel(check: Check) {
    val color = checkColor(check)
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        if (check == Check.CHECKING) CircularProgressIndicator(Modifier.size(16.dp),strokeWidth=2.dp)
        else Glyph(when (check) {
            Check.AVAILABLE -> R.drawable.ic_check
            Check.UNTESTED,Check.INCONCLUSIVE -> R.drawable.ic_info
            Check.INCOMPATIBLE -> R.drawable.ic_warning
            Check.FAILED -> R.drawable.ic_close
            else -> R.drawable.ic_remove
        },tint=color,modifier=Modifier.size(18.dp))
        Text(s(check.label),style=MaterialTheme.typography.labelLarge,color=color)
    }
}

@Composable
internal fun LinkState.accent() = checkColor(when (this) {
        LinkState.ONLINE -> Check.AVAILABLE
        LinkState.CHECKING -> Check.CHECKING
        LinkState.LIMITED -> Check.INCOMPATIBLE
        LinkState.FAILED -> Check.FAILED
        else -> Check.UNAVAILABLE
    })

internal val LinkState.icon get() = when (this) {
    LinkState.ONLINE -> R.drawable.ic_link
    LinkState.LIMITED,LinkState.FAILED -> R.drawable.ic_warning
    LinkState.DEMO -> R.drawable.ic_visibility
    LinkState.CHECKING -> R.drawable.ic_refresh
    LinkState.OFFLINE -> R.drawable.ic_link_off
}

@Composable
internal fun ConnectionSummary(c: Connection) {
    val status = c.linkState
    val accent = status.accent()
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        if (c.busy) CircularProgressIndicator(Modifier.size(24.dp),strokeWidth=2.dp)
        else Glyph(status.icon,tint=accent)
        Column(Modifier.weight(1f)) {
            Text(if (c.readAttempt > 0) s(R.string.access_retrying) else s(status.label),
                style=MaterialTheme.typography.titleMedium,color=accent)
            if (c.online || c.local) Text(c.activeName(),style=MaterialTheme.typography.bodyMedium)
        }
        if (c.online && c.uid != null) Text("UID ${c.uid}",style=MaterialTheme.typography.labelLarge,
            color=cs.onSurfaceVariant)
    }
}

@Composable
private fun MethodPicker(c: Connection, configured: Access, close: () -> Unit, select: (Access) -> Unit) {
    SpectraDialog(facet=Facet.ACCESS,icon=R.drawable.ic_shield,
        onDismissRequest=close,title={ Text(s(R.string.access_choose)) },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).selectableGroup()) {
            Access.entries.forEach { option ->
                val selected = option == configured
                val (icon,hint) = when (option) {
                    Access.AUTO -> R.drawable.ic_tune to R.string.access_auto_hint
                    Access.SYSTEM -> R.drawable.ic_shield to R.string.access_system_hint
                    Access.ROOT -> R.drawable.ic_settings to R.string.access_root_hint
                    Access.SHIZUKU -> R.drawable.ic_link to R.string.access_shizuku_hint
                    Access.DEMO -> R.drawable.ic_visibility to R.string.access_demo
                }
                Row(Modifier.fillMaxWidth().testTag("method_${option.name}")
                    .selectable(selected,role=Role.RadioButton,onClick={ select(option) })
                    .padding(vertical=10.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    if (expressive) ToneMark(icon,when (option) {
                        Access.AUTO -> Facet.GENERAL
                        Access.SYSTEM -> Facet.ACCESS
                        Access.ROOT -> Facet.DIAGNOSTICS
                        Access.SHIZUKU -> Facet.AUTOMATION
                        Access.DEMO -> Facet.LAB
                    },36,selected)
                    else Glyph(icon,tint=if (selected) cs.primary else cs.onSurfaceVariant)
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                        Text(s(option.label),style=MaterialTheme.typography.titleSmall,color=cs.onSurface)
                        Text(s(hint),style=MaterialTheme.typography.bodySmall)
                        CheckLabel(c.availability(option))
                    }
                    RadioButton(selected,null)
                }
            }
        }
    },confirmButton={ TextButton(close) { Text(s(R.string.cancel)) } })
}

@Composable
fun AccessSheet(model: MainModel, diagnostics: () -> Unit, dismiss: () -> Unit) {
    val data by model.data.collectAsStateWithLifecycle()
    AccessPanel(data.prefs.access,model.display,model::request,{ model.refresh(true) },model::inspect,
        { option -> model.save { it.copy(access=option) } },diagnostics,dismiss)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AccessPanel(configured: Access, state: StateFlow<DisplayState>, request: () -> Unit,
                         reconnect: () -> Job, inspect: () -> Job, configure: (Access) -> Job,
                         diagnostics: () -> Unit, dismiss: () -> Unit) {
    val display by state.collectAsStateWithLifecycle()
    val c = display.connection
    val pulse = feedback()
    val scope = rememberCoroutineScope()
    var picker by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var checkedAt by remember(configured,c.method,c.uid,c.online) { mutableStateOf<Long?>(null) }
    var reconnectedAt by remember(configured) { mutableStateOf<Long?>(null) }
    var skipped by remember { mutableStateOf(false) }
    val adjusting = display.applying || display.trialSeconds > 0
    val ready = !running && !c.busy && !display.inspecting && !adjusting
    fun action(verify: Boolean, run: () -> Job) {
        if (!ready || running) return
        pulse()
        checkedAt = null
        reconnectedAt = null
        skipped = false
        verifying = verify
        running = true
        val lastCheck = display.checkedAt
        val job = run()
        scope.launch {
            job.join()
            if (verify) {
                checkedAt = state.value.checkedAt
                skipped = checkedAt == lastCheck
            } else {
                reconnectedAt = state.value.checkedAt?.takeIf { it != lastCheck }
            }
            running = false
            verifying = false
        }
    }
    SpectraSheet(Facet.ACCESS, onDismissRequest=dismiss,sheetState=fullSheetState()) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start=20.dp,end=20.dp,bottom=16.dp).testTag("accessSheet"),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            SheetTitle(R.string.access,R.drawable.ic_shield,Facet.ACCESS)
            Panel { Box(Modifier.padding(16.dp)) { ConnectionSummary(c) } }
            if (c.problem != Problem.NONE) Text(s(c.problem.label),style=MaterialTheme.typography.bodySmall,
                color=cs.onSurfaceVariant)
            else if (c.colors.relative || c.local) Text(s(if (c.local) R.string.access_demo else R.string.shell_hint),
                style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
            Surface(onClick={ pulse(); picker=true },enabled=ready,shape=MaterialTheme.shapes.large,
                color=cs.surfaceContainer,modifier=Modifier.fillMaxWidth().testTag("methodPicker")) {
                Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s(R.string.access_configured),style=MaterialTheme.typography.labelMedium,color=cs.onSurfaceVariant)
                        Text(s(configured.label),style=MaterialTheme.typography.titleMedium)
                    }
                    Glyph(R.drawable.ic_expand_more)
                }
            }
            if (c.canRequest) Button(request,Modifier.fillMaxWidth().heightIn(min=48.dp),enabled=ready) {
                Text(s(R.string.request))
            }
            FilledTonalButton({ action(false,reconnect) },
                Modifier.fillMaxWidth().heightIn(min=50.dp).testTag("reconnect"), enabled=ready) {
                if (c.busy || running && !verifying) CircularProgressIndicator(Modifier.size(19.dp),strokeWidth=2.dp)
                else Glyph(R.drawable.ic_refresh,modifier=Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(s(R.string.reconnect))
            }
            val canCheck = ready && c.online && !c.local
            OutlinedButton({ action(true,inspect) },Modifier.fillMaxWidth().heightIn(min=50.dp)
                .testTag("checkCompatibility"),enabled=canCheck,
                colors=ButtonDefaults.outlinedButtonColors(contentColor=cs.onSurface),
                border=androidx.compose.foundation.BorderStroke(1.dp,if (canCheck) cs.primary else cs.outlineVariant)) {
                if (verifying || display.inspecting) CircularProgressIndicator(Modifier.size(19.dp),strokeWidth=2.dp)
                else Glyph(R.drawable.ic_check,tint=if (canCheck) cs.primary else cs.onSurfaceVariant,modifier=Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(s(R.string.verify),textAlign=TextAlign.Center)
            }
            val saturation = display.identified
            Text(when {
                c.readAttempt > 0 -> c.retryHint()
                adjusting -> s(R.string.access_wait)
                verifying || display.inspecting -> s(R.string.access_check)
                c.busy -> s(R.string.access_connecting)
                c.recoveryPending -> s(R.string.recovery_pending)
                !c.online -> s(R.string.access_read_off)
                skipped -> s(R.string.access_wait)
                saturation == null -> s(c.read.problem.label)
                c.write == Write.REFUSED -> s(R.string.write_retry)
                reconnectedAt != null && reconnectedAt == display.checkedAt ->
                    s(if (c.sessionRenewed) R.string.session_renewed else R.string.reconnected)
                checkedAt == null || checkedAt != display.checkedAt -> s(R.string.access_read_only)
                else -> s(R.string.access_read_ok,factor(saturation))
            },Modifier.fillMaxWidth().testTag("compatibilityResult"),style=MaterialTheme.typography.bodySmall,
                color=cs.onSurfaceVariant,textAlign=TextAlign.Center)
            TextButton({ pulse(); diagnostics() },Modifier.fillMaxWidth().heightIn(min=48.dp),
                enabled=ready) {
                Text(s(R.string.open_diagnostics))
                Glyph(R.drawable.ic_chevron_right,modifier=Modifier.size(18.dp))
            }
        }
        if (picker) MethodPicker(c,configured,{picker=false}) { option ->
            picker=false
            if (option != configured) action(false) { configure(option) }
        }
    }
}
