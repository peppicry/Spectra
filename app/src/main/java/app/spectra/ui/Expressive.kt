@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package app.spectra.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.toPath

internal val expressive: Boolean @Composable get() = LocalOptions.current.expressiveDesign

// Keep Material's normal weight for supporting text. The system can still
// increase font weight and scale, independently of the card titles.
internal val controlTitle @Composable get() =
    if (expressive) MaterialTheme.typography.titleMedium else LocalTextStyle.current

internal val detailStyle @Composable get() = MaterialTheme.typography.bodySmall.let {
    if (expressive) it.copy(fontWeight=FontWeight.Normal,letterSpacing=MaterialTheme.typography.bodyMedium.letterSpacing)
    else it
}

// Only change theme values. Keep a single composition tree so that drafts, routes
// and focus survive a preview, a cancellation or a change of window size.
@Composable
internal fun SpectraStyle(enabled: Boolean, content: @Composable () -> Unit) {
    val type = MaterialTheme.typography
    val shapes = MaterialTheme.shapes
    val base = cs
    val styledType = remember(enabled, type) {
        if (!enabled) type else type.copy(
            headlineMedium = type.headlineMedium.copy(fontWeight = FontWeight.Bold),
            headlineSmall = type.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
            titleLarge = type.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            titleMedium = type.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            labelLarge = type.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            displaySmall = type.displaySmall.copy(fontWeight = FontWeight.SemiBold))
    }
    val styledShapes = remember(enabled, shapes) {
        if (!enabled) shapes else shapes.copy(
            small = RoundedCornerShape(16.dp), medium = RoundedCornerShape(20.dp),
            large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(32.dp))
    }
    val colors = remember(enabled, base) { if (enabled) expressiveScheme(base) else base }
    MaterialTheme(colorScheme = colors, shapes = styledShapes, typography = styledType,
        motionScheme = MaterialTheme.motionScheme, content = content)
}

// Tint surfaces very lightly. Leave the background (including pure black) alone.
internal fun expressiveScheme(base: ColorScheme): ColorScheme {
    val low = lerp(base.surfaceContainer,base.primary,.035f)
    val high = lerp(base.surfaceContainerHigh,base.primary,.05f)
    val primary = legible(base.primary,high)
    return base.copy(surfaceContainer=low,surfaceContainerHigh=high,
        surface=lerp(base.surface,primary,.02f),primary=primary,onPrimary=ink(primary),
        onSurfaceVariant=legible(base.onSurfaceVariant,high),outline=legible(base.outline,high,3f))
}

// The angular offsets follow the prism around the color wheel. These tones
// only decorate the interface, never the saved color or the reference image.
internal enum class Facet(val offset: Float) {
    PALETTE(0f), GENERAL(104f), ACCESS(60f), DIAGNOSTICS(183f), LAB(236f),
    AUTOMATION(131f), UPDATES(-48f), DATA(277f), ABOUT(30f);

    // The mapping between the two outlines is immutable. Reuse it across
    // destinations and list items, keeping the drawing path local to each icon.
    val morph by lazy { Morph(MaterialShapes.Circle, polygon) }
}

internal data class Tones(val surface: Color, val text: Color, val detail: Color, val accent: Color)

internal fun facetColors(seed: Color, dark: Boolean, facet: Facet): Tones {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(seed.toArgb(), hsl)
    val hue = ((if (hsl[1] < .05f) 78f else hsl[0]) + facet.offset + 360f) % 360f
    val chroma = .38f + .18f * hsl[1]
    val surface = Color.hsl(hue, chroma, if (dark) .185f else .895f)
    val text = Color.hsl(hue, .65f, if (dark) .94f else .115f)
    val accent = legible(Color.hsl(hue, .86f, if (dark) .78f else .29f), surface)
    return Tones(surface, legible(text, surface), legible(lerp(text, surface, .23f), surface), accent)
}

@Composable
internal fun tones(facet: Facet): Tones {
    val seed = cs.primary
    val dark = cs.background.luminance() < .18f
    return remember(seed,dark,facet) { facetColors(seed,dark,facet) }
}

