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
import app.spectra.lab.MixerSheet
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*

internal enum class Tool(val title: Int, val icon: Int, val facet: Facet) {
    HUB(R.string.studio,R.drawable.ic_layers,Facet.GENERAL),
    LAYOUT(R.string.edit_home,R.drawable.ic_edit,Facet.PALETTE),
    GAME(R.string.game_title,R.drawable.ic_sports_esports,Facet.DIAGNOSTICS),
    PHOTO(R.string.photo_mode_title,R.drawable.ic_photo_library,Facet.UPDATES),
    HDR(R.string.hdr_title,R.drawable.ic_shield,Facet.ACCESS),
    PANEL(R.string.overlay_title,R.drawable.ic_fullscreen,Facet.GENERAL),
    LIGHT(R.string.ambient_auto_title,R.drawable.ic_dynamic,Facet.UPDATES),
    PIN(R.string.pin_title,R.drawable.ic_pin,Facet.ABOUT),
    VIEW(R.string.inspect_title,R.drawable.ic_visibility,Facet.DIAGNOSTICS),
    UNDO(R.string.trail_title,R.drawable.ic_clock,Facet.DATA),
    GUIDE(R.string.guide_title,R.drawable.ic_contrast,Facet.ACCESS),
    MIX(R.string.mix_hsl,R.drawable.ic_palette,Facet.LAB),
    GROUPS(R.string.app_groups,R.drawable.ic_apps,Facet.AUTOMATION)
}

@Composable
internal fun StudioTile(tool: Tool, modifier: Modifier=Modifier, value: String?=null, open: () -> Unit) {
    val ink = tones(tool.facet)
    val pulse=feedback()
    Surface(onClick={ pulse(); open() },modifier=modifier.heightIn(min=64.dp),
        shape=RoundedCornerShape(if(expressive) 25.dp else 18.dp),
        color=if(expressive) ink.surface else cs.surfaceContainer,
        contentColor=if(expressive) ink.text else cs.onSurface) {
        Row(Modifier.padding(start=12.dp,end=12.dp,top=10.dp,bottom=10.dp),
            horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
            if(expressive) ToneMark(tool.icon,tool.facet) else Glyph(tool.icon,tint=cs.primary)
            Column(Modifier.weight(1f)) {
                Text(s(tool.title),style=MaterialTheme.typography.titleSmall)
                if (value != null) Text(value,style=MaterialTheme.typography.bodySmall,
                    color=if(expressive) ink.detail else cs.onSurfaceVariant)
            }
            Glyph(R.drawable.ic_chevron_right,modifier=Modifier.size(18.dp))
        }
    }
}

@Composable
private fun StudioCard(tool: Tool, modifier: Modifier, note: String?, open: () -> Unit) {
    val ink = tones(tool.facet)
    val pulse = feedback()
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    Surface(onClick = { pulse(); open() }, modifier = modifier.pressMotion(touch),
        interactionSource = touch, shape = RoundedCornerShape(26.dp),
        color = ink.surface, contentColor = ink.text) {
        Box {
            CornerMark(tool.facet, ink.accent, 88)
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ToneMark(tool.icon, tool.facet, formed = !pressed)
                Text(s(tool.title), style = MaterialTheme.typography.titleMedium)
                if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = ink.detail)
            }
        }
    }
}

@Composable
internal fun StudioSheet(tool: Tool, close: () -> Unit, footer: (@Composable () -> Unit)?=null,
                         body: @Composable ColumnScope.() -> Unit) {
    SpectraSheet(tool.facet,close,fullSheetState()) {
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp).imePadding().padding(bottom=12.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                SheetTitle(tool.title,tool.icon,tool.facet,Modifier.weight(1f))
                Action(R.drawable.ic_close,R.string.close,onClick=close)
            }
            Column(Modifier.weight(1f,fill=false).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(9.dp), content=body)
            footer?.invoke()
        }
    }
}

