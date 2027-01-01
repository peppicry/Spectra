package app.spectra.lab

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import app.spectra.R
import app.spectra.ui.*

@Composable internal fun HueEditor(grade: Grade, change: (Grade) -> Unit) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    val names = listOf(R.string.red,R.string.hsl_orange,R.string.hsl_yellow,R.string.green,
        R.string.hsl_cyan,R.string.blue,R.string.hsl_purple,R.string.hsl_pink)
    val hue = grade.bands[index]
    val pulse=feedback()
    fun update(next: HueEdit) = change(grade.copy(bands=grade.bands.toMutableList().apply { set(index,next) }))
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(s(R.string.mix_hsl),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
        TextButton({ update(HueEdit()) },enabled=hue!=HueEdit()) { Text(s(R.string.restore)) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = when {
            maxWidth >= 384.dp -> 8
            maxWidth >= 192.dp -> 4
            else -> 2
        }
        FlowRow(Modifier.fillMaxWidth().selectableGroup(), maxItemsInEachRow = columns,
            horizontalArrangement = Arrangement.SpaceEvenly) {
            centers.forEachIndexed { at, angle ->
                val fill=Color.hsl(angle.toFloat(),.93f,.56f)
                val label=s(names[at])
                Box(Modifier.weight(1f).height(48.dp).clip(CircleShape).selectable(at==index,role=Role.RadioButton){ pulse(); index=at }
                    .semantics { contentDescription=label },contentAlignment=Alignment.Center) {
                    val size = if (at == index) 40.dp else 32.dp
                    Box(Modifier.widthIn(max = 90.dp).fillMaxWidth(.83f).height(size).background(fill,CircleShape),
                        contentAlignment=Alignment.Center) {
                        if(at==index) Glyph(R.drawable.ic_check,tint=if(fill.luminance()>.18f) Color.Black else Color.White)
                        else if(grade.bands[at]!=HueEdit()) Box(Modifier.size(8.dp).background(Color.Black,CircleShape).border(1.dp,Color.White,CircleShape))
                    }
                }
            }
        }
    }
    Text(s(names[index]), style=MaterialTheme.typography.titleSmall, color=cs.primary)
    key(index) {
        fun angle(delta: Int) = (centers[index] + delta + 360) % 360f
        val h = angle(hue.shift)
        val sat = .5f + hue.saturation / 200f
        val light = .5f + hue.light / 200f
        val hues = remember(index) {
            Brush.horizontalGradient((-180..180 step 15).map { Color.hsl(angle(it), .9f, .52f) })
        }
        val colors = remember(h, light) {
            Brush.horizontalGradient(listOf(Color.hsl(h,0f,light), Color.hsl(h,1f,light)))
        }
        val lights = remember(h, sat) {
            Brush.horizontalGradient(listOf(Color.Black,Color.hsl(h,sat,.5f),Color.White))
        }
        ColorAxis(R.string.color_hue, Scale.ROTATE, (hue.shift + 180)/360f, hues,
            Color.hsl(h,.9f,.52f)) { update(hue.copy(shift=(it*360).roundToInt()-180)) }
        ColorAxis(R.string.saturation, Scale.ADJUST, sat, colors,
            Color.hsl(h,sat,light)) { update(hue.copy(saturation=(it*200).roundToInt()-100)) }
        ColorAxis(R.string.hsl_light, Scale.ADJUST, light, lights,
            Color.hsl(h,sat,light)) { update(hue.copy(light=(it*200).roundToInt()-100)) }
    }
}
