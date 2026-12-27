@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spectra.MainModel
import app.spectra.R
import app.spectra.data.Records
import app.spectra.domain.*
import app.spectra.system.*

val Access.label get() = when (this) {
    Access.AUTO -> R.string.auto
    Access.ROOT -> R.string.root_access
    Access.SHIZUKU -> R.string.shizuku
    Access.SYSTEM -> R.string.system_access
    Access.DEMO -> R.string.demo
}
private val Problem.label get() = when (this) {
    Problem.NONE -> R.string.ok
    Problem.NO_SERVICE -> R.string.no_service
    Problem.PERMISSION -> R.string.permission
    Problem.WRONG_UID -> R.string.wrong_uid
    Problem.NO_COMPOSITOR -> R.string.no_compositor
    Problem.NO_SU -> R.string.no_su
    Problem.LOST -> R.string.lost
    Problem.DENIED -> R.string.denied
    Problem.MISMATCH -> R.string.mismatch
    Problem.FILTER -> R.string.filter
    Problem.UNREADABLE -> R.string.unreadable
    Problem.EXTERNAL -> R.string.external
    else -> app.spectra.problemMessage(this)
}
@Composable fun Connection.status() = when {
    busy -> s(R.string.checking)
    local -> s(R.string.demo)
    !online -> s(R.string.unavailable)
    else -> s(R.string.connected, s(if (method == Access.SYSTEM) R.string.system_name else method.label))
}

@Composable
fun AccessSheet(model: MainModel, dismiss: () -> Unit) {
    val data by model.data.collectAsStateWithLifecycle()
    val display by model.display.collectAsStateWithLifecycle()
    val c = display.connection
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = fullSheetState()) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
            .padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(c.status(), style = MaterialTheme.typography.headlineSmall)
            if (c.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (c.local) Text(s(R.string.access_demo))
            if (c.colors.relative) Text(s(R.string.shell_hint),color=cs.onSurfaceVariant)
            if (c.problem != Problem.NONE) Text(s(c.problem.label), color = cs.onSurfaceVariant)
            Pick(R.string.access, Access.entries.map { s(it.label) }, data.prefs.access.ordinal) { index ->
                model.save { it.copy(access = Access.entries[index]) }
            }
            if (c.canRequest) Button({ model.request() }) { Text(s(R.string.request)) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton({ model.refresh(true) }, enabled = !c.busy) { Text(s(R.string.reconnect)) }
                OutlinedButton({ model.refresh() }, enabled = !c.busy) { Text(s(R.string.verify)) }
            }
            Section(R.string.diagnostics)
            Metric(R.string.uid, c.uid?.toString())
            c.colors.shellMax?.let { Metric(R.string.shell_base,factor(it)) }
            Metric(R.string.write, s(when (c.write) {
                Write.LOCAL -> R.string.access_demo
                Write.UNKNOWN -> if (c.online) R.string.untested else R.string.unavailable
                Write.VERIFIED -> R.string.verified
                Write.UNVERIFIED -> R.string.unverified
                Write.REFUSED -> R.string.mismatch
            }))
            Metric(R.string.actual, display.identified?.let { factor(it) })
            Metric(R.string.requested, display.requested?.let { factor(it) })
            Metric(R.string.confirmed, display.confirmed?.let { factor(it) })
            Metric(R.string.previous, display.previous?.let { factor(it) })
            Metric(R.string.original, data.original?.let { factor(it) })
            if (c.read.problem == Problem.FILTER) Text(s(R.string.filter))
            if (display.issue != Problem.NONE) Text(s(display.issue.label), color = cs.error)
        }
    }
}

@Composable private fun Metric(label: Int, value: String?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(s(label), Modifier.weight(1f), color = cs.onSurfaceVariant)
        Text(value ?: s(R.string.unknown), Modifier.weight(1f))
    }
}

@Composable fun inlineStatus(): Boolean {
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    return windowWidthDp() >= 350 && config.fontScale <= 1.10f
}

