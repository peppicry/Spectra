package app.spectra.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.interaction.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spectra.R
import app.spectra.domain.RelativeSaturation
import kotlin.math.*

@Composable
fun FactorControl(value: Int, select: (Int) -> Unit, finish: () -> Unit, limit: Int? = null,
                  contrast: Boolean = false, showTitle: Boolean = true, entry: MutableState<Boolean>? = null) {
    val maximum = limit ?: 200
    val input: MutableState<Boolean> = entry ?: rememberSaveable(contrast) { mutableStateOf(false) }
    val compact = entry != null && limit == null && androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.24f
    val accent = if (contrast && entry!=null) tones(Facet.DIAGNOSTICS).accent else cs.primary
    val title = s(if (contrast) R.string.contrast_manual else R.string.manual)
    val label = s(if (contrast) R.string.contrast else R.string.saturation)
    val autoSize = if (expressive) remember { TextAutoSize.StepBased(18.sp,36.sp,1.sp) } else null
    val pulse = feedback()
    Column(Modifier.padding(horizontal = if(compact) 10.dp else 18.dp).padding(top = if (showTitle) 14.dp else if (entry!=null) 6.dp else 0.dp)) {
        if (showTitle) Text(label, style = MaterialTheme.typography.titleMedium)
        @Composable fun ScaleBar() {
            DisplaySlider(label,value,maximum,select,finish,accent)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(factor(0), color = cs.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                if (limit == null) Text(if (compact && (windowWidthDp()<385 || androidx.compose.ui.platform.LocalDensity.current.fontScale>1.1f)) factor(100) else s(R.string.neutral) + " · " + factor(100), color = if (value == 100) accent else cs.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium)
                else Text(s(R.string.shell_caption,RelativeSaturation.percent(value,limit),factor(limit)),
                    color = cs.primary,style=MaterialTheme.typography.labelMedium)
                Text(factor(maximum), color = cs.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            FilledTonalIconButton({ pulse(); select(if (limit == null) value-1 else RelativeSaturation.step(value,limit,-1)); finish() }, enabled = value > 0) {
                Glyph(R.drawable.ic_remove, s(if (contrast) R.string.contrast_less else R.string.decrement))
            }
            if (compact) {
                Column(Modifier.weight(1f).padding(horizontal=3.dp)) { ScaleBar() }
            } else if (entry == null) {
                Row(Modifier.weight(1f, fill = false).testTag("manual").clickable(onClickLabel = title) { input.value = true }
                    .padding(horizontal = 4.dp).heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(factor(value), color = cs.primary, style = MaterialTheme.typography.displaySmall.copy(
                        fontFeatureSettings = "tnum"), modifier = Modifier.weight(1f, false),
                        maxLines=if (expressive) 1 else Int.MAX_VALUE,
                        autoSize=autoSize)
                    Spacer(Modifier.width(6.dp))
                    Glyph(R.drawable.ic_edit, title, cs.onSurfaceVariant, Modifier.size(16.dp))
                }
            } else {
                Text(label,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,
                    textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            }
            FilledTonalIconButton({ pulse(); select(if (limit == null) value+1 else RelativeSaturation.step(value,limit,1)); finish() }, enabled = value < maximum) {
                Glyph(R.drawable.ic_add, s(if (contrast) R.string.contrast_more else R.string.increment))
            }
        }
        if (!compact) ScaleBar()
    }
    if (input.value) PreciseDialog(label,value,Scale.FACTOR,{ input.value = false },max=maximum) {
        select(it)
        finish()
    }
}

/** The home scale uses the actual service range. M3 owns touch, focus, RTL and keyboard input. */
@Composable
private fun DisplaySlider(label: String, value: Int, maximum: Int, select: (Int) -> Unit, finish: () -> Unit, accent: Color) {
    val ink = ink(accent)
    val track = lerp(cs.surfaceContainerHighest,accent,.11f)
    val ticks = legible(cs.onSurfaceVariant,track,3f)
    val backdrop = cs.surfaceContainer
    val fill = remember(accent,backdrop) {
        Brush.horizontalGradient(listOf(lerp(backdrop,accent,.68f),accent,accent))
    }
    val interaction = remember { MutableInteractionSource() }
    val dragging by interaction.collectIsDraggedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val sculpted = expressive
    val grip = animateFloatAsState(if (sculpted && (dragging || pressed)) 1f else 0f,
        if (LocalOptions.current.motion) spring(dampingRatio=.85f,stiffness=950f) else snap(),label="thumb pressure")
    val pulse=feedback()
    val max = maximum.coerceAtLeast(1)
    val shown = value.coerceIn(0,maximum)
    val text=factor(shown)
    val state=key(max) { controlledSlider(shown.toFloat(),max.toFloat()) }
    Slider(state,{ raw ->
        val next=raw.roundToInt().coerceIn(0,maximum)
        if (shown != next) {
            if (shown!=100 && (next-100)*(shown-100)<=0) pulse()
            select(next)
        }
    },Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("displayScale").semantics {
        contentDescription=label
        stateDescription=text
    },enabled=maximum>0,interactionSource=interaction,onValueChangeFinished=finish,
        track={
            Canvas(Modifier.fillMaxWidth().height(14.dp)) {
                val stop = size.width*shown/max
                val radius = CornerRadius(size.height/2)
                drawRoundRect(track,cornerRadius=radius)
                if (stop>0f) drawRoundRect(fill,size=Size(stop,size.height),cornerRadius=radius)
                for (i in 1 until 20) {
                    val x=size.width*i/20f
                    if (abs(x-stop)<15.dp.toPx() || max>100 && abs(x-size.width*100/max)<7.dp.toPx()) continue
                    val color = if (x<stop) ink else ticks
                    if (i%5==0) drawLine(color.copy(alpha=.65f),Offset(x,center.y-2.5.dp.toPx()),
                        Offset(x,center.y+2.5.dp.toPx()),1.5.dp.toPx(),StrokeCap.Round)
                    else drawCircle(color.copy(alpha=.42f),.85.dp.toPx(),Offset(x,center.y))
                }
                if (maximum>100) {
                    val x=size.width*100/max
                    if (abs(x-stop)>14.dp.toPx()) drawLine(if (x<stop) ink else ticks,
                        Offset(x,center.y-4.dp.toPx()),Offset(x,center.y+4.dp.toPx()),2.5.dp.toPx(),StrokeCap.Round)
                }
            }
        },thumb={
            Canvas(Modifier.size(32.dp,44.dp)) {
                if (sculpted) {
                    val half = (9f-2f*grip.value).dp.toPx()
                    val tall = (18f+2f*grip.value).dp.toPx()
                    val halo = 3.dp.toPx()
                    drawRoundRect(backdrop,Offset(center.x-half-halo,center.y-tall-halo),
                        Size(2*(half+halo),2*(tall+halo)),CornerRadius(half+halo))
                    drawRoundRect(accent,Offset(center.x-half,center.y-tall),
                        Size(2*half,2*tall),CornerRadius(half))
                    drawLine(ink,center.copy(y=center.y-6.dp.toPx()),center.copy(y=center.y+6.dp.toPx()),
                        2.dp.toPx(),StrokeCap.Round)
                    return@Canvas
                }
                val size = if (dragging || pressed) 14.dp.toPx() else 12.dp.toPx()
                drawCircle(backdrop,size+2.dp.toPx())
                drawCircle(accent,size)
                drawCircle(ink,size*.58f)
                drawCircle(accent,if (shown==100) 4.dp.toPx() else 2.5.dp.toPx())
                if (dragging || pressed) drawCircle(accent.copy(alpha=.27f),size+2.dp.toPx(),style=Stroke(2.dp.toPx()))
            }
        })
}
