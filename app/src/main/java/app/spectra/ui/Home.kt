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
    Problem.SESSION_EXPIRED -> R.string.session_expired
    Problem.SESSION_TIMEOUT -> R.string.session_timeout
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

@Composable internal fun Home(model: MainModel, records: Records, expanded: Boolean, colors: () -> Unit, tools: (Tool) -> Unit = {}, access: () -> Unit) {
    val state by model.display.collectAsStateWithLifecycle()
    val paused by model.app.controller.paused.collectAsStateWithLifecycle()
    val session by model.app.controller.session.collectAsStateWithLifecycle()
    val live by LiveService.state.collectAsStateWithLifecycle()
    val link = state.connection
    val pulse = feedback()
    val favorites = records.catalog.profiles.filter { it.favorite }
    val contrast = remember(link.method,link.uid) { HomeContrast() }
    val withContrast = link.local || (link.online && state.colors.matrix)
    val locked = contrast.testing || state.trialSeconds > 0
    val preview = contrast.photo(state)
    val font = androidx.compose.ui.platform.LocalDensity.current.fontScale
    // Reserve room for the rail, padding, two +/- actions and localized factors.
    val twoColumns = expanded && (!expressive || windowWidthDp() >= 156f + 2f * (194f + 96f * font))
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        .padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(if (expressive) 9.dp else 12.dp)) {
        if (!expressive && !inlineStatus()) ConnectionBadge(link,access)
        val mode = session?.mode?.tool
        if (paused && mode != null) {
            Preview(state.current ?: 100,state.current,compact=true)
            StudioTile(mode, Modifier.fillMaxWidth(),session?.message()) { tools(mode) }
            if (mode == Tool.GAME) {
                GameControls(model,session,Modifier.fillMaxWidth())
                StudioTile(Tool.PANEL,Modifier.fillMaxWidth()) { tools(Tool.PANEL) }
            }
            if (mode != Tool.HDR && live.hdr)
                StudioTile(Tool.HDR,Modifier.fillMaxWidth(),s(live.hdrState.label)) { tools(Tool.HDR) }
            EndSession(model,session)
            StudioTile(Tool.HUB, Modifier.fillMaxWidth()) { tools(Tool.HUB) }
            return@Column
        }
        if (paused) {
            Preview(state.current ?: 100,state.current)
            Text(s(R.string.paused_hold),style=MaterialTheme.typography.titleMedium)
            FilledTonalButton({ model.app.togglePause() },Modifier.fillMaxWidth()) {
                Glyph(R.drawable.ic_play)
                Spacer(Modifier.width(8.dp))
                Text(s(R.string.resume_title))
            }
            return@Column
        }
        if (link.recoveryPending) {
            Text(s(R.string.recovery_pending),style=MaterialTheme.typography.bodyMedium,color=cs.onSurface)
            OutlinedButton(access,Modifier.fillMaxWidth()) { Text(s(R.string.access)) }
        }
        val pinned by model.app.controller.pinned.collectAsStateWithLifecycle()
        if (live.hdr)
            StudioTile(Tool.HDR,Modifier.fillMaxWidth(),s(live.hdrState.label)) { tools(Tool.HDR) }
        if (pinned != null) StudioTile(Tool.PIN, Modifier.fillMaxWidth(),records.catalog.find(pinned)?.title()) {
            tools(Tool.PIN)
        }
        val layout = records.prefs.home
        val order = layout.order.filterNot { it in layout.hidden }
        val split = twoColumns && order.take(2).toSet()==setOf(HomeBlock.PHOTO,HomeBlock.ADJUST)
        if (split) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            for (block in order.take(2)) if(block==HomeBlock.PHOTO)
                Preview(state.selected,state.current.takeUnless { link.local },Modifier.weight(1f),
                    extra=preview,compact=layout.compact)
            else Adjustment(model, records, state, contrast,withContrast,Modifier.weight(1f))
        }
        for (block in if(split) order.drop(2) else order) key(block) {
            when(block) {
                HomeBlock.PHOTO -> Preview(state.selected, state.current.takeUnless { link.local },
                    if (expanded) Modifier.heightIn(max=180.dp) else Modifier,extra=preview,compact=layout.compact)
                HomeBlock.ADJUST -> Adjustment(model, records, state, contrast,withContrast)
                HomeBlock.COLORS -> ScreenColorsButton(state,locked) { contrast.draft = null; colors() }
                HomeBlock.CHANNELS -> ChannelShortcuts(state,locked) { contrast.draft=null; colors() }
                HomeBlock.TOOLS -> StudioTile(Tool.HUB,Modifier.fillMaxWidth()){ tools(Tool.HUB) }
                HomeBlock.INSPECTOR -> StudioTile(Tool.VIEW,Modifier.fillMaxWidth(),
                    state.identified?.let { s(R.string.saturation)+"  "+factor(it) } ?: link.status()) { tools(Tool.VIEW) }
                HomeBlock.FAVORITES -> if (favorites.isNotEmpty()) {
                    Text(s(R.string.favorites), Modifier.padding(start = 4.dp),style = MaterialTheme.typography.titleMedium,
                        color=cs.onBackground)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(if (expressive) 6.dp else 0.dp)) {
                        favorites.forEach { p ->
                            val active = state.active == p.id && state.current == state.colors.snap(p.value)
                            val standard = records.catalog.standard == p.id
                            val description = listOfNotNull(if (active) s(R.string.active) else null,
                                if (standard) s(R.string.default_label) else null).joinToString(" · ")
                            val choose = { pulse(); contrast.draft = null; model.apply(p.value,p.id); Unit }
                            key(p.id) {
                                if (expressive) FavoriteTile(p,active,standard,link.usable && !locked,description,choose)
                                else FavoriteChip(p,active,standard,link.usable && !locked,description,choose)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoriteChip(p: Profile, active: Boolean, standard: Boolean, enabled: Boolean,
                         description: String, choose: () -> Unit) {
    val motion = LocalOptions.current.motion
    val surface by animateColorAsState(if (active) cs.primaryContainer
        else cs.background,
        if (motion) tween(180) else snap(),label = "active profile")
    FilterChip(active, choose,
        enabled = enabled,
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

@Composable internal fun ScreenColorsButton(state: DisplayState, testing: Boolean, open: () -> Unit) {
    val native = state.colors.native != null
    val applied = !native && state.connection.online && state.colors.matrix && !state.colors.tuning.neutral
    if (expressive) {
        ColorsTile(native,applied,testing,open)
        return
    }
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
    val dual = expressive && withContrast
    val manual = if (dual) rememberSaveable(contrast.selected) { mutableStateOf(false) } else null
    Column(modifier,verticalArrangement=Arrangement.spacedBy(8.dp)) {
        if (dual) AdjustmentCards(state.selected,contrast.value(state),contrast.selected,
            !contrast.testing && state.trialSeconds==0,{ contrast.selected=it }) { manual?.value=true }
        Panel {
            if (withContrast && !dual) {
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
                            colors = selectionColors(),
                            contentPadding=PaddingValues(horizontal=6.dp,vertical=8.dp)) {
                            Text("$label  $value",textAlign=TextAlign.Center,
                                style=MaterialTheme.typography.labelLarge.copy(fontFeatureSettings="tnum"))
                        }
                    }
                }
            }
            if (withContrast && contrast.selected) {
                // Disposing the editor cancels a live trial even when the tab stays cached.
                if (LocalPageActive.current) ContrastControl(model,state,contrast,records.prefs.realtime,manual)
                return@Panel
            }
            FactorControl(state.selected, { model.select(it) }, model::finish,state.colors.shellMax,showTitle=!withContrast,entry=manual)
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
                maxItemsInEachRow = if (stacked) 1 else 2, horizontalArrangement = Arrangement.spacedBy(if (expressive) 4.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton({ restoring = true }, Modifier.weight(1f).heightIn(min = 48.dp),
                    shape=actionShape(true,stacked),
                    enabled = link.usable, colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.onSurface),
                    border = BorderStroke(1.dp,cs.outline), contentPadding = PaddingValues(8.dp)) {
                        if (expressive) {
                            Glyph(R.drawable.ic_restart_alt,modifier=Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(s(R.string.restore))
                    }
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
                    shape=actionShape(false,stacked),
                    enabled = link.usable && !state.applying && (retry || pending), contentPadding = PaddingValues(8.dp)) {
                    if (state.applying) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Text(s(R.string.apply))
                }
            }
        }
    }
    if (restoring) SpectraDialog(facet=Facet.GENERAL,icon=R.drawable.ic_restart_alt,
        onDismissRequest = { restoring = false }, title = { Text(s(R.string.restore)) },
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
