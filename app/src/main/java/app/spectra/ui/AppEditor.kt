@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spectra.MainModel
import app.spectra.R
import app.spectra.data.Json
import app.spectra.data.Records
import app.spectra.domain.*
import app.spectra.system.Adjustment
import app.spectra.system.ColorStatus
import app.spectra.system.DisplayState
import kotlinx.coroutines.*
import org.json.JSONObject

private val linkSaver = Saver<Link,String>(
    save = { Json.link(it).toString() }, restore = { Json.link(JSONObject(it)) })

internal data class EditorAccess(val demo: Boolean, val max: Int?, val matrix: Boolean) {
    companion object {
        fun from(display: DisplayState, mode: Access): EditorAccess {
            if (mode == Access.DEMO) return EditorAccess(true,200,true)
            val conn = display.connection
            if (conn.local || !conn.online || !conn.usable || conn.write == Write.REFUSED)
                return EditorAccess(false,null,false)
            val colors = display.colors
            return EditorAccess(false,if (colors.relative) colors.shellMax else 200,colors.matrix)
        }
    }
}

@Composable
internal fun AppEditor(model: MainModel, records: Records, pkg: String, names: Map<String,String>,
                       icon: ImageBitmap?, close: () -> Unit) {
    SpectraSheet(Facet.AUTOMATION,close,fullSheetState()) {
        AppEditorPanel(model,records,pkg,names,icon,close)
    }
}

