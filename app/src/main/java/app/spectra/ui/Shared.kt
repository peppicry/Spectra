@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.ui

import android.content.Context
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import app.spectra.R
import app.spectra.domain.*
import java.util.Locale

val cs: ColorScheme @Composable get() = MaterialTheme.colorScheme
@Composable fun s(id: Int, vararg args: Any) = stringResource(id, *args)
@Composable fun factor(value: Int) = decimal(value, LocalConfiguration.current.locales[0])
fun decimal(value: Int, locale: Locale) = String.format(locale, "%.2f", value / 100.0)
fun Profile.title(ctx: Context): String = name.ifBlank {
    ctx.getString(listOf(R.string.preset0, R.string.preset1, R.string.preset2,
        R.string.preset3, R.string.preset4, R.string.preset5)[id.last().digitToInt()])
}
@Composable fun Profile.title() = title(LocalContext.current)
val Symbol.icon get() = when (this) {
    Symbol.ORIGINAL -> R.drawable.ic_contrast
    Symbol.VIVID -> R.drawable.ic_palette
    Symbol.GAME -> R.drawable.ic_sports_esports
    Symbol.CINEMA -> R.drawable.ic_movie
    Symbol.READ -> R.drawable.ic_menu_book
    Symbol.MONO -> R.drawable.ic_filter_b_and_w
    Symbol.NATURAL -> R.drawable.ic_leaf
}

@Composable fun Glyph(icon: Int, label: String? = null, tint: Color = LocalContentColor.current,
                      modifier: Modifier = Modifier) {
    Icon(painterResource(icon), label, modifier.size(24.dp), tint)
}
@Composable fun feedback(): () -> Unit {
    val haptic = LocalHapticFeedback.current
    val enabled = LocalOptions.current.haptics
    return { if (enabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
}
@Composable fun Action(icon: Int, label: Int, tint: Color = LocalContentColor.current, onClick: () -> Unit) {
    TooltipBox(positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(s(label)) } }, state = rememberTooltipState()) {
        IconButton(onClick) {
            val motion = LocalOptions.current.motion
            androidx.compose.animation.Crossfade(icon,animationSpec =
                if (motion) androidx.compose.animation.core.tween(150) else androidx.compose.animation.core.snap(),
                label = "icon") { current -> Glyph(current, s(label), tint) }
        }
    }
}
@Composable fun fullSheetState() = rememberBottomSheetState(
    initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden,SheetValue.Expanded))

@Composable fun windowWidthDp() = LocalWindowInfo.current.containerSize.width / LocalDensity.current.density

@Composable fun controlledSlider(value: Float, max: Float = 1f): SliderState =
    rememberSliderState(value,trackRange = 0f..max).also { it.value = value }

@Composable fun Section(title: Int, modifier: Modifier = Modifier) {
    Text(s(title), modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
        style = MaterialTheme.typography.titleMedium, color = if (expressive) cs.primary else cs.onBackground)
}
@Composable fun Reveal(visible: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val motion = LocalOptions.current.motion
    AnimatedVisibility(visible,enter = if (motion) expandVertically(tween(220)) + fadeIn(tween(140)) else EnterTransition.None,
        exit = if (motion) shrinkVertically(tween(180)) + fadeOut(tween(130)) else ExitTransition.None) {
        Column(Modifier.fillMaxWidth(),content = content)
    }
}
@Composable fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val facet = LocalFacet.current
    val fill = if (expressive && facet!=null)
        androidx.compose.ui.graphics.lerp(cs.surfaceContainer,tones(facet).surface,.42f) else cs.surfaceContainer
    Card(modifier.fillMaxWidth(), shape = RoundedCornerShape(if (expressive) 28.dp else 24.dp),
        colors = CardDefaults.cardColors(containerColor = fill), content = content)
}
@Composable fun Toggle(label: Int, checked: Boolean, note: String? = null, enabled: Boolean = true,
                       change: (Boolean) -> Unit) {
    val pulse = feedback()
    ListItem(content = { Text(s(label),style=controlTitle) },
        supportingContent = note?.let { { Text(it,style=detailStyle) } },
        trailingContent = { SpectraSwitch(checked, null, enabled = enabled) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        enabled = enabled,modifier = Modifier.toggleable(checked, enabled, Role.Switch) { pulse(); change(it) })
}

// A null handler leaves the entire action, including accessibility, with the parent row.
@Composable
internal fun SpectraSwitch(checked: Boolean, change: ((Boolean) -> Unit)?,
                          modifier: Modifier = Modifier, enabled: Boolean = true) {
    if (!expressive) {
        Switch(checked,change,modifier,enabled=enabled)
        return
    }
    val neutral = legible(cs.outline,cs.surfaceContainerHighest,3f)
    Switch(checked,change,modifier,enabled=enabled,
        colors=SwitchDefaults.colors(
            checkedTrackColor=cs.primary, checkedThumbColor=cs.onPrimary, checkedIconColor=cs.primary,
            uncheckedTrackColor=cs.surfaceContainerHighest, uncheckedThumbColor=neutral,
            uncheckedBorderColor=neutral),
        thumbContent=if (checked) ({
            Glyph(R.drawable.ic_check,modifier=Modifier.size(16.dp).testTag("checkedThumb"))
        }) else null)
}

@Composable fun Pick(label: Int, choices: List<String>, index: Int,
                     mark: (@Composable (Int) -> Unit)?=null, pick: (Int) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        ListItem(leadingContent = if (expressive && mark!=null) ({ mark(index) }) else null,
            content = { Text(s(label),style=controlTitle) },
            supportingContent = { Text(choices[index],style=if (expressive) detailStyle else MaterialTheme.typography.bodyMedium) },
            trailingContent = { Glyph(R.drawable.ic_expand_more,tint=if (menu) cs.primary else cs.onSurfaceVariant,
                modifier=if (expressive) Modifier.rotate(expansionAngle(menu)) else Modifier) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.then(Modifier.menuClick { menu = true }))
        SpectraMenu(menu, { menu = false }) {
            choices.forEachIndexed { i, name ->
                SpectraItem(chosen=i==index,
                    leadingIcon=if (expressive && mark!=null) ({ mark(i) }) else null,
                    text = { Text(name,color=if (expressive) LocalContentColor.current
                        else if (i == index) cs.primary else cs.onSurface) },
                    modifier=Modifier.semantics { selected = i == index }, onClick = { menu = false; pick(i) },
                    trailingIcon = if (index == i) ({ Glyph(R.drawable.ic_check, tint = cs.primary) }) else null)
            }
        }
    }
}
private fun Modifier.menuClick(open: () -> Unit) = this.clickable(role = Role.Button, onClick = open)

@Composable fun Confirm(title: String, text: String, accept: Int, dismiss: () -> Unit, action: () -> Unit) {
    SpectraDialog(facet=Facet.ACCESS,icon=R.drawable.ic_warning,
        onDismissRequest = dismiss, title = { Text(title) }, text = { Text(text) },
        confirmButton = { Button(onClick = { dismiss(); action() }) { Text(s(accept)) } },
        dismissButton = { TextButton(dismiss) { Text(s(R.string.cancel)) } })
}
