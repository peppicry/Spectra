package app.spectra.lab

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.spectra.R
import app.spectra.domain.*
import app.spectra.ui.*
import kotlin.math.*

internal val Effect.label: Int get() = when (this) {
    Effect.NONE -> R.string.effect_none
    Effect.GRAY -> R.string.effect_gray
    Effect.SEPIA -> R.string.effect_sepia
    Effect.NEGATIVE -> R.string.effect_negative
    Effect.CINEMA -> R.string.effect_cinema
    Effect.FADE -> R.string.effect_fade
}

@Composable
internal fun MoreColors(e: ColorEdits, change: (ColorEdits) -> Unit) {
    var open by rememberSaveable { mutableIntStateOf(0) }
    val pulse = feedback()
    fun expand(index: Int) { pulse(); open = if (index == open) 0 else index }
    val colors = listOf(e.warmth,e.tint,e.hue,e.blue).count { it != 0 }
    val light = listOf(e.brightness,e.black,e.white,e.dim).count { it != 0 }
    Group(R.string.edit_color, if (colors == 0) s(R.string.color_hint) else s(R.string.adjusted_count,colors),
        e.hasColor, open == 1, { expand(1) }) {
        Adjustment(R.string.color_temp,e.warmth,Scale.ADJUST) { change(e.copy(warmth=it)) }
        Adjustment(R.string.color_tint,e.tint,Scale.ADJUST) { change(e.copy(tint=it)) }
        Adjustment(R.string.color_hue,e.hue,Scale.ROTATE) { change(e.copy(hue=it)) }
        Adjustment(R.string.blue_filter,e.blue,Scale.REDUCE) { change(e.copy(blue=it)) }
        ResetSection(e.hasColor) { change(e.copy(warmth=0,tint=0,hue=0,blue=0)) }
    }
    Group(R.string.edit_light, if (light == 0) s(R.string.light_hint) else s(R.string.adjusted_count,light),
        e.hasLight, open == 2, { expand(2) }) {
        Adjustment(R.string.digital_brightness,e.brightness,Scale.ADJUST) { change(e.copy(brightness=it)) }
        Adjustment(R.string.black_point,e.black,Scale.ADJUST) { change(e.copy(black=it)) }
        Adjustment(R.string.white_point,e.white,Scale.ADJUST) { change(e.copy(white=it)) }
        Adjustment(R.string.extra_dim,e.dim,Scale.DIM) { change(e.copy(dim=it)) }
        ResetSection(e.hasLight) { change(e.copy(brightness=0,black=0,white=0,dim=0)) }
    }
    val endpoints = (e.shadows + e.highlights).count { it != 0 }
    Group(R.string.rgb_points, if (endpoints == 0) s(R.string.rgb_points_hint) else s(R.string.adjusted_count,endpoints),
        e.hasEndpoints,open == 4,{ expand(4) }) {
        var white by rememberSaveable { mutableStateOf(false) }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilterChip(!white,{ white=false },{ Text(s(R.string.black_point)) },Modifier.weight(1f))
            FilterChip(white,{ white=true },{ Text(s(R.string.white_point)) },Modifier.weight(1f))
        }
        val points = if (white) e.highlights else e.shadows
        key(white) {
            listOf(R.string.red,R.string.green,R.string.blue).forEachIndexed { index, label ->
                Adjustment(label,points[index],Scale.ADJUST) { v ->
                    val next = points.toMutableList().apply { set(index,v) }
                    change(if (white) e.copy(highlights=next) else e.copy(shadows=next))
                }
            }
        }
        ResetSection(e.hasEndpoints) { change(e.copy(shadows=List(3){0},highlights=List(3){0})) }
    }
    Group(R.string.edit_effects, s(e.effect.label),e.effect != Effect.NONE,open == 3,{expand(3)}) {
        EffectPicker(e.effect) { effect ->
            if (effect != e.effect) change(e.copy(effect=effect,amount=100))
        }
        if (e.blendable || e.effect == Effect.NEGATIVE && e.amount != 100) Adjustment(R.string.effect_amount,e.amount,Scale.RELATIVE) {
            change(e.copy(amount=it))
        }
    }
}

