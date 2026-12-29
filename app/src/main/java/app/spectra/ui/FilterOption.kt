@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package app.spectra.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.spectra.R

/** Single choice by default. A separate on/off filter supplies its own idle icon. */
@Composable
internal fun FilterOption(text: String, active: Boolean, modifier: Modifier, start: Boolean?=null,
                      toggleIcon: Int?=null, idleFill: Color=cs.surfaceContainerHigh,
                      idleContent: Color=cs.onSurface, action: () -> Unit) {
    val independent = toggleIcon != null
    val pulse = feedback()
    val input = remember { MutableInteractionSource() }
    val motion = MaterialTheme.motionScheme
    val radius by animateDpAsState(when {
        active -> 24.dp
        start == null -> 16.dp
        else -> 9.dp
    },motion.fastSpatialSpec(),label="filter shape")
    val shape = when (start) {
        true -> RoundedCornerShape(24.dp,radius,radius,24.dp)
        false -> RoundedCornerShape(radius,24.dp,24.dp,radius)
        null -> RoundedCornerShape(radius)
    }
    val fill by animateColorAsState(when {
        !active -> idleFill
        independent -> cs.secondaryContainer
        else -> cs.primary
    },motion.fastEffectsSpec(),label="filter surface")
    val ink by animateColorAsState(when {
        !active -> idleContent
        independent -> cs.onSecondaryContainer
        else -> cs.onPrimary
    },motion.fastEffectsSpec(),label="filter label")
    val click = if (independent) Modifier.toggleable(active,input,ripple(),role=Role.Checkbox) { pulse(); action() }
        else Modifier.selectable(active,input,ripple(),role=Role.RadioButton) { if (!active) pulse(); action() }
    Row(modifier.heightIn(min=48.dp).pressMotion(input).clip(shape).background(fill).then(click)
        .padding(horizontal=8.dp,vertical=8.dp),
        horizontalArrangement=Arrangement.spacedBy(4.dp,Alignment.CenterHorizontally),
        verticalAlignment=Alignment.CenterVertically) {
        if (active || independent) Glyph(if (active) R.drawable.ic_check else requireNotNull(toggleIcon),
            tint=ink,modifier=Modifier.size(18.dp))
        Text(text,style=MaterialTheme.typography.labelLarge,color=ink,textAlign=TextAlign.Center)
    }
}
