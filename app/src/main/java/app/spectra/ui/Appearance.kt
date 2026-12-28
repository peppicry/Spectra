@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import app.spectra.R
import app.spectra.MainModel
import app.spectra.domain.*

@Composable fun Swatches(colors: List<Int>, selected: Int, onPick: (Int) -> Unit) {
    val names = s(R.string.palette_names).split(',')
    val motion = LocalOptions.current.motion
    val pulse = feedback()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth / 48.dp).toInt().coerceIn(1,8)
        val count = if (colors.size == 8 && columns in 4..7) 4 else columns
        val width = (maxWidth / count).coerceAtMost(84.dp)
        FlowRow(Modifier.fillMaxWidth(),maxItemsInEachRow = count,
            horizontalArrangement = if (colors.size >= count) Arrangement.Center else Arrangement.Start) {
            colors.forEach { swatch ->
                val label = names.getOrNull(swatches.indexOf(swatch)) ?: hex(swatch)
                val checked = selected == swatch
                val scale by animateFloatAsState(if (checked) 1.12f else 1f,
                    if (motion) tween(150) else snap(),label = "swatch")
                Box(Modifier.width(width).height(50.dp).clip(CircleShape).clickable { pulse(); onPick(swatch) }
                    .semantics { contentDescription = label; this.selected = checked },
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(35.dp).scale(scale).background(rgb(swatch), CircleShape)
                        .border(1.dp, cs.outlineVariant, CircleShape), contentAlignment = Alignment.Center) {
                        if (checked) Glyph(R.drawable.ic_check,tint = ink(rgb(swatch)))
                    }
                }
            }
        }
    }
}

@Composable
fun Appearance(model: MainModel, initial: Preferences, dismiss: () -> Unit) {
    var p by remember { mutableStateOf(model.draft.value ?: initial) }
    var code by rememberSaveable { mutableStateOf(hex(p.accent)) }
    var picked by rememberSaveable { mutableStateOf(false) }
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    val available = remember(ctx) { supportsDynamic(ctx) }
    val dynamic = available && p.dynamic
    val hsl = remember(p.accent,p.manualHsl) { Hsl.fromRgb(p.accent,p.manualHsl) }
    val valid = parseHex(code) != null
    fun set(next: Preferences) {
        p = next
        model.draft.value = next
    }
    fun slide(next: Hsl, normalize: Boolean = true) {
        val color = next.toRgb()
        if (normalize) code = hex(color)
        picked = true
        set(p.copy(accent = color,manualHsl = next,dynamic = false))
    }
    fun pick(color: Int) {
        focus.clearFocus()
        slide(Hsl.fromRgb(color,hsl))
    }
    fun close() { model.draft.value = null; dismiss() }
    fun commit() {
        val final = p
        val history = if (picked && !dynamic) rememberColor(final.recent,final.accent) else final.recent
        val job = model.save { it.copy(theme = final.theme, accent = final.accent, dynamic = final.dynamic,
            colors = final.colors, recent = history, manualHsl = final.manualHsl,
            haptics = final.haptics, motion = final.motion, expressiveDesign = final.expressiveDesign) }
        dismiss()
        job.invokeOnCompletion { model.draft.compareAndSet(final,null) }
    }
    SpectraSheet(Facet.PALETTE, onDismissRequest = ::close, sheetState = fullSheetState()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).imePadding()) {
            SheetTitle(R.string.appearance,R.drawable.ic_palette,Facet.PALETTE)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Pick(R.string.theme, listOf(R.string.system_theme, R.string.light, R.string.dark, R.string.amoled).map { s(it) },
                    p.theme.ordinal,mark={ ThemeMark(it) }) { set(p.copy(theme = Theme.entries[it])) }
                DesignPicker(p.expressiveDesign) { enabled ->
                    set(p.copy(expressiveDesign = enabled))
                }
                if (available) Toggle(R.string.dynamic,dynamic,if (dynamic) s(R.string.dynamic_active) else null) {
                    focus.clearFocus()
                    code = hex(p.accent)
                    set(p.copy(dynamic = it))
                }
                Reveal(!dynamic) {
                    Section(R.string.accent)
                    Text(s(R.string.preset_colors),Modifier.padding(start=4.dp,top=6.dp,bottom=4.dp),
                        style = MaterialTheme.typography.labelLarge,color = cs.onSurfaceVariant)
                    Swatches(swatches,p.accent,::pick)
                    if (p.colors.isNotEmpty()) {
                        Section(R.string.favorites)
                        Swatches(p.colors,p.accent,::pick)
                    }
                    if (p.recent.isNotEmpty()) {
                        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
                            itemVerticalAlignment=Alignment.CenterVertically) {
                            Section(R.string.recent_colors)
                            TextButton({ picked = false; set(p.copy(recent = emptyList())) }) {
                                Text(s(R.string.clear_recent))
                            }
                        }
                        Swatches(p.recent,p.accent,::pick)
                    }
                    Spacer(Modifier.height(8.dp))
                    HexInput(code,p.accent,p.accent in p.colors,{ raw ->
                        code = raw
                        parseHex(raw)?.let { slide(Hsl.fromRgb(it,hsl),normalize = false) }
                    },{ code = hex(p.accent) }) {
                        val favorites = if (p.accent in p.colors) p.colors - p.accent
                            else listOf(p.accent) + p.colors
                        set(p.copy(colors = favorites.distinct().take(32)))
                    }
                    ColorPicker(hsl) { slide(it) }
                    val canReset = p.accent != ACID || !valid
                    OutlinedButton({ pick(ACID) },Modifier.fillMaxWidth().heightIn(min=48.dp),
                        enabled = canReset, colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.onSurface),
                        border = BorderStroke(1.dp,if (canReset) cs.outline else cs.outlineVariant)) {
                        Glyph(R.drawable.ic_restart_alt,modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(s(R.string.restore_palette))
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Toggle(R.string.motion, p.motion) { set(p.copy(motion = it)) }
                Toggle(R.string.haptics, p.haptics) { set(p.copy(haptics = it)) }
            }
            FooterActions(R.string.cancel,R.string.save,::close,::commit,primaryEnabled = dynamic || valid)
        }
    }
}

