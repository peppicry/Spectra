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
import android.hardware.Sensor
import android.hardware.SensorManager
import android.content.Intent
import androidx.core.net.toUri
import android.provider.Settings
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.semantics.*
import kotlin.math.roundToInt
import kotlinx.coroutines.*

@Composable internal fun LiveSheet(tool:Tool,model:MainModel,records:Records,close:()->Unit) {
    val context=LocalContext.current
    var granted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    LifecycleResumeEffect(Unit) {
        granted=Settings.canDrawOverlays(context)
        onPauseOrDispose {}
    }
    val live by LiveService.state.collectAsStateWithLifecycle()
    val display by model.display.collectAsStateWithLifecycle()
    val online=display.connection.usable && !display.connection.local
    val light=tool==Tool.LIGHT
    val active=if(light) live.light else live.panel
    val sensor=remember { context.getSystemService(SensorManager::class.java).getDefaultSensor(Sensor.TYPE_LIGHT)!=null }
    var plan by remember { mutableStateOf(records.prefs.light) }
    val modes=records.catalog.profiles
    var error by remember { mutableIntStateOf(0) }
    val valid=plan.profiles.filterNotNull().any { id -> modes.any {it.id==id} }
    // A user must be able to clear the final binding even with no display access or sensor.
    val saveOnly = light && !active && plan != records.prefs.light && (!valid || !online || !sensor)
    val ready=if(light) saveOnly || online && valid && sensor else granted
    StudioSheet(tool,close,footer={
        FooterActions(R.string.close,when {
            active -> R.string.stop_live
            saveOnly -> R.string.save
            !light && !granted -> R.string.grant_panel
            else -> R.string.start_live
        },close,{
            if (saveOnly) {
                val selection = plan
                model.save { it.copy(light = selection) }
                close()
            } else if(!light && !granted && !active) {
                val settings=Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,("package:"+context.packageName).toUri())
                if(runCatching {context.startActivity(settings)}.isFailure) error=R.string.overlay_missing
            } else {
                val mode=if(light) LiveService.LIGHT else LiveService.PANEL
                if(light && !active) {
                    val selection=plan
                    model.app.launchIO {
                        model.app.repo.preferences {it.copy(light=selection)}
                        withContext(Dispatchers.Main) { LiveService.set(context,mode,true) }
                    }
                } else LiveService.set(context,mode,!active)
            }
        },primaryEnabled=active || ready || !light && !granted)
    }) {
        Text(s(if(light) R.string.ambient_note else R.string.panel_note),style=MaterialTheme.typography.bodyMedium)
        if(!online) Text(s(R.string.rule_unavailable),color=cs.onSurfaceVariant)
        if(error!=0 || live.problem!=null) Text(s(live.problem ?: error),color=cs.error)
        if(light) {
            if(!sensor) Text(s(R.string.no_light),color=cs.error)
            val labels=listOf(R.string.low_light,R.string.room_light,R.string.bright_light)
            val choices=listOf(s(R.string.none))+modes.map { it.title() }
            if(active) {
                Text(live.lux?.let {"$it lx"} ?: "—",style=MaterialTheme.typography.displaySmall,color=cs.primary)
                live.zone?.let { Text(s(labels[it.ordinal])) }
            }
            LightBand.entries.forEach { band ->
                val i=band.ordinal
                val title=labels[i]
                val index=modes.indexOfFirst {it.id==plan.profiles[i]}+1
                val facet=listOf(Facet.LAB,Facet.AUTOMATION,Facet.ABOUT)[i]
                Surface(color=if(expressive) tones(facet).surface else cs.surfaceContainer,
                    shape=RoundedCornerShape(22.dp)) {
                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
                        if(active) Text(s(title)+" · "+choices[index],Modifier.padding(6.dp))
                        else Pick(title,choices,index){ n -> plan=plan.copy(profiles=plan.profiles.toMutableList().apply {
                            set(i,modes.getOrNull(n-1)?.id)
                        }) }
                        if(i!=1) {
                            val value=if(i==0) plan.low else plan.high
                            Text((if(i==0) "< " else "≥ ")+value+" lx",style=MaterialTheme.typography.labelMedium,
                                modifier=Modifier.padding(horizontal=16.dp))
                            if (!active) {
                                val min = if (i == 0) 5 else 300
                                val max = if (i == 0) 200 else 5000
                                val label = s(title)
                                Slider(controlledSlider((value-min).toFloat(), (max-min).toFloat()), {
                                    val lux = min + it.roundToInt()
                                    plan = if (i == 0) plan.copy(low=lux) else plan.copy(high=lux)
                                }, Modifier.padding(horizontal=10.dp).semantics {
                                    contentDescription = label
                                    stateDescription = "$value lx"
                                })
                            }
                        }
                    }
                }
            }
        }
    }
}
