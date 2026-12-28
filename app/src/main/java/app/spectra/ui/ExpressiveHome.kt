@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package app.spectra.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spectra.R
import app.spectra.domain.Profile
import app.spectra.domain.Symbol

internal val Symbol.facet get() = when (this) {
    Symbol.ORIGINAL -> Facet.GENERAL
    Symbol.VIVID -> Facet.ACCESS
    Symbol.GAME -> Facet.DIAGNOSTICS
    Symbol.CINEMA -> Facet.LAB
    Symbol.READ -> Facet.AUTOMATION
    Symbol.MONO -> Facet.UPDATES
    Symbol.NATURAL -> Facet.PALETTE
}

@Composable
internal fun profileTones(seed: Color): Tones {
    val dark=cs.background.luminance()<.18f
    return remember(seed,dark) { facetColors(seed,dark,Facet.PALETTE) }
}

@Composable
internal fun ProfileMark(profile: Profile, size: Int = 32) {
    val color = rgb(profile.color)
    Box(Modifier.size(size.dp).facetBackground(profile.symbol.facet,color),contentAlignment=Alignment.Center) {
        Glyph(profile.symbol.icon,tint=ink(color),modifier=Modifier.size((size*.59f).dp))
    }
}

@Composable
internal fun BoxScope.CornerMark(facet: Facet, color: Color, size: Int=96) {
    val shape = facet.polygon.toShape()
    Box(Modifier.matchParentSize(),contentAlignment=Alignment.BottomEnd) {
        Box(Modifier.offset((size*.24f).dp,(size*.35f).dp).requiredSize(size.dp)
            .background(color.copy(alpha=.105f),shape))
    }
}

