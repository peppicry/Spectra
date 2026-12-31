package app.spectra.ui

import android.content.*
import android.hardware.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.spectra.MainModel
import app.spectra.R
import app.spectra.data.*
import app.spectra.domain.*
import java.io.File
import kotlinx.coroutines.*
import kotlin.math.roundToInt

@Composable
internal fun rememberProfileImport(model: MainModel, sharing: Profile?, dismiss: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var incoming by rememberSaveable { mutableStateOf<String?>(null) }
    var outgoing by rememberSaveable { mutableStateOf<String?>(null) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                incoming = withContext(Dispatchers.IO) {
                    val raw = context.contentResolver.document(uri,16_384).decodeToString(throwOnInvalidSequence=true)
                    Json.single(raw)
                    raw
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { model.notices.tryEmit(R.string.profile_bad) }
        }
    }
    incoming?.let { raw ->
        val p = remember(raw) { Json.single(raw) }
        val name = s(R.string.copy_name,p.name.take(48)).take(60)
        Confirm(name,s(R.string.saturation)+"  "+factor(p.value)+
            if (p.tuning != null) "\n"+s(R.string.review_tuning) else "",R.string.profile_import,{ incoming=null }) {
            model.app.launchIO {
                model.app.repo.catalog { c ->
                    require(c.profiles.size < app.spectra.data.Json.MAX_PROFILES)
                    c.copy(profiles=c.profiles+p.copy(name=name))
                }
                model.notices.tryEmit(R.string.profile_added)
            }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val raw = outgoing
        outgoing = null
        if (uri != null && raw != null) model.app.launchIO {
            require(uri.scheme == "content")
            requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { it.write(raw) }
            model.notices.tryEmit(R.string.ok)
        }
    }
    if (sharing != null) {
        val title = sharing.title()
        val raw = Json.share(sharing,title)
        SpectraDialog(facet=Facet.DATA,icon=R.drawable.ic_file_upload,
        onDismissRequest=dismiss,title={ Text(s(R.string.profile_share)) },
            text={ Text(title+" · "+factor(sharing.value)+"\n\n"+s(R.string.profile_private)) },
            confirmButton={
                Button({
                    dismiss()
                    scope.launch {
                        try {
                            val uri = withContext(Dispatchers.IO) {
                                val dir = File(context.cacheDir,"shared").apply { mkdirs() }
                                dir.listFiles()?.filter { it.lastModified() < System.currentTimeMillis()-86_400_000 }
                                    ?.forEach { it.delete() }
                                val file = File.createTempFile("Spectra-", ".json",dir)
                                file.writeText(raw)
                                FileProvider.getUriForFile(context,context.packageName+".profiles",file)
                            }
                            val send = Intent(Intent.ACTION_SEND).setType("application/json")
                                .putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            send.clipData = ClipData.newUri(context.contentResolver,title,uri)
                            context.startActivity(Intent.createChooser(send,title))
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { model.notices.tryEmit(R.string.error_data) }
                    }
                }) { Text(s(R.string.profile_send)) }
            },dismissButton={ TextButton({
                outgoing=raw
                dismiss()
                save.launch("Spectra-profile.json")
            }) { Text(s(R.string.profile_file)) } })
    }
    return { open.launch(arrayOf("application/json","text/plain","application/octet-stream")) }
}

@Composable
internal fun AmbientSuggestion(profiles: List<Profile>,close: () -> Unit,compare: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var lux by remember { mutableStateOf<Float?>(null) }
    var complete by remember { mutableStateOf(false) }
    LifecycleResumeEffect(context) {
        val manager = context.getSystemService(SensorManager::class.java)
        val light = manager.getDefaultSensor(Sensor.TYPE_LIGHT)
        val samples = mutableListOf<Float>()
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?,accuracy: Int) = Unit
            override fun onSensorChanged(event: SensorEvent) {
                val n = event.values.firstOrNull() ?: return
                if (n.isFinite() && n >= 0f && samples.size < 128) samples += n
            }
        }
        val job = scope.launch {
            if (complete) return@launch
            try {
                if (light != null && manager.registerListener(listener,light,SensorManager.SENSOR_DELAY_NORMAL)) {
                    delay(3000)
                    lux = samples.sorted().getOrNull(samples.size/2)
                }
                complete = true
            } finally { manager.unregisterListener(listener) }
        }
        onPauseOrDispose { job.cancel(); manager.unregisterListener(listener) }
    }
    val result = lux?.let { suggestProfile(it,profiles) }
    SpectraDialog(facet=Facet.UPDATES,icon=R.drawable.ic_visibility,
        onDismissRequest=close,title={ Text(s(R.string.ambient_title)) },text={
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if (!complete) {
                LoadingBar()
                Text(s(R.string.ambient_busy))
            } else if (result != null) {
                Text(lux!!.roundToInt().toString()+" lx",style=MaterialTheme.typography.headlineMedium,color=cs.primary)
                Text(result.title()+" · "+s(R.string.saturation)+" "+factor(result.value))
            } else Text(s(R.string.ambient_error))
        }
    },confirmButton={ if (result != null) Button({ compare(result.id) }) { Text(s(R.string.ambient_choose)) } },
        dismissButton={ TextButton(close) { Text(s(R.string.ambient_ignore)) } })
}
