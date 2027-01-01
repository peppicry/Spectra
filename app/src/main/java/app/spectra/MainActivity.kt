package app.spectra

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.*
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.core.os.LocaleListCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spectra.ui.*
import kotlinx.coroutines.flow.collectLatest

class MainActivity : AppCompatActivity() {
    private val model by viewModels<MainModel>()
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val records by model.data.collectAsStateWithLifecycle()
            val draft by model.draft.collectAsStateWithLifecycle()
            SpectraTheme(draft ?: records.prefs) {
                val light = cs.background.luminance() > .5f
                SideEffect {
                    WindowCompat.getInsetsController(window,window.decorView).apply {
                        isAppearanceLightStatusBars = light
                        isAppearanceLightNavigationBars = light
                    }
                }
                if (records.ready) {
                    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                        model.app.launchIO { model.app.start(true) }
                    }
                    LifecycleResumeEffect(model) {
                        val recovery = model.app.launchIO { model.app.accessibilityRecovery.onForeground() }
                        onPauseOrDispose { recovery.cancel() }
                    }
                    LaunchedEffect(records.prefs.language) {
                        val locales = LocaleListCompat.forLanguageTags(records.prefs.language)
                        if (AppCompatDelegate.getApplicationLocales() != locales)
                            AppCompatDelegate.setApplicationLocales(locales)
                    }
                    val snackbar = remember { SnackbarHostState() }
                    var page by rememberSaveable { mutableStateOf(when (intent.action) {
                        "app.spectra.PROFILES" -> Page.PROFILES
                        "app.spectra.UPDATES" -> Page.SETTINGS
                        else -> Page.HOME
                    }) }
                    var shortcut by rememberSaveable { mutableStateOf(intent.getStringExtra("favorite")) }
                    records.catalog.find(shortcut)?.takeIf { it.favorite }?.let { p ->
                        Confirm(p.title(),s(R.string.saturation) + " · " + factor(p.value),R.string.apply,
                            { shortcut = null }) { model.apply(p.value,p.id) }
                    }
                    var sheet by rememberSaveable { mutableStateOf(
                        if (intent.action == "app.spectra.UPDATES") "updates" else "") }
                    var tool by rememberSaveable { mutableStateOf<Tool?>(null) }
                    var groups by rememberSaveable { mutableStateOf(false) }
                    var menu by remember { mutableStateOf(false) }
                    var assign by rememberSaveable { mutableStateOf<String?>(null) }
                    val ctx = LocalResources.current
                    LaunchedEffect(Unit) {
                        model.notices.collectLatest { snackbar.showSnackbar(ctx.getString(it)) }
                    }
                    val pages = rememberSaveableStateHolder()
                    if (sheet == "diagnostics") {
                        DiagnosticsScreen(model,records) { sheet = "" }
                    } else pages.SaveableStateProvider("main") {
                        Navigation(page, { page = it }, snackbar,
                            connection = { model.display.collectAsStateWithLifecycle().value.connection },
                            access = { sheet = "access" }, actions = {
                            if (page == Page.HOME) {
                                Box {
                                    Action(R.drawable.ic_more_vert, R.string.more) { menu = true }
                                    SpectraMenu(menu, { menu = false }) {
                                        SpectraItem({ Text(s(R.string.compare_profiles)) }, { menu=false; sheet="compare" },
                                            icon=R.drawable.ic_compare,facet=Facet.LAB)
                                        SpectraItem({ Text(s(R.string.studio)) },{ menu=false; tool=Tool.HUB },
                                            icon=R.drawable.ic_layers,facet=Facet.GENERAL)
                                        SpectraItem({ Text(s(R.string.edit_home)) },{ menu=false; tool=Tool.LAYOUT },
                                            icon=R.drawable.ic_edit,facet=Facet.PALETTE)
                                        SpectraItem({ Text(s(R.string.appearance)) }, { menu = false; sheet = "appearance" },
                                            icon=R.drawable.ic_palette,facet=Facet.PALETTE)
                                        SpectraItem({ Text(s(R.string.reconnect)) }, { menu = false; model.refresh(true) },
                                            icon=R.drawable.ic_refresh,facet=Facet.ACCESS)
                                        SpectraItem({ Text(s(R.string.settings)) }, { menu = false; page = Page.SETTINGS },
                                            icon=R.drawable.ic_settings,facet=Facet.DIAGNOSTICS)
                                    }
                                }
                            }
                        }) { current, expanded ->
                            when (current) {
                                Page.HOME -> Home(model,records,expanded,{ sheet = "screen" },tools={ tool=it }) { sheet = "access" }
                                Page.PROFILES -> Profiles(model,records.catalog,snackbar) { assign = it; page = Page.APPS }
                                Page.APPS -> Apps(model,records,assign,groups,{ groups=false }) { assign = null }
                                Page.SETTINGS -> SettingsScreen(model,records,{ sheet = "access" },{ sheet = "diagnostics" },
                                    { sheet = "appearance" },{ sheet = "lab" },{ sheet = "updates" })
                            }
                        }
                    }
                    tool?.let { current ->
                        key(current) { Studio(current,model,records,{tool=it},{ prepared ->
                            tool=null
                            model.screenDraft=prepared
                            sheet="fromLab"
                        },{ tool=null; page=Page.APPS; groups=true }) }
                    }
                    when (sheet) {
                        "compare" -> app.spectra.lab.ComparisonSheet(model,records.catalog,"") { sheet="" }
                        "access" -> AccessSheet(model,{ sheet = "diagnostics" }) { sheet = "" }
                        "updates" -> UpdateSheet(model, records.prefs.updates) { sheet = "" }
                        "screen", "fromLab" -> app.spectra.lab.ScreenColors(model,records,sheet == "fromLab") { sheet = "" }
                        "lab" -> {
                            val display by model.display.collectAsStateWithLifecycle()
                            app.spectra.lab.Laboratory(model,records.catalog,display.current.takeUnless {
                                display.connection.local }, records.prefs.lab, { settings ->
                                model.save { it.copy(lab = settings) }
                            }, { settings ->
                                model.screenDraft = settings
                                sheet = "fromLab"
                            }) { sheet = "" }
                        }
                        "appearance" -> Appearance(model,records.prefs) { sheet = "" }
                    }
                } else Surface(Modifier.fillMaxSize(), color = cs.background) {
                    Box(contentAlignment = Alignment.Center) {
                        if (records.failed) Column(Modifier.padding(24.dp),
                            horizontalAlignment=Alignment.CenterHorizontally,
                            verticalArrangement=Arrangement.spacedBy(12.dp)) {
                            Text(s(R.string.error_data))
                            Button(onClick=model.app.repo::retry) { Text(s(R.string.retry_storage)) }
                        } else CircularProgressIndicator()
                    }
                }
            }
        }
    }
    override fun onResume() {
        super.onResume()
        model.app.updates.onForeground()
    }
    private var retry: kotlinx.coroutines.Job? = null
    private val displays = object : android.hardware.display.DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) {
            retry?.cancel()
            retry = model.app.launchIO {
                kotlinx.coroutines.delay(750)
                val d = model.display.value
                if (d.connection.online && !d.connection.local && d.identified == null &&
                    !d.connection.recoveryPending && d.trialSeconds == 0 && !model.app.journal.hasPending)
                    model.app.controller.inspect()
            }
        }
    }
    override fun onStart() {
        super.onStart()
        getSystemService(android.hardware.display.DisplayManager::class.java).registerDisplayListener(displays,null)
    }
    override fun onStop() {
        getSystemService(android.hardware.display.DisplayManager::class.java).unregisterDisplayListener(displays)
        retry?.cancel()
        super.onStop()
        model.cancelTrialOnStop()
    }
}
