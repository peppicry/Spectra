@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.lab

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spectra.MainModel
import app.spectra.R
import app.spectra.domain.*
import app.spectra.system.Adjustment
import app.spectra.ui.*
import kotlinx.coroutines.*
import java.util.UUID
import kotlin.math.roundToInt

@Composable
internal fun ComparisonSheet(model: MainModel,catalog: Catalog,initial: String,lab: LabSettings?=null,close: () -> Unit) {
    val context = LocalContext.current
    val display by model.display.collectAsStateWithLifecycle()
    val paused by model.app.controller.paused.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var captured by remember { mutableStateOf<Adjustment?>(null) }
    var reading by remember { mutableStateOf(display.connection.online) }
    LaunchedEffect(model) {
        if (reading && display.trialSeconds==0 && model.app.controller.inspect())
            captured=Adjustment.from(model.display.value.connection)
        reading=false
    }
    val reference = captured
    val start = remember(reference) { Reference(reference?.value ?: 100,reference?.tuning ?: Tuning()) }
    val local = Profile("lab",s(R.string.lab),start.value,tuning=lab?.asTuning() ?: start.tuning)
    val plain = Profile("reference",s(R.string.preset0),100,tuning=Tuning())
    val current = Profile("start",s(R.string.compare_current),start.value,tuning=start.tuning)
    var converted by remember { mutableStateOf<Profile?>(null) }
    val choices = listOfNotNull(converted,local.takeIf { lab!=null }) + catalog.profiles
    val default = choices.find { it.id==initial } ?: choices.find { it.symbol==Symbol.VIVID } ?: choices.firstOrNull() ?: plain
    var targetId by rememberSaveable { mutableStateOf(default.id) }
    var leftId by rememberSaveable { mutableStateOf(plain.id) }
    val target = choices.find { it.id==targetId } ?: default
    val leftChoices = listOf(plain,current) + choices
    val left = leftChoices.find { it.id==leftId } ?: plain
    val title = target.title()
    var intensity by rememberSaveable { mutableIntStateOf(100) }
    val mix = remember(start,target,intensity) { start.mix(target,intensity) }
    val copyName = s(R.string.copy_name,title.take(42)+" "+intensity+"%").take(60)
    val tuning = mix.tuning ?: start.tuning
    var fraction by rememberSaveable { mutableFloatStateOf(.5f) }
    var mark by rememberSaveable { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(lab != null) }
    var grade by remember { mutableStateOf(Grade()) }
    var cube by remember { mutableStateOf<LoadedCube?>(null) }
    var index by rememberSaveable { mutableIntStateOf(lab?.image?.coerceIn(pictures.indices) ?: 0) }
    var photo by rememberSaveable { mutableStateOf<Uri?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    var sample by remember { mutableStateOf<Sample?>(null) }
    var picking by remember { mutableIntStateOf(0) }
    var sending by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) photo=it }
    LaunchedEffect(index,photo) {
        sample=null
        val source=photo
        try {
            sample=withContext(Dispatchers.IO) { loadSample(context,index,source) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { photo=null; error=R.string.compare_photo_error }
    }
    val a = proof(sample,Reference(left.value,left.tuning ?: start.tuning),Grade(),false)
    val b = proof(sample,Reference(mix.value,tuning),grade,mark)
    val active = display.trialSeconds>0
    val tag = s(R.string.compare_right)
    val pulse = feedback()
    val shell = display.colors.shellMax
    val matrix = display.colors.matrix
    val stale = reference != null && reference != Adjustment.from(display.connection)
    val needsMatrix = tuning != start.tuning
    val inRange = mix.value <= (shell ?: 200)
    val safe = tuning.readable(DisplayBase(mix.value,reference?.base?.dim ?: 1f))
    val valid = reference!=null && !stale && display.connection.usable && !paused && !display.applying &&
        !sending && grade.clear && inRange
    val trial = matrix && (mix.value != start.value || needsMatrix)
    fun dismiss() {
        if (sending || active) model.endTrial(false)
        close()
    }
    fun reset() {
        intensity=100; fraction=.5f; mark=false; leftId=plain.id; targetId=default.id
        grade=Grade(); cube=null; converted=null; error=null; advanced=lab!=null
    }
    fun submit(onlySaturation: Boolean = false) {
        if (!valid) return
        sending=true
        error=null
        scope.launch {
            try {
                if (trial && !onlySaturation) {
                    model.previewMix(tuning,mix.value,reference).join()
                    if (model.display.value.trialSeconds == 0) error=app.spectra.problemMessage(model.display.value.issue)
                } else {
                    val ok = withContext(Dispatchers.IO + NonCancellable) {
                        model.app.controller.apply(mix.value,expected=start.value,expectedColors=start.tuning,
                            guard={ Adjustment.from(model.display.value.connection)==reference })
                    }
                    if (ok) { model.notices.tryEmit(R.string.applied); close() }
                    else error=app.spectra.problemMessage(model.display.value.issue)
                }
            } finally { sending=false }
        }
    }
    val photoView: @Composable (Modifier)->Unit = { modifier ->
        PhotoSplit(a,b,fraction,{ fraction=it },left.title(),title,{ picking=1 },{ picking=2 },
            display.identified,photo!=null,modifier)
    }
    SpectraSheet(Facet.LAB, onDismissRequest=::dismiss,sheetState=fullSheetState()) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
            val pin = maxHeight>=560.dp && LocalDensity.current.fontScale<1.6f
            val h = (maxHeight*.30f).coerceIn(145.dp,260.dp)
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(bottom=12.dp),verticalAlignment=Alignment.CenterVertically) {
                    if (expressive) SheetTitle(R.string.compare_profiles,R.drawable.ic_compare,Facet.LAB,Modifier.weight(1f))
                    else Text(s(R.string.compare_profiles),Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    Action(R.drawable.ic_close,R.string.close) { dismiss() }
                }
                if (active) {
                    Text(s(R.string.trial_note,display.trialSeconds),color=cs.primary,style=MaterialTheme.typography.titleMedium)
                    val original = proof(sample,Reference(100,Tuning()),Grade(),false)
                    Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
                        original?.let { Image(it.bitmap,null,Modifier.fillMaxSize()) }
                    }
                    FooterActions(R.string.cancel,R.string.keep_screen,::dismiss,{
                        sending=true
                        scope.launch { model.endTrial(true).join(); sending=false; close() }
                    },secondaryEnabled=!sending,primaryEnabled=!sending && !display.applying)
                    return@Column
                }
                if (pin) photoView(Modifier.fillMaxWidth().height(h))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top=8.dp),
                    verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    if (!pin) photoView(Modifier.fillMaxWidth().height(192.dp))
                    Text(s(R.string.compare_left),color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        var menu by remember { mutableStateOf(false) }
                        Box(Modifier.weight(1f)) {
                            OutlinedButton({ menu=true },Modifier.fillMaxWidth().heightIn(min=48.dp),
                                contentPadding=PaddingValues(horizontal=10.dp)) {
                                Text(s(if (photo==null) names[index] else R.string.compare_photo_name),
                                    Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
                                Glyph(R.drawable.ic_expand_more,modifier=Modifier.size(18.dp))
                            }
                            SpectraMenu(menu,{menu=false}) {
                                pictures.indices.forEach { i ->
                                    SpectraItem({ Text(s(names[i])) },{ menu=false; photo=null; error=null; index=i },
                                        chosen=photo==null && i==index,icon=R.drawable.ic_photo_library)
                                }
                            }
                        }
                        Button({ error=null; picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            Modifier.weight(1.15f).heightIn(min=48.dp),contentPadding=PaddingValues(horizontal=8.dp)) {
                            Glyph(R.drawable.ic_photo_library,modifier=Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(s(R.string.compare_photo))
                        }
                    }
                    if (error != null) Text(s(error!!),color=cs.error,style=MaterialTheme.typography.bodySmall)
                    Panel {
                        Column(Modifier.padding(horizontal=14.dp,vertical=10.dp)) {
                            val quick = (listOf(target)+listOf(Symbol.VIVID,Symbol.CINEMA,Symbol.READ).mapNotNull { icon ->
                                choices.firstOrNull { it.symbol==icon }
                            }+choices).distinctBy { it.id }.take(3)
                            val sorted = choices.filter { it in quick }.ifEmpty { quick }
                            if (sorted.size>1) SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                                sorted.forEachIndexed { i,p ->
                                    SegmentedButton(selected=p==target,onClick={ pulse(); targetId=p.id },
                                        shape=SegmentedButtonDefaults.itemShape(i,sorted.size),icon={},
                                        contentPadding=PaddingValues(horizontal=4.dp,vertical=8.dp)) {
                                        Text(p.title(),maxLines=1,overflow=TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text(tag,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                                var edit by remember { mutableStateOf(false) }
                                TextButton({ edit=true }) {
                                    Text("$intensity%",style=MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings="tnum"))
                                }
                                if (edit) PreciseDialog(tag,intensity,Scale.RELATIVE,{ edit=false }) { intensity=it }
                            }
                            Slider(controlledSlider(intensity.toFloat(),100f),{ intensity=it.roundToInt() },
                                Modifier.fillMaxWidth().testTag("compareIntensity").semantics { contentDescription=tag })
                            FlowRow(horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                                Text(s(R.string.saturation)+"  "+factor(mix.value),style=MaterialTheme.typography.bodyMedium)
                                Text(s(R.string.contrast)+"  "+factor(tuning.levels.first()),style=MaterialTheme.typography.bodyMedium)
                            }
                            Row(Modifier.fillMaxWidth().heightIn(min=56.dp).clickable { mark=!mark },
                                verticalAlignment=Alignment.CenterVertically) {
                                Text(s(R.string.compare_detail),Modifier.weight(1f))
                                SpectraSwitch(mark,{ mark=it })
                            }
                            if (b!=null) {
                                FlowRow(horizontalArrangement=Arrangement.spacedBy(18.dp)) {
                                    listOf(R.string.compare_dark to b.dark,R.string.compare_light to b.bright)
                                        .forEachIndexed { i,(id,n) ->
                                            Row(verticalAlignment=Alignment.CenterVertically) {
                                                Box(Modifier.size(10.dp).background(if (i==0) Color(0xff00f5ff) else Color(0xffff5298),
                                                    if (i==0) CircleShape else androidx.compose.ui.graphics.RectangleShape))
                                                Spacer(Modifier.width(5.dp))
                                                Text(s(id)+"  "+String.format(LocalConfiguration.current.locales[0],"%.1f%%",n),
                                                    style=MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                }
                            }
                            Reveal(mark) {
                                Text(s(R.string.compare_help),Modifier.padding(top=8.dp),style=MaterialTheme.typography.bodySmall,
                                    color=cs.onSurfaceVariant)
                            }
                            TextButton({ advanced=!advanced },Modifier.fillMaxWidth()) {
                                Text(s(R.string.compare_advanced))
                                Glyph(if (advanced) R.drawable.ic_collapse else R.drawable.ic_expand_more)
                            }
                            Reveal(advanced) {
                                val name = s(R.string.cube_matrix)
                                GradeControls(grade,cube,{ grade=it },{ cube=it; grade=grade.copy(cube=it?.data) }) {
                                    converted=Profile("converted",name,100,tuning=it)
                                    targetId="converted"; intensity=100; grade=Grade(); cube=null; advanced=false
                                }
                            }
                            OutlinedButton(::reset,Modifier.fillMaxWidth(),enabled=mark || fraction!=.5f || intensity!=100 ||
                                target!=default || left!=plain || !grade.clear || converted!=null) {
                                Glyph(R.drawable.ic_restart_alt,modifier=Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(s(R.string.compare_reset))
                            }
                        }
                    }
                    val hint = when {
                        !grade.clear && !advanced -> s(R.string.compare_advanced_note)
                        paused -> s(R.string.paused_hold)
                        reading -> s(R.string.access_check)
                        reference==null -> s(R.string.compare_unavailable)
                        stale -> s(R.string.compare_stale)
                        shell!=null -> s(R.string.compare_limits,factor(shell))
                        !safe -> s(R.string.unsafe_tuning)
                        !matrix && needsMatrix -> s(R.string.matrix_needed)
                        else -> null
                    }
                    if (hint!=null) Text(hint,style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
                }
                if (sending) LinearProgressIndicator(Modifier.fillMaxWidth())
                val partial = !matrix && needsMatrix
                FooterActions(R.string.compare_save,when {
                    partial -> R.string.compare_sat
                    trial -> R.string.screen_trial
                    else -> R.string.apply
                },{
                    val copy=mix.copy(id=UUID.randomUUID().toString(),favorite=false,name=copyName)
                    model.app.launchIO {
                        model.app.repo.catalog { c ->
                            require(c.profiles.size < app.spectra.data.Json.MAX_PROFILES)
                            c.copy(profiles=c.profiles+copy)
                        }
                        model.notices.tryEmit(R.string.profile_added)
                    }
                    close()
                },{ submit(partial) },secondaryEnabled=grade.clear && !sending && !reading,
                    primaryEnabled=valid && (partial || safe) && (trial || mix.value!=start.value))
            }
        }
    }
    if (picking!=0) {
        val options=if (picking==1) leftChoices else choices
        SpectraDialog(facet=Facet.LAB,icon=R.drawable.ic_compare,
        onDismissRequest={ picking=0 },title={ Text(s(R.string.compare_more)) },
            text={
                androidx.compose.foundation.lazy.LazyColumn {
                    items(options.size) { i ->
                        val p=options[i]
                        val selected=p==if (picking==1) left else target
                        Row(Modifier.fillMaxWidth().clickable {
                            if (picking==1) leftId=p.id else targetId=p.id
                            picking=0
                        }.padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            Glyph(p.symbol.icon,tint=legible(rgb(p.color),cs.surfaceContainer,3f))
                            Text(p.title(),Modifier.weight(1f))
                            Text(factor(p.value))
                            RadioButton(selected,null)
                        }
                    }
                }
            },confirmButton={ TextButton({picking=0}) { Text(s(R.string.close)) } })
    }
}
