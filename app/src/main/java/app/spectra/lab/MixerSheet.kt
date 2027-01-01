@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.lab

import app.spectra.ui.*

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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import kotlinx.coroutines.*

@Composable internal fun MixerSheet(model: MainModel, close: () -> Unit) {
    val context=LocalContext.current
    val current by model.display.collectAsStateWithLifecycle()
    var image by rememberSaveable { mutableIntStateOf(0) }
    var uri by rememberSaveable { mutableStateOf<android.net.Uri?>(null) }
    var data by rememberSaveable { mutableStateOf(model.data.value.prefs.mixer) }
    val grade=remember(data) { Grade(bands=data.chunked(3).map { HueEdit(it[0],it[1],it[2]) }) }
    var fraction by rememberSaveable { mutableFloatStateOf(.45f) }
    var sample by remember { mutableStateOf<Sample?>(null) }
    var error by remember { mutableStateOf(false) }
    val picker=rememberLauncherForActivityResult(PickVisualMedia()) { if(it!=null) uri=it }
    LaunchedEffect(uri,image) {
        sample=null
        try { sample=withContext(Dispatchers.IO) { loadSample(context,image,uri) } }
        catch(e:CancellationException){ throw e }
        catch(_:Exception){error=true;uri=null}
    }
    val base=Reference(100,Tuning())
    val a=proof(sample,base,Grade(),false)
    val b=proof(sample,base,grade,false)
    val photo: @Composable (Modifier)->Unit = { mod ->
        PhotoSplit(a,b,fraction,{fraction=it},s(R.string.preset0),"HSL",{fraction=1f},{fraction=0f},
            current.identified,uri!=null,mod,menus=false)
    }
    SpectraSheet(Facet.LAB,close,fullSheetState()) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
            val pin=maxHeight>=560.dp && LocalDensity.current.fontScale<1.6f
            val mod=Modifier.fillMaxWidth().height((maxHeight*.30f).coerceIn(145.dp,260.dp))
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(pin) photo(mod)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    if(!pin) photo(mod)
                    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
                        itemVerticalAlignment=Alignment.CenterVertically) {
                        TextButton({error=false;uri=null;image=(image+1)%pictures.size}) {
                            Glyph(R.drawable.ic_photo_library)
                            Spacer(Modifier.width(6.dp))
                            Text(s(names[image]))
                        }
                        FilledTonalButton({error=false;picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))}) {
                            Text(s(R.string.open_photo))
                        }
                    }
                    if(error) Text(s(R.string.compare_photo_error),color=cs.error)
                    Text(s(R.string.mixer_note),style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
                    HueEditor(grade) { next -> data=next.bands.flatMap { listOf(it.shift,it.saturation,it.light) } }
                    TextButton({data=List(24){0}},Modifier.fillMaxWidth(),enabled=!grade.clear) { Text(s(R.string.reset_section)) }
                }
                FooterActions(R.string.cancel,R.string.save,close,{
                    val bands=data
                    model.save { it.copy(mixer=bands) }
                    close()
                })
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}
