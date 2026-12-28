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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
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
internal val Problem.label get() = when (this) {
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
@Composable internal fun Connection.retryHint() =
    s(R.string.access_retry_detail,readAttempt,READ_RETRY_DELAYS.size)

@Composable fun Connection.status() = when (linkState) {
    LinkState.CHECKING -> s(if (readAttempt > 0) R.string.access_retrying else R.string.access_connecting)
    LinkState.ONLINE -> s(R.string.connected,activeName())
    LinkState.DEMO -> s(R.string.demo_short)
    else -> s(linkState.label)
}

@Composable fun inlineStatus(): Boolean {
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    return windowWidthDp() >= 350 && config.fontScale <= 1.10f
}

@Composable fun ConnectionBadge(link: Connection, access: () -> Unit) {
    Surface(onClick = access, modifier = Modifier.widthIn(max = 195.dp).testTag("connectionBadge"), shape = MaterialTheme.shapes.extraLarge, color = cs.surfaceContainer) {
        Row(Modifier.heightIn(min = 40.dp).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (link.busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            else Glyph(if (link.local) R.drawable.ic_visibility else if (link.online) R.drawable.ic_link else R.drawable.ic_link_off,
                tint = if (link.online) cs.secondary else cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Text(link.status(), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f, false))
            Glyph(R.drawable.ic_expand_more, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable fun Home(model: MainModel, records: Records, expanded: Boolean, colors: () -> Unit, access: () -> Unit) {
    val state by model.display.collectAsStateWithLifecycle()
    val link = state.connection
    val pulse = feedback()
    val favorites = records.catalog.profiles.filter { it.favorite }
    val contrast = remember(link.method,link.uid) { HomeContrast() }
    val withContrast = link.local || (link.online && state.colors.matrix)
    val locked = contrast.testing || state.trialSeconds > 0
    val preview = contrast.photo(state)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        .padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!inlineStatus()) ConnectionBadge(link,access)
        if (link.recoveryPending) {
            Text(s(R.string.recovery_pending),style=MaterialTheme.typography.bodyMedium,color=cs.onSurface)
            OutlinedButton(access,Modifier.fillMaxWidth()) { Text(s(R.string.access)) }
        }
        if (expanded) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Preview(state.selected, state.current.takeUnless { link.local }, Modifier.weight(1f),extra=preview)
                Adjustment(model, records, state, contrast,withContrast,Modifier.weight(1f))
            }
        } else {
            Preview(state.selected, state.current.takeUnless { link.local },extra=preview)
            Adjustment(model, records, state, contrast,withContrast)
        }
        ScreenColorsButton(state,locked) { contrast.draft = null; colors() }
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
                    FilterChip(active, { pulse(); contrast.draft = null; model.apply(p.value, p.id) },
                        enabled = link.usable && !locked,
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

@Composable internal fun ScreenColorsButton(state: DisplayState, testing: Boolean, open: () -> Unit) {
    val native = state.colors.native != null
    val applied = !native && state.connection.online && state.colors.matrix && !state.colors.tuning.neutral
    FilledTonalButton(open,Modifier.fillMaxWidth().heightIn(min=54.dp).testTag("screenColorButton"),
        enabled = !testing, shape=MaterialTheme.shapes.extraLarge,
        colors=ButtonDefaults.filledTonalButtonColors(containerColor=cs.surfaceContainer,
            contentColor=cs.onSurface,disabledContainerColor=cs.surfaceContainer,disabledContentColor=cs.onSurfaceVariant),
        contentPadding=PaddingValues(horizontal=18.dp,vertical=10.dp)) {
        Glyph(R.drawable.ic_tune,tint=cs.primary,modifier=Modifier.size(21.dp))
        Spacer(Modifier.width(12.dp))
        Text(s(if (native) R.string.android_filters else R.string.screen_colors),Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall)
        if (applied || testing) {
            Row(Modifier.padding(horizontal=6.dp).background(cs.primaryContainer,CircleShape)
                .padding(horizontal=10.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                if (!testing) Glyph(R.drawable.ic_check,tint=cs.onPrimaryContainer,modifier=Modifier.size(15.dp))
                Text(s(if (testing) R.string.screen_testing else R.string.screen_on),
                    color=cs.onPrimaryContainer,style=MaterialTheme.typography.labelMedium)
            }
        }
        Glyph(R.drawable.ic_chevron_right,tint=cs.onSurfaceVariant,modifier=Modifier.size(20.dp))
    }
}

@Composable private fun Adjustment(model: MainModel, records: Records, state: DisplayState,
                                  contrast: HomeContrast, withContrast: Boolean, modifier: Modifier = Modifier) {
    var restoring by rememberSaveable { mutableStateOf(false) }
    val link = state.connection
    val pulse = feedback()
    Panel(modifier) {
        if (withContrast) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal=14.dp).padding(top=10.dp)) {
                for (i in 0..1) {
                    val second = i == 1
                    val label = s(if (second) R.string.contrast else R.string.saturation)
                    val value = factor(if (second) contrast.value(state) else state.selected)
                    SegmentedButton(selected = contrast.selected == second, onClick = {
                        if (contrast.selected != second) {
                            pulse()
                            contrast.selected = second
                        }
                    },enabled = !contrast.testing && state.trialSeconds == 0,
                        modifier = Modifier.testTag(if (second) "selectContrast" else "selectSaturation"),
                        shape = SegmentedButtonDefaults.itemShape(i,2),icon = {},
                        contentPadding=PaddingValues(horizontal=6.dp,vertical=8.dp)) {
                        Text("$label  $value",textAlign=TextAlign.Center,
                            style=MaterialTheme.typography.labelLarge.copy(fontFeatureSettings="tnum"))
                    }
                }
            }
        }
        if (withContrast && contrast.selected) {
            ContrastControl(model,state,contrast)
            return@Panel
        }
        FactorControl(state.selected, { model.select(it) }, model::finish,state.colors.shellMax,showTitle=!withContrast)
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
        if (link.readAttempt > 0 || warning != null) Text(
            if (link.readAttempt > 0) link.retryHint() else s(requireNotNull(warning)),
            Modifier.padding(horizontal = 18.dp).padding(bottom = 8.dp),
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
