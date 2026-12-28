@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package app.spectra.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset

@Composable
internal fun FloatingNavigation(current: Page, navigate: (Page) -> Unit) {
    val labels = Page.entries.map { s(it.label) }
    val density = LocalDensity.current
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val longest = remember(labels,style,density,measurer) {
        with(density) { labels.maxOf { measurer.measure(it,style,softWrap=false).size.width }.toDp() }
    }
    val motion = LocalOptions.current.motion
    val scheme = MaterialTheme.motionScheme
    val spatial = if (motion) scheme.fastSpatialSpec<Float>() else snap()
    val effects = if (motion) scheme.fastEffectsSpec<androidx.compose.ui.graphics.Color>() else snap()
    // Scaffold measures this entire area (including system bars) for lists and snackbars.
    Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(
        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
        .padding(horizontal=14.dp,vertical=10.dp),contentAlignment=Alignment.Center) {
        BoxWithConstraints(Modifier.widthIn(max=428.dp).fillMaxWidth().testTag("floatingNavigation")
            .clip(RoundedCornerShape(34.dp)).background(cs.surfaceContainerHigh).padding(6.dp)) {
            val count = Page.entries.size
            val small = maxWidth < 48.dp * count + longest + 12.dp
            val extra = if (small) 0.dp else longest + 12.dp
            val cell = (maxWidth - extra) / count
            val track = updateTransition(current,label="destination")
            val index by track.animateFloat({ spatial },label="marker") { it.ordinal.toFloat() }
            Box(Modifier.offset {
                IntOffset((cell * index.coerceIn(0f,(count-1).toFloat())).roundToPx(),0)
            }
                .width(cell + extra).height(50.dp).background(cs.primary,CircleShape))
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().selectableGroup(),verticalAlignment=Alignment.CenterVertically) {
                    Page.entries.forEach { page ->
                        val active = page == current
                        val label = labels[page.ordinal]
                        val amount by track.animateFloat({ spatial },label="width") { if (it==page) 1f else 0f }
                        val tint by animateColorAsState(if (active) cs.onPrimary else cs.onSurfaceVariant,
                            effects,label="tab ink")
                        val scale by animateFloatAsState(if (active) 1.07f else 1f,spatial,label="tab icon")
                        Row(Modifier.weight((cell.value+extra.value*amount).coerceAtLeast(48f))
                            .height(50.dp).clip(CircleShape).testTag("nav_"+page.name)
                            .selectable(active,role=Role.Tab) { if (!active) navigate(page) }
                            .semantics { contentDescription = label },
                            horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
                            Glyph(page.icon,tint=tint,modifier=Modifier.graphicsLayer { scaleX=scale; scaleY=scale })
                            if (!small && amount > .01f) {
                                Box(Modifier.width((longest+7.dp)*amount.coerceIn(0f,1f)).clipToBounds()
                                    .graphicsLayer { alpha=((amount-.45f)/.55f).coerceIn(0f,1f) }) {
                                    Text(label,Modifier.wrapContentWidth(unbounded=true).padding(start=7.dp)
                                        .clearAndSetSemantics {},color=tint,style=style,softWrap=false)
                                }
                            }
                        }
                    }
                }
                if (small) Text(labels[current.ordinal],Modifier.padding(horizontal=12.dp,vertical=4.dp)
                    .clearAndSetSemantics {},textAlign=TextAlign.Center,style=style)
            }
        }
    }
}
