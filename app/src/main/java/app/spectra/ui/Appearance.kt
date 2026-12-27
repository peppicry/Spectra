@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import app.spectra.R
import app.spectra.MainModel
import app.spectra.domain.*
import java.util.Locale
import kotlin.math.*

private fun hex(value: Int) = String.format(Locale.ROOT, "#%06X", value)
private fun hsl(color: Int) = FloatArray(3).also { ColorUtils.colorToHSL(color, it) }
private fun color(h: Float, s: Float, l: Float) = ColorUtils.HSLToColor(floatArrayOf(h,s,l)) and 0xffffff

@Composable fun Swatches(colors: List<Int>, selected: Int, onPick: (Int) -> Unit) {
    val names = s(R.string.palette_names).split(',')
    FlowRow {
        colors.forEach { swatch ->
            val label = names.getOrNull(swatches.indexOf(swatch)) ?: hex(swatch)
            Box(Modifier.size(48.dp).clip(CircleShape).clickable { onPick(swatch) }
                .semantics { contentDescription = label; this.selected = selected == swatch },
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp).background(rgb(swatch), CircleShape)
                    .border(1.dp, cs.outlineVariant, CircleShape), contentAlignment = Alignment.Center) {
                    if (selected == swatch) Glyph(R.drawable.ic_check, tint = ink(rgb(swatch)))
                }
            }
        }
    }
}

@Composable
fun Appearance(model: MainModel, initial: Preferences, dismiss: () -> Unit) {
    var p by remember { mutableStateOf(model.draft.value ?: initial) }
    var code by rememberSaveable { mutableStateOf(hex(p.accent)) }
    val start = remember { hsl(p.accent) }
    var hue by rememberSaveable { mutableFloatStateOf(start[0]) }
    var sat by rememberSaveable { mutableFloatStateOf(start[1]) }
    var light by rememberSaveable { mutableFloatStateOf(start[2]) }
    fun set(v: Preferences) { p = v; model.draft.value = v }
    fun pick(v: Int, replace: Boolean = true) {
        set(p.copy(accent = v, dynamic = false))
        if (replace) code = hex(v)
        val a = hsl(v)
        hue = a[0]; sat = a[1]; light = a[2]
    }
    fun slide(h: Float = hue, a: Float = sat, l: Float = light) {
        hue = h; sat = a; light = l
        val v = color(h,a,l)
        code = hex(v)
        set(p.copy(accent = v, dynamic = false))
    }
    fun close() { model.draft.value = null; dismiss() }
    val valid = code.matches(Regex("#?[0-9A-Fa-f]{6}"))
    ModalBottomSheet(onDismissRequest = ::close, sheetState = fullSheetState()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).imePadding().padding(bottom = 14.dp)) {
            Text(s(R.string.appearance), style = MaterialTheme.typography.headlineSmall)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Pick(R.string.theme, listOf(R.string.system_theme, R.string.light, R.string.dark, R.string.amoled).map { s(it) },
                    p.theme.ordinal) { set(p.copy(theme = Theme.entries[it])) }
                if (supportsDynamic(LocalContext.current)) Toggle(R.string.dynamic, p.dynamic) { set(p.copy(dynamic = it)) }
                Section(R.string.accent)
                Swatches(swatches, p.accent) { pick(it) }
                if (p.colors.isNotEmpty()) {
                    Section(R.string.favorites)
                    Swatches(p.colors, p.accent) { pick(it) }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(42.dp).background(rgb(p.accent),CircleShape).border(1.dp, cs.outline, CircleShape))
                    OutlinedTextField(code, { text ->
                        if (text.length <= 7) {
                            code = text
                            if (text.matches(Regex("#?[0-9A-Fa-f]{6}"))) pick(text.removePrefix("#").toInt(16), false)
                        }
                    }, Modifier.weight(1f), label = { Text(s(R.string.hex)) }, isError = !valid, singleLine = true)
                    val saved = p.accent in p.colors
                    Action(if (saved) R.drawable.ic_star else R.drawable.ic_star_outline,
                        if (saved) R.string.unfavorite else R.string.favorite, if (saved) cs.primary else cs.onSurface) {
                        set(p.copy(colors = if (saved) p.colors - p.accent else (listOf(p.accent) + p.colors).take(32)))
                    }
                }
                Wheel(hue, sat, light, Modifier.align(Alignment.CenterHorizontally)) { h, a -> slide(h,a) }
                ColorAxis(R.string.hue, hue / 360) { slide(h = it * 360) }
                ColorAxis(R.string.saturation, sat) { slide(a = it) }
                ColorAxis(R.string.brightness, light) { slide(l = it) }
                OutlinedButton({ pick(ACID) }) { Text(s(R.string.restore_palette)) }
                Toggle(R.string.motion, p.motion) { set(p.copy(motion = it)) }
                Toggle(R.string.haptics, p.haptics) { set(p.copy(haptics = it)) }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(::close) { Text(s(R.string.cancel)) }
                Button({ model.save { it.copy(theme = p.theme, accent = p.accent, dynamic = p.dynamic,
                    colors = p.colors, haptics = p.haptics, motion = p.motion) }; close() }, enabled = valid) { Text(s(R.string.save)) }
            }
        }
    }
}

@Composable private fun ColorAxis(name: Int, value: Float, change: (Float) -> Unit) {
    val title = s(name)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, Modifier.weight(.42f), style = MaterialTheme.typography.labelLarge)
        Slider(controlledSlider(value), change, Modifier.weight(.58f).semantics { contentDescription = title })
    }
}

@Composable private fun Wheel(hue: Float, sat: Float, light: Float, modifier: Modifier,
                              pick: (Float, Float) -> Unit) {
    val title = s(R.string.color_wheel)
    val choose by rememberUpdatedState(pick)
    val brush = remember(light) { Brush.sweepGradient((0..6).map { rgb(color(it * 60f,1f,light)) }) }
    val gray = rgb(color(0f,0f,light))
    Canvas(modifier.size(205.dp).semantics { contentDescription = title }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val r = size.width / 2f
            fun sample(pt: Offset) {
                val v = pt - Offset(r,r)
                choose(((atan2(v.y,v.x)*180/PI).toFloat()+360)%360, (v.getDistance()/r).coerceIn(0f,1f))
            }
            sample(down.position)
            down.consume()
            drag(down.id) { sample(it.position); it.consume() }
        }
    }) {
        val r = size.minDimension / 2
        drawCircle(brush, r)
        drawCircle(Brush.radialGradient(listOf(gray, gray.copy(alpha = 0f)), radius = r),r)
        val angle = hue / 180f * PI.toFloat()
        val point = center + Offset(cos(angle),sin(angle)) * (sat*r)
        drawCircle(Color.Black, 9.dp.toPx(), point, style = Stroke(4.dp.toPx()))
        drawCircle(Color.White, 9.dp.toPx(), point, style = Stroke(2.dp.toPx()))
    }
}
