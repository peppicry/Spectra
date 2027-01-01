package app.spectra.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.spectra.R
import app.spectra.domain.parseFactor
import kotlin.math.*

enum class Scale(val max: Int, val neutral: Int, val suffix: String, val min: Int = 0) {
    FACTOR(200,100,""), HUE(360,0,"°"), SATURATION(100,0,"%"), LIGHTNESS(100,50,"%"),
    RELATIVE(100,100,"%"), ADJUST(100,0,"",-100), ROTATE(180,0,"°",-180),
    REDUCE(100,0,"%"), DIM(80,0,"%"), INTENSITY(100,0,"");

    fun parse(text: String): Int? =
        if (this == FACTOR) parseFactor(text) else text.trim().replace('−','-')
            .takeIf { it.matches(Regex(if (min < 0) "[+-]?[0-9]{1,3}" else "[0-9]{1,3}")) }
            ?.toIntOrNull()?.takeIf { it in min..max }
}

@Composable
fun PreciseDialog(title: String, value: Int, unit: Scale, dismiss: () -> Unit,
                  max: Int = unit.max, confirm: (Int) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    fun input(n: Int) = if (unit == Scale.FACTOR) decimal(n,locale) else n.toString()
    fun label(n: Int) = input(n) + unit.suffix
    var buffer by rememberSaveable { mutableStateOf(input(value)) }
    val parsed = unit.parse(buffer)?.takeIf { it <= max }
    val pulse = feedback()
    fun select(n: Int) {
        if (n == unit.neutral && parsed != n) pulse()
        buffer = input(n)
    }
    SpectraDialog(facet=Facet.PALETTE,icon=R.drawable.ic_edit,
        onDismissRequest = dismiss, title = { Text(title) }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(s(R.string.now_value,label(value)),color = cs.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalIconButton({ select((parsed ?: value)-1) },enabled = (parsed ?: value) > unit.min) {
                    Glyph(R.drawable.ic_remove,s(R.string.reduce_value,title))
                }
                OutlinedTextField(buffer,{ if (it.length <= 16) buffer = it }, Modifier.weight(1f)
                    .semantics { contentDescription = title }, singleLine = true,isError = parsed == null,
                    textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center,
                        fontFeatureSettings = "tnum"),
                    keyboardOptions = KeyboardOptions(keyboardType =
                        if (unit == Scale.FACTOR) KeyboardType.Decimal else KeyboardType.Number))
                FilledTonalIconButton({ select((parsed ?: value)+1) },enabled = (parsed ?: value) < max) {
                    Glyph(R.drawable.ic_add,s(R.string.increase_value,title))
                }
            }
            if (unit.min < 0) {
                TextButton({ buffer = if (buffer.startsWith("-")) buffer.drop(1)
                    else "-" + buffer.removePrefix("+") }) { Text("±  " + s(R.string.flip_sign)) }
            }
            Text(s(if (parsed == null) R.string.invalid_number else R.string.range_hint,label(unit.min),label(max)),
                style = MaterialTheme.typography.bodySmall,color = if (parsed == null) cs.error else cs.onSurfaceVariant)
            val reset = minOf(unit.neutral,max)
            TextButton({ select(reset) }, enabled = parsed != reset) {
                Text(s(R.string.restore_value,label(reset)))
            }
        }
    },confirmButton = {
        Button({ parsed?.let(confirm); dismiss() }, enabled = parsed != null) { Text(s(R.string.confirm_number)) }
    },dismissButton = { TextButton(dismiss) { Text(s(R.string.cancel)) } })
}

