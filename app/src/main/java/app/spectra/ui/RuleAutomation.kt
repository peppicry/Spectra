package app.spectra.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.spectra.R
import app.spectra.domain.*
import java.util.Calendar

@Composable
internal fun RuleAutomation(rule: Link, pkg: String, names: Map<String,String>, catalog: Catalog,
                            change: (Link) -> Unit, edit: (Variant) -> Unit) {
    val context = LocalContext.current
    val time = android.text.format.DateFormat.getTimeFormat(context)
    fun format(minute: Int) = time.format(Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY,minute/60)
        set(Calendar.MINUTE,minute%60)
    }.time)
    var copy by rememberSaveable { mutableStateOf(false) }
    var day by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    var dayStart by rememberSaveable(pkg) { mutableIntStateOf(rule.times?.day ?: DayTimes().day) }
    var nightStart by rememberSaveable(pkg) { mutableIntStateOf(rule.times?.night ?: DayTimes().night) }
    var enter by rememberSaveable(pkg) { mutableIntStateOf(rule.enterMs ?: 1800) }
    var leave by rememberSaveable(pkg) { mutableIntStateOf(rule.leaveMs ?: 1800) }
    fun resetDraftMemory() {
        dayStart = DayTimes().day
        nightStart = DayTimes().night
        enter = 1800
        leave = 1800
        invalid = false
    }
    val now = rememberRuleTime(mapOf(pkg to rule))
    val others = remember(catalog.links,pkg,names) {
        catalog.links.keys.filter { it != pkg }.sortedBy { names[it] ?: it }
    }
    val global = s(R.string.rule_global)
    @Composable fun choice(label: Int, options: List<Int>, ordinal: Int?, pick: (Int?) -> Unit) {
        Pick(label,listOf(global)+options.map { s(it) },(ordinal ?: -1)+1) {
            pick((it-1).takeIf { n -> n >= 0 })
        }
    }
    @Composable fun transition(label: Int, duration: Int?, update: (Int?) -> Unit) {
        val entering = label == R.string.rule_enter
        Toggle(label,duration != null) { enabled ->
            if (duration != null) {
                if (entering) enter=duration else leave=duration
            }
            update(if (!enabled) null else if (entering) enter else leave)
        }
        Reveal(duration != null) {
            val current = duration ?: 1800
            val options = listOf(1000,1800,2500,3500,5000,8000,current).distinct().sorted()
            Pick(R.string.rule_duration,options.map { s(R.string.ms,it) },options.indexOf(current)) {
                update(options[it])
            }
        }
    }
    @Composable fun editColors(label: Int, variant: Variant) {
        TextButton({ edit(variant) },Modifier.fillMaxWidth()) { Text(s(label)) }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical=10.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Section(R.string.rule_timing)
        Panel {
            val delays = listOfNotNull(100,250,500,750,1000,1500,rule.delayMs).distinct().sorted()
            Pick(R.string.delay_label,listOf(global)+delays.map { s(R.string.ms,it) },
                rule.delayMs?.let { delays.indexOf(it)+1 } ?: 0) {
                change(rule.copy(delayMs=delays.getOrNull(it-1)))
            }
            transition(R.string.rule_enter,rule.enterMs) { change(rule.copy(enterMs=it)) }
            transition(R.string.rule_leave,rule.leaveMs) { change(rule.copy(leaveMs=it)) }
            choice(R.string.exit,listOf(R.string.previous,R.string.standard,R.string.neutral),rule.exit?.ordinal) {
                change(rule.copy(exit=it?.let { i -> Exit.entries[i] }))
            }
            choice(R.string.lock,listOf(R.string.keep,R.string.restore,R.string.neutral),rule.lock?.ordinal) {
                change(rule.copy(lock=it?.let { i -> Lock.entries[i] }))
            }
        }
        Section(R.string.rule_period)
        Panel {
            Toggle(R.string.rule_daynight,rule.times != null) {
                invalid=false
                rule.times?.let { times ->
                    dayStart=times.day
                    nightStart=times.night
                }
                change(rule.copy(times=if (it) DayTimes(dayStart,nightStart) else null))
            }
            Reveal(rule.times != null) {
                val times = rule.times ?: DayTimes()
                Row(Modifier.fillMaxWidth().padding(horizontal=10.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    listOf(true,false).forEach { morning ->
                        FilledTonalButton({ day=morning },Modifier.weight(1f),contentPadding=PaddingValues(8.dp)) {
                            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                                Text(s(if (morning) R.string.rule_day_start else R.string.rule_night_start),style=detailStyle)
                                Text(format(if (morning) times.day else times.night),style=MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }
                if (invalid) Text(s(R.string.rule_times_same),Modifier.padding(12.dp),color=cs.error)
                editColors(R.string.rule_days_edit,Variant.DAY)
            }
            Toggle(R.string.rule_rotation,rule.rotate) { change(rule.copy(rotate=it)) }
            Reveal(rule.rotate) { editColors(R.string.rule_angle_edit,Variant.LANDSCAPE) }
        }
        if (!rule.empty && rule.enabled) Panel {
            if (rule.pauseUntil > now) {
                ListItem(content={ Text(s(R.string.rule_until,time.format(java.util.Date(rule.pauseUntil)))) },
                    trailingContent={ TextButton({ change(rule.copy(pauseUntil=0)) }) { Text(s(R.string.rule_resume)) } },
                    colors=ListItemDefaults.colors(containerColor=androidx.compose.ui.graphics.Color.Transparent))
            } else {
                val intervals = listOf(15,30,60,120)
                Pick(R.string.rule_pause,listOf(s(R.string.rule_turned_off))+
                    intervals.map { s(R.string.rule_minutes,it) },0) {
                    if (it > 0) change(rule.copy(pauseUntil=System.currentTimeMillis()+intervals[it-1]*60_000L))
                }
            }
        }
        if (others.isNotEmpty()) FilledTonalButton({ copy=true },Modifier.fillMaxWidth().heightIn(min=48.dp)) {
            Glyph(R.drawable.ic_copy,modifier=Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(s(R.string.rule_copy))
        }
        OutlinedButton({ resetDraftMemory(); change(Link()) },Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("resetRule"),
            enabled=!rule.empty) { Text(s(R.string.rule_reset)) }
    }
    day?.let { morning ->
        val times = rule.times ?: DayTimes()
        ScheduleTimeDialog(if (morning) times.day else times.night,{ day=null }) {
            invalid = it == if (morning) times.night else times.day
            if (!invalid) change(rule.copy(times=if (morning) times.copy(day=it) else times.copy(night=it)))
            day=null
        }
    }
    if (copy) SpectraDialog({copy=false},title={ Text(s(R.string.rule_copy)) },icon=R.drawable.ic_copy,
        text={
            LazyColumn(Modifier.heightIn(max=360.dp)) {
                items(others,key={it}) { source ->
                    val original = catalog.links.getValue(source)
                    ListItem(content={ Text(names[source] ?: source) },
                        supportingContent=if (names.containsKey(source)) ({ Text(source,style=detailStyle) }) else null,
                        leadingContent=catalog.find(original.profile)?.let { p -> { ProfileMark(p) } },
                        colors=ListItemDefaults.colors(containerColor=androidx.compose.ui.graphics.Color.Transparent),
                        modifier=Modifier.clickable {
                            resetDraftMemory()
                            change(original.copy(enabled=rule.enabled,pauseUntil=rule.pauseUntil))
                            copy=false
                        })
                }
            }
        },confirmButton={ TextButton({copy=false}) { Text(s(R.string.cancel)) } })
}
