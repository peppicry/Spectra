@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.ui

import android.content.*
import android.content.pm.ApplicationInfo
import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.*
import app.spectra.MainModel
import app.spectra.R
import app.spectra.data.Records
import app.spectra.domain.*
import app.spectra.system.FocusService
import kotlinx.coroutines.*

private data class Installed(val pkg: String, val name: String, val system: Boolean)

@Suppress("DEPRECATION")
private fun loadApps(ctx: Context): List<Installed> {
    val pm = ctx.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent,0).distinctBy { it.activityInfo.packageName }
        .map { app ->
            val info = app.activityInfo.applicationInfo
            Installed(info.packageName, app.loadLabel(pm).toString(),
                info.flags and ApplicationInfo.FLAG_SYSTEM != 0)
        }.sortedBy { it.name.lowercase() }
}

@Composable
fun AutomationPanel(model: MainModel, prefs: Preferences) {
    val ctx = LocalContext.current
    val enabled by FocusService.connected.collectAsStateWithLifecycle()
    val display by model.display.collectAsStateWithLifecycle()
    val ready = display.connection.online && display.identified != null &&
        display.connection.write != Write.REFUSED
    Panel {
        Toggle(R.string.enable_automation,prefs.automation,
            if (prefs.automation && ready) s(if (enabled) R.string.service_ready else R.string.service_required) else null) { on ->
            model.save { it.copy(automation = on) }
        }
        if (prefs.automation) {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!enabled && ready) {
                    Text(s(R.string.automation_description),style = MaterialTheme.typography.bodyMedium)
                    FilledTonalButton({
                        runCatching { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                            .onFailure { model.notices.tryEmit(R.string.settings_missing) }
                    }) { Text(s(R.string.accessibility)) }
                }
                if (!ready)
                    Text(s(R.string.read_required), style = MaterialTheme.typography.bodyMedium, color = cs.error)
                Text(s(R.string.global_warning),style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun Apps(model: MainModel, data: Records, assigning: String?, finishAssign: () -> Unit) {
    val ctx = LocalContext.current
    val display by model.display.collectAsStateWithLifecycle()
    val colors = display.colors
    var reload by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { reload++; onPauseOrDispose { } }
    val apps by produceState<List<Installed>?>(null,reload) {
        value = withContext(Dispatchers.IO) { loadApps(ctx) }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var configured by rememberSaveable { mutableStateOf(false) }
    var system by rememberSaveable { mutableStateOf(false) }
    var pkg by rememberSaveable { mutableStateOf<String?>(null) }
    val catalog = data.catalog
    val forced = catalog.find(assigning)
    val rows = remember(apps,query,configured,system,catalog.links,colors.layers) {
        apps.orEmpty().filter {
            val assigned = it.pkg in catalog.links || it.pkg in colors.layers
            (system || !it.system || assigned) && (!configured || assigned) &&
                (it.name.contains(query.trim(),true) || it.pkg.contains(query.trim(),true))
        }
    }
    fun associate(key: String, id: String?) {
        model.profiles { c ->
            c.copy(links = if (id == null) c.links - key else c.links + (key to Link(id)))
        }
    }
    val scroll = rememberLazyListState()
    LaunchedEffect(query,configured,system) { if (scroll.firstVisibleItemIndex > 0) scroll.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { AutomationPanel(model,data.prefs) }
        item {
            Column(Modifier.fillMaxWidth().padding(top=6.dp,bottom=4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (forced != null) InputChip(true,finishAssign,
                    label = { Text(s(R.string.assign_to,forced.title())) }, trailingIcon = {
                        Glyph(R.drawable.ic_close,s(R.string.close)) })
                OutlinedTextField(query,{ query = it }, Modifier.fillMaxWidth(),shape=CircleShape,
                    colors=OutlinedTextFieldDefaults.colors(unfocusedContainerColor=cs.surfaceContainer,
                        unfocusedBorderColor=cs.outlineVariant,focusedContainerColor=cs.surface),
                    label = { Text(s(R.string.search)) }, singleLine = true,
                    leadingIcon = { Glyph(R.drawable.ic_search) },
                    trailingIcon = if (query.isNotEmpty()) ({ Action(R.drawable.ic_close,R.string.close) { query = "" } }) else null)
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(10.dp),
                    itemVerticalAlignment = Alignment.CenterVertically) {
                    SingleChoiceSegmentedButtonRow {
                        listOf(R.string.all_apps,R.string.configured).forEachIndexed { index, label ->
                            SegmentedButton(selected = configured == (index == 1), onClick = { configured = index == 1 },
                                colors=selectionColors(),
                                shape = if (expressive) actionShape(index==0) else SegmentedButtonDefaults.itemShape(index,2)) {
                                Text(s(label))
                            }
                        }
                    }
                    FilterChip(system,{ system = !system },{ Text(s(R.string.show_system)) },
                        shape=CircleShape,leadingIcon = if (system) ({
                            Glyph(R.drawable.ic_check,modifier=Modifier.size(18.dp))
                        }) else null)
                }
            }
        }
        if (apps == null) item { LoadingBar() }
        else if (rows.isEmpty()) item { EmptyNotice(R.string.no_apps,R.drawable.ic_search) }
        items(rows, key = { it.pkg }) { row ->
            val link = catalog.links[row.pkg]
            val layer = colors.layers[row.pkg]
            val profile = catalog.find(link?.profile)
            val rowColor = when {
                link == null && layer == null -> if (expressive) cs.surfaceContainer else Color.Transparent
                expressive -> lerp(cs.surfaceContainer,profile?.let { rgb(it.color) } ?: cs.primary,.09f)
                else -> cs.surfaceContainer
            }
            val bitmap by produceState<ImageBitmap?>(null,row.pkg) {
                value = withContext(Dispatchers.IO) { runCatching {
                    ctx.packageManager.getApplicationIcon(row.pkg).toBitmap(108,108).asImageBitmap()
                }.getOrNull() }
            }
            ListItem(content = { Text(row.name) }, supportingContent = {
                Column {
                    Text(row.pkg,style = MaterialTheme.typography.bodySmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                    if (layer != null) Text(s(R.string.saturation)+" · "+layer+"%",
                        style = MaterialTheme.typography.labelLarge,color=cs.primary)
                    if (profile != null) Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Glyph(profile.symbol.icon,tint=legible(rgb(profile.color),rowColor,3f),
                            modifier=Modifier.size(16.dp))
                        Text(profile.title(),Modifier.weight(1f,false),maxLines=if (expressive) Int.MAX_VALUE else 1,
                            overflow=TextOverflow.Ellipsis,
                            color=if (expressive) legible(if (link?.enabled == true) cs.primary else cs.onSurfaceVariant,rowColor)
                                else if (link?.enabled == true) cs.primary else cs.onSurfaceVariant,
                            style=MaterialTheme.typography.labelLarge)
                        Text(factor(profile.value),style=MaterialTheme.typography.labelMedium)
                    }
                }
            }, leadingContent = {
                bitmap?.let { Image(it,null,Modifier.size(42.dp)) } ?: Glyph(R.drawable.ic_apps)
            }, trailingContent = {
                if (link != null) {
                    val description = s(R.string.link_enabled,row.name)
                    Switch(link.enabled,{ on -> model.profiles { c ->
                        c.copy(links = c.links + (row.pkg to link.copy(enabled = on)))
                    } },Modifier.semantics { contentDescription = description })
                } else Glyph(R.drawable.ic_add, s(R.string.choose))
            }, colors = ListItemDefaults.colors(containerColor = rowColor),
                modifier = Modifier.clip(MaterialTheme.shapes.large).clickable {
                    if (forced == null) pkg = row.pkg
                    else associate(row.pkg, forced.id.takeUnless { link?.profile == forced.id })
                })
        }
    }
    pkg?.let { key ->
        SpectraSheet(Facet.AUTOMATION, onDismissRequest = { pkg = null },sheetState=fullSheetState()) {
            LazyColumn(contentPadding = PaddingValues(16.dp)) {
                item {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        if (expressive) ToneMark(R.drawable.ic_apps,Facet.AUTOMATION,42)
                        Text(rows.find { it.pkg == key }?.name ?: key, style = MaterialTheme.typography.titleLarge)
                    }
                }
                if (colors.perApp) item {
                    val actual = colors.layers[key] ?: 100
                    var value by rememberSaveable(key,actual) { mutableIntStateOf(actual) }
                    val title = s(R.string.layer_title)
                    val scope = rememberCoroutineScope()
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                        InlineValue(title,value,Scale.RELATIVE,cs.primary) { value=it }
                    }
                    Text(s(R.string.layer_hint,100),style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
                    Slider(controlledSlider(value.toFloat(),100f),{ value=it.toInt() },
                        Modifier.fillMaxWidth().semantics { contentDescription=title })
                    if (display.issue != Problem.NONE)
                        Text(s(app.spectra.problemMessage(display.issue)),color=cs.error)
                    FooterActions(R.string.restore,R.string.apply,{ value=100 },{
                        scope.launch {
                            model.setLayer(key,value).join()
                            if (model.display.value.issue == Problem.NONE) pkg=null
                        }
                    },secondaryEnabled=value!=100,primaryEnabled=value!=actual && !display.applying,restore=true)
                    Section(R.string.profile_automation)
                }
                item { TextButton({ associate(key,null); pkg = null }) { Text(s(R.string.no_link)) } }
                if (catalog.profiles.isEmpty()) item { Text(s(R.string.empty_profiles)) }
                items(catalog.profiles, key = { it.id }) { p ->
                    val selected = catalog.links[key]?.profile == p.id
                    val t = if (expressive) profileTones(rgb(p.color)) else null
                    ListItem(content = { Text(p.title()) }, supportingContent = { Text(factor(p.value)) },
                        leadingContent = { if (expressive) ProfileMark(p,40)
                            else Glyph(p.symbol.icon,tint = legible(rgb(p.color),cs.surface)) },
                        trailingContent = { if (selected) Glyph(R.drawable.ic_check) },
                        colors = if (t==null) ListItemDefaults.colors() else ListItemDefaults.colors(
                            containerColor=if (selected) t.surface else lerp(cs.surfaceContainer,t.surface,.48f)),
                        modifier = Modifier.then(if (expressive) Modifier.padding(vertical=3.dp)
                            .clip(MaterialTheme.shapes.large).semantics { this.selected=selected } else Modifier)
                            .clickable { associate(key,p.id); pkg = null })
                }
            }
        }
    }
}