internal val Facet.polygon get() = when (this) {
    Facet.PALETTE -> MaterialShapes.Flower
    Facet.GENERAL -> MaterialShapes.Cookie9Sided
    Facet.ACCESS -> MaterialShapes.Gem
    Facet.DIAGNOSTICS -> MaterialShapes.SoftBurst
    Facet.LAB -> MaterialShapes.Clover4Leaf
    Facet.AUTOMATION -> MaterialShapes.Cookie6Sided
    Facet.UPDATES -> MaterialShapes.Sunny
    Facet.DATA -> MaterialShapes.PuffyDiamond
    Facet.ABOUT -> MaterialShapes.Triangle
}

@Composable
internal fun Modifier.pressMotion(source: MutableInteractionSource): Modifier {
    if (!expressive || !LocalOptions.current.motion) return this
    val down by source.collectIsPressedAsState()
    val scale = animateFloatAsState(if (down) .975f else 1f,
        MaterialTheme.motionScheme.fastSpatialSpec(),label="press")
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

// MaterialShapes coordinates are normalized. Interpolate only the background,
// keeping the icon and the touch target still. No clock runs at rest.
@Composable
internal fun Modifier.facetBackground(facet: Facet, color: Color, formed: Boolean = true): Modifier {
    val polygon = remember(facet) { facet.polygon }
    if (!LocalOptions.current.motion) return background(color,if (formed) polygon.toShape() else CircleShape)
    val morph = facet.morph
    val progress = animateFloatAsState(if (formed) 1f else 0f,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "facet")
    val matrix = remember { android.graphics.Matrix() }
    val path = remember { android.graphics.Path() }
    val outline = remember { path.asComposePath() }
    return drawWithCache {
        matrix.setScale(size.width, size.height)
        morph.toPath(progress.value.coerceIn(0f,1f), path)
        path.transform(matrix)
        onDrawBehind { drawPath(outline,color) }
    }
}

@Composable
internal fun FacetIcon(icon: Int, facet: Facet, expanded: Boolean = true) {
    val t = tones(facet)
    Box(Modifier.size(42.dp).facetBackground(facet,t.surface,expanded),
        contentAlignment=Alignment.Center) { Glyph(icon,tint=t.accent,modifier=Modifier.size(22.dp)) }
}

@Composable
internal fun SheetTitle(label: Int, icon: Int, facet: Facet, modifier: Modifier = Modifier) {
    if (!expressive) Text(s(label),modifier,style = MaterialTheme.typography.headlineSmall)
    else Row(modifier.padding(bottom=6.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        ToneMark(icon,facet,44)
        Text(s(label),style=MaterialTheme.typography.headlineSmall)
    }
}

@Composable
internal fun EmptyNotice(id: Int, icon: Int, modifier: Modifier = Modifier) {
    if (!expressive) Text(s(id),modifier)
    else Column(modifier.fillMaxWidth().padding(vertical=28.dp), horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        FacetIcon(icon,Facet.GENERAL)
        Text(s(id),style=MaterialTheme.typography.bodyLarge,color=cs.onSurfaceVariant)
    }
}

@Composable
internal fun actionShape(first: Boolean, stacked: Boolean = false) =
    if (!expressive || stacked) CircleShape
    else if (first) RoundedCornerShape(50,16,16,50) else RoundedCornerShape(16,50,50,16)

@Composable
internal fun expansionAngle(open: Boolean): Float {
    val angle = if (open) 180f else 0f
    if (!expressive || !LocalOptions.current.motion) return angle
    return animateFloatAsState(angle,MaterialTheme.motionScheme.fastSpatialSpec(),label="disclosure").value
}

@Composable
internal fun selectionColors() = if (expressive) SegmentedButtonDefaults.colors(
    activeContainerColor=cs.primary,activeContentColor=cs.onPrimary,activeBorderColor=cs.primary,
    inactiveContainerColor=cs.surfaceContainerHigh,inactiveBorderColor=cs.surfaceContainerHigh)
    else SegmentedButtonDefaults.colors()

@Composable
internal fun LoadingBar() {
    when {
        !expressive -> LinearProgressIndicator(Modifier.fillMaxWidth())
        LocalOptions.current.motion -> LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        else -> Box(Modifier.fillMaxWidth().height(4.dp).progressSemantics().background(cs.primary,CircleShape))
    }
}

@Composable
internal fun MessageHost(state: SnackbarHostState) {
    SnackbarHost(state) { data ->
        if (expressive) Snackbar(data, shape = MaterialTheme.shapes.large,
            containerColor=cs.inverseSurface,contentColor=cs.inverseOnSurface, actionColor=cs.inversePrimary)
        else Snackbar(data)
    }
}
