@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spectra.MainModel
import app.spectra.R
import app.spectra.data.Records
import app.spectra.domain.*
import app.spectra.lab.loadSample
import app.spectra.system.*
import kotlinx.coroutines.*
import java.util.Date

internal val SessionMode.tool get() = when (this) {
    SessionMode.PAUSE -> null
    SessionMode.PHOTO -> Tool.PHOTO
    SessionMode.GAMING -> Tool.GAME
    SessionMode.HDR -> Tool.HDR
}

internal val HdrState.label get() = when (this) {
    HdrState.CHECKING -> R.string.hdr_checking
    HdrState.WAITING -> R.string.hdr_waiting
    HdrState.DETECTED -> R.string.hdr_detected
    HdrState.UNKNOWN -> R.string.hdr_unknown
    HdrState.FAILED -> R.string.pause_failed
}

@Composable
internal fun Pause.message(): String {
    if (pendingFrom != null) return s(R.string.session_pending)
    if (mode == SessionMode.GAMING) {
        if (until == 0L) return s(R.string.game_manual)
        val time = android.text.format.DateFormat.getTimeFormat(LocalContext.current).format(Date(until))
        return s(R.string.game_until,time)
    }
    return s(if (restored == null) R.string.paused_hold else R.string.session_protected)
}

@Composable
private fun ModeCard(tool: Tool, modifier: Modifier = Modifier, body: @Composable ColumnScope.() -> Unit) {
    val ink = tones(tool.facet)
    Surface(modifier.fillMaxWidth(),color=if(expressive) ink.surface else cs.surfaceContainer,
        contentColor=if(expressive) ink.text else cs.onSurface,
        shape=RoundedCornerShape(if(expressive) 26.dp else 20.dp)) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp),content=body)
    }
}

@Composable
internal fun EndSession(model: MainModel, session: Pause?, close: () -> Unit = {}) {
    val live by LiveService.state.collectAsStateWithLifecycle()
    val d by model.display.collectAsStateWithLifecycle()
    val app = model.app
    val watching = live.hdr && session?.mode == SessionMode.HDR
    Button({
        if (watching) LiveService.set(app,LiveService.HDR,false)
        else if (session != null) app.launchIO {
            when (app.controller.endSession(session)) {
                PauseResult.FAILED -> app.notices.tryEmit(R.string.pause_failed)
                PauseResult.CHANGED -> app.notices.tryEmit(R.string.paused_changed)
                else -> Unit
            }
        }
        close()
    }, Modifier.fillMaxWidth().heightIn(min=50.dp),enabled=!d.applying && !d.connection.busy) {
        Glyph(R.drawable.ic_stop)
        Spacer(Modifier.width(8.dp))
        Text(s(if (watching) R.string.hdr_stop else R.string.session_end))
    }
}

@Composable
private fun GameFactor(d: DisplayState, value: Int, change: (Int) -> Unit, finish: () -> Unit = {}) {
    val max = d.colors.shellMax ?: 200
    val label = s(R.string.saturation)
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
        InlineValue(label,value,Scale.FACTOR,cs.primary,max) { change(d.colors.snap(it)); finish() }
    }
    FactorSlider(label,value,cs.primary,maximum=max,finish=finish,change={ change(d.colors.snap(it)) })
}

@Composable
internal fun GameControls(model: MainModel, session: Pause?, modifier: Modifier = Modifier) {
    val d by model.display.collectAsStateWithLifecycle()
    val here = Adjustment.from(d.connection)
    if (session == null || here == null || !d.connection.usable || here != session.restored) {
        Text(s(if (here == null) R.string.rule_unavailable else R.string.session_changed),color=cs.onSurfaceVariant)
        return
    }
    var value by remember(here,d.applying) { mutableIntStateOf(here.value) }
    Panel(modifier) {
        Column(Modifier.padding(horizontal=18.dp,vertical=8.dp)) {
            GameFactor(d,value,{ value=it }) {
                val target = value
                if (target != here.value && !d.applying) model.app.launchIO {
                    if (!model.app.controller.game(here,target,here.tuning,session.until,session))
                        model.notices.tryEmit(app.spectra.problemMessage(model.display.value.issue))
                }
            }
        }
    }
}

