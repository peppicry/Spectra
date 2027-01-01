package app.spectra.lab

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.spectra.R
import app.spectra.data.document
import app.spectra.domain.Tuning
import app.spectra.ui.*
import kotlinx.coroutines.*
import kotlin.math.roundToInt

internal data class LoadedCube(val data: Cube,val matrix: Tuning?)

@Composable
internal fun GradeControls(grade: Grade, loaded: LoadedCube?, change: (Grade) -> Unit,
                           load: (LoadedCube?) -> Unit, convert: (Tuning) -> Unit) {
    val context = LocalContext.current
    var error by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            loading=true
            error=false
            try {
                load(withContext(Dispatchers.IO) {
                    val bytes = context.contentResolver.document(uri,12*1024*1024)
                    val cube = Cube.read(bytes.inputStream().reader())
                    LoadedCube(cube,cube.equivalent())
                })
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error=true }
            finally { loading=false }
        }
    }
    Text(s(R.string.compare_advanced_note),style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
    HueEditor(grade,change)
    val color = cs.primary
    val grid = cs.outlineVariant
    Canvas(Modifier.fillMaxWidth().padding(vertical=12.dp).height(90.dp)) {
        for (i in 0..4) {
            val x=size.width*i/4f
            val y=size.height*i/4f
            drawLine(grid,Offset(x,0f),Offset(x,size.height))
            drawLine(grid,Offset(0f,y),Offset(size.width,y))
        }
        drawLine(grid,Offset(0f,size.height),Offset(size.width,0f),1.dp.toPx())
        val path = Path()
        path.moveTo(0f,size.height)
        for (i in 1..128) path.lineTo(size.width*i/128f,size.height*(1-grade.response(i/128f)))
        drawPath(path,color,style=Stroke(2.dp.toPx()))
        for (i in 1..3) drawCircle(color,4.dp.toPx(),Offset(size.width*i/4f,size.height*(1-grade.response(i/4f))))
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(s(R.string.compare_gamma),Modifier.weight(1f))
        Text(factor(grade.gamma),color=cs.primary,style=MaterialTheme.typography.labelLarge)
    }
    Slider(controlledSlider((grade.gamma-50).toFloat(),150f),{
        change(grade.copy(gamma=it.roundToInt()+50))
    },Modifier.fillMaxWidth())
    Adjustment(R.string.compare_vibrance,grade.vibrance,Scale.ADJUST) { change(grade.copy(vibrance=it)) }
    Adjustment(R.string.compare_dark,grade.low,Scale.ADJUST) { change(grade.copy(low=it)) }
    Adjustment(R.string.compare_mid,grade.middle,Scale.ADJUST) { change(grade.copy(middle=it)) }
    Adjustment(R.string.compare_light,grade.high,Scale.ADJUST) { change(grade.copy(high=it)) }
    FilledTonalButton({ open.launch(arrayOf("*/*")) },Modifier.fillMaxWidth(),enabled=!loading) {
        Glyph(R.drawable.ic_file_upload)
        Spacer(Modifier.width(6.dp))
        Text(s(R.string.cube_open))
    }
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (error) Text(s(R.string.cube_error),style=MaterialTheme.typography.bodySmall,color=cs.error)
    if (loaded != null) {
        val matrix = loaded.matrix
        Text(loaded.data.size.toString()+"³ · "+s(if (matrix==null) R.string.cube_local else R.string.cube_exact),
            style=MaterialTheme.typography.bodySmall)
        if (matrix != null && grade.bands == plainBands) Button({ convert(matrix) },Modifier.fillMaxWidth()) { Text(s(R.string.cube_convert)) }
        TextButton({ load(null) },Modifier.fillMaxWidth()) { Text(s(R.string.cube_remove)) }
    }
    TextButton({ load(null); change(Grade()); error=false },Modifier.fillMaxWidth(),enabled=!grade.clear || error) {
        Text(s(R.string.reset_section))
    }
}