@Composable
internal fun AppEditorPanel(model: MainModel, records: Records, pkg: String, names: Map<String,String>,
                            icon: ImageBitmap?, close: () -> Unit) {
    val display by model.display.collectAsStateWithLifecycle()
    val paused by model.app.controller.paused.collectAsStateWithLifecycle()
    val catalog = records.catalog
    val original = catalog.links[pkg] ?: Link()
    var rule by rememberSaveable(pkg,stateSaver=linkSaver) { mutableStateOf(original) }
    var tab by rememberSaveable(pkg) { mutableIntStateOf(0) }
    var variant by rememberSaveable(pkg) { mutableStateOf(Variant.BASE) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<List<AppColors>>(emptyList()) }
    var index by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val title = names[pkg] ?: pkg
    val label = s(R.string.rule_enabled,title)
    val profile = catalog.find(rule.profile)
    val access = EditorAccess.from(display,records.prefs.access)
    val initial = remember(pkg,access) {
        AppColors(display.current ?: 100,display.colors.tuning)
    }
    // Previously saved or imported colors may need approval on this device.
    val unconfirmed by produceState<List<Variant>?>(null,original,catalog.find(original.profile),initial,access) {
        value = if (access.demo || !access.matrix || original.empty || !original.enabled) null else
            withContext(Dispatchers.IO) {
                original.variants().firstOrNull {
                    val colors = original.resolve(catalog.find(original.profile),initial,it)
                    !model.app.journal.approved(colors.tuning.effective())
                }
            }
    }
    val untested = unconfirmed != null
    val pulse = feedback()
    val testing = display.trialSeconds > 0
    val review = pending.isNotEmpty()
    val short = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.toDp() < 490.dp || fontScale > 1.45f
    }
    val canSave = !busy && (rule!=original || untested)
    val canWrite = !busy && !testing && !display.applying && !paused
    val tabs = listOf(R.string.profiles,R.string.rule_custom,R.string.rule_auto)
    fun dismiss() {
        if (review) model.cancelTrialOnStop()
        close()
    }
    fun change(next: Link) { rule=next; error=0 }
    fun commit() {
        busy=true
        scope.launch {
            try {
                model.app.repo.catalog { c ->
                    require(rule.profile == null || c.find(rule.profile) == profile)
                    c.setLink(pkg,rule)
                }
                close()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error=R.string.error_data }
            finally { busy=false }
        }
    }
    fun save() {
        error=0
        if (!rule.empty && pkg !in catalog.links && catalog.links.size >= Json.MAX_LINKS) {
            error=R.string.rules_full
            return
        }
        if (!access.matrix || access.demo || !rule.enabled || rule.empty) { commit(); return }
        val choices = rule.variants().map {
            val resolved = rule.resolve(profile,initial,it)
            resolved.copy(tuning=resolved.tuning.effective())
        }.distinct()
        val base = display.colors.base ?: run { error=R.string.rule_unavailable; return }
        if (choices.any { !it.tuning.readable(base) || !it.tuning.readable(base.copy(saturation=it.value)) }) {
            error=R.string.rule_unsafe
            return
        }
        busy=true
        scope.launch {
            pending = withContext(Dispatchers.IO) {
                choices.distinctBy { it.tuning }.filterNot { model.app.journal.approved(it.tuning) }
            }
            index=0
            busy=false
            if (pending.isEmpty()) commit()
        }
    }
    fun test(choice: AppColors) {
        val reference = Adjustment.from(display.connection) ?: return
        busy=true
        scope.launch {
            model.previewMix(choice.tuning,choice.value,reference).join()
            if (model.display.value.trialSeconds == 0) error=R.string.review_tuning
            busy=false
        }
    }
    fun finish(accept: Boolean) {
        busy=true
        scope.launch {
            if (testing) model.endTrial(accept,restoreAfterApproval=true).join()
            busy=false
            if (!accept || !testing) { pending=emptyList(); return@launch }
            val result = model.display.value
            if (result.issue != Problem.NONE || result.trialSeconds > 0 ||
                !model.app.journal.approved(pending[index].tuning)) {
                error=R.string.review_tuning
                pending=emptyList()
            } else if (index == pending.lastIndex) {
                pending=emptyList()
                commit()
            } else index++
        }
    }
    val activeReview by rememberUpdatedState(review)
    DisposableEffect(model,pkg) {
        onDispose { if (activeReview) model.cancelTrialOnStop() }
    }

    Column(Modifier.fillMaxWidth().fillMaxHeight(.96f).imePadding().padding(horizontal=16.dp)
        .testTag("appEditor")) {
        catalog.groupFor(pkg)?.let { group ->
            val name = catalog.find(group.profile)?.title()
            val info = when {
                !rule.empty -> s(R.string.own_rule)
                !group.enabled || pkg in group.muted -> s(R.string.group_idle)
                else -> name
            }
            Text(listOfNotNull(s(R.string.member_of, group.name),info).joinToString(" · "),
                style=MaterialTheme.typography.labelMedium,color=cs.primary)
        }
        Row(Modifier.fillMaxWidth().heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            if (icon != null) Image(icon,null,Modifier.size(42.dp))
            else Glyph(R.drawable.ic_apps,modifier=Modifier.size(32.dp))
            Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,
                maxLines=if (short) 1 else 2,overflow=TextOverflow.Ellipsis)
            SpectraSwitch(!rule.empty && rule.enabled,{ change(rule.copy(enabled=it)) },
                Modifier.testTag("appEnabled").semantics { contentDescription=label },
                enabled=!rule.empty && !busy && !review)
        }
        if (review) {
            val choice = pending[index]
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical=10.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text(s(R.string.rule_review,index+1,pending.size),style=MaterialTheme.typography.titleMedium)
                if (!testing) RulePreview(choice,display.current)
                Text(s(R.string.screen_summary,*choice.tuning.levels.map { factor(it) }.toTypedArray()),
                    style=detailStyle)
                Text(if (testing) s(R.string.trial_note,display.trialSeconds) else s(R.string.rule_verify))
                if (error != 0) Text(s(error),color=cs.error)
            }
            FooterActions(R.string.cancel,if (testing) R.string.rule_approve else R.string.screen_trial,
                { finish(false) },{ if (testing) finish(true) else test(choice) },
                secondaryEnabled=!busy,primaryEnabled=!busy && !display.applying && !paused && access.matrix)
        } else {
            val provider = rememberSaveableStateHolder()
            EditorTabs(tabs,tab,!busy) { pulse(); tab=it }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                provider.SaveableStateProvider(tab) {
                    when (tab) {
                        0 -> BaseProfiles(catalog,rule,display.colors,access,canWrite,pkg,model,::change)
                        1 -> RuleColors(rule,profile,initial,access,variant,{ variant=it },::change)
                        else -> RuleAutomation(rule,pkg,names,catalog,::change) {
                            variant=it
                            tab=1
                        }
                    }
                }
            }
            if (error != 0) Text(s(error),style=detailStyle,color=cs.error)
            else if (!original.empty && original.enabled && rule==original && !access.demo) {
                val layers = unconfirmed?.filterNot { it == Variant.BASE }.orEmpty()
                val reason = when {
                    paused -> s(R.string.automation_held)
                    access.max == null -> s(R.string.decision_access)
                    untested && layers.isNotEmpty() -> s(R.string.rule_check_variant,
                        layers.map { s(it.title) }.joinToString(" · "))
                    untested -> s(R.string.rule_limit_test)
                    tab == 0 && profile != null && profile.value > access.max &&
                        original.variants().any { original.resolve(profile,initial,it).value > access.max } ->
                        s(R.string.rule_over_limit,factor(access.max))
                    else -> null
                }
                if (reason != null) Text(reason,style=detailStyle,color=cs.onSurfaceVariant)
            }
            if (short) Row(Modifier.fillMaxWidth().padding(vertical=3.dp),
                horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                OutlinedButton(::dismiss,Modifier.weight(1f).testTag("secondaryFooter")) { Text(s(R.string.cancel)) }
                Button(::save,Modifier.weight(1f).testTag("primaryFooter"),enabled=canSave) {
                    Text(s(R.string.save))
                }
            } else FooterActions(R.string.cancel,R.string.save,::dismiss,::save,
                primaryEnabled=canSave,secondaryEnabled=!busy)
        }
    }
}