@Composable
internal fun GameSheet(model: MainModel, records: Records, close: () -> Unit) {
    val ctl = model.app.controller
    val session by ctl.session.collectAsStateWithLifecycle()
    val d by ctl.state.collectAsStateWithLifecycle()
    val active = session?.mode == SessionMode.GAMING
    val current = Adjustment.from(d.connection)
    val limit = d.colors.shellMax ?: 200
    val profiles = records.catalog.profiles
    val first = profiles.firstOrNull { it.symbol == Symbol.GAME && it.value <= limit &&
        (d.colors.matrix || it.tuning?.neutral != false) }
    var base by rememberSaveable { mutableStateOf(first?.id.takeUnless { active }) }
    val chosen = records.catalog.find(base)
    var value by rememberSaveable { mutableIntStateOf(d.colors.snap(chosen?.value ?: current?.value ?: 100)) }
    val selected = d.colors.snap(value.coerceAtMost(limit))
    val duration = listOf(0,15,30,60,120)
    var period by rememberSaveable { mutableIntStateOf(0) }
    val target = chosen?.tuning?.effective() ?: d.colors.tuning
    val task = session
    val issue = when {
        task != null && !active -> R.string.session_busy
        !d.connection.usable || d.connection.local || current == null -> R.string.rule_unavailable
        active && task?.restored != current -> R.string.session_changed
        target != current.tuning && !d.colors.matrix -> R.string.matrix_needed
        (chosen?.value ?: 0) > limit -> R.string.shell_range
        !d.colors.readable(target) -> R.string.unsafe_tuning
        else -> null
    }
    val ready = !d.applying && d.trialSeconds == 0 && !d.inspecting && issue == null
    StudioSheet(Tool.GAME,close,footer={
        FooterActions(R.string.close,if (active) R.string.apply else R.string.start_live,close,{
            if (current != null) {
                val deadline = when {
                    active && period == 0 -> task?.until ?: 0L
                    period !in 1..duration.lastIndex -> 0L
                    else -> System.currentTimeMillis() + duration[period]*60_000L
                }
                model.app.launchIO {
                    if (!ctl.game(current,selected,target,deadline,task))
                        model.notices.tryEmit(app.spectra.problemMessage(ctl.state.value.issue))
                }
                close()
            }
        },primaryEnabled=ready)
    }) {
        Text(s(R.string.game_note),style=MaterialTheme.typography.bodyMedium,color=cs.onSurfaceVariant)
        val preview = remember(target,d.colors.tuning) {
            if (target.neutral || !d.colors.tuning.neutral) null
            else ColorMatrix(target.edits.matrix(target.levels,target.mix))
        }
        Preview(selected,d.identified,extra=preview,compact=true)
        ModeCard(Tool.GAME) {
            Pick(R.string.time_profile,listOf(s(R.string.game_current))+profiles.map { it.title() },
                profiles.indexOfFirst { it.id==base }+1,mark={ i ->
                    val p = profiles.getOrNull(i-1)
                    Glyph(p?.symbol?.icon ?: R.drawable.ic_tune,tint=p?.let { legible(rgb(it.color),
                        if (expressive) tones(Tool.GAME.facet).surface else cs.surfaceContainer) } ?: cs.primary)
                }) { i ->
                val p = profiles.getOrNull(i-1)
                base=p?.id
                value=d.colors.snap(p?.value ?: current?.value ?: 100)
            }
        }
        Panel {
            Column(Modifier.padding(horizontal=16.dp,vertical=6.dp)) {
                GameFactor(d,selected,{ value=it })
                if (limit<200) Text(s(R.string.game_limit,factor(limit)),
                    color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
            }
        }
        val timed = active && task!=null && task.until>0L
        val firstChoice = if (timed && task!=null) task.message() else s(R.string.game_manual)
        val options = listOf(firstChoice)+duration.drop(1).map { s(R.string.rule_minutes,it) } +
            if (timed) listOf(s(R.string.game_manual)) else emptyList()
        Panel {
            Pick(R.string.rule_duration,options,period.takeIf { it in options.indices } ?: 0) { period=it }
        }
        if (active) EndSession(model,task,close)
        if (issue!=null) Text(s(issue),color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun ProtectionSheet(tool: Tool, model: MainModel, records: Records, close: () -> Unit) {
    val ctl=model.app.controller
    val d by ctl.state.collectAsStateWithLifecycle()
    val session by ctl.session.collectAsStateWithLifecycle()
    val live by LiveService.state.collectAsStateWithLifecycle()
    val hdr = tool==Tool.HDR
    val active = session?.mode?.tool == tool
    val running = hdr && live.hdr
    val other = session!=null && !active && !(hdr && session?.mode==SessionMode.GAMING)
    val online = d.connection.usable && !d.connection.local && d.colors.base!=null
    val ready = !other && online && !d.applying && d.trialSeconds==0 && !d.inspecting
    val app=model.app
    StudioSheet(tool,close,footer={
        if (active) EndSession(model,session,close)
        else FooterActions(R.string.close,when {
            running -> R.string.stop_live
            hdr -> R.string.hdr_watch
            else -> R.string.start_live
        },close,{
            if (hdr) LiveService.set(app,LiveService.HDR,!running)
            else {
                app.launchIO {
                    if (ctl.protect(SessionMode.PHOTO,records.original)==PauseResult.FAILED)
                        app.notices.tryEmit(R.string.pause_failed)
                }
            }
        },primaryEnabled=running || ready)
    }) {
        if (!hdr) PhotoViewer()
        ModeCard(tool) {
            val mode = session
            Text(when {
                active && mode!=null -> mode.message()
                running -> s(live.hdrState.label)
                hdr -> s(R.string.hdr_idle)
                else -> s(R.string.photo_review)
            },style=MaterialTheme.typography.titleMedium)
            if (!active) Text(s(if (hdr) R.string.hdr_note else R.string.photo_note),
                style=MaterialTheme.typography.bodyMedium)
            if (hdr && session?.suspendedGame!=null)
                Text(s(R.string.game_suspended),style=MaterialTheme.typography.labelLarge)
        }
        if (hdr && running && active)
            Text(s(live.hdrState.label),style=MaterialTheme.typography.bodyMedium)
        if (other || !online && !d.connection.busy) Text(s(if (other) R.string.session_busy else R.string.rule_unavailable),
            style=MaterialTheme.typography.bodyMedium,color=cs.onSurfaceVariant)
        if (hdr && !running && !active) live.problem?.let { Text(s(it),color=cs.error) }
        if (hdr && !active && !running) {
            OutlinedButton({
                app.launchIO {
                    if (ctl.protect(SessionMode.HDR,records.original)==PauseResult.FAILED)
                        app.notices.tryEmit(R.string.pause_failed)
                }
                close()
            },Modifier.fillMaxWidth().heightIn(min=48.dp),enabled=ready) { Text(s(R.string.hdr_manual)) }
        }
    }
}

@Composable
private fun PhotoViewer() {
    val context = LocalContext.current
    var source by rememberSaveable { mutableStateOf<Uri?>(null) }
    var full by rememberSaveable { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) {
        if (it!=null) { source=it; failed=false }
    }
    val photo by produceState<ImageBitmap?>(null,source) {
        value=null
        val uri = source ?: return@produceState
        try {
            value=withContext(Dispatchers.IO) {
                val sample=loadSample(context,0,uri)
                Bitmap.createBitmap(sample.pixels,sample.width,sample.height,Bitmap.Config.ARGB_8888).asImageBitmap()
            }
        } catch(e: CancellationException) { throw e }
        catch(_:Exception) { failed=true; source=null }
    }
    val image=photo
    if (image!=null) {
        val label=s(R.string.compare_photo_name)
        Surface(onClick={full=true},color=Color.Black,shape=RoundedCornerShape(24.dp)) {
            Image(image,label,Modifier.fillMaxWidth().heightIn(max=270.dp),contentScale=ContentScale.Fit)
        }
        if (full) Dialog({full=false},properties=DialogProperties(usePlatformDefaultWidth=false)) {
            Image(image,label,Modifier.fillMaxSize().background(Color.Black).clickable { full=false },
                contentScale=ContentScale.Fit)
        }
    } else Preview(100,100,compact=true)
    OutlinedButton({ picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        Modifier.fillMaxWidth().heightIn(min=48.dp)) {
        Glyph(R.drawable.ic_photo_library)
        Spacer(Modifier.width(8.dp))
        Text(s(R.string.compare_photo))
    }
    if (failed) Text(s(R.string.compare_photo_error),color=cs.error)
}
