@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.lab

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.dp
import app.spectra.R
import app.spectra.domain.*
import app.spectra.ui.*
import kotlinx.coroutines.*
import kotlin.math.roundToInt

private val defaults = LabSettings()
private val channels = listOf(R.string.contrast,R.string.red,R.string.green,R.string.blue)
private val rgbTracks = listOf(Color(0xFFFF5252),Color(0xFF00E676),Color(0xFF448AFF))

@Composable fun Laboratory(model: app.spectra.MainModel,catalog: Catalog, global: Int?, initial: LabSettings,
                          save: (LabSettings) -> Unit, screen: (LabSettings) -> Unit, close: () -> Unit) {
    var values by rememberSaveable { mutableStateOf(initial.levels) }
    var cells by rememberSaveable { mutableStateOf(initial.cells) }
    var custom by rememberSaveable { mutableStateOf(initial.matrix) }
    var edits by rememberSaveable { mutableStateOf(initial.edits) }
    var image by rememberSaveable { mutableIntStateOf(initial.image) }
    var selected by rememberSaveable { mutableStateOf(initial.transition) }
    var compare by rememberSaveable { mutableStateOf(false) }
    val profile = catalog.find(selected) ?: catalog.profiles.firstOrNull()
    val coefficient = remember(cells) { cells.map { LabSettings.coefficient(it) } }
    val valid = coefficient.none { it == null }
    if (compare) {
        ComparisonSheet(model,catalog,"lab",LabSettings(values,custom,if (valid) cells else initial.cells,
            selected,image,edits)) { compare=false }
        return
    }
    val matrix = remember(values,coefficient,custom,edits) {
        ColorMatrix(edits.matrix(values,if (custom && valid) coefficient.filterNotNull() else identity))
    }
    val scope = rememberCoroutineScope()
    val saturation = remember { Animatable(100f) }
    val motion = LocalOptions.current.motion
    val pulse = feedback()
    var resetKey by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf<Job?>(null) }
    fun stop() {
        playing?.cancel()
        playing = null
        scope.launch { saturation.snapTo(100f) }
    }
    fun play(value: Int) {
        if (playing != null) { stop(); return }
        playing = scope.launch(start=CoroutineStart.LAZY) {
            try {
                saturation.snapTo(if (value == 100) 0f else 100f)
                if (motion) saturation.animateTo(value.toFloat(),tween(950))
                else saturation.snapTo(value.toFloat())
            } finally {
                if (playing == coroutineContext[Job]) playing = null
            }
        }
        playing?.start()
    }
    val changed = !edits.neutral || values != defaults.levels || custom || coefficient != identity || image != 0 ||
        profile != catalog.profiles.firstOrNull() || playing != null || saturation.value != 100f
    SpectraSheet(Facet.LAB, onDismissRequest = close,sheetState = fullSheetState()) {
        val focus = LocalFocusManager.current
        val density = LocalDensity.current
        val keyboard = WindowInsets.ime.getBottom(density) > 0
        val height = LocalWindowInfo.current.containerSize.height / density.density
        val short = height < 490 || keyboard
        val pinned = !short && height >= 650 && density.fontScale <= 1.25f
        val scroll = rememberScrollState()
        val photo: @Composable () -> Unit = {
            val label = s(R.string.preview_title)
            Text(s(R.string.lab_hint),Modifier.padding(top=2.dp,bottom=8.dp),
                color = cs.onSurfaceVariant,style = MaterialTheme.typography.bodySmall)
            Preview(saturation.value.roundToInt(),global,
                Modifier.heightIn(max=if (pinned) (height - 680f).coerceIn(112f,188f).dp else 185.dp)
                    .semantics { paneTitle = label },
                extra = matrix,compact = true,
                imageIndex = image,onImageChanged = { image = it })
            Spacer(Modifier.height(6.dp))
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp).imePadding()) {
            if (!short) SheetTitle(R.string.lab,R.drawable.ic_science,Facet.LAB)
            if (pinned) photo()
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(bottom=4.dp)) {
                if (short) SheetTitle(R.string.lab,R.drawable.ic_science,Facet.LAB)
                if (!pinned) photo()
                ColorFields(values,cells,custom,coefficient,resetKey,{ values=it },{ cells=it },{ custom=it })
                MoreColors(edits) { edits=it }
                FilledTonalButton({ stop(); compare=true },Modifier.fillMaxWidth().padding(top=8.dp),
                    enabled=!custom || valid) {
                    Glyph(R.drawable.ic_compare)
                    Spacer(Modifier.width(8.dp))
                    Text(s(R.string.compare_advanced))
                }
                OutlinedButton({
                    val draft = LabSettings(values,custom,if (valid) cells else initial.cells,
                        profile?.id?.takeUnless { profile == catalog.profiles.firstOrNull() },image,edits)
                    save(draft)
                    screen(draft)
                }, Modifier.fillMaxWidth().padding(top=8.dp),enabled=!custom || valid) {
                    Glyph(R.drawable.ic_tune,modifier=Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(s(R.string.screen_open))
                }
                if (profile != null) {
                    LabTitle(R.string.transition)
                    ProfilePicker(profile,catalog.profiles) { stop(); selected = it.id }
                    FilledTonalButton({ pulse(); play(profile.value) },
                        Modifier.padding(top=8.dp).fillMaxWidth().heightIn(min=48.dp)) {
                        Glyph(if (playing == null) R.drawable.ic_play else R.drawable.ic_stop,
                            modifier=Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(s(if (playing == null) R.string.simulate else R.string.stop_transition),
                            textAlign = TextAlign.Center)
                    }
                }
            }
            FooterActions(R.string.restore,R.string.close,{
                pulse()
                stop()
                focus.clearFocus()
                resetKey++
                values = defaults.levels
                cells = defaults.cells
                custom = false
                edits = ColorEdits()
                selected = null
                image = 0
            },{
                save(LabSettings(values,custom,if (valid) cells else initial.cells,
                    profile?.id?.takeUnless { profile == catalog.profiles.firstOrNull() },image,edits))
                close()
            },secondaryEnabled=changed,primaryEnabled=!custom || valid,restore=true)
        }
    }
}

