package app.spectra.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spectra.*
import app.spectra.R
import app.spectra.data.Records
import app.spectra.domain.*
import kotlinx.coroutines.*

@Composable private fun Entry(text: Int, icon: Int, note: String? = null, click: () -> Unit) {
    ListItem(content = { Text(s(text)) }, leadingContent = { Glyph(icon, tint = cs.onSurfaceVariant) },
        supportingContent = note?.let { { Text(it,style=MaterialTheme.typography.bodySmall) } },
        trailingContent = { Glyph(R.drawable.ic_chevron_right,tint=cs.onSurfaceVariant) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent), modifier = Modifier.clickable(onClick = click))
}

@Composable
fun SettingsScreen(model: MainModel, records: Records, access: () -> Unit,
                   diagnostics: () -> Unit, appearance: () -> Unit, lab: () -> Unit, updates: () -> Unit) {
    val p = records.prefs
    val c = records.catalog
    val display by model.display.collectAsStateWithLifecycle()
    var reset by rememberSaveable { mutableStateOf(false) }
    var licenses by rememberSaveable { mutableStateOf(false) }
    var importing by rememberSaveable { mutableStateOf(false) }
    var profiles by rememberSaveable { mutableStateOf(false) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.transfer(it,true,profiles)
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        if (it != null) model.transfer(it,false,profiles)
    }
    val themes = listOf(R.string.system_theme,R.string.light,R.string.dark,R.string.amoled)
    LazyColumn(contentPadding = PaddingValues(horizontal=16.dp,vertical=12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Section(R.string.general) }
        item {
            Panel {
                val tags = listOf("","pt-BR","en","de")
                Pick(R.string.language,s(R.string.langs).split(','),tags.indexOf(p.language).coerceAtLeast(0)) { i ->
                    model.save { it.copy(language = tags[i]) }
                }
                Toggle(R.string.startup,p.startup) { on -> model.save { it.copy(startup = on) } }
                Toggle(R.string.boot,p.boot,s(R.string.boot_note)) { on -> model.save { it.copy(boot = on) } }
                Pick(R.string.standard,listOf(s(R.string.none)) + c.profiles.map { it.title() },
                    c.profiles.indexOfFirst { it.id == c.standard } + 1) { i ->
                    model.profiles { it.copy(standard = c.profiles.getOrNull(i - 1)?.id) }
                }
            }
        }
        item { Section(R.string.appearance) }
        item {
            Panel {
                Entry(R.string.theme_colors,R.drawable.ic_palette,listOfNotNull(s(themes[p.theme.ordinal]),
                    s(R.string.dynamic).takeIf { p.dynamic && supportsDynamic(LocalContext.current) }).joinToString(" · "),appearance)
                Toggle(R.string.motion,p.motion) { on -> model.save { it.copy(motion = on) } }
                Toggle(R.string.haptics,p.haptics) { on -> model.save { it.copy(haptics = on) } }
            }
        }
        item { Section(R.string.advanced) }
        item {
            Panel {
                Entry(R.string.access,R.drawable.ic_shield,accessSummary(display.connection),access)
                Entry(R.string.diagnostics,R.drawable.ic_info,s(R.string.diagnostics_note),diagnostics)
                Entry(R.string.lab,R.drawable.ic_science,s(R.string.lab_note),lab)
            }
        }
        item { Section(R.string.automation) }
        item { AutomationPanel(model,p) }
        item {
            Panel {
                Pick(R.string.lock,listOf(R.string.keep,R.string.restore,R.string.neutral).map { s(it) },p.lock.ordinal) { i ->
                    model.save { it.copy(lock = Lock.entries[i]) }
                }
                Pick(R.string.exit,listOf(R.string.previous,R.string.standard,R.string.neutral).map { s(it) },p.exit.ordinal) { i ->
                    model.save { it.copy(exit = Exit.entries[i]) }
                }
                val delays = listOf(100,250,500,1000,p.settleMs).distinct().sorted()
                Pick(R.string.delay_label,delays.map { s(R.string.ms,it) },delays.indexOf(p.settleMs)) { i ->
                    model.save { it.copy(settleMs = delays[i]) }
                }
            }
        }
        item { Section(R.string.updates) }
        item {
            val status by model.app.updates.state.collectAsStateWithLifecycle()
            Panel {
                Entry(R.string.manage_updates, R.drawable.ic_file_download,
                    status.offer?.let { s(R.string.update_version, it.name) }
                        ?: s(R.string.build_info,BuildConfig.VERSION_NAME,BuildConfig.VERSION_CODE), updates)
            }
        }
        item { Section(R.string.data) }
        item {
            Panel {
                Entry(R.string.export_settings,R.drawable.ic_file_upload) { profiles = false; save.launch("Spectra-settings.json") }
                Entry(R.string.import_settings,R.drawable.ic_file_download) { profiles = false; importing = true }
                Entry(R.string.export_profiles,R.drawable.ic_file_upload) { profiles = true; save.launch("Spectra-profiles.json") }
                Entry(R.string.import_profiles,R.drawable.ic_file_download) { profiles = true; importing = true }
                Entry(R.string.reset,R.drawable.ic_restart_alt) { reset = true }
            }
        }
        item { Section(R.string.about) }
        item {
            Panel {
                ListItem(content = { Text(s(R.string.app_name)) },
                    supportingContent = { Text(s(R.string.build_info,BuildConfig.VERSION_NAME,BuildConfig.VERSION_CODE)) },
                    leadingContent = { Glyph(R.drawable.prism, tint = Color.Unspecified, modifier = Modifier.size(52.dp)) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent))
                Entry(R.string.licenses,R.drawable.ic_menu_book) { licenses = true }
                Entry(R.string.compatibility,R.drawable.ic_info,s(R.string.compat_note),diagnostics)
            }
        }
    }
    if (importing) Confirm(s(if (profiles) R.string.import_profiles else R.string.import_settings),
        s(R.string.import_warning),R.string.ok,{ importing = false }) {
        open.launch(arrayOf("application/json","text/plain","application/octet-stream"))
    }
    if (reset) Confirm(s(R.string.reset),s(R.string.reset_warning),R.string.restore,{ reset = false }) {
        model.save { Preferences() }
    }
    if (licenses) {
        val ctx = LocalContext.current
        val content by produceState("") {
            value = withContext(Dispatchers.IO) {
                listOf("credits.txt","shizuku.txt","apache.txt").joinToString("\n\n") { name ->
                    ctx.assets.open(name).bufferedReader().use { it.readText() }
                }
            }
        }
        AlertDialog(onDismissRequest = { licenses = false }, title = { Text(s(R.string.licenses)) },
            text = { Text(content,Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton({ licenses = false }) { Text(s(R.string.close)) } })
    }
}
