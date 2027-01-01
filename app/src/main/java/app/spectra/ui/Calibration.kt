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
import androidx.compose.ui.geometry.*
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.clip
import app.spectra.lab.Adjustment as GuideSlider

private val steps=listOf(R.string.black_point,R.string.white_point,R.string.color_temp,R.string.contrast)
private val hints=listOf(R.string.guide_black,R.string.guide_white,R.string.guide_temp,R.string.guide_contrast)

@Composable internal fun CalibrationSheet(model:MainModel, close:()->Unit, review:(LabSettings)->Unit) {
    val display by model.display.collectAsStateWithLifecycle()
    val base=remember { display.colors.tuning }
    var step by rememberSaveable { mutableIntStateOf(0) }
    var edits by rememberSaveable { mutableStateOf(base.edits) }
    var contrast by rememberSaveable { mutableIntStateOf(base.levels[0]) }
    val draft=base.withContrast(contrast).copy(edits=edits)
    val canTest=display.connection.usable && display.colors.matrix && display.colors.readable(draft) &&
        display.trialSeconds==0 && !display.applying && display.colors.tuning==base
    val enabled=step<3 || canTest
    val scope=rememberCoroutineScope()
    StudioSheet(Tool.GUIDE,close,footer={
        FooterActions(if(step==0) R.string.cancel else R.string.back_step,
            if(step<3) R.string.next_step else R.string.review_colors,
            {if(step==0) close() else step--},{if(step<3) step++ else review(draft.lab())},primaryEnabled=enabled)
    }) {
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            repeat(4) { i -> Box(Modifier.weight(1f).height(5.dp)
                .background(if(i<=step) cs.primary else cs.surfaceContainerHighest,CircleShape)) }
        }
        Text(s(hints[step]),style=MaterialTheme.typography.bodyMedium)
        key(step) {
            TestChart(step,draft)
            when(step) {
                0 -> GuideSlider(steps[0],edits.black,Scale.ADJUST) {edits=edits.copy(black=it)}
                1 -> GuideSlider(steps[1],edits.white,Scale.ADJUST) {edits=edits.copy(white=it)}
                2 -> {
                    GuideSlider(steps[2],edits.warmth,Scale.ADJUST) {edits=edits.copy(warmth=it)}
                    GuideSlider(R.string.color_tint,edits.tint,Scale.ADJUST) {edits=edits.copy(tint=it)}
                }
                else -> GuideSlider(steps[3],contrast,Scale.FACTOR) {contrast=it}
            }
        }
        Text(s(when {
            !display.colors.matrix -> R.string.access_local
            !display.colors.readable(draft) -> R.string.unsafe_tuning
            display.colors.tuning!=base -> R.string.external
            else -> R.string.guide_note
        }),style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
        if(step==3) OutlinedButton({
            val saved=draft.lab()
            scope.launch { model.app.repo.preferences { p -> p.copy(lab=saved.copy(image=p.lab.image,transition=p.lab.transition)) }; close() }
        },Modifier.fillMaxWidth()) { Text(s(R.string.save_to_lab)) }
    }
}

@Composable private fun TestChart(step:Int,tuning:Tuning) {
    val matrix=remember(tuning){tuning.affine(1f)}
    Canvas(Modifier.fillMaxWidth().height(192.dp).clip(RoundedCornerShape(22.dp))) {
        fun swatch(r:Float,g:Float,b:Float): Color {
            fun out(i:Int)=(matrix[i]*r+matrix[i+1]*g+matrix[i+2]*b+matrix[i+3]).coerceIn(0f,1f)
            return Color(out(0),out(4),out(8))
        }
        val count=if(step<2) 9 else 13
        val w=size.width/count
        for(i in 0 until count){
            val v=when(step){
                0 -> i*i/255f
                1 -> 1f-(count-i-1)*(count-i-1)/255f
                else -> i.toFloat()/(count-1)
            }
            val base=when(step){0->0f;1->1f;else -> .5f}
            val band=if(step<2) 0.72f else if(step==2) .5f else .38f
            drawRect(swatch(base,base,base),Offset(i*w,0f),Size(w+1,size.height))
            drawRect(swatch(v,v,v),Offset(i*w,if(step<2) size.height*.14f else 0f),Size(w+1,size.height*band))
            if(step==3) for(row in 0..2) drawRect(
                swatch(if(row==0) v else 0f,if(row==1) v else 0f,if(row==2) v else 0f),
                Offset(w*i,size.height*(band+row*(1-band)/3)),Size(w+1,size.height*(1-band)/3+1))
        }
    }
}