@Composable
internal fun Studio(tool: Tool, model: MainModel, records: Records, go: (Tool?) -> Unit,
                    review: (LabSettings) -> Unit, openGroups: () -> Unit) {
    val close = { go(null) }
    when(tool) {
        Tool.HUB -> StudioSheet(tool,close) {
            val pinned by model.app.controller.pinned.collectAsStateWithLifecycle()
            val session by model.app.controller.session.collectAsStateWithLifecycle()
            val live by LiveService.state.collectAsStateWithLifecycle()
            val active = records.catalog.find(pinned)?.title()
            val space = windowWidthDp().coerceAtMost(640f) / LocalDensity.current.fontScale
            val tiles = expressive && space >= 336
            StudioTile(Tool.LAYOUT) { go(Tool.LAYOUT) }
            val items = listOf(Tool.GAME, Tool.PHOTO, Tool.HDR, Tool.LIGHT, Tool.PANEL, Tool.PIN,
                Tool.GROUPS, Tool.VIEW, Tool.UNDO, Tool.GUIDE, Tool.MIX)
            items.chunked(if (tiles || space >= 470) 2 else 1).forEach { pair ->
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { item ->
                        val note = when (item) {
                            Tool.PIN -> active
                            Tool.HDR -> if (live.hdr) s(live.hdrState.label) else
                                s(R.string.active).takeIf { session?.mode == SessionMode.HDR }
                            Tool.GAME, Tool.PHOTO -> s(R.string.active).takeIf { session?.mode?.tool == item }
                            Tool.MIX -> s(R.string.access_local)
                            else -> null
                        }
                        val click = { if (item == Tool.GROUPS) openGroups() else go(item) }
                        val cell = Modifier.weight(1f).fillMaxHeight()
                        if (tiles && pair.size > 1) StudioCard(item, cell, note, click)
                        else StudioTile(item, cell, note, click)
                    }
                }
            }
        }
        Tool.LAYOUT -> LayoutSheet(model,records.prefs.home,close)
        Tool.GAME -> GameSheet(model,records,close)
        Tool.PHOTO, Tool.HDR -> ProtectionSheet(tool,model,records,close)
        Tool.MIX -> MixerSheet(model,close)
        Tool.GUIDE -> CalibrationSheet(model,close,review)
        Tool.VIEW,Tool.UNDO,Tool.PIN -> InspectorSheet(tool,model,records.catalog,close)
        Tool.PANEL,Tool.LIGHT -> LiveSheet(tool,model,records,close)
        Tool.GROUPS -> Unit
    }
}

private val HomeBlock.label get() = when(this) {
    HomeBlock.PHOTO -> R.string.preview_title
    HomeBlock.ADJUST -> R.string.adjust_home
    HomeBlock.COLORS -> R.string.screen_colors
    HomeBlock.FAVORITES -> R.string.favorites
    HomeBlock.TOOLS -> R.string.studio
    HomeBlock.CHANNELS -> R.string.home_rgb
    HomeBlock.INSPECTOR -> R.string.inspect_title
}

@Composable private fun LayoutSheet(model: MainModel, initial: HomeLayout, close: () -> Unit) {
    var draft by rememberSaveable { mutableStateOf(initial) }
    val pulse=feedback()
    StudioSheet(Tool.LAYOUT,close,footer={
        FooterActions(R.string.cancel,R.string.save,close,{
            val selection = draft
            model.save { it.copy(home=selection) }
            close()
        },primaryEnabled=draft!=initial)
    }) {
        Toggle(R.string.small_photo,draft.compact) { draft=draft.copy(compact=it) }
        val step=with(LocalDensity.current) { 64.dp.toPx() }
        val up=s(R.string.move_up)
        val down=s(R.string.move_down)
        for ((at,block) in draft.order.withIndex()) key(block) {
            val shown = block !in draft.hidden
            val label=s(block.label)
            fun move(by: Int): Boolean {
                val current = draft.order.indexOf(block)
                if(current+by !in draft.order.indices) return false
                draft=draft.move(block,current+by)
                pulse()
                return true
            }
            Surface(color=if(shown && expressive) tones(Facet.entries[block.ordinal]).surface else cs.surfaceContainer,
                shape=RoundedCornerShape(20.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min=56.dp).padding(end=10.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).semantics {
                        contentDescription=label
                        customActions=listOfNotNull(
                            if(at>0) CustomAccessibilityAction(up) { move(-1) } else null,
                            if(at<draft.order.lastIndex) CustomAccessibilityAction(down) { move(1) } else null)
                    }.pointerInput(block,step) {
                        var sum=0f
                        detectDragGestures(onDragStart={ sum=0f }) { event, amount ->
                            event.consume()
                            sum+=amount.y
                            while(kotlin.math.abs(sum)>step*.6f) {
                                val direction=if(sum>0) 1 else -1
                                if(!move(direction)) { sum=0f; break }
                                sum-=step*direction
                            }
                        }
                    },contentAlignment=Alignment.Center) { Glyph(R.drawable.ic_grip,tint=cs.onSurfaceVariant) }
                    Text(label,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                    if(block!=HomeBlock.ADJUST) SpectraSwitch(shown,{ on ->
                        draft=draft.copy(hidden=if(on) draft.hidden-block else draft.hidden+block)
                    },Modifier.semantics { contentDescription=label })
                    else Glyph(R.drawable.ic_pin,tint=cs.primary)
                }
            }
        }
        TextButton({draft=HomeLayout()},Modifier.fillMaxWidth(),enabled=draft!=HomeLayout()) { Text(s(R.string.restore)) }
    }
}
