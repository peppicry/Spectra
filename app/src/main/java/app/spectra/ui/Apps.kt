@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.spectra.ui

import android.content.*
import android.content.pm.ApplicationInfo
import android.provider.Settings
import android.util.LruCache
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.*
import androidx.lifecycle.withStarted
import app.spectra.MainModel
import app.spectra.R
import app.spectra.data.Records
import app.spectra.domain.*
import app.spectra.system.FocusService
import kotlinx.coroutines.*

internal data class Installed(val pkg: String, val name: String, val system: Boolean)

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
    val recovery = model.app.accessibilityRecovery
    val restore by recovery.enabled.collectAsStateWithLifecycle()
    val display by model.display.collectAsStateWithLifecycle()
    val ready = display.connection.online && display.identified != null &&
        display.connection.write != Write.REFUSED
    // The preference survives a force stop. Android can disable the actual service independently.
    val note = when {
        !prefs.automation -> null
        !enabled -> s(R.string.service_required)
        ready -> s(R.string.service_ready)
        else -> null
    }
    val change: (Boolean) -> Unit = { on -> model.save { it.copy(automation = on) } }
    val details: @Composable (Color, Color) -> Unit = { hint, error ->
        Toggle(R.string.restore_accessibility, restore,
            s(if (recovery.canDetectStop) R.string.restore_accessibility_hint else R.string.stop_info_missing),
            enabled = restore || (enabled && recovery.canDetectStop), change = recovery::configure)
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!enabled) {
                Text(s(R.string.automation_description),style = MaterialTheme.typography.bodyMedium)
                FilledTonalButton({
                    runCatching { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                        .onFailure { model.notices.tryEmit(R.string.settings_missing) }
                }) { Text(s(R.string.accessibility)) }
            }
            if (!ready)
                Text(s(R.string.read_required), style = MaterialTheme.typography.bodyMedium, color = error)
            Text(s(R.string.global_warning),style = detailStyle, color = hint)
        }
    }
    if (expressive) AutomationCard(prefs.automation,note,change,details)
    else Panel {
        Toggle(R.string.enable_automation,prefs.automation,note,change=change)
        if (prefs.automation) details(cs.onSurfaceVariant,cs.error)
    }
}

@Composable
internal fun installedIcon(pkg: String, icons: LruCache<String, ImageBitmap>, reload: Int): ImageBitmap? {
    val context = LocalContext.current
    val image by produceState(remember(pkg,icons) { icons.get(pkg) },pkg,icons,reload) {
        value = icons.get(pkg) ?: withContext(Dispatchers.IO) { runCatching {
            context.packageManager.getApplicationIcon(pkg).toBitmap(108,108).asImageBitmap()
        }.getOrNull() }?.also { icons.put(pkg,it) }
    }
    return image
}