@Composable private fun HexInput(code: String, accent: Int, favorite: Boolean,
                                 edit: (String) -> Unit, normalize: () -> Unit, star: () -> Unit) {
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    var editing by remember { mutableStateOf(false) }
    val valid = parseHex(code) != null
    val incomplete = code.removePrefix("#").let { digits ->
        digits.length < 6 && digits.all { it in "0123456789abcdefABCDEF" }
    }
    val error = !valid && (!editing || !incomplete)
    val pulse = feedback()
    val copyLabel = s(R.string.hex)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(38.dp).background(rgb(accent),CircleShape).border(1.dp,cs.outline,CircleShape))
        OutlinedTextField(code, { text -> edit(text.trim().take(24)) },
            Modifier.padding(start=6.dp).weight(1f).testTag("hex").onFocusChanged {
                if (editing && !it.isFocused && valid) normalize()
                editing = it.isFocused
            }, label = { Text(s(R.string.hex)) }, isError = error, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false,
                imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }))
        IconButton({
            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(
                ClipData.newPlainText(copyLabel,hex(accent)))
            Toast.makeText(ctx,R.string.copied_hex,Toast.LENGTH_SHORT).show()
        },enabled = valid) { Glyph(R.drawable.ic_copy,s(R.string.copy_hex)) }
        IconButton({ pulse(); star() },enabled = valid) {
            Crossfade(favorite, animationSpec = if (LocalOptions.current.motion) tween(150) else snap(),
                label = "favorite") { saved ->
                Glyph(if (saved) R.drawable.ic_star else R.drawable.ic_star_outline,
                    s(if (saved) R.string.unfavorite else R.string.favorite),
                    if (valid && saved) cs.primary else LocalContentColor.current)
            }
        }
    }
    if (error) Text(s(R.string.invalid_hex),Modifier.padding(start=4.dp,top=5.dp),
        color = cs.error,style = MaterialTheme.typography.bodySmall)
}
