package app.spectra.lab

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.spectra.R
import app.spectra.data.document
import app.spectra.domain.Reference
import app.spectra.ui.*
import kotlinx.coroutines.*
import kotlin.math.*

internal class Sample(val width: Int, val height: Int, val pixels: IntArray)
internal class Frame(val bitmap: ImageBitmap,val dark: Float,val bright: Float)

internal fun loadSample(context: Context, index: Int, uri: Uri?): Sample {
    val bitmap = if (uri == null) BitmapFactory.decodeResource(context.resources,pictures[index]) else {
        val bytes = context.contentResolver.document(uri,20*1024*1024)
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds=true; inSampleSize=1 }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
        require(opts.outWidth > 0 && opts.outHeight > 0)
        val side = max(opts.outWidth,opts.outHeight)
        require(side <= 65536 && opts.outWidth.toLong()*opts.outHeight <= 256_000_000L)
        while (side/opts.inSampleSize > 1536) opts.inSampleSize *= 2
        opts.inJustDecodeBounds=false
        val src = requireNotNull(BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts))
        val orientation = runCatching { ExifInterface(bytes.inputStream()).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,1) }.getOrDefault(1)
        val transform = Matrix().apply {
            when (orientation) {
                2 -> setScale(-1f,1f)
                3 -> setRotate(180f)
                4 -> setScale(1f,-1f)
                5 -> { setRotate(90f); postScale(-1f,1f) }
                6 -> setRotate(90f)
                7 -> { setRotate(-90f); postScale(-1f,1f) }
                8 -> setRotate(-90f)
            }
        }
        Bitmap.createBitmap(src,0,0,src.width,src.height,transform,true)
    }
    val ratio = min(1f,720f/max(bitmap.width,bitmap.height))
    val w = max(1,(bitmap.width*ratio).roundToInt())
    val h = max(1,(bitmap.height*ratio).roundToInt())
    val pixels = IntArray(w*h)
    Bitmap.createScaledBitmap(bitmap,w,h,true).getPixels(pixels,0,w,0,0,w,h)
    return Sample(w,h,pixels)
}

@Composable
internal fun proof(sample: Sample?, reference: Reference,grade: Grade,mark: Boolean): Frame? {
    var frame by remember(sample) { mutableStateOf<Frame?>(null) }
    LaunchedEffect(sample,reference,grade,mark) {
        if (sample != null) frame = withContext(Dispatchers.Default) {
            val result = renderProof(sample.pixels,sample.width,reference,grade,mark)
            ensureActive()
            Frame(Bitmap.createBitmap(result.pixels,sample.width,sample.height,Bitmap.Config.ARGB_8888)
                .asImageBitmap(),result.dark*100f/result.pixels.size,result.bright*100f/result.pixels.size)
        }
    }
    return frame
}

@Composable
internal fun PhotoSplit(left: Frame?, right: Frame?, fraction: Float, change: (Float) -> Unit,
                        labelA: String,labelB: String,chooseA: () -> Unit,chooseB: () -> Unit,
                        saturation: Int?,fit: Boolean,modifier: Modifier, menus: Boolean = true) {
    val description = s(R.string.compare_divider)
    val color = Color.Black.copy(alpha=.78f)
    val filter = remember(saturation) {
        saturation?.takeIf { it > 0 && it != 100 }?.let {
            ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(100f/it) })
        }
    }
    Box(modifier.clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainerHigh)) {
        if (left != null && right != null) {
            val sizing = if (fit) ContentScale.Fit else ContentScale.Crop
            Image(left.bitmap,null,Modifier.matchParentSize(),contentScale=sizing,colorFilter=filter)
            Image(right.bitmap,null,Modifier.matchParentSize().drawWithContent {
                clipRect(left=size.width*fraction) { this@drawWithContent.drawContent() }
            },contentScale=sizing,colorFilter=filter)
            Canvas(Modifier.matchParentSize().testTag("compareDivider")
                .semantics {
                    contentDescription=description
                    progressBarRangeInfo=ProgressBarRangeInfo(fraction,0f..1f)
                    setProgress { change(it.coerceIn(0f,1f)); true }
                }.pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val w = size.width.coerceAtLeast(1)
                        change((down.position.x/w).coerceIn(0f,1f))
                        down.consume()
                        drag(down.id) { event ->
                            change((event.position.x/w).coerceIn(0f,1f))
                            event.consume()
                        }
                    }
                }) {
                val x = size.width*fraction
                val knob = x.coerceIn(22.dp.toPx(),size.width-22.dp.toPx())
                val y = size.height*.54f
                drawLine(color,Offset(x,0f),Offset(x,size.height),3.dp.toPx())
                drawLine(Color.White,Offset(x,0f),Offset(x,size.height),1.6.dp.toPx())
                drawCircle(Color.White,20.dp.toPx(),Offset(knob,y))
                drawCircle(Color(0xff181818),18.5.dp.toPx(),Offset(knob,y))
                for (sign in listOf(-1,1)) for (up in listOf(-1,1)) {
                    drawLine(Color.White,Offset(knob+sign*8.dp.toPx(),y),
                        Offset(knob+sign*3.dp.toPx(),y+up*5.dp.toPx()),1.75.dp.toPx(),StrokeCap.Round)
                }
            }
        } else CircularProgressIndicator(Modifier.align(Alignment.Center))
        Row(Modifier.fillMaxWidth().padding(8.dp),horizontalArrangement=Arrangement.SpaceBetween) {
            listOf(labelA,labelB).forEachIndexed { index, text ->
                Surface(onClick=if (index==0) chooseA else chooseB,shape=CircleShape,
                    modifier=Modifier.weight(1f,false).padding(horizontal=2.dp),color=color,contentColor=Color.White) {
                    Row(Modifier.padding(start=12.dp,end=8.dp).heightIn(min=38.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(text,Modifier.weight(1f,false),maxLines=1,overflow=TextOverflow.Ellipsis,
                            style=MaterialTheme.typography.labelLarge)
                        if (menus) Glyph(R.drawable.ic_expand_more,modifier=Modifier.size(18.dp))
                        else Spacer(Modifier.width(4.dp))
                    }
                }
            }
        }
    }
}