@Composable internal fun ColorFields(values: List<Int>, cells: List<String>, custom: Boolean,
    coefficient: List<Float?>, resetKey: Int, onValues: (List<Int>)->Unit,
    onCells: (List<String>)->Unit, onCustom: (Boolean)->Unit) {
    val focus = LocalFocusManager.current
    val pulse = feedback()
    channels.forEachIndexed { index, id ->
        if (index == 1) LabTitle(R.string.rgb)
        val tint = if (index == 0) cs.primary else rgbTracks[index-1]
        Channel(s(id),values[index],tint,resetKey) { n ->
            onValues(values.toMutableList().apply { set(index,n) })
        }
    }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth().heightIn(min=52.dp).toggleable(custom,role = Role.Switch) {
        focus.clearFocus()
        pulse()
        onCustom(it)
    },verticalAlignment=Alignment.CenterVertically) {
        Text(s(R.string.matrix),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
        Switch(custom,null)
    }
    Reveal(custom) {
        Text(s(R.string.rgb_hint),style = MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
        MatrixFields(cells,coefficient) { onCells(it) }
        OutlinedButton({ focus.clearFocus(); onCells(defaults.cells) },
            Modifier.fillMaxWidth().padding(top=8.dp),enabled=coefficient != identity) {
            Glyph(R.drawable.ic_restart_alt,modifier=Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(s(R.string.reset_matrix))
        }
    }
}

@Composable private fun LabTitle(label: Int) {
    if (expressive) Section(label,Modifier.padding(vertical=4.dp))
    else Text(s(label),Modifier.padding(top=8.dp,bottom=4.dp),style = MaterialTheme.typography.titleMedium)
}

@Composable private fun Channel(title: String, value: Int, tint: Color, reset: Int, change: (Int) -> Unit) {
    val wide = windowWidthDp() >= 350 && LocalDensity.current.fontScale <= 1.1f
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(title,if (wide) Modifier.width(88.dp) else Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium)
        if (wide) FactorSlider(title,value,tint,Modifier.weight(1f),reset,change=change)
        InlineValue(title,value,Scale.FACTOR,cs.onSurface,change)
    }
    if (!wide) FactorSlider(title,value,tint,Modifier.fillMaxWidth(),reset,change=change)
}

@Composable private fun MatrixFields(cells: List<String>, numbers: List<Float?>, change: (List<String>) -> Unit) {
    val focus = LocalFocusManager.current
    repeat(3) { row ->
        Row(Modifier.fillMaxWidth().padding(top=8.dp),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(3) { col ->
                val index = row * 3 + col
                val label = s(R.string.coefficient,row+1,col+1)
                OutlinedTextField(cells[index], { v ->
                    if (v.length <= 6) change(cells.toMutableList().apply { set(index,v) })
                },Modifier.weight(1f).semantics { contentDescription = label },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(textAlign=TextAlign.Center,
                        fontFeatureSettings="tnum"),
                    keyboardOptions = KeyboardOptions(keyboardType=KeyboardType.Ascii,autoCorrectEnabled=false,
                        imeAction = if (index == 8) ImeAction.Done else ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Next) },
                        onDone = { focus.clearFocus() }),
                    isError = numbers[index] == null,singleLine = true)
            }
        }
    }
}

@Composable private fun ProfilePicker(current: Profile, profiles: List<Profile>, onPick: (Profile) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val description = s(R.string.choose)
    Box {
        Surface(onClick = { menu = true },color = cs.surfaceContainerHigh,shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = description }) {
            Row(Modifier.padding(horizontal=14.dp,vertical=9.dp),verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                ProfileIcon(current)
                Text(current.title(),Modifier.weight(1f),maxLines=2,overflow=TextOverflow.Ellipsis)
                Text(factor(current.value),color=cs.onSurfaceVariant,
                    style=MaterialTheme.typography.labelLarge.copy(fontFeatureSettings="tnum"))
                Glyph(R.drawable.ic_expand_more,tint=cs.onSurfaceVariant)
            }
        }
        SpectraMenu(menu,{ menu=false }) {
            profiles.forEach { p ->
                SpectraItem(chosen=current==p,text = { Text(p.title() + "  ·  " + factor(p.value),maxLines=2,overflow=TextOverflow.Ellipsis) },
                    leadingIcon = { ProfileIcon(p) },onClick = { menu=false; onPick(p) },
                    modifier = Modifier.semantics { selected = current == p },
                    trailingIcon = if (current == p) ({ Glyph(R.drawable.ic_check,tint=cs.primary) }) else null)
            }
        }
    }
}

@Composable private fun ProfileIcon(profile: Profile) {
    if (expressive) ProfileMark(profile,36)
    else Box(Modifier.size(34.dp).background(rgb(profile.color),CircleShape),contentAlignment = Alignment.Center) {
        Glyph(profile.symbol.icon,tint=ink(rgb(profile.color)),modifier=Modifier.size(20.dp))
    }
}
