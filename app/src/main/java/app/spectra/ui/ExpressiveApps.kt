@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package app.spectra.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.spectra.R

@Composable
internal fun AutomationCard(checked: Boolean, state: String?, change: (Boolean) -> Unit,
                            details: @Composable (Color, Color) -> Unit) {
    val facet = Facet.AUTOMATION
    val tones = tones(facet)
    val paint = MaterialTheme.motionScheme.fastEffectsSpec<Color>()
    val fill by animateColorAsState(if (checked) tones.surface else lerp(cs.surfaceContainer,tones.surface,.38f),
        paint,label="automation surface")
    val mark by animateColorAsState(if (checked) tones.accent else lerp(tones.accent,fill,.27f),
        paint,label="automation icon")
    val input = remember { MutableInteractionSource() }
    val down by input.collectIsPressedAsState()
    val pulse = feedback()
    val compact = LocalDensity.current.fontScale > 1.15f || windowWidthDp() < 360
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(fill)) {
        CornerMark(facet,tones.accent,110)
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min=76.dp)
                .toggleable(checked,input,ripple(),role=Role.Switch) { pulse(); change(it) }
                .padding(horizontal=if (compact) 12.dp else 16.dp,vertical=14.dp),
                verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
                ToneMark(facet.icon,facet,if (compact) 38 else 46,!down,mark)
                Column(Modifier.weight(1f)) {
                    Text(s(R.string.enable_automation),style=controlTitle,color=tones.text)
                    if (state!=null) Text(state,Modifier.padding(top=2.dp),style=detailStyle,color=tones.detail)
                }
                SpectraSwitch(checked,null)
            }
            Reveal(checked) { details(tones.detail,legible(cs.error,fill)) }
        }
    }
}

@Composable
internal fun AppSearch(query: String, edit: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val input = remember { MutableInteractionSource() }
    val focused by input.collectIsFocusedAsState()
    val fill by animateColorAsState(
        if (focused) lerp(cs.surfaceContainerHigh,cs.primary,.09f) else cs.surfaceContainerHigh,
        MaterialTheme.motionScheme.fastEffectsSpec(),label="search focus")
    val label = s(R.string.search)
    TextField(query,edit,Modifier.fillMaxWidth().semantics { contentDescription=label }
        .border(1.dp,if (focused) cs.primary else Color.Transparent,CircleShape),
        singleLine=true,shape=CircleShape,interactionSource=input,
        colors=TextFieldDefaults.colors(focusedContainerColor=fill,unfocusedContainerColor=fill,
            focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent,
            focusedLeadingIconColor=cs.primary,unfocusedLeadingIconColor=cs.onSurfaceVariant),
        placeholder={ Text(label,color=legible(cs.onSurfaceVariant,fill)) },
        leadingIcon={ Glyph(R.drawable.ic_search) },
        trailingIcon=if (query.isNotEmpty()) ({ Action(R.drawable.ic_close,R.string.close) { edit("") } }) else null,
        keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
        keyboardActions=KeyboardActions(onSearch={ focus.clearFocus() }))
}

@Composable
internal fun AppFilters(configured: Boolean, system: Boolean, select: (Boolean) -> Unit,
                        showSystem: (Boolean) -> Unit) {
    val all = s(R.string.all_apps)
    val assigned = s(R.string.configured)
    val systemApps = s(R.string.show_system)
    val type = MaterialTheme.typography.labelLarge
    val measure = rememberTextMeasurer()
    val density = LocalDensity.current
    // Reserve room for the check in both choices so a tap never reflows the group.
    fun width(label: String) = with(density) { measure.measure(label,type,softWrap=false).size.width.toDp() + 40.dp }
    val first = width(all)
    val second = width(assigned)
    val third = width(systemApps)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val pair = first + second + 4.dp
        val inline = pair + 10.dp + third <= maxWidth
        val stacked = pair > maxWidth
        @Composable fun choices(modifier: Modifier) {
            if (stacked) Column(modifier.selectableGroup(),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                AppFilter(all,!configured,Modifier.fillMaxWidth()) { select(false) }
                AppFilter(assigned,configured,Modifier.fillMaxWidth()) { select(true) }
            } else Row(modifier.selectableGroup(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                AppFilter(all,!configured,Modifier.weight(first.value),start=true) { select(false) }
                AppFilter(assigned,configured,Modifier.weight(second.value),start=false) { select(true) }
            }
        }
        if (inline) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            choices(Modifier.weight(1f))
            AppFilter(systemApps,system,Modifier.width(third),independent=true) { showSystem(!system) }
        } else Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            choices(Modifier.fillMaxWidth())
            AppFilter(systemApps,system,Modifier.fillMaxWidth(),independent=true) { showSystem(!system) }
        }
    }
}

@Composable
private fun AppFilter(text: String, active: Boolean, modifier: Modifier, start: Boolean?=null,
                      independent: Boolean=false, action: () -> Unit) {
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
        !active -> cs.surfaceContainerHigh
        independent -> cs.secondaryContainer
        else -> cs.primary
    },motion.fastEffectsSpec(),label="filter surface")
    val ink by animateColorAsState(when {
        !active -> cs.onSurface
        independent -> cs.onSecondaryContainer
        else -> cs.onPrimary
    },motion.fastEffectsSpec(),label="filter label")
    val click = if (independent) Modifier.toggleable(active,input,ripple(),role=Role.Checkbox) { pulse(); action() }
        else Modifier.selectable(active,input,ripple(),role=Role.RadioButton) { if (!active) pulse(); action() }
    Row(modifier.heightIn(min=48.dp).pressMotion(input).clip(shape).background(fill).then(click)
        .padding(horizontal=8.dp,vertical=8.dp),
        horizontalArrangement=Arrangement.spacedBy(4.dp,Alignment.CenterHorizontally),
        verticalAlignment=Alignment.CenterVertically) {
        if (active || independent) Glyph(if (active) R.drawable.ic_check else R.drawable.ic_settings,
            tint=ink,modifier=Modifier.size(18.dp))
        Text(text,style=MaterialTheme.typography.labelLarge,color=ink,textAlign=TextAlign.Center)
    }
}

// One large click target and one accessibility action for the whole row.
@Composable
internal fun AppAddMark(source: MutableInteractionSource) {
    val fill = lerp(cs.surfaceContainerHigh,cs.primary,.07f)
    Box(Modifier.size(48.dp),contentAlignment=Alignment.Center) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(fill)
            .indication(source,ripple(bounded=false,radius=20.dp)),
            contentAlignment=Alignment.Center) {
            Glyph(R.drawable.ic_add,tint=legible(cs.primary,fill,3f),modifier=Modifier.size(21.dp))
        }
    }
}