@Composable
private fun EditorTabs(tabs: List<Int>, selected: Int, enabled: Boolean, select: (Int) -> Unit) {
    val labels = tabs.map { s(it) }
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val style = MaterialTheme.typography.titleSmall
    val width = remember(labels,measurer,style) { labels.maxOf { measurer.measure(it,style).size.width } }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val content: @Composable () -> Unit = {
            labels.forEachIndexed { index, text ->
                Tab(selected=selected==index,onClick={ select(index) },enabled=enabled,
                    selectedContentColor=cs.primary,unselectedContentColor=cs.onSurfaceVariant,
                    modifier=Modifier.testTag("ruleTab$index"),text={ Text(text,style=style,maxLines=1) })
            }
        }
        val fits = with(LocalDensity.current) { width.toDp() + 34.dp <= maxWidth / labels.size }
        if (fits) PrimaryTabRow(selected,containerColor=Color.Transparent,divider={},tabs=content)
        else PrimaryScrollableTabRow(selected,edgePadding=0.dp,containerColor=Color.Transparent,
            divider={},tabs=content)
    }
}

@Composable
private fun BaseProfiles(catalog: Catalog, rule: Link, colors: ColorStatus, access: EditorAccess, writable: Boolean,
                         pkg: String, model: MainModel, change: (Link) -> Unit) {
    val pulse = feedback()
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(vertical=10.dp),
        verticalArrangement=Arrangement.spacedBy(if (expressive) 7.dp else 2.dp)) {
        if (colors.perApp && !access.demo) item {
            val actual = colors.layers[pkg] ?: 100
            var value by rememberSaveable(actual) { mutableIntStateOf(actual) }
            var open by rememberSaveable { mutableStateOf(actual != 100) }
            app.spectra.lab.Group(R.string.layer_title,"$actual%",actual != 100,open,{open=!open}) {
                app.spectra.lab.Adjustment(R.string.saturation,value,Scale.RELATIVE) { value=it }
                Text(s(R.string.layer_hint,100),style=detailStyle)
                FooterActions(R.string.restore,R.string.apply,{value=100},{model.setLayer(pkg,value)},
                    secondaryEnabled=value!=100,primaryEnabled=value!=actual && writable,restore=true)
            }
        }
        if (colors.perApp && !access.demo) item {
            Text(s(R.string.rule_whole),Modifier.padding(8.dp),style=detailStyle,color=cs.onSurfaceVariant)
        }
        item {
            val selected = rule.profile == null
            ListItem(content={ Text(s(R.string.no_link),style=controlTitle) },
                leadingContent={ Glyph(R.drawable.ic_remove,tint=cs.onSurfaceVariant) },
                trailingContent={ if (selected) Glyph(R.drawable.ic_check,tint=cs.primary) },
                colors=ListItemDefaults.colors(containerColor=if (selected) cs.surfaceContainerHigh else Color.Transparent),
                modifier=Modifier.clip(MaterialTheme.shapes.large).semantics { this.selected=selected }
                    .clickable { pulse(); change(rule.copy(profile=null)) })
        }
        items(catalog.profiles,key={ it.id }) { p ->
            val selected = rule.profile == p.id
            val overLimit = access.max != null && p.value > access.max
            val t = if (expressive) profileTones(rgb(p.color)) else null
            ListItem(content = { Text(p.title(),style=controlTitle) }, supportingContent = {
                Text(if (overLimit) s(R.string.rule_over_limit,factor(requireNotNull(access.max))) else factor(p.value),
                    style=if (expressive) detailStyle else LocalTextStyle.current)
            },leadingContent = { if (expressive) ProfileMark(p,40)
                else Glyph(p.symbol.icon,tint = legible(rgb(p.color),cs.surface)) },
                trailingContent = { if (selected) Glyph(R.drawable.ic_check,tint=legible(rgb(p.color),t?.surface ?: cs.surface)) },
                colors = if (t==null) ListItemDefaults.colors() else ListItemDefaults.colors(
                    containerColor=if (selected) t.surface else lerp(cs.surfaceContainer,t.surface,.48f)),
                modifier = Modifier.clip(MaterialTheme.shapes.large).semantics { this.selected=selected }
                    .clickable(enabled=!overLimit) { pulse(); change(rule.copy(profile=p.id)) })
        }
    }
}
