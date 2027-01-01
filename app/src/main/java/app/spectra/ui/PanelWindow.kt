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
import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.View
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.lifecycle.*
import androidx.savedstate.*
import app.spectra.Spectra
import app.spectra.problemMessage
import kotlin.math.roundToInt

internal class PanelWindow(private val context: Context, private val app: Spectra, private val stop: () -> Unit):
    LifecycleOwner,SavedStateRegistryOwner,ViewModelStoreOwner {
    override val lifecycle=LifecycleRegistry(this)
    override val viewModelStore=ViewModelStore()
    private val saved=SavedStateRegistryController.create(this)
    override val savedStateRegistry get()=saved.savedStateRegistry
    private val wm=context.getSystemService(WindowManager::class.java)
    private val view=ComposeView(context)
    private val params=LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.WRAP_CONTENT,
        runCatching { LayoutParams::class.java.getField("TYPE_APPLICATION_OVERLAY").getInt(null) }
            .getOrElse { @Suppress("DEPRECATION") LayoutParams.TYPE_PHONE },
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT).apply {
            gravity=Gravity.TOP or Gravity.START
            x=24
            y=context.resources.displayMetrics.heightPixels/4
        }
    init {
        saved.performRestore(null)
        lifecycle.currentState=Lifecycle.State.CREATED
        view.setViewTreeLifecycleOwner(this)
        view.setViewTreeViewModelStoreOwner(this)
        view.setViewTreeSavedStateRegistryOwner(this)
        view.setContent {
            val records by app.repo.state.collectAsStateWithLifecycle()
            SpectraTheme(records.prefs) { FloatingControls(app,records,::move,stop) }
        }
        view.addOnLayoutChangeListener { _,l,t,r,b,ol,ot,or,ob ->
            if(r-l!=or-ol || b-t!=ob-ot) view.post { move(0f,0f) }
        }
    }
    fun show() {
        if(!view.isAttachedToWindow) wm.addView(view,params)
        view.visibility=View.VISIBLE
        lifecycle.currentState=Lifecycle.State.RESUMED
    }
    fun hide() {
        view.visibility=View.GONE
        lifecycle.currentState=Lifecycle.State.CREATED
    }
    fun dispose() {
        if(view.isAttachedToWindow) runCatching { wm.removeViewImmediate(view) }
        view.disposeComposition()
        lifecycle.currentState=Lifecycle.State.DESTROYED
        viewModelStore.clear()
    }
    private fun move(dx:Float,dy:Float) {
        if(!view.isAttachedToWindow) return
        val metrics=context.resources.displayMetrics
        val x=(params.x+dx.roundToInt()).coerceIn(0,(metrics.widthPixels-view.width).coerceAtLeast(0))
        val y=(params.y+dy.roundToInt()).coerceIn(0,(metrics.heightPixels-view.height).coerceAtLeast(0))
        if(x==params.x && y==params.y) return
        params.x=x;params.y=y
        try { wm.updateViewLayout(view,params) } catch(_:RuntimeException) { stop() }
    }
}