@Composable
fun InlineValue(title: String, value: Int, unit: Scale, color: Color, max: Int = unit.max, onChange: (Int) -> Unit) {
    var edit by rememberSaveable { mutableStateOf(false) }
    val label = if (unit == Scale.FACTOR) factor(value) else value.toString() + unit.suffix
    val width = (68f * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp
    Box(Modifier.width(width).heightIn(min = 48.dp).clickable(onClickLabel = title) { edit = true }
        .semantics { contentDescription = "$title · $label" },contentAlignment = Alignment.CenterEnd) {
        Text(label, color = color, maxLines = 1, style = MaterialTheme.typography.labelLarge.copy(
            fontFeatureSettings = "tnum",textAlign = TextAlign.End))
    }
    if (edit) PreciseDialog(title,value,unit,{ edit = false },max=max,confirm = onChange)
}

/** The thumb follows the gesture directly. Only an explicit reset animates the track. */
@Composable
fun FactorSlider(title: String, value: Int, tint: Color, modifier: Modifier = Modifier,
                 resetKey: Int = 0, finish: () -> Unit = {}, maximum: Int = 200, enabled: Boolean = true, change: (Int) -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val dragging by interactions.collectIsDraggedAsState()
    val pulse = feedback()
    val motion = LocalOptions.current.motion
    var last by remember { mutableIntStateOf(value) }
    val target = remember(resetKey) { value }
    val offset = remember(resetKey) { Animatable(if (motion) (last-value).toFloat() else 0f) }
    val visible = if (dragging || target != value) value.toFloat()
        else (value + offset.value).coerceIn(0f,200f)
    LaunchedEffect(resetKey,dragging,motion) {
        if (offset.value != 0f && motion && !dragging) offset.animateTo(0f,tween(220))
        else offset.snapTo(0f)
    }
    SideEffect { last = value }
    val colors = SliderDefaults.colors(thumbColor = tint,activeTrackColor = tint,
        inactiveTrackColor = lerp(cs.surfaceContainerHigh,tint,.16f))
    val marker = ink(tint)
    val point = cs.onSurfaceVariant
    val label = factor(value)
    val track = key(maximum) { controlledSlider(visible,maximum.coerceAtLeast(1).toFloat()) }
    Slider(track,{ v ->
        val n = v.roundToInt().coerceIn(0,maximum)
        if (n != value) {
            if (n == 100 || value < 100 && n > 100 || value > 100 && n < 100) pulse()
            change(n)
        }
    },modifier.heightIn(min=48.dp).semantics { contentDescription = title; stateDescription = label },
        enabled = enabled && maximum > 0, interactionSource = interactions, onValueChangeFinished = finish, colors = colors,track = { state ->
            SliderDefaults.Track(sliderState = state,enabled=enabled && maximum > 0,colors = colors,modifier = Modifier.drawWithContent {
                drawContent()
                if (maximum > 100 && abs(visible - 100f) > 6f) drawCircle(
                    if (visible > 100f) marker.copy(alpha=.65f) else point.copy(alpha=.75f),2.dp.toPx(),
                    center.copy(x = size.width * 100f / maximum))
            })
        })
}

@Composable
fun FooterActions(secondary: Int, primary: Int, cancel: () -> Unit, accept: () -> Unit,
                  secondaryEnabled: Boolean = true, primaryEnabled: Boolean = true,
                  restore: Boolean = false) {
    val small = windowWidthDp() < 316 || LocalDensity.current.fontScale > 1.35f
    val compact = windowWidthDp() < 392 && s(secondary).length > 13
    FlowRow(Modifier.fillMaxWidth().padding(top=10.dp,bottom=12.dp),
        horizontalArrangement = Arrangement.spacedBy(if (expressive) 4.dp else 12.dp),verticalArrangement = Arrangement.spacedBy(6.dp),
        maxItemsInEachRow = if (small) 1 else 2) {
        OutlinedButton(cancel, Modifier.weight(1f).heightIn(min = 50.dp).testTag("secondaryFooter"),enabled = secondaryEnabled,
            shape = actionShape(true,small),contentPadding = PaddingValues(8.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.onSurface),
            border = BorderStroke(1.dp,if (secondaryEnabled) cs.outline else cs.outlineVariant)) {
            if (restore) { Glyph(R.drawable.ic_restart_alt,modifier=Modifier.size(19.dp)); Spacer(Modifier.width(6.dp)) }
            Text(s(secondary), textAlign = TextAlign.Center,
                style=if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge)
        }
        Button(accept,Modifier.weight(1f).heightIn(min = 50.dp).testTag("primaryFooter"),enabled = primaryEnabled,
            shape = actionShape(false,small),contentPadding = PaddingValues(8.dp)) {
            Text(s(primary),textAlign = TextAlign.Center)
        }
    }
}