@Composable
fun Apps(model: MainModel, data: Records, assigning: String?, requestGroups: Boolean = false, consumed: () -> Unit = {}, finishAssign: () -> Unit) {
    val ctx = LocalContext.current
    val display by model.display.collectAsStateWithLifecycle()
    val colors = display.colors
    val icons = remember(ctx) { LruCache<String, ImageBitmap>(64) }
    var reload by remember(ctx) { mutableIntStateOf(0) }
    // A round trip to Accessibility does not change the app list. Refresh on real
    // package changes while this screen is mounted, including changes while paused.
    DisposableEffect(ctx,icons) {
        val changes = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val pkg = intent.data?.schemeSpecificPart
                if (pkg == null) icons.evictAll() else icons.remove(pkg)
                reload++
            }
        }
        val packages = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(ctx,changes,packages,ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { ctx.unregisterReceiver(changes) }
    }
    val owner = LocalLifecycleOwner.current
    val apps by produceState<List<Installed>?>(null,ctx,reload,owner) {
        // Keep invalidations while another tab is open, but defer the package scan.
        owner.lifecycle.withStarted {}
        value = withContext(Dispatchers.IO) { loadApps(ctx) }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var configured by rememberSaveable { mutableStateOf(false) }
    var status by rememberSaveable { mutableIntStateOf(0) }
    var system by rememberSaveable { mutableStateOf(false) }
    var pkg by rememberSaveable { mutableStateOf<String?>(null) }
    val catalog = data.catalog
    val profiles = remember(catalog.profiles) { catalog.profiles.associateBy { it.id } }
    val forced = profiles[assigning]
    var groups by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(requestGroups) { if (requestGroups) { groups=true; consumed() } }
    if (groups) GroupSheet(model,catalog,apps.orEmpty(),icons,reload) { groups=false }
    val now = rememberRuleTime(catalog.rules)
    val rows = remember(apps,query,configured,status,system,catalog.rules,colors.layers,now) {
        val term = query.trim()
        apps.orEmpty().filter {
            val assigned = it.pkg in catalog.rules || it.pkg in colors.layers
            val rule = catalog.rules[it.pkg]
            val paused = rule != null && !rule.active(now)
            (system || !it.system || assigned || term.isNotEmpty()) &&
                (!configured || assigned && when (status) { 1 -> !paused; 2 -> paused; else -> true }) &&
                (it.name.contains(term,true) || it.pkg.contains(term,true))
        }
    }
    fun associate(key: String, id: String?) {
        model.profiles { c ->
            c.setLink(key,(c.links[key] ?: Link()).copy(profile=id))
        }
    }
    val scroll = rememberLazyListState()
    LaunchedEffect(query,configured,system,status) { if (scroll.firstVisibleItemIndex > 0) scroll.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { AutomationPanel(model,data.prefs) }
        item { StudioTile(Tool.GROUPS,Modifier.fillMaxWidth(),catalog.groups.size.takeIf { it>0 }?.toString()) { groups=true } }
        item {
            Column(Modifier.fillMaxWidth().padding(top=6.dp,bottom=4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (forced != null) InputChip(true,finishAssign,
                    label = { Text(s(R.string.assign_to,forced.title())) }, trailingIcon = {
                        Glyph(R.drawable.ic_close,s(R.string.close)) })
                if (expressive) {
                    AppSearch(query) { query=it }
                    AppFilters(configured,system,{ configured=it; status=0 },{ system=it })
                } else {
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
                                SegmentedButton(selected = configured == (index == 1), onClick = { configured = index == 1; status=0 },
                                    colors=selectionColors(),
                                    shape = SegmentedButtonDefaults.itemShape(index,2)) {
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
                Reveal(configured && catalog.rules.isNotEmpty()) {
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        listOf(R.string.rule_running,R.string.rule_paused).forEachIndexed { index, label ->
                            val selected = status == index+1
                            FilterChip(selected,{ status=if (selected) 0 else index+1 },{ Text(s(label)) })
                        }
                    }
                }
            }
        }
        if (apps == null) item { LoadingBar() }
        else if (rows.isEmpty()) item { EmptyNotice(R.string.no_apps,R.drawable.ic_search) }
        items(rows, key = { it.pkg }, contentType = { "installed" }) { row ->
            val link = catalog.rules[row.pkg]
            val layer = colors.layers[row.pkg]
            val profile = profiles[link?.profile]
            val bitmap = installedIcon(row.pkg, icons, reload)
            AppRow(row.name,row.pkg,bitmap,profile,layer,link?.active(now),onToggle={ on ->
                if (link != null) model.profiles { c ->
                    c.toggleMember(row.pkg,on)
                }
            },customized=link?.changes?.isNotEmpty()==true,
                canToggle=row.pkg in catalog.links || catalog.groupFor(row.pkg)?.enabled != false,
                paused=link != null && link.enabled && link.pauseUntil>now) {
                if (forced == null) pkg = row.pkg
                else associate(row.pkg, forced.id.takeUnless { link?.profile == forced.id })
            }
        }
    }
    pkg?.let { key ->
        val names = remember(apps) { apps.orEmpty().associate { it.pkg to it.name } }
        val icon by produceState(icons.get(key),key,icons,reload) {
            if (value == null) value = withContext(Dispatchers.IO) {
                runCatching { ctx.packageManager.getApplicationIcon(key).toBitmap(108,108).asImageBitmap() }.getOrNull()
            }
        }
        AppEditor(model,data,key,names,icon) { pkg=null }
    }
}

@Composable
internal fun rememberRuleTime(links: Map<String,Link>): Long {
    var now by remember(links) { mutableLongStateOf(System.currentTimeMillis()) }
    val ctx = LocalContext.current
    if (links.values.any { it.pauseUntil > 0L }) {
        LifecycleResumeEffect(ctx,links) {
            now = System.currentTimeMillis()
            val changes = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) { now=System.currentTimeMillis() }
            }
            ContextCompat.registerReceiver(ctx,changes,IntentFilter(Intent.ACTION_TIME_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED)
            onPauseOrDispose { ctx.unregisterReceiver(changes) }
        }
    }
    LaunchedEffect(links,now) {
        val next = links.values.map { it.pauseUntil }.filter { it > now }.minOrNull()
        if (next != null) {
            delay((next-System.currentTimeMillis()).coerceAtLeast(1))
            now = System.currentTimeMillis()
        }
    }
    return now
}

@Composable
internal fun AppRow(name: String, pkg: String, bitmap: ImageBitmap?, profile: Profile?, layer: Int?,
                    linked: Boolean?, onToggle: (Boolean) -> Unit,
                    customized: Boolean = false, paused: Boolean = false, canToggle: Boolean = true, choose: () -> Unit) {
    val styled = expressive
    val assigned = linked != null || layer != null
    val accent = profile?.let { rgb(it.color) } ?: cs.primary
    val fill = when {
        styled && assigned -> lerp(cs.surfaceContainer,accent,if (linked == false) .055f else .12f)
        styled || assigned -> cs.surfaceContainer
        else -> Color.Transparent
    }
    val hint = if (styled) legible(cs.onSurfaceVariant,fill) else LocalContentColor.current
    val source = if (styled && linked == null) remember { MutableInteractionSource() } else null
    val action = if (source != null) Modifier.clickable(source,ripple(),onClickLabel=s(R.string.choose),
        role=Role.Button,onClick=choose)
        else Modifier.clickable(onClick=choose)
    ListItem(content = { Text(name,style=controlTitle) }, supportingContent = {
        Column {
            Text(pkg,style=detailStyle,maxLines=1,overflow=TextOverflow.Ellipsis,
                color=if (styled) hint else LocalContentColor.current)
            if (layer != null) Text(s(R.string.saturation)+" · "+layer+"%",
                style=MaterialTheme.typography.labelLarge,color=if (styled) legible(cs.primary,fill) else cs.primary)
            if (linked != null && (customized || profile == null || paused))
                Text(if (paused) s(R.string.rule_paused_item) else s(R.string.rule_customized),
                    color=if (linked) legible(accent,fill) else hint,style=MaterialTheme.typography.labelLarge)
            else if (profile != null) Row(verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                Glyph(profile.symbol.icon,tint=legible(accent,fill,3f),modifier=Modifier.size(16.dp))
                Text(profile.title(),Modifier.weight(1f,false),maxLines=if (styled) Int.MAX_VALUE else 1,
                    overflow=TextOverflow.Ellipsis,
                    color=if (styled) { if (linked==true) legible(accent,fill) else hint }
                        else if (linked==true) cs.primary else cs.onSurfaceVariant,
                    style=if (styled) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge)
                Text(factor(profile.value),style=if (styled) detailStyle else MaterialTheme.typography.labelMedium,
                    color=if (styled) hint else LocalContentColor.current)
            }
        }
    }, leadingContent = {
        bitmap?.let { Image(it,null,Modifier.size(42.dp)) }
            ?: Glyph(R.drawable.ic_apps,modifier=if (styled) Modifier.size(42.dp).padding(9.dp) else Modifier)
    }, trailingContent = {
        if (linked != null) {
            val description = s(R.string.link_enabled,name)
            SpectraSwitch(linked,onToggle,Modifier.semantics { contentDescription = description }, enabled=canToggle)
        } else if (source != null) AppAddMark(source)
        else Glyph(R.drawable.ic_add,s(R.string.choose))
    },colors=ListItemDefaults.colors(containerColor=fill),
        modifier=Modifier.clip(MaterialTheme.shapes.large).then(action))
}