@Composable private fun FloatingControls(app: Spectra, records: Records, move:(Float,Float)->Unit, stop:()->Unit) {
    val ctl=app.controller
    val current by ctl.state.collectAsStateWithLifecycle()
    val paused by ctl.paused.collectAsStateWithLifecycle()
    val pin by ctl.pinned.collectAsStateWithLifecycle()
    val temporary by ctl.session.collectAsStateWithLifecycle()
    val game = temporary?.takeIf { it.mode == SessionMode.GAMING }
    val reference = Adjustment.from(current.connection)
    val gaming = game != null && reference != null && reference == game.restored
    val session by LiveService.state.collectAsStateWithLifecycle()
    var expanded by remember { mutableStateOf(true) }
    // The overlay wraps its content. Measuring the panel against its own size would shrink it on each layout.
    val screen = LocalResources.current.displayMetrics
    val width = ((screen.widthPixels / screen.density).toInt() - 24).coerceIn(200,316)
    val height = ((screen.heightPixels / screen.density).toInt() - 60).coerceAtLeast(140)
    val label=s(R.string.move_panel)
    val drag=Modifier.pointerInput(Unit) {
        detectDragGestures { event,offset -> event.consume(); move(offset.x,offset.y) }
    }
    val allowed=session.panel && (gaming || !paused && pin==null) && current.identified!=null && current.connection.usable &&
        !current.applying && !current.inspecting && current.trialSeconds==0 && !current.connection.local
    Surface(color=cs.surfaceContainerHigh,shape=RoundedCornerShape(28.dp),
        border=BorderStroke(1.dp,cs.outlineVariant),modifier=Modifier.heightIn(max=height.dp)) {
        if(!expanded) FilledIconButton({expanded=true},drag.size(54.dp)) {
            Glyph(R.drawable.ic_tune,s(R.string.overlay_title))
        } else Column(Modifier.width(width.dp).verticalScroll(rememberScrollState()).padding(10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Row(drag.weight(1f).heightIn(min=48.dp).semantics {contentDescription=label},
                    verticalAlignment=Alignment.CenterVertically) {
                    ToneMark(R.drawable.ic_grip,Facet.ACCESS)
                    Spacer(Modifier.width(6.dp))
                    Text(s(if (gaming) R.string.game_title else R.string.app_name),style=MaterialTheme.typography.titleMedium)
                }
                Action(R.drawable.ic_remove,R.string.collapse_panel) {expanded=false}
                Action(R.drawable.ic_close,R.string.close,onClick=stop)
            }
            val base=current.identified
            val selected=current.colors
            var value by remember(base,selected.shellMax,allowed) { mutableIntStateOf(base ?: 100) }
            fun submit(to:Int, profile:Profile?=null) {
                if (!allowed) return
                app.launchIO {
                    if (!LiveService.state.value.panel) return@launchIO
                    if (game != null && reference != null) {
                        if (!ctl.game(reference,selected.snap(to),profile?.tuning ?: selected.tuning,game.until,game))
                            app.notices.tryEmit(problemMessage(ctl.state.value.issue))
                    } else ctl.apply(to,profile?.id,expected=base,expectedColors=selected.tuning,guard={
                        LiveService.state.value.panel && ctl.pinned.value==null })
                }
            }
            fun step(dir:Int) { if (base!=null) submit(selected.step(base,dir)) }
            Text(s(R.string.saturation),style=MaterialTheme.typography.labelLarge,modifier=Modifier.padding(start=10.dp))
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                FilledTonalIconButton({step(-1)},enabled=allowed && (base ?: 0)>0) {Glyph(R.drawable.ic_remove,"−")}
                Text(base?.let {factor(value)} ?: "—",color=if (allowed) cs.primary else cs.onSurfaceVariant,style=MaterialTheme.typography.headlineSmall)
                FilledTonalIconButton({step(1)},enabled=allowed && (base ?: 200)<(selected.shellMax ?: 200)) { Glyph(R.drawable.ic_add,"+") }
            }
            if (base != null) FactorSlider(s(R.string.saturation),value,cs.primary,
                enabled=allowed,maximum=selected.shellMax ?: 200,finish={
                if(allowed && base!=value) submit(value)
            }) { if(allowed) value=selected.snap(it) }
            val issue=when {
                paused && !gaming -> R.string.paused_hold
                pin!=null && !gaming -> R.string.pin_title
                !current.connection.usable || current.connection.local -> R.string.rule_unavailable
                current.issue!=Problem.NONE -> problemMessage(current.issue)
                else -> null
            }
            if(issue!=null) Text(s(issue),style=MaterialTheme.typography.bodySmall)
            val favorites=records.catalog.profiles.filter{it.favorite}
            if(favorites.isNotEmpty()) FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                favorites.forEach { p ->
                    FilterChip(current.active==p.id,{submit(p.value,p)},
                        { Text(p.title()) },enabled=allowed && current.canRestore(p) && (p.tuning==null || selected.matrix),
                        leadingIcon={ Glyph(p.symbol.icon,tint=rgb(p.color)) })
                }
            }
            if (game!=null) OutlinedButton({ app.launchIO { ctl.endSession(game) } },
                Modifier.fillMaxWidth(),enabled=!current.applying) { Text(s(R.string.session_end)) }
        }
    }
}
