package app.spectra.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import app.spectra.R
import app.spectra.domain.previewFactor
import kotlinx.coroutines.*

private val names = listOf(R.string.landscape, R.string.nature, R.string.portrait, R.string.city,
    R.string.night, R.string.spectrum, R.string.grayscale)
private val pictures = listOf(R.drawable.photo_landscape, R.drawable.photo_nature, R.drawable.photo_portrait,
    R.drawable.photo_city, R.drawable.photo_night)

@Composable
fun Preview(selected: Int, global: Int?, modifier: Modifier = Modifier,
            extra: ColorMatrix? = null, compact: Boolean = false) {
    var image by rememberSaveable { mutableIntStateOf(0) }
    var pressed by remember { mutableStateOf(false) }
    var compare by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val before = pressed || compare
    val hint = s(R.string.hold)
    val title = s(names[image])
    val status = s(if (before) R.string.before else R.string.after)
    val filter = remember(selected, global, before, extra) {
        val matrix = ColorMatrix().apply { setToSaturation(previewFactor(selected, global, before)) }
        if (!before && extra != null) matrix *= extra
        ColorFilter.colorMatrix(matrix)
    }
    val resources = LocalResources.current
    Box(modifier.fillMaxWidth().aspectRatio(if (compact) 2.45f else 1.82f)
        .clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainer)) {
        Crossfade(image, animationSpec = tween(if (LocalOptions.current.motion) 200 else 0),
            label = "photo", modifier = Modifier.matchParentSize().semantics {
                contentDescription = title
                stateDescription = status
                onClick(hint) { compare = !compare; true }
            }.pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressed = true
                    try { tryAwaitRelease() } finally { pressed = false }
                })
            }) { index ->
            if (index in pictures.indices) {
                val bitmap by produceState<ImageBitmap?>(null, index) {
                    value = withContext(Dispatchers.IO) {
                        BitmapFactory.decodeResource(resources, pictures[index]).asImageBitmap()
                    }
                }
                bitmap?.let {
                    Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = filter)
                } ?: Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                Canvas(Modifier.fillMaxSize().graphicsLayer { colorFilter = filter }) {
                    val cols = if (index == 5) 18 else 16
                    val rows = if (index == 5) 5 else 1
                    val w = size.width / cols
                    val h = size.height / rows
                    for (x in 0 until cols) for (y in 0 until rows) {
                        val g = x / (cols - 1f)
                        val color = if (rows == 1) Color(g,g,g)
                            else Color.hsv(360f * x / cols, minOf(1f, (y+1)*.34f), minOf(1f,(5-y)*.34f))
                        drawRect(color, Offset(x*w, y*h), Size(w+1,h+1))
                    }
                }
            }
        }
        val overlay = Color(0xDB0C0D0E)
        Box(Modifier.align(Alignment.BottomStart).padding(8.dp)) {
            Surface(onClick = { menu = true }, color = overlay, contentColor = Color.White, shape = CircleShape) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Glyph(R.drawable.ic_photo_library, modifier = Modifier.size(18.dp))
                    Text(title, Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.labelLarge)
                    Glyph(R.drawable.ic_expand_more, modifier = Modifier.size(16.dp))
                }
            }
            DropdownMenu(menu, { menu = false }) {
                names.forEachIndexed { i, label ->
                    DropdownMenuItem(text = { Text(s(label)) },
                        onClick = { menu = false; image = i; compare = false },
                        trailingIcon = if (i == image) ({ Glyph(R.drawable.ic_check, tint = cs.primary) }) else null)
                }
            }
        }
        if (before) {
            Text(status, Modifier.align(Alignment.TopCenter).padding(10.dp).background(overlay, CircleShape)
                .padding(horizontal = 14.dp, vertical = 6.dp), color = Color.White)
        }
        FilledIconToggleButton(compare, { compare = it },
            Modifier.align(Alignment.BottomEnd).padding(6.dp),
            colors = IconButtonDefaults.filledIconToggleButtonColors(containerColor = overlay, contentColor = Color.White)) {
            Glyph(R.drawable.ic_compare, hint)
        }
    }
}
