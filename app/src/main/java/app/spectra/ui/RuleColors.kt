package app.spectra.ui

import android.content.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.spectra.R
import app.spectra.domain.*
import app.spectra.domain.Parameter.*
import app.spectra.lab.Adjustment
import app.spectra.lab.EffectPicker
import app.spectra.lab.Group
import app.spectra.lab.label

internal val Variant.title get() = when (this) {
    Variant.BASE -> R.string.rule_base
    Variant.DAY -> R.string.rule_day
    Variant.NIGHT -> R.string.rule_night
    Variant.PORTRAIT -> R.string.rule_portrait
    Variant.LANDSCAPE -> R.string.rule_landscape
}

@Composable
internal fun RulePreview(choice: AppColors, global: Int?) {
    val extra = remember(choice.tuning) {
        with(choice.tuning) { ColorMatrix(edits.matrix(levels,mix)) }
    }
    Preview(choice.value,global,extra=extra,compact=true)
}

@Composable
private fun InheritButton(title: String, changed: Boolean, reset: () -> Unit) {
    val pulse = feedback()
    IconButton({ pulse(); reset() },enabled=changed) {
        Glyph(R.drawable.ic_restart_alt,s(R.string.rule_inherited,title),modifier=Modifier.size(20.dp))
    }
}

/** Wake at the next local boundary only while the orientation preview is visible. */
@Composable
private fun periodNow(times: DayTimes?): Long {
    if (times == null) return 0L
    val context = LocalContext.current
    var now by remember(times) { mutableLongStateOf(System.currentTimeMillis()) }
    var resumed by remember { mutableStateOf(false) }
    var zone by remember { mutableStateOf(java.util.TimeZone.getDefault()) }
    LifecycleResumeEffect(context,times) {
        fun refresh() { now=System.currentTimeMillis(); zone=java.util.TimeZone.getDefault() }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = refresh()
        }
        val filter = IntentFilter(Intent.ACTION_TIME_CHANGED).apply { addAction(Intent.ACTION_TIMEZONE_CHANGED) }
        ContextCompat.registerReceiver(context,receiver,filter,ContextCompat.RECEIVER_NOT_EXPORTED)
        refresh()
        resumed=true
        onPauseOrDispose { resumed=false; context.unregisterReceiver(receiver) }
    }
    LaunchedEffect(times,now,zone,resumed) {
        if (resumed) {
            delay((times.period(now,zone).next-System.currentTimeMillis()).coerceAtLeast(1L))
            now=System.currentTimeMillis()
        }
    }
    return now
}

