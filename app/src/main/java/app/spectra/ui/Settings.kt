package app.spectra.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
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
import app.spectra.system.togglePause
import kotlinx.coroutines.*

private val backupTypes = arrayOf("application/json","text/plain","application/octet-stream")

@Composable private fun Entry(text: Int, icon: Int, note: String? = null, click: () -> Unit) {
    ListItem(content = { Text(s(text),style=controlTitle) }, leadingContent = {
        if (expressive) ToneMark(icon,when (text) {
            R.string.export_settings, R.string.export_profiles -> Facet.DATA
            R.string.import_settings, R.string.import_profiles -> Facet.GENERAL
            R.string.reset -> Facet.LAB
            else -> LocalFacet.current ?: Facet.GENERAL
        })
        else Glyph(icon,tint=cs.onSurfaceVariant)
    },
        supportingContent = note?.let { { Text(it,style=detailStyle) } },
        trailingContent = { Glyph(R.drawable.ic_chevron_right,tint=cs.onSurfaceVariant) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent), modifier = Modifier.clickable(onClick = click))
}

@Composable
fun SettingsScreen(model: MainModel, records: Records, access: () -> Unit,
                   diagnostics: () -> Unit, appearance: () -> Unit, lab: () -> Unit, updates: () -> Unit) {
    val p = records.prefs
    val c = records.catalog
    val display by model.display.collectAsStateWithLifecycle()
    val paused by model.app.controller.paused.collectAsStateWithLifecycle()
    var scheduling by rememberSaveable { mutableStateOf(false) }
    if (scheduling) ScheduleSheet(model,records) { scheduling=false }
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
    val classicScroll = rememberLazyListState()
    val expressiveScroll = rememberLazyListState()
    val status by model.app.updates.state.collectAsStateWithLifecycle()
    val updateNote = status.offer?.let { s(R.string.update_version,it.name) }
        ?: s(R.string.build_info,BuildConfig.VERSION_NAME,BuildConfig.VERSION_CODE)
    // The same group bodies serve the classic list and expressive category sheets.
    val group: LazyListScope.(Facet) -> Unit = { facet ->
        when (facet) {
            Facet.GENERAL -> {
                item {
                    Panel {
                        val tags = listOf("","pt-BR","en","de")
                        Pick(R.string.language,s(R.string.langs).split(','),tags.indexOf(p.language).coerceAtLeast(0)) { i ->
                            model.save { it.copy(language = tags[i]) }
                        }
                        Toggle(R.string.startup,p.startup) { on -> model.save { it.copy(startup = on) } }
                        Toggle(R.string.boot,p.boot,s(if (records.schedule.isNotEmpty()) R.string.startup_schedule else R.string.boot_note)) { on -> model.save { it.copy(boot = on) } }
                        if (p.startup || p.boot) Pick(R.string.startup_source,
                            listOf(s(R.string.startup_last),s(R.string.startup_manual),s(R.string.standard)),
                            p.startupChoice.ordinal) { i ->
                            model.save { it.copy(startupChoice=StartupChoice.entries[i]) }
                        }
                        if ((p.startup || p.boot) && p.startupChoice == StartupChoice.MANUAL && c.manual == null)
                            Text(s(R.string.startup_fallback),Modifier.padding(horizontal=16.dp),style=detailStyle)
                        Pick(R.string.standard,listOf(s(R.string.none)) + c.profiles.map { it.title() },
                            c.profiles.indexOfFirst { it.id == c.standard } + 1,mark={ i ->
                                if (i == 0) ToneMark(R.drawable.ic_remove,Facet.GENERAL,32)
                                else ProfileMark(c.profiles[i-1])
                            }) { i ->
                            model.profiles { it.copy(standard = c.profiles.getOrNull(i - 1)?.id) }
                        }
                    }
                }
            }
            Facet.AUTOMATION -> {
                item {
                    Panel {
                        Entry(R.string.schedule_title,R.drawable.ic_clock) { scheduling=true }
                        Toggle(R.string.pause_title,paused,s(R.string.pause_note),
                            enabled=!display.applying && display.trialSeconds == 0) { model.app.togglePause() }
                        if (paused) TextButton({ model.app.togglePause(discard=true) },Modifier.fillMaxWidth()) {
                            Text(s(R.string.discard_pause))
                        }
                    }
                }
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
            }
            Facet.DATA -> {
                item {
                    Panel {
                        Entry(R.string.export_settings,R.drawable.ic_file_upload) { profiles = false; save.launch("Spectra-settings.json") }
                        Entry(R.string.import_settings,R.drawable.ic_file_download) { profiles = false; importing = true }
                        Entry(R.string.export_profiles,R.drawable.ic_file_upload) { profiles = true; save.launch("Spectra-profiles.json") }
                        Entry(R.string.import_profiles,R.drawable.ic_file_download) {
                            profiles = true
                            open.launch(backupTypes)
                        }
                        Entry(R.string.reset,R.drawable.ic_restart_alt) { reset = true }
                    }
                }
            }
            Facet.ABOUT -> {
                item {
                    Panel {
                        ListItem(content = { Text(s(R.string.app_name),style=controlTitle) },
                            supportingContent = { Text(s(R.string.build_info,BuildConfig.VERSION_NAME,BuildConfig.VERSION_CODE),
                                style=if (expressive) detailStyle else LocalTextStyle.current) },
                            leadingContent = { Glyph(R.drawable.prism, tint = Color.Unspecified, modifier = Modifier.size(52.dp)) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent))
                        Entry(R.string.licenses,R.drawable.ic_menu_book) { licenses = true }
                    }
                }
            }
            else -> Unit
        }
    }
    if (expressive) {
        ExpressiveSettings(p, themes, accessSummary(display.connection), updateNote, expressiveScroll,
            appearance, access, diagnostics, lab, updates, group) { change -> model.save(change) }
    } else LazyColumn(state = classicScroll, contentPadding = PaddingValues(horizontal=16.dp,vertical=12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Section(R.string.general) }
        group(Facet.GENERAL)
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
        group(Facet.AUTOMATION)
        item { Section(R.string.updates) }
        item { Panel { Entry(R.string.manage_updates,R.drawable.ic_file_download,updateNote,updates) } }
        item { Section(R.string.data) }
        group(Facet.DATA)
        item { Section(R.string.about) }
        group(Facet.ABOUT)
    }
    val reviewed by model.profileImport.collectAsStateWithLifecycle()
    reviewed?.let { review ->
        ReviewProfiles(review,c) { replacements -> model.finishImport(review,replacements) }
    }
    if (importing) Confirm(s(R.string.import_settings),s(R.string.import_warning),R.string.ok,{ importing = false }) {
        open.launch(backupTypes)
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
        SpectraDialog(facet=Facet.ABOUT,icon=R.drawable.ic_menu_book,
        onDismissRequest = { licenses = false }, title = { Text(s(R.string.licenses)) },
            text = { Text(content,Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton({ licenses = false }) { Text(s(R.string.close)) } })
    }
}
