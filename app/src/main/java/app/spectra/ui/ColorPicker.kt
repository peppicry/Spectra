package app.spectra.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import app.spectra.R
import app.spectra.domain.*
import kotlin.math.*

@Composable
fun ColumnScope.ColorPicker(hsl: Hsl, change: (Hsl) -> Unit) {
    val spectrum = remember { Brush.horizontalGradient(Hsl.spectrum.map(::rgb)) }
    val saturation = remember(hsl.hue,hsl.lightness) {
        Brush.horizontalGradient(hsl.saturationStops().map(::rgb))
    }
    val lightness = remember(hsl.hue,hsl.saturation) {
        Brush.horizontalGradient(hsl.lightnessStops().map(::rgb))
    }
    val height = LocalWindowInfo.current.containerSize.height / LocalDensity.current.density
    val diameter = (height - 592f).coerceIn(184f,232f).dp
    Spacer(Modifier.height(12.dp))
    Wheel(hsl, Modifier.align(Alignment.CenterHorizontally).widthIn(max=diameter)
        .fillMaxWidth().aspectRatio(1f),change)
    Spacer(Modifier.height(18.dp))
    ColorAxis(R.string.hue,Scale.HUE,hsl.hue / 360f,spectrum,
        rgb(Hsl(hsl.hue,1f,.5f).toRgb())) { change(hsl.copy(hue=it * 360f)) }
    val swatch = rgb(hsl.toRgb())
    ColorAxis(R.string.saturation,Scale.SATURATION,hsl.saturation,saturation,swatch) {
        change(hsl.copy(saturation=it))
    }
    ColorAxis(R.string.brightness,Scale.LIGHTNESS,hsl.lightness,lightness,swatch) {
        change(hsl.copy(lightness=it))
    }
    Spacer(Modifier.height(16.dp))
}

@Composable
internal fun ColorAxis(name: Int, unit: Scale, value: Float, brush: Brush, tint: Color,
                       valueColor: Color = cs.primary, reset: (@Composable () -> Unit)? = null,
                       change: (Float) -> Unit) {
    val title = s(name)
    val span = unit.max-unit.min
    val number = unit.min + (value * span).roundToInt()
    val interactions = remember { MutableInteractionSource() }
    val dragging by interactions.collectIsDraggedAsState()
    val pulse = feedback()
    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f),style = MaterialTheme.typography.titleSmall)
        InlineValue(title,number,unit,valueColor) {
            if (it != number) change((it-unit.min).toFloat() / span)
        }
        reset?.invoke()
    }
    Slider(controlledSlider(value),{ next ->
        val v = next.coerceIn(0f,1f)
        val nextNumber = unit.min + (v * span).roundToInt()
        if (number != unit.neutral && (number-unit.neutral)*(nextNumber-unit.neutral) <= 0) pulse()
        change(v)
    },Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics {
        contentDescription = title
        stateDescription = number.toString() + unit.suffix
    }, interactionSource = interactions,track = {
        Box(Modifier.fillMaxWidth().height(16.dp).clip(CircleShape).background(brush)
            .border(1.dp,cs.outlineVariant.copy(alpha=.45f),CircleShape).then(
                if (reset == null) Modifier else Modifier.drawWithContent {
                    drawContent()
                    val x = size.width * (unit.neutral-unit.min).toFloat()/span
                    if (x > 0 && x < size.width && number != unit.neutral) {
                        drawCircle(Color.Black.copy(.6f),3.dp.toPx(),androidx.compose.ui.geometry.Offset(x,center.y))
                        drawCircle(Color.White,1.6.dp.toPx(),androidx.compose.ui.geometry.Offset(x,center.y))
                    }
                }))
    },thumb = {
        val outline = ink(tint)
        Canvas(Modifier.size(24.dp,40.dp)) {
            val r = if (dragging) 10.dp.toPx() else 9.dp.toPx()
            drawCircle(tint,r)
            drawCircle(if (outline == Color.Black) Color.White else Color.Black,r,style = Stroke(4.dp.toPx()))
            drawCircle(outline,r,style = Stroke(2.dp.toPx()))
        }
    })
}

@Composable
private fun Wheel(hsl: Hsl, modifier: Modifier, change: (Hsl) -> Unit) {
    val title = s(R.string.color_wheel)
    val current by rememberUpdatedState(hsl)
    val choose by rememberUpdatedState(change)
    val focus = LocalFocusManager.current
    val edge = cs.outlineVariant
    val desc = hex(hsl.toRgb())
    val inset = 13.dp
    Box(modifier.semantics { contentDescription = title; stateDescription = desc }
        .pointerInput(focus) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed=false,pass = PointerEventPass.Initial)
                val center = Offset(size.width / 2f,size.height / 2f)
                val r = (minOf(size.width,size.height) / 2f - inset.toPx()).coerceAtLeast(1f)
                if ((down.position - center).getDistance() > r + inset.toPx()) return@awaitEachGesture
                down.consume()
                focus.clearFocus()
                fun sample(pt: Offset) {
                    val v = pt - center
                    val distance = v.getDistance()
                    val atCenter = distance <= 1f
                    val angle = if (atCenter) current.hue else
                        ((atan2(v.y,v.x) * 180/PI).toFloat() + 360f) % 360f
                    choose(Hsl(angle,if (atCenter) 0f else (distance/r).coerceIn(0f,1f),current.lightness))
                }
                sample(down.position)
                while (true) {
                    val move = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    move.consume()
                    if (!move.pressed) break
                    if (move.position != move.previousPosition) sample(move.position)
                }
            }
        }.drawWithCache {
            val r = (size.minDimension / 2 - inset.toPx()).coerceAtLeast(1f)
            // Some renderers sample the wrong stop along the sweep's seam at fractional
            // scroll offsets. Put the seam of each half outside its own clip.
            val spectrum = Hsl.spectrum.map(::rgb)
            val left = Brush.sweepGradient(spectrum)
            val right = Brush.sweepGradient((3..9).map { spectrum[it % 6] })
            val gray = Color(.5f,.5f,.5f)
            val wash = Brush.radialGradient(listOf(gray,gray.copy(alpha=0f)),radius = r)
            val ring = Stroke(4.dp.toPx())
            val line = Stroke(2.dp.toPx())
            val border = Stroke(1.dp.toPx())
            onDrawBehind {
                clipRect(right = center.x) { drawCircle(left,r) }
                clipRect(left = center.x) { rotate(180f) { drawCircle(right,r) } }
                drawCircle(wash,r)
                val color = current
                // HSL lightness is piecewise linear around 50%. Reuse the same hue and
                // saturation shaders while moving the lightness slider.
                val l = color.lightness
                if (l != .5f) drawCircle(if (l < .5f) Color.Black else Color.White,r,alpha=abs(2*l-1))
                if (l < .09f || l > .91f) drawCircle(edge,r,style = border)
                val angle = color.hue / 180f * PI.toFloat()
                val point = center + Offset(cos(angle),sin(angle)) * (color.saturation*r)
                drawCircle(Color.Black,9.dp.toPx(),point,style = ring)
                drawCircle(Color.White,9.dp.toPx(),point,style = line)
            }
        })
}