@Composable
internal fun RuleColors(rule: Link, profile: Profile?, initial: AppColors, access: EditorAccess,
                        selected: Variant, select: (Variant) -> Unit, change: (Link) -> Unit) {
    val groups = buildList {
        add(Variant.BASE)
        if (rule.times != null) { add(Variant.DAY); add(Variant.NIGHT) }
        if (rule.rotate) { add(Variant.PORTRAIT); add(Variant.LANDSCAPE) }
    }
    val variant = selected.takeIf { it in groups } ?: Variant.BASE
    val custom = rule.changes[variant].orEmpty()
    val layers = when (variant) {
        Variant.BASE -> listOf(variant)
        Variant.DAY, Variant.NIGHT -> listOf(Variant.BASE,variant)
        Variant.PORTRAIT, Variant.LANDSCAPE -> {
            val now = periodNow(rule.times)
            remember(now,rule.times,variant) { rule.layers(now,variant == Variant.LANDSCAPE) }
        }
    }
    val choice = rule.resolve(profile,initial,layers)
    val pulse = feedback()
    var expanded by rememberSaveable { mutableIntStateOf(R.string.rule_levels) }
    fun set(p: Parameter, value: Int?) = change(rule.withField(variant,p,value))
    @Composable fun field(p: Parameter, label: Int, scale: Scale = Scale.ADJUST) {
        key(variant,p) {
            val name = s(label)
            val actual = choice[p]
            val max = if (p == SATURATION) access.max ?: 0 else scale.max
            val reset: @Composable () -> Unit = {
                InheritButton(name,p in custom) { set(p,null) }
            }
            Column(Modifier.fillMaxWidth().testTag("rule_$p")) {
                if (scale == Scale.FACTOR) {
                    val tint = when (p) {
                        RED -> Color(0xFFFF5252)
                        GREEN -> Color(0xFF00E676)
                        BLUE -> Color(0xFF448AFF)
                        else -> cs.primary
                    }
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(name,Modifier.weight(1f),style=controlTitle)
                        InlineValue(name,actual,scale,legible(tint,cs.surface),max) { set(p,it) }
                        reset()
                    }
                    if (actual > max) Text(s(R.string.rule_over_limit,factor(max)),style=detailStyle,color=cs.error)
                    FactorSlider(name,actual.coerceAtMost(max),tint,Modifier.fillMaxWidth(),maximum=max) { set(p,it) }
                } else Adjustment(label,actual,scale,reset) { set(p,it) }
            }
        }
    }
    @Composable fun section(title: Int, first: Parameter, last: Parameter, content: @Composable ColumnScope.() -> Unit) {
        val count = custom.keys.count { it in first..last }
        val text = when {
            title == R.string.edit_effects -> s(choice.tuning.edits.effect.label)
            count == 0 -> ""
            else -> s(R.string.adjusted_count,count)
        }
        Group(title,text,count > 0,expanded == title,{
            pulse()
            expanded = if (expanded == title) 0 else title
        }) { Column(Modifier.padding(horizontal=6.dp,vertical=4.dp),content=content) }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pin = maxHeight > 490.dp && maxWidth < 570.dp
        Column(Modifier.fillMaxSize().padding(top=10.dp)) {
            if (pin) RulePreview(choice,initial.value)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical=6.dp),
                verticalArrangement=Arrangement.spacedBy(4.dp)) {
                if (!pin) RulePreview(choice,initial.value)
                Text(when {
                    access.demo -> s(R.string.access_demo)
                    access.max == null -> s(R.string.rule_unavailable)
                    !access.matrix -> s(R.string.rule_limited,factor(access.max))
                    else -> s(R.string.rule_whole)
                },Modifier.padding(horizontal=6.dp,vertical=6.dp),style=detailStyle,color=cs.onSurfaceVariant)
                if (groups.size > 1)
                    Pick(R.string.rule_when,groups.map { s(it.title) },groups.indexOf(variant)) { select(groups[it]) }
                if (access.max != null) section(R.string.rule_levels,SATURATION,CONTRAST) {
                    field(SATURATION,R.string.saturation,Scale.FACTOR)
                    if (access.matrix) field(CONTRAST,R.string.contrast,Scale.FACTOR)
                }
                if (access.matrix) {
                    section(R.string.rgb,RED,BLUE) {
                        field(RED,R.string.red,Scale.FACTOR)
                        field(GREEN,R.string.green,Scale.FACTOR)
                        field(BLUE,R.string.blue,Scale.FACTOR)
                    }
                    section(R.string.edit_color,WARMTH,BLUE_LIGHT) {
                        field(WARMTH,R.string.color_temp)
                        field(TINT,R.string.color_tint)
                        field(HUE,R.string.color_hue,Scale.ROTATE)
                        field(BLUE_LIGHT,R.string.blue_filter,Scale.REDUCE)
                    }
                    section(R.string.edit_light,BRIGHTNESS,DIM) {
                        field(BRIGHTNESS,R.string.digital_brightness)
                        field(BLACK,R.string.black_point)
                        field(WHITE,R.string.white_point)
                        field(DIM,R.string.extra_dim,Scale.DIM)
                    }
                    section(R.string.rgb_points,LOW_RED,HIGH_BLUE) {
                        var high by rememberSaveable { mutableStateOf(false) }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            FilterOption(s(R.string.black_point),!high,Modifier.weight(1f),true) { high=false }
                            FilterOption(s(R.string.white_point),high,Modifier.weight(1f),false) { high=true }
                        }
                        field(if (high) HIGH_RED else LOW_RED,R.string.red)
                        field(if (high) HIGH_GREEN else LOW_GREEN,R.string.green)
                        field(if (high) HIGH_BLUE else LOW_BLUE,R.string.blue)
                    }
                    section(R.string.edit_effects,FILTER,AMOUNT) {
                        val e = choice.tuning.edits
                        EffectPicker(e.effect) { set(FILTER,it.ordinal) }
                        if (e.blendable) field(AMOUNT,R.string.effect_amount,Scale.RELATIVE)
                        if (FILTER in custom || AMOUNT in custom) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text(s(R.string.edit_effects),Modifier.weight(1f),style=detailStyle)
                                InheritButton(s(R.string.edit_effects),FILTER in custom) { set(FILTER,null) }
                                if (!e.blendable && AMOUNT in custom)
                                    InheritButton(s(R.string.effect_amount),true) { set(AMOUNT,null) }
                            }
                        }
                    }
                }
            }
        }
    }
}
