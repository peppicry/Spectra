@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
package app.spectra.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import app.spectra.BuildConfig
import app.spectra.R
import app.spectra.domain.Preferences
import app.spectra.domain.Theme

private val Facet.title get() = when (this) {
    Facet.PALETTE -> R.string.appearance
    Facet.GENERAL -> R.string.general
    Facet.ACCESS -> R.string.access
    Facet.DIAGNOSTICS -> R.string.diagnostics
    Facet.LAB -> R.string.lab
    Facet.AUTOMATION -> R.string.design_automation
    Facet.UPDATES -> R.string.updates
    Facet.DATA -> R.string.data
    Facet.ABOUT -> R.string.about
}

internal val Facet.icon get() = when (this) {
    Facet.PALETTE -> R.drawable.ic_palette
    Facet.GENERAL -> R.drawable.ic_tune
    Facet.ACCESS -> R.drawable.ic_shield
    Facet.DIAGNOSTICS -> R.drawable.ic_info
    Facet.LAB -> R.drawable.ic_science
    Facet.AUTOMATION -> R.drawable.ic_automation
    Facet.UPDATES -> R.drawable.ic_file_download
    Facet.DATA -> R.drawable.ic_layers
    Facet.ABOUT -> R.drawable.ic_menu_book
}

@Composable
internal fun ExpressiveSettings(p: Preferences, themes: List<Int>, connection: String, version: String,
    scroll: LazyListState, appearance: () -> Unit, access: () -> Unit, diagnostics: () -> Unit,
    lab: () -> Unit, updates: () -> Unit, group: LazyListScope.(Facet) -> Unit,
    save: ((Preferences) -> Preferences) -> Unit) {
    var detail by rememberSaveable { mutableStateOf<Facet?>(null) }
    val ctx = LocalContext.current
    val available = remember(ctx) { supportsDynamic(ctx) }
    val theme = s(themes[p.theme.ordinal])
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth - 32.dp
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val pairs = width >= 282.dp * scale
        val columns = if (width >= 630.dp * scale) 4 else if (pairs) 2 else 1
        LazyColumn(Modifier.testTag("expressiveSettings"),state=scroll,
            contentPadding=PaddingValues(start=16.dp,end=16.dp,top=12.dp,bottom=20.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            item("shortcuts") {
                Text(s(R.string.quick_settings),Modifier.padding(start=5.dp,bottom=2.dp).semantics { heading() },
                    style=MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    for (start in 0..3 step columns) {
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            for (i in start until start+columns) {
                                val m = Modifier.weight(1f).fillMaxHeight()
                                when (i) {
                                    0 -> ThemeShortcut(themes,p.theme,theme,m) { chosen ->
                                        save { it.copy(theme=chosen) }
                                    }
                                    1 -> Shortcut(R.drawable.ic_dynamic,R.string.dynamic,p.dynamic && available,
                                        m,enabled=available) { save { it.copy(dynamic=!it.dynamic) } }
                                    2 -> Shortcut(R.drawable.ic_motion,R.string.motion,p.motion,m) {
                                        save { it.copy(motion=!it.motion) }
                                    }
                                    3 -> Shortcut(R.drawable.ic_haptic,R.string.haptics,p.haptics,m) {
                                        save { it.copy(haptics=!it.haptics) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item("appearance") {
                SettingsTile(Facet.PALETTE,Modifier.fillMaxWidth().padding(top=8.dp),
                    s(R.string.theme_colors),wide=true,click=appearance)
            }
            fun pair(a: Facet, b: Facet) {
                item(a.name) {
                    @Composable fun tile(f: Facet, modifier: Modifier) {
                        val note = when (f) {
                            Facet.ACCESS -> connection
                            Facet.UPDATES -> version
                            Facet.GENERAL -> s(R.string.langs).split(',').getOrNull(
                                listOf("","pt-BR","en","de").indexOf(p.language))
                            else -> null
                        }
                        SettingsTile(f,modifier,note,wide=!pairs) {
                            when (f) {
                                Facet.ACCESS -> access()
                                Facet.LAB -> lab()
                                Facet.DIAGNOSTICS -> diagnostics()
                                Facet.UPDATES -> updates()
                                else -> detail=f
                            }
                        }
                    }
                    if (pairs) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        tile(a,Modifier.weight(1f).fillMaxHeight())
                        tile(b,Modifier.weight(1f).fillMaxHeight())
                    } else Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        tile(a,Modifier.fillMaxWidth())
                        tile(b,Modifier.fillMaxWidth())
                    }
                }
            }
            pair(Facet.GENERAL,Facet.ACCESS)
            pair(Facet.DIAGNOSTICS,Facet.LAB)
            item("automation") {
                SettingsTile(Facet.AUTOMATION,Modifier.fillMaxWidth(),
                    s(if (p.automation) R.string.quick_touch_on else R.string.quick_touch_off),wide=true) {
                    detail=Facet.AUTOMATION
                }
            }
            pair(Facet.UPDATES,Facet.DATA)
            item("about") {
                SettingsTile(Facet.ABOUT,Modifier.fillMaxWidth(),"Spectra "+BuildConfig.VERSION_NAME,wide=true) {
                    detail=Facet.ABOUT
                }
            }
        }
    }
    detail?.let { facet ->
        val close = { detail=null }
        SpectraSheet(facet, onDismissRequest=close,sheetState=fullSheetState()) {
            Column(Modifier.fillMaxWidth().padding(horizontal=16.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    SheetTitle(facet.title,facet.icon,facet,Modifier.weight(1f))
                    Action(R.drawable.ic_close,R.string.close,onClick=close)
                }
                LazyColumn(contentPadding=PaddingValues(top=8.dp,bottom=24.dp),
                    verticalArrangement=Arrangement.spacedBy(8.dp)) { group(facet) }
            }
        }
    }
}

@Composable
private fun ThemeShortcut(themes: List<Int>, selected: Theme, text: String, modifier: Modifier,
                          pick: (Theme) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Shortcut(R.drawable.ic_contrast,R.string.theme,selected != Theme.SYSTEM,Modifier.fillMaxSize(),
            state=text) { open=true }
        SpectraMenu(open,{open=false},Facet.PALETTE) {
            themes.forEachIndexed { index, label ->
                val current = selected.ordinal == index
                SpectraItem(text={ Text(s(label)) },chosen=current,leadingIcon={ ThemeMark(index) },
                    trailingIcon=if (current) ({ Glyph(R.drawable.ic_check,tint=cs.primary) }) else null,
                    onClick={ open=false; pick(Theme.entries[index]) })
            }
        }
    }
}

@Composable
private fun Shortcut(icon: Int, title: Int, active: Boolean, modifier: Modifier, enabled: Boolean=true,
                     state: String?=null, click: () -> Unit) {
    val context = remember { MutableInteractionSource() }
    val pulse = feedback()
    val pressed by context.collectIsPressedAsState()
    val motion = LocalOptions.current.motion
    val scheme = MaterialTheme.motionScheme
    val radius by animateDpAsState(if (active) 36.dp else 20.dp,
        if (motion) scheme.fastSpatialSpec() else snap(),label="toggle corners")
    val paint = if (motion) scheme.fastEffectsSpec<Color>() else snap()
    val fill by animateColorAsState(if (active) cs.primary else cs.surfaceContainerHigh,paint,label="toggle fill")
    val ink by animateColorAsState(if (active) cs.onPrimary else cs.onSurface,paint,label="toggle text")
    val scale by animateFloatAsState(if (pressed) .82f else if (active) 1.06f else 1f,
        if (motion) scheme.fastSpatialSpec() else snap(),label="shortcut")
    val onClick = { pulse(); click() }
    val behavior = if (state!=null) Modifier.clickable(context,ripple(),role=Role.Button,onClick=onClick)
        else Modifier.toggleable(active,context,ripple(),enabled,Role.Switch) { onClick() }
    val enlarged = LocalDensity.current.fontScale > 1.15f
    Row(modifier.heightIn(min=76.dp).pressMotion(context).clip(RoundedCornerShape(radius))
        .background(fill).then(behavior).padding(horizontal=if (enlarged) 11.dp else 15.dp,vertical=12.dp),
        verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(if (enlarged) 6.dp else 10.dp)) {
        Glyph(icon,tint=if (enabled) ink else cs.onSurfaceVariant,
            modifier=Modifier.graphicsLayer { scaleX=scale; scaleY=scale })
        Column(Modifier.weight(1f)) {
            Text(s(title),style=MaterialTheme.typography.titleSmall,color=if (enabled) ink else cs.onSurfaceVariant)
            val note = state ?: s(when {
                !enabled -> R.string.quick_system_missing
                title==R.string.haptics -> if (active) R.string.quick_touch_on else R.string.quick_touch_off
                active -> R.string.quick_on
                else -> R.string.quick_off
            })
            Text(note,style=MaterialTheme.typography.bodySmall.copy(lineBreak=LineBreak.Heading),
                color=legible(ink.copy(alpha=.78f).compositeOver(fill),fill))
        }
    }
}

@Composable
private fun SettingsTile(facet: Facet, modifier: Modifier, note: String?, wide: Boolean,
                         click: () -> Unit) {
    val palette = tones(facet)
    val pulse = feedback()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val decor = facet.polygon.toShape()
    val title = s(facet.title)
    val largeText = LocalDensity.current.fontScale > 1.15f
    Box(modifier.pressMotion(interaction).clip(RoundedCornerShape(28.dp)).background(palette.surface)
        .testTag("category_"+facet.name)
        .clickable(interaction,ripple(),role=Role.Button) { pulse(); click() }) {
        Box(Modifier.matchParentSize(),contentAlignment=Alignment.BottomEnd) {
            Box(Modifier.offset(x=30.dp,y=32.dp).requiredSize(if (wide) 128.dp else 112.dp)
                .background(palette.accent.copy(alpha=.115f),decor))
        }
        val icon: @Composable () -> Unit = {
            Box(Modifier.size(if (wide) 48.dp else 42.dp)
                .facetBackground(facet,palette.accent,!pressed),contentAlignment=Alignment.Center) {
                Glyph(facet.icon,tint=ink(palette.accent))
            }
        }
        val label: @Composable () -> Unit = {
            Text(title,color=palette.text,style=if (wide && !largeText) MaterialTheme.typography.titleLarge
                else MaterialTheme.typography.titleMedium)
            if (note!=null) Text(note,color=palette.detail,style=MaterialTheme.typography.bodySmall)
        }
        if (wide) Row(Modifier.fillMaxWidth().padding(18.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            icon()
            Column(Modifier.weight(1f)) { label() }
            if (facet==Facet.PALETTE && !largeText && windowWidthDp() >= 360)
                Row(horizontalArrangement=Arrangement.spacedBy((-6).dp)) {
                    for (color in listOf(cs.primary,tones(Facet.ACCESS).accent,tones(Facet.LAB).accent))
                        Box(Modifier.size(24.dp).background(color,CircleShape).border(2.dp,palette.surface,CircleShape))
                }
            else if (!largeText) Glyph(R.drawable.ic_chevron_right,tint=palette.text)
        } else Column(Modifier.fillMaxWidth().padding(16.dp)) {
            icon()
            Spacer(Modifier.height(12.dp))
            label()
        }
    }
}