@Composable
internal fun AdjustmentCards(saturation: Int, contrast: Int, second: Boolean, enabled: Boolean,
                             choose: (Boolean) -> Unit, edit: () -> Unit) {
    val pulse=feedback()
    Row(Modifier.fillMaxWidth().selectableGroup().height(IntrinsicSize.Min),
        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        for (isContrast in listOf(false,true)) {
            val active = second == isContrast
            val facet = if (isContrast) Facet.DIAGNOSTICS else Facet.PALETTE
            val t = tones(facet)
            val color = if (isContrast) t.accent else cs.primary
            val label = s(if (isContrast) R.string.contrast else R.string.saturation)
            val action = s(if (isContrast) R.string.contrast_manual else R.string.manual)
            val value = factor(if (isContrast) contrast else saturation)
            val source=remember { MutableInteractionSource() }
            val motion=LocalOptions.current.motion
            val fill by animateColorAsState(if (active) color else t.surface,
                if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),label="control surface")
            val foreground = if (active) ink(color) else t.accent
            val corners by animateDpAsState(if (active) 28.dp else 22.dp,
                if (motion) MaterialTheme.motionScheme.fastSpatialSpec() else snap(),label="control corners")
            Box(Modifier.weight(1f).fillMaxHeight().pressMotion(source).clip(RoundedCornerShape(corners))
                .background(fill).testTag(if (isContrast) "selectContrast" else "selectSaturation")
                .selectable(active,source,ripple(),enabled,Role.RadioButton) {
                    pulse()
                    if (active) edit() else choose(isContrast)
                }) {
                CornerMark(facet,foreground,88)
                Column(Modifier.fillMaxWidth().padding(horizontal=13.dp,vertical=9.dp)) {
                    val large = LocalDensity.current.fontScale > 1.15f || windowWidthDp() < 355
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        val iconBg = if (active) foreground else color
                        Box(Modifier.size(29.dp).facetBackground(facet,iconBg,true),contentAlignment=Alignment.Center) {
                            Glyph(if (isContrast) R.drawable.ic_contrast else R.drawable.ic_saturation,
                                tint=if (active) color else ink(color),modifier=Modifier.size(18.dp))
                        }
                        if (!large) Text(label,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,
                            color=foreground)
                        else Spacer(Modifier.weight(1f))
                        if (active) Glyph(R.drawable.ic_check,tint=foreground,modifier=Modifier.size(17.dp))
                    }
                    if (large) Text(label,style=MaterialTheme.typography.titleSmall,color=foreground)
                    Row(Modifier.fillMaxWidth().then(if (active) Modifier.testTag("manual")
                        .clickable(enabled=enabled,onClickLabel=action) { pulse(); edit() } else Modifier)
                        .heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(value,Modifier.weight(1f,false),color=foreground,maxLines=1,
                            style=MaterialTheme.typography.displaySmall.copy(fontFeatureSettings="tnum"),
                            autoSize=remember { TextAutoSize.StepBased(19.sp,34.sp,1.sp) })
                        if (active) Glyph(R.drawable.ic_edit,action,foreground,
                            Modifier.padding(start=5.dp).size(15.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun ColorsTile(native: Boolean, applied: Boolean, testing: Boolean, open: () -> Unit) {
    val facet=Facet.GENERAL
    val t=tones(facet)
    val pulse=feedback()
    val source=remember { MutableInteractionSource() }
    Box(Modifier.fillMaxWidth().testTag("screenColorButton").pressMotion(source)
        .clip(RoundedCornerShape(26.dp)).background(t.surface)
        .clickable(source,ripple(),!testing,role=Role.Button) { pulse(); open() }) {
        CornerMark(facet,t.accent,96)
        Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=12.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).facetBackground(Facet.PALETTE,t.accent),contentAlignment=Alignment.Center) {
                Glyph(R.drawable.ic_tune,tint=ink(t.accent),modifier=Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(s(if (native) R.string.android_filters else R.string.screen_colors),
                    style=MaterialTheme.typography.titleMedium,color=t.text)
                if (applied || testing) Text(s(if (testing) R.string.screen_testing else R.string.screen_on),
                    color=t.detail,style=MaterialTheme.typography.labelMedium)
            }
            if (applied) Glyph(R.drawable.ic_check,tint=t.accent)
            else if (!testing && LocalDensity.current.fontScale <= 1.15f && windowWidthDp()>=355) {
                Row(horizontalArrangement=Arrangement.spacedBy((-4).dp)) {
                    for (c in listOf(0xFF9791,0x8AF5B4,0x8FBEFF))
                        Box(Modifier.size(19.dp).background(rgb(c),CircleShape).border(1.dp,t.surface,CircleShape))
                }
            }
            Glyph(R.drawable.ic_chevron_right,tint=t.text,modifier=Modifier.size(20.dp))
        }
    }
}

@Composable
internal fun FavoriteTile(profile: Profile, active: Boolean, standard: Boolean, enabled: Boolean,
                          description: String, onClick: () -> Unit) {
    val source=remember { MutableInteractionSource() }
    val motion=LocalOptions.current.motion
    val seed=rgb(profile.color)
    val scheme=profileTones(seed)
    val fill by animateColorAsState(if (active) seed else scheme.surface,
        if (motion) tween(150) else snap(),label="favorite")
    val corner by animateDpAsState(if (active) 26.dp else 18.dp,
        if (motion) MaterialTheme.motionScheme.fastSpatialSpec() else snap(),label="favorite corners")
    val foreground=if (active) ink(seed) else scheme.accent
    Box(Modifier.pressMotion(source).graphicsLayer { alpha=if(enabled) 1f else .62f }
        .clip(RoundedCornerShape(corner)).background(fill)
        .selectable(active,source,ripple(),enabled,Role.Button,onClick)
        .semantics { if (description.isNotBlank()) stateDescription=description }) {
        CornerMark(profile.symbol.facet,foreground,56)
        Row(Modifier.heightIn(min=52.dp).padding(horizontal=10.dp,vertical=7.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            val bg=if (active) foreground else scheme.accent
            Box(Modifier.size(27.dp).facetBackground(profile.symbol.facet,bg,!active),
                contentAlignment=Alignment.Center) {
                Glyph(if(active) R.drawable.ic_check else profile.symbol.icon,
                    tint=if(active) seed else ink(bg),modifier=Modifier.size(17.dp))
            }
            Text(profile.title(),Modifier.weight(1f,false),color=foreground,style=MaterialTheme.typography.labelLarge)
            if (standard) Glyph(R.drawable.ic_pin,s(R.string.sat_default),foreground,Modifier.size(15.dp))
        }
    }
}
