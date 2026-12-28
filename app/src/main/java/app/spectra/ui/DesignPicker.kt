package app.spectra.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.spectra.R

@Composable
internal fun DesignPicker(enabled: Boolean, change: (Boolean) -> Unit) {
    val pulse = feedback()
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical=6.dp).selectableGroup()) {
        val stack = maxWidth < 254.dp * LocalDensity.current.fontScale
        FlowRow(Modifier.fillMaxWidth(),maxItemsInEachRow=if (stack) 1 else 2,
            horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            for (style in listOf(false,true)) {
                val checked = enabled == style
                val motion = LocalOptions.current.motion
                val outline by animateColorAsState(if (checked) cs.primary else cs.outlineVariant,
                    if (motion) tween(150) else snap(),label="design selection")
                val shape = RoundedCornerShape(22.dp)
                Column(Modifier.weight(1f).clip(shape).background(cs.surfaceContainer)
                    .border(if (checked) 2.dp else 1.dp,outline,shape)
                    .testTag(if (style) "expressiveStyle" else "classicStyle")
                    .selectable(checked,role=Role.RadioButton) { if (!checked) { pulse(); change(style) } }
                    .padding(9.dp)) {
                    Miniature(style,if (stack) 68 else 90)
                    Row(Modifier.fillMaxWidth().heightIn(min=36.dp).padding(horizontal=5.dp,vertical=4.dp),
                        horizontalArrangement=Arrangement.spacedBy(7.dp),verticalAlignment=Alignment.CenterVertically) {
                        RadioButton(checked,null)
                        Text(s(if (style) R.string.style_expressive else R.string.style_classic),
                            style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

// Paint the same settings hierarchy at thumbnail size, without live controls or
// screen content. Keep one accessible selection node per style.
@Composable
private fun Miniature(modern: Boolean, height: Int) {
    val c = cs
    val left = tones(Facet.GENERAL)
    val right = tones(Facet.LAB)
    Canvas(Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(14.dp)).background(c.background)) {
        val w = size.width
        val h = size.height
        fun bar(x: Float,y: Float,width: Float,ht: Float,color: Color,round: Float=.055f) {
            drawRoundRect(color,Offset(x*w,y*h),Size(width*w,ht*h),CornerRadius(minOf(round,ht/2)*h))
        }
        fun dot(x: Float,y: Float,color: Color,r: Float=.035f) = drawCircle(color,r*h,Offset(w*x,h*y))
        bar(.07f,.085f,.35f,.06f,c.onBackground)
        if (modern) {
            bar(.065f,.21f,.42f,.19f,c.primary,.11f)
            bar(.51f,.21f,.42f,.19f,c.surfaceContainerHighest)
            dot(.14f,.305f,c.onPrimary)
            dot(.585f,.305f,c.onSurface)
            bar(.065f,.445f,.42f,.25f,left.surface,.09f)
            bar(.51f,.445f,.42f,.25f,right.surface,.09f)
            dot(.15f,.56f,left.accent,.052f)
            dot(.595f,.56f,right.accent,.052f)
            bar(.15f,.755f,.7f,.19f,c.surfaceContainerHighest,.1f)
            bar(.182f,.785f,.21f,.13f,c.primary,.09f)
            for (i in 0..2) dot(.485f+.135f*i,.85f,c.onSurfaceVariant)
        } else {
            repeat(3) { i ->
                val y = .2f+i*.197f
                bar(.065f,y,.87f,.167f,c.surfaceContainerHigh)
                dot(.145f,y+.083f,c.onSurfaceVariant)
                bar(.217f,y+.065f,if(i==1) .38f else .51f,.038f,c.onSurfaceVariant)
            }
            bar(0f,.815f,1f,.185f,c.surfaceContainerHigh,0f)
            bar(.08f,.853f,.18f,.104f,c.primary,.055f)
            for (i in 0..2) dot(.39f+.22f*i,.905f,c.onSurfaceVariant)
        }
    }
}
