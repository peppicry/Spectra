@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import app.spectra.MainModel
import app.spectra.R
import app.spectra.data.Records

@Composable
internal fun ScheduleSheet(model: MainModel, records: Records, close: () -> Unit) {
    val context = LocalContext.current
    val styled = expressive
    val pool = records.catalog.profiles
    var selection by rememberSaveable { mutableStateOf<String?>(null) }
    val index = pool.indexOfFirst { it.id == selection }.coerceAtLeast(0)
    var minute by rememberSaveable { mutableIntStateOf(8*60) }
    var editingTime by rememberSaveable { mutableStateOf(false) }
    val taken = records.schedule.any { it.minute == minute }
    fun time(value: Int) = android.text.format.DateFormat.getTimeFormat(context).format(
        java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY,value/60)
            set(java.util.Calendar.MINUTE,value%60)
        }.time)
    SpectraSheet(Facet.AUTOMATION, onDismissRequest=close,sheetState=fullSheetState()) {
        Column(Modifier.fillMaxWidth().padding(horizontal=18.dp)) {
            if (editingTime) ScheduleTimeDialog(minute,{ editingTime=false }) {
                minute=it
                editingTime=false
            }
            SheetTitle(R.string.schedule_title,R.drawable.ic_clock,Facet.AUTOMATION)
            Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()).padding(vertical=12.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text(s(R.string.schedule_help),color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
                if (records.schedule.isNotEmpty()) Panel {
                    records.schedule.forEach { slot ->
                        val profile = records.catalog.find(slot.profile) ?: return@forEach
                        Row(Modifier.fillMaxWidth().padding(start=16.dp,end=4.dp).heightIn(min=56.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            Text(time(slot.minute),style=MaterialTheme.typography.titleMedium)
                            if (expressive) ProfileMark(profile)
                            else Glyph(profile.symbol.icon,tint=legible(rgb(profile.color),cs.surfaceContainer,3f))
                            Text(profile.title(),Modifier.weight(1f))
                            Action(R.drawable.ic_remove,R.string.time_remove) {
                                model.app.launchIO { model.app.repo.schedule(slot.minute,null) }
                            }
                        }
                    }
                }
                if (pool.isNotEmpty()) {
                    Panel {
                        Pick(R.string.time_profile,pool.map { it.title() },index,mark={ ProfileMark(pool[it]) }) { selection=pool[it].id }
                        Row(Modifier.padding(horizontal=16.dp,vertical=8.dp).fillMaxWidth(),
                            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            OutlinedButton({
                                if (styled) editingTime=true
                                else android.app.TimePickerDialog(context,{ _,h,m -> minute=h*60+m },minute/60,
                                    minute%60,android.text.format.DateFormat.is24HourFormat(context)).show()
                            },Modifier.weight(1f).testTag("scheduleTime")) { Text(time(minute)) }
                            FilledTonalButton({
                                val id=pool[index].id
                                val start=minute
                                model.app.launchIO { model.app.repo.schedule(start,id) }
                            },Modifier.weight(1.5f),enabled=!taken) { Text(s(R.string.add_time)) }
                        }
                    }
                    if (taken) Text(s(R.string.time_conflict),style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
                    if (pool[index].tuning != null) Text(s(R.string.review_tuning),style=MaterialTheme.typography.bodySmall)
                } else Text(s(R.string.empty_profiles))
            }
            Button(close,Modifier.fillMaxWidth().padding(bottom=12.dp).heightIn(min=48.dp)) { Text(s(R.string.close)) }
        }
    }
}

@Composable
internal fun ScheduleTimeDialog(minute: Int, close: () -> Unit, save: (Int) -> Unit) {
    val clock = rememberTimePickerState(minute/60,minute%60,
        android.text.format.DateFormat.is24HourFormat(LocalContext.current))
    val height = LocalWindowInfo.current.containerSize.height / LocalDensity.current.density
    var useInput by rememberSaveable { mutableStateOf(height < 550f) }
    val mode = if (useInput) TimePickerDisplayMode.Input else TimePickerDisplayMode.Picker
    TimePickerDialog(onDismissRequest=close,
        title={ TimePickerDialogDefaults.Title(mode) },
        containerColor=lerp(cs.surfaceContainerHigh,tones(Facet.AUTOMATION).surface,.28f),
        modeToggleButton={
            TimePickerDialogDefaults.DisplayModeToggle({ useInput=!useInput },mode)
        },
        confirmButton={ Button({ save(clock.hour*60+clock.minute) }) { Text(s(R.string.ok)) } },
        dismissButton={ TextButton(close) { Text(s(R.string.cancel)) } }) {
        if (useInput) TimeInput(clock) else TimePicker(clock)
    }
}
