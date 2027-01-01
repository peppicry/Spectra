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
import app.spectra.problemMessage
import app.spectra.lab.label
import java.util.Date
import kotlinx.coroutines.launch

private val ColorSource.label get() = when(this) {
    ColorSource.OBSERVED -> R.string.origin_read
    ColorSource.MANUAL -> R.string.origin_manual
    ColorSource.PROFILE -> R.string.profiles
    ColorSource.APP -> R.string.origin_rule
    ColorSource.AUTOMATIC -> R.string.origin_auto
    ColorSource.LIGHT -> R.string.ambient_auto_title
    ColorSource.PIN -> R.string.pin_title
    ColorSource.RESTORE -> R.string.restore
    ColorSource.HISTORY -> R.string.trail_title
}

@Composable internal fun ChannelShortcuts(state: DisplayState, locked: Boolean, edit: () -> Unit) {
    if(!state.colors.matrix) return
    val t=state.colors.tuning
    Surface(edit,Modifier.fillMaxWidth(),enabled=!locked,shape=RoundedCornerShape(24.dp),
        color=if(expressive) tones(Facet.LAB).surface else cs.surfaceContainer) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(s(R.string.home_rgb), Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                Glyph(R.drawable.ic_edit,tint=cs.primary)
            }
            FlowRow(horizontalArrangement=Arrangement.spacedBy(20.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf("R","G","B","K").forEachIndexed { at, text ->
                    val ink=listOf(Color(0xffff5252),Color(0xff00e676),Color(0xff448aff),cs.primary)[at]
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(9.dp).background(ink,CircleShape))
                        Text(if(at==3) s(R.string.color_temp) else text,style=MaterialTheme.typography.labelMedium)
                        Text(if(at==3) t.edits.warmth.toString() else factor(t.levels[at+1]),
                             style=MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
    }
}

@Composable private fun PairLine(name: Int, value: String) {
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
        itemVerticalAlignment=Alignment.CenterVertically) {
        Text(s(name),Modifier.padding(end=8.dp),style=MaterialTheme.typography.bodyMedium,color=cs.onSurfaceVariant)
        Text(value,style=MaterialTheme.typography.titleSmall)
    }
}

@Composable internal fun InspectorSheet(tool: Tool, model: MainModel, book: Catalog, close: () -> Unit) {
    val ctl=model.app.controller
    val display by ctl.state.collectAsStateWithLifecycle()
    val paused by ctl.paused.collectAsStateWithLifecycle()
    val pin by ctl.pinned.collectAsStateWithLifecycle()
    val history by ctl.timeline.collectAsStateWithLifecycle()
    val cause by ctl.source.collectAsStateWithLifecycle()
    val actual=Adjustment.from(display.connection)
    val available=!paused && !display.applying && !display.inspecting && display.trialSeconds==0 && display.connection.usable
    var error by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    fun run(action: suspend () -> Boolean) {
        if(running) return
        error=0
        running=true
        scope.launch {
            try {
                if(!action()) error=problemMessage(ctl.state.value.issue)
            } catch(e:kotlinx.coroutines.CancellationException) { throw e }
            catch(_:Exception){error=R.string.error_data}
            finally { running=false }
        }
    }
    fun recall(at:Int) { val snapshot=history; run { ctl.recall(at,snapshot) } }
    val canUndo=available && !running && actual!=null && actual==history.current
    LaunchedEffect(tool) { if(tool!=Tool.PIN && !display.connection.local) ctl.inspect() }
    StudioSheet(tool,close) {
        if(error!=0) Text(s(error),color=cs.error)
        if(display.inspecting || running) LoadingBar()
        when(tool) {
            Tool.VIEW -> {
                val current=display.identified
                Surface(shape=RoundedCornerShape(26.dp),
                    color=if(expressive) tones(Facet.DIAGNOSTICS).surface else cs.surfaceContainer) {
                    Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text(s(R.string.saturation),style=MaterialTheme.typography.labelLarge)
                        Text(current?.let { factor(it) } ?: "—",style=MaterialTheme.typography.displaySmall,color=cs.primary)
                        Text(display.connection.status(),style=MaterialTheme.typography.bodyMedium)
                        PairLine(R.string.source_label,if(current==null) "—" else s(cause.label))
                        book.find(display.active)?.let { PairLine(R.string.profiles,it.title()) }
                    }
                }
                if(actual!=null) {
                    val tune=actual.tuning
                    val e=tune.edits
                    PairLine(R.string.contrast,factor(tune.levels.first()))
                    PairLine(R.string.rgb,tune.levels.drop(1).map { factor(it) }.joinToString("   "))
                    PairLine(R.string.color_temp,e.warmth.toString())
                    PairLine(R.string.color_hue,e.hue.toString()+"°")
                    PairLine(R.string.digital_brightness,e.brightness.toString())
                    PairLine(R.string.extra_dim,e.dim.toString()+"%")
                    if(e.effect!=Effect.NONE) PairLine(R.string.edit_effects,s(e.effect.label)+" · "+e.amount+"%")
                    if(display.colors.relative) PairLine(R.string.relative_label,actual.percent.toString()+"%")
                } else Text(s(if(display.connection.local) R.string.access_local else R.string.rule_unavailable))
                Text(s(R.string.inspect_note),style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
                FilledTonalButton({model.inspect()},Modifier.fillMaxWidth(),enabled=!display.inspecting) {
                    Glyph(R.drawable.ic_refresh)
                    Spacer(Modifier.width(6.dp))
                    Text(s(R.string.read_again))
                }
            }
            Tool.UNDO -> {
                Text(s(R.string.session_only),style=MaterialTheme.typography.bodyMedium,color=cs.onSurfaceVariant)
                FooterActions(R.string.undo,R.string.redo_action,{recall(history.index-1)},{recall(history.index+1)},
                    secondaryEnabled=canUndo && history.index>0,primaryEnabled=canUndo && history.index<history.points.lastIndex)
                if(history.points.isEmpty()) EmptyNotice(R.string.no_history,tool.icon)
                else if(!canUndo && !running && !display.inspecting) Text(s(R.string.external),color=cs.error)
                val format=android.text.format.DateFormat.getTimeFormat(LocalContext.current)
                for (i in history.points.indices.reversed()) {
                    val point=history.points[i]
                    val selected=i==history.index
                    val v=point.adjustment
                    Surface({recall(i)},Modifier.fillMaxWidth(),enabled=canUndo && !selected,
                        color=if(selected) cs.primaryContainer else cs.surfaceContainer,
                        shape=RoundedCornerShape(20.dp)) {
                        Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            Glyph(if(selected) R.drawable.ic_check else R.drawable.ic_clock)
                            Column(Modifier.weight(1f)) {
                                Text(s(point.source.label),style=MaterialTheme.typography.titleSmall)
                                Text(s(R.string.saturation)+" "+factor(v.value)+" · "+s(R.string.contrast)+" "+
                                    factor(v.tuning.levels.first()),style=MaterialTheme.typography.bodySmall)
                            }
                            Text(format.format(Date(point.time)),style=MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            Tool.PIN -> {
                Text(s(R.string.pin_note),style=MaterialTheme.typography.bodyMedium,color=cs.onSurfaceVariant)
                if(pin!=null) Button({ ctl.releasePin(); model.app.timetable.enqueue() },Modifier.fillMaxWidth()) {
                    Text(s(R.string.unpin))
                }
                if(!available || display.connection.local) Text(s(if(paused) R.string.paused_hold else R.string.rule_unavailable))
                book.profiles.forEach { profile ->
                    val enabled=available && !running && display.canRestore(profile) &&
                        (profile.tuning==null || display.colors.matrix)
                    Surface({run { ctl.pinProfile(profile) }},Modifier.fillMaxWidth(),enabled=enabled,
                        color=if(pin==profile.id) cs.primaryContainer else cs.surfaceContainer,
                        shape=RoundedCornerShape(22.dp)) {
                        Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            ToneMark(R.drawable.ic_pin,Facet.ABOUT,color=rgb(profile.color))
                            Text(profile.title(),Modifier.weight(1f),color=if(enabled) cs.onSurface else cs.onSurfaceVariant)
                            Text(factor(profile.value))
                            if(profile.id==pin) Glyph(R.drawable.ic_check)
                        }
                    }
                }
            }
            else -> Unit
        }
    }
}