@Composable fun ConnectionBadge(link: Connection, access: () -> Unit) {
    Surface(onClick = access, modifier = Modifier.widthIn(max = 195.dp), shape = MaterialTheme.shapes.extraLarge, color = cs.surfaceContainer) {
        Row(Modifier.heightIn(min = 40.dp).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (link.busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            else Glyph(if (link.local) R.drawable.ic_visibility else if (link.online) R.drawable.ic_link else R.drawable.ic_link_off,
                tint = if (link.online) cs.secondary else cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Text(if (link.local && !link.busy) s(R.string.demo_short) else link.status(), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f, false))
            Glyph(R.drawable.ic_expand_more, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable fun Home(model: MainModel, records: Records, expanded: Boolean, colors: () -> Unit, access: () -> Unit) {
    val state by model.display.collectAsStateWithLifecycle()
    val link = state.connection
    val pulse = feedback()
    val favorites = records.catalog.profiles.filter { it.favorite }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        .padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!inlineStatus()) ConnectionBadge(link,access)
        if (expanded) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Preview(state.selected, state.current.takeUnless { link.local }, Modifier.weight(1f))
                Adjustment(model, records, state, Modifier.weight(1f))
            }
        } else {
            Preview(state.selected, state.current.takeUnless { link.local })
            Adjustment(model, records, state)
        }
        FilledTonalButton(colors,Modifier.fillMaxWidth().heightIn(min=48.dp)) {
            Glyph(R.drawable.ic_tune,modifier=Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(s(when {
                state.colors.native != null -> R.string.android_filters
                state.colors.tuning.neutral -> R.string.screen_colors
                else -> R.string.screen_on
            }))
        }
        if (favorites.isNotEmpty()) {
            Text(s(R.string.favorites), Modifier.padding(start = 4.dp),style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                favorites.forEach { p ->
                    val active = state.active == p.id && state.current == state.colors.snap(p.value)
                    val standard = records.catalog.standard == p.id
                    val motion = LocalOptions.current.motion
                    val description = listOfNotNull(if (active) s(R.string.active) else null,
                        if (standard) s(R.string.default_label) else null).joinToString(" · ")
                    val surface by animateColorAsState(if (active) cs.primaryContainer else cs.background,
                        if (motion) tween(180) else snap(),label = "active profile")
                    FilterChip(active, { pulse(); model.apply(p.value, p.id) }, enabled = link.usable,
                        modifier = Modifier.semantics { if (description.isNotBlank()) stateDescription = description },
                        colors = FilterChipDefaults.filterChipColors(containerColor=surface,selectedContainerColor=surface,
                            selectedLabelColor=cs.onPrimaryContainer),
                        label = { Text(p.title()) }, leadingIcon = {
                            Box(Modifier.size(18.dp),contentAlignment = Alignment.Center) {
                                Glyph(p.symbol.icon,tint = legible(rgb(p.color),surface,3f),modifier = Modifier.size(18.dp))
                                androidx.compose.animation.AnimatedVisibility(active,Modifier.align(Alignment.BottomEnd)
                                    .offset(x=4.dp,y=3.dp),enter=scaleIn(if (motion) tween(160) else snap()),
                                    exit=scaleOut(if (motion) tween(120) else snap())) {
                                    Glyph(R.drawable.ic_check,tint=cs.onPrimary,
                                        modifier=Modifier.background(cs.primary,CircleShape).size(12.dp))
                                }
                            }
                        },trailingIcon = if (standard) ({ Glyph(R.drawable.ic_pin,s(R.string.sat_default),
                            tint = legible(cs.onSurfaceVariant,surface),modifier = Modifier.size(15.dp)) }) else null)
                }
            }
        }
    }
}

@Composable private fun Adjustment(model: MainModel, records: Records, state: DisplayState, modifier: Modifier = Modifier) {
    var restoring by rememberSaveable { mutableStateOf(false) }
    val link = state.connection
    val pulse = feedback()
    Panel(modifier) {
        SaturationControl(state.selected, { model.select(it) }, model::finish,state.colors.shellMax)
        Toggle(R.string.live, records.prefs.realtime, enabled = link.usable) { v ->
            model.save { it.copy(realtime = v) }
        }
        val warning = when {
            state.issue != Problem.NONE -> state.issue.label
            link.read.problem == Problem.FILTER -> R.string.filter
            !link.local && state.current == 0 -> R.string.gray_note
            !link.local && state.identified == null -> R.string.unreadable
            else -> null
        }
        if (warning != null) Text(s(warning), Modifier.padding(horizontal = 18.dp).padding(bottom = 8.dp),
            color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        val stacked = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.12f || windowWidthDp() < 350
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp),
            maxItemsInEachRow = if (stacked) 1 else 2, horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton({ restoring = true }, Modifier.weight(1f).heightIn(min = 48.dp),
                enabled = link.usable, colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.onSurface),
                border = BorderStroke(1.dp,cs.outline), contentPadding = PaddingValues(8.dp)) { Text(s(R.string.restore)) }
            val retry = state.issue != Problem.NONE || (!link.local && state.identified == null)
            // Give the live write a chance to finish. A manual edit made before enabling
            // live mode can still be applied if no write was queued.
            val live = records.prefs.realtime
            var liveSettled by remember(live,state.selected) { mutableStateOf(!live) }
            if (live && state.selected != state.current && !state.applying) {
                LaunchedEffect(state.selected) { kotlinx.coroutines.delay(275); liveSettled = true }
            }
            val pending = state.selected != state.current && liveSettled
            Button({ pulse(); model.apply(state.selected) }, Modifier.weight(1f).heightIn(min = 48.dp),
                enabled = link.usable && !state.applying && (retry || pending), contentPadding = PaddingValues(8.dp)) {
                if (state.applying) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Text(s(R.string.apply))
            }
        }
    }
    if (restoring) AlertDialog(onDismissRequest = { restoring = false }, title = { Text(s(R.string.restore)) },
        text = {
            Column {
                listOf(R.string.previous to state.previous, R.string.neutral to 100.takeIf { (state.colors.shellMax ?: 200) >= 100 },
                    R.string.shell_base to state.colors.shellMax,
                    R.string.original to records.original.takeUnless { link.local }).forEach { (name, value) ->
                    if (value != null) TextButton({
                        restoring = false
                        model.apply(value, restore = name == R.string.original)
                    }) { Text(s(name) + " · " + factor(value)) }
                }
            }
        }, confirmButton = { TextButton({ restoring = false }) { Text(s(R.string.cancel)) } })
}