@Composable
internal fun EffectPicker(current: Effect, choose: (Effect) -> Unit) {
    if (!expressive) {
        val pulse = feedback()
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Effect.entries.forEach { effect ->
                val selected = current == effect
                FilterChip(selected,{ if (!selected) { pulse(); choose(effect) } },
                    label = { Text(s(effect.label)) }, leadingIcon = if (selected) ({
                        Glyph(R.drawable.ic_check,modifier=Modifier.size(18.dp))
                    }) else null)
            }
        }
        return
    }

    val tint = tones(Facet.DIAGNOSTICS)
    val fill = lerp(tint.surface,tint.text,.105f)
    val text = legible(tint.text,fill)
    val labels = Effect.entries.map { s(it.label) }
    val type = MaterialTheme.typography.labelLarge
    val measure = rememberTextMeasurer()
    val density = LocalDensity.current
    // Include the check in every measurement. Changing filters must not move a neighbour.
    val minimum = remember(labels,type,measure,density) {
        val pixels = labels.maxOf { measure.measure(it,type,softWrap=false).size.width }
        with(density) { (pixels.toDp() + 40.dp).coerceAtLeast(132.dp) }
    }
    val gap = 8.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = when {
            maxWidth >= minimum * 3 + gap * 2 -> 3
            maxWidth >= minimum * 2 + gap -> 2
            else -> 1
        }
        Column(Modifier.selectableGroup(),verticalArrangement=Arrangement.spacedBy(gap)) {
            for (start in Effect.entries.indices step columns) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(gap)) {
                    repeat(columns) { offset ->
                        val effect = Effect.entries.getOrNull(start + offset)
                        if (effect == null) Spacer(Modifier.weight(1f))
                        else FilterOption(labels[effect.ordinal],effect == current,Modifier.weight(1f),
                            idleFill=fill,idleContent=text) { choose(effect) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Group(title: Int, detail: String, changed: Boolean, expanded: Boolean, toggle: () -> Unit,
                  content: @Composable ColumnScope.() -> Unit) {
    val state = s(if (expanded) R.string.section_open else R.string.section_closed)
    val facet = when (title) {
        R.string.edit_color -> Facet.LAB
        R.string.edit_light -> Facet.UPDATES
        R.string.rgb_points -> Facet.GENERAL
        R.string.rgb -> Facet.ACCESS
        R.string.rule_levels -> Facet.PALETTE
        else -> Facet.DIAGNOSTICS
    }
    val tint = if (expressive) tones(facet) else null
    val background = if (tint == null) cs.surfaceContainerHigh else if (expanded) tint.surface
        else lerp(cs.surfaceContainer,tint.surface,.64f)
    val surface = if (tint != null) Modifier.padding(vertical=3.dp)
        .clip(MaterialTheme.shapes.large).background(background) else Modifier
    @Composable fun Header(modifier: Modifier = Modifier) {
        Row(Modifier.fillMaxWidth().then(modifier).heightIn(min=64.dp).clickable(role=Role.Button,onClick=toggle)
            .padding(horizontal=if (expressive) 14.dp else 0.dp)
            .semantics { stateDescription=state }.padding(vertical=8.dp),
            verticalAlignment=Alignment.CenterVertically) {
            if (tint != null) {
                ToneMark(when (title) {
                    R.string.edit_color -> R.drawable.ic_palette
                    R.string.edit_light -> R.drawable.ic_contrast
                    R.string.rgb_points -> R.drawable.ic_tune
                    R.string.rgb -> R.drawable.ic_palette
                    R.string.rule_levels -> R.drawable.ic_contrast
                    else -> R.drawable.ic_filter_b_and_w
                },facet,36,expanded || changed)
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(s(title),style=MaterialTheme.typography.titleMedium,color=tint?.text ?: LocalContentColor.current)
                val hint = if (changed) cs.primary else cs.onSurfaceVariant
                if (detail.isNotEmpty()) Text(detail,style=detailStyle,color=if (expressive) legible(hint,background) else hint)
            }
            Glyph(R.drawable.ic_expand_more,tint=if (tint!=null) tint.accent
                else if (expanded) cs.primary else cs.onSurfaceVariant,modifier=Modifier.rotate(expansionAngle(expanded)))
        }
    }

    if (tint != null && title == R.string.edit_effects) {
        Column(Modifier.fillMaxWidth().then(surface)) {
            Header()
            Reveal(expanded) {
                Column(Modifier.padding(start=12.dp,end=12.dp,bottom=12.dp),
                    verticalArrangement=Arrangement.spacedBy(4.dp),content=content)
            }
        }
    } else {
        Header(surface)
        Reveal(expanded,content)
    }
}

@Composable
private fun ResetSection(enabled: Boolean, reset: () -> Unit) {
    TextButton(reset,Modifier.fillMaxWidth(),enabled=enabled) {
        Glyph(R.drawable.ic_restart_alt,modifier=Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(s(R.string.reset_section))
    }
}

@Composable
internal fun Adjustment(title: Int, n: Int, scale: Scale, reset: (@Composable () -> Unit)? = null,
                        change: (Int) -> Unit) {
    val span = scale.max - scale.min
    val position = (n - scale.min).toFloat()/span
    val accent = cs.primary
    val stops = remember(title,accent) {
        val gray = Color(0xff939393)
        when (title) {
            R.string.red -> listOf(Color.Black,Color(0xFFFF5252),Color.White)
            R.string.green -> listOf(Color.Black,Color(0xFF00E676),Color.White)
            R.string.blue -> listOf(Color.Black,Color(0xFF448AFF),Color.White)
            R.string.color_temp -> listOf(Color(0xff619bff),Color.White,Color(0xffffb05b))
            R.string.color_tint -> listOf(Color(0xff44d988),Color.White,Color(0xffff73db))
            R.string.color_hue -> listOf(3,4,5,0,1,2,3).map { rgb(Hsl.spectrum[it]) }
            R.string.blue_filter -> listOf(Color(0xff448aff),Color(0xffffef9c))
            R.string.extra_dim -> listOf(Color.White,Color(0xff262626))
            R.string.black_point -> listOf(Color.Black,Color(0xff313131),gray)
            R.string.white_point -> listOf(gray,Color(0xffd5d5d5),Color.White)
            R.string.digital_brightness -> listOf(Color.Black,gray,Color.White)
            else -> listOf(gray,accent)
        }
    }
    val brush = remember(stops) { Brush.horizontalGradient(stops) }
    val point = position*(stops.size-1)
    val index = point.toInt().coerceIn(0,stops.lastIndex-1)
    val knob = lerp(stops[index],stops[index+1],point-index)
    val valueColor = if (expressive && title == R.string.effect_amount)
        legible(accent,tones(Facet.DIAGNOSTICS).surface) else accent
    ColorAxis(title,scale,position,brush,knob,valueColor,reset) { fraction ->
        val v = (fraction*span).roundToInt()+scale.min
        if (v != n) change(v)
    }
    val hint = when (title) {
        R.string.color_temp -> R.string.temp_help
        R.string.color_tint -> R.string.tint_help
        R.string.color_hue -> R.string.hue_help
        R.string.blue_filter -> R.string.blue_help
        R.string.digital_brightness -> R.string.brightness_help
        R.string.black_point -> R.string.black_help
        R.string.white_point -> R.string.white_help
        R.string.extra_dim -> R.string.dim_help
        else -> null
    }
    if (hint != null && reset == null) Text(s(hint),Modifier.fillMaxWidth().padding(bottom=6.dp),
        style=detailStyle,color=cs.onSurfaceVariant)
}
