package app.spectra

import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.spectra.domain.*
import app.spectra.lab.ScreenColorEditor
import app.spectra.system.ColorStatus
import app.spectra.system.Connection
import app.spectra.system.DisplayState
import app.spectra.ui.AccessPanel
import app.spectra.ui.ScreenColorsButton
import app.spectra.ui.SpectraTheme
import app.spectra.ui.scheme
import app.spectra.ui.supportsDynamic
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import app.spectra.data.Records
import app.spectra.data.ScreenJournal
import app.spectra.system.DisplayChange
import app.spectra.system.NativeColors
import app.spectra.system.NativeTrial
import app.spectra.system.RecoveryAccess
import app.spectra.ui.decimal
import org.junit.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FlowsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.application as Spectra
    private fun text(id: Int) = rule.activity.getString(id)
    private fun find(id: Int) = rule.onNodeWithText(text(id))
    private fun tag(value: String) = rule.onNodeWithTag(value)
    private fun button(id: Int) = rule.onNodeWithContentDescription(text(id))
    private fun ready() {
        rule.waitUntil(20000) { app.repo.state.value.ready && !app.controller.state.value.connection.busy }
        rule.waitForIdle()
    }
    private fun open(page: String) {
        tag("nav_$page").performClick()
        rule.waitForIdle()
    }

    private var initial: Records? = null
    @Before fun snapshot() {
        ready()
        initial = app.repo.state.value
        // This suite exercises the original list and segmented controls. The default
        // expressive layout has its own end-to-end startup and navigation tests.
        runBlocking { app.repo.preferences { it.copy(expressiveDesign=false) } }
        rule.waitUntil(8000) { !app.repo.state.value.prefs.expressiveDesign }
        rule.waitForIdle()
    }
    @After fun reset() {
        val records = initial ?: return
        val repository = app.repo
        runBlocking {
            repository.preferences { records.prefs }
            repository.catalog { records.catalog }
        }
    }

    @Test fun compareDoesNotWriteAndLiveChoiceSurvivesNavigation() {
        Assume.assumeTrue(app.controller.state.value.connection.method == Access.DEMO)
        runBlocking { app.repo.preferences { it.copy(realtime=true) } }
        rule.waitUntil(4000) { app.repo.state.value.prefs.realtime }
        rule.waitForIdle()
        find(R.string.live).performScrollTo().performClick()
        rule.waitUntil(4000) { !app.repo.state.value.prefs.realtime }
        val before = app.controller.state.value
        open("PROFILES")
        find(R.string.compare_profiles).performClick()
        tag("compareIntensity").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(50f) }
        find(R.string.compare_detail).performScrollTo().performClick()
        find(R.string.compare_advanced).performScrollTo().performClick()
        find(R.string.compare_gamma).performScrollTo().assertIsDisplayed()
        tag("primaryFooter").assertIsNotEnabled()
        button(R.string.close).performClick()
        open("HOME")
        rule.waitForIdle()
        Assert.assertEquals(before.requested,app.controller.state.value.requested)
        Assert.assertFalse(app.repo.state.value.prefs.realtime)
        tag("displayScale").performSemanticsAction(SemanticsActions.SetProgress) { it(123f) }
        rule.waitUntil(4000) { app.controller.state.value.selected==123 }
        tag("displayScale").performSemanticsAction(SemanticsActions.SetProgress) { it(before.selected.toFloat()) }
    }

    @Test fun localBackupAndRestore() {
        val repo = app.repo
        val file = java.io.File(app.cacheDir,"test-backup.json")
        val uri = android.net.Uri.fromFile(file)
        val before = repo.state.value
        try {
            runBlocking {
                repo.transfer(uri,importing = false,profiles = true)
                repo.catalog { it.remove("preset2") }
                repo.transfer(uri,importing = true,profiles = true)
                repo.transfer(uri,importing = false,profiles = false)
                repo.preferences { it.copy(haptics = !it.haptics) }
                repo.transfer(uri,importing = true,profiles = false)
            }
            rule.waitUntil(5000) { repo.state.value == before }
        } finally { file.delete() }
    }

    @Test fun recoveryJournalSurvivesReopeningAndKeepsConfirmedColors() {
        Assume.assumeTrue(app.controller.state.value.connection.method == Access.DEMO && !app.journal.hasPending)
        val context = object : android.content.ContextWrapper(app) {
            override fun getSharedPreferences(name: String?, mode: Int) =
                super.getSharedPreferences("isolated_recovery_test",mode)
        }
        val original = Composition(DisplayBase(123,.81f))
        val target = original.copy(tuning=Tuning().withContrast(135))
        val change = DisplayChange(original,original,target)
        val store = ScreenJournal(context)
        try {
            store.pendingChange = change
            store.owned = target
            val reopened = ScreenJournal(context)
            Assert.assertEquals(change,reopened.pendingChange)
            Assert.assertNull(reopened.recoveryAccess)
            Assert.assertEquals(target,reopened.owned)
            val system = RecoveryAccess(Access.SYSTEM,1000)
            reopened.pendingChange = change.copy(access = system)
            Assert.assertEquals(system,ScreenJournal(context).recoveryAccess)
            reopened.finishTrial()
            Assert.assertFalse(store.hasPending)
            Assert.assertEquals(target,store.owned)
            val shell = RecoveryAccess(Access.SHIZUKU,2000)
            val filters = NativeColors(1,9,0)
            store.pendingNative = NativeTrial(filters,filters.copy(level = 20),original,shell)
            Assert.assertEquals(shell,ScreenJournal(context).recoveryAccess)
            store.pendingNative = null
            Assert.assertNull(reopened.recoveryAccess)
        } finally {
            store.pendingNative = null
            store.owned = null
            store.finishTrial()
        }
    }

    @Test fun languagesAndContrast() {
        val base = rule.activity
        val labels = mapOf("pt-BR" to "Saturação","de" to "Sättigung","en" to "Saturation")
        for ((language,expected) in labels) {
            val conf = android.content.res.Configuration(base.resources.configuration)
            conf.setLocale(java.util.Locale.forLanguageTag(language))
            val ctx = base.createConfigurationContext(conf)
            Assert.assertEquals(expected,ctx.getString(R.string.saturation))
        }
        for (c in swatches + listOf(0,0xFFFFFF,0x7F7F7F)) {
            for (theme in listOf(Theme.AMOLED,Theme.DARK,Theme.LIGHT)) {
                val sc = scheme(base,Preferences(accent = c, theme = theme),theme != Theme.LIGHT)
                for ((fg,bg) in listOf(sc.onPrimary to sc.primary,sc.onPrimaryContainer to sc.primaryContainer,
                    sc.onSecondaryContainer to sc.secondaryContainer,sc.primary to sc.surface,sc.onSurfaceVariant to sc.surface)) {
                    val ratio = androidx.core.graphics.ColorUtils.calculateContrast(fg.toArgb(),bg.toArgb())
                    Assert.assertTrue("$theme $c $fg $bg $ratio",ratio >= 4.5)
                }
            }
        }
    }

    @Test fun demoAdjustAndRestore() {
        ready()
        Assume.assumeTrue(app.controller.state.value.connection.method == Access.DEMO)
        runBlocking { app.repo.preferences { it.copy(realtime=false) } }
        rule.waitUntil(5000) { !app.repo.state.value.prefs.realtime }
        rule.waitForIdle()
        find(R.string.apply).assertIsNotEnabled()
        button(R.string.increment).performClick()
        rule.waitUntil(4000) { app.controller.state.value.selected == 101 }
        tag("manual").performClick()
        rule.onNode(hasSetTextAction()).performTextReplacement("1,35")
        find(R.string.confirm_number).performClick()
        find(R.string.apply).performScrollTo().performClick()
        rule.waitUntil(4000) { app.controller.state.value.confirmed == 135 }
        find(R.string.apply).assertIsNotEnabled()
        // On compact screens the snackbar briefly covers the bottom row.
        val notice = rule.onAllNodesWithText(text(R.string.demo_applied))
        rule.waitUntil(4000) { notice.fetchSemanticsNodes().isNotEmpty() }
        // Let the short snackbar elapse on Compose's clock. Slow emulators can spend
        // more time fetching the semantics tree than advancing the next frame.
        rule.mainClock.advanceTimeBy(4_000L)
        rule.waitUntil(10000) { notice.fetchSemanticsNodes().isEmpty() }
        find(R.string.restore).performScrollTo().performClick()
        val number = decimal(100,rule.activity.resources.configuration.locales[0])
        val neutral = hasText(text(R.string.neutral) + " · " + number) and hasClickAction()
        rule.waitUntil(7000) { rule.onAllNodes(neutral).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(neutral).performClick()
        rule.waitUntil(4000) { app.controller.state.value.confirmed == 100 }
    }

    @Test fun leavingCachedHomeDropsTheUnappliedContrastDraft() {
        Assume.assumeTrue(app.controller.state.value.connection.method == Access.DEMO)
        val before = app.controller.state.value
        tag("selectContrast").performClick().assertIsSelected()
        button(R.string.contrast_more).performClick()
        tag("primaryFooter").assertIsEnabled()
        open("PROFILES")
        button(R.string.contrast_more).assertDoesNotExist()
        open("HOME")
        tag("selectContrast").assertIsSelected()
        tag("primaryFooter").assertIsNotEnabled()
        Assert.assertEquals(before,app.controller.state.value)
    }

    @Test fun homeContrastAndSaturationAreIndependent() {
        Assume.assumeTrue(app.controller.state.value.connection.method == Access.DEMO)
        val before = app.controller.state.value
        tag("selectSaturation").assertIsSelected()
        tag("selectContrast").performClick().assertIsSelected()
        button(R.string.contrast_more).performClick()
        tag("manual").performClick()
        rule.onNode(hasSetTextAction()).performTextReplacement("1,25")
        find(R.string.confirm_number).performClick()
        tag("primaryFooter").performScrollTo().performClick()
        tag("primaryFooter").assertIsNotEnabled()
        tag("selectSaturation").performScrollTo().performClick().assertIsSelected()
        button(R.string.increment).assertExists()
        tag("selectContrast").assertTextContains(decimal(125,rule.activity.resources.configuration.locales[0]),
            substring=true).performClick()
        tag("secondaryFooter").performScrollTo().performClick()
        tag("primaryFooter").performClick()
        tag("screenColorButton").performScrollTo().assertIsDisplayed()
        Assert.assertEquals(before,app.controller.state.value)
    }

    @Test fun profileAndApps() {
        ready()
        open("PROFILES")
        find(R.string.new_profile).performClick()
        rule.onNode(hasSetTextAction()).performTextInput("Spektrum 17")
        find(R.string.save).performClick()
        rule.waitUntil(8000) { app.repo.state.value.catalog.profiles.any { it.name == "Spektrum 17" } }
        open("APPS")
        rule.onNode(hasSetTextAction()).performTextInput("app.spectra")
        val match = hasText("app.spectra") and hasClickAction() and !hasSetTextAction()
        rule.waitUntil(10000) { rule.onAllNodes(match).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(match).performClick()
        find(R.string.preset2).performClick()
        tag("primaryFooter").performClick()
        rule.waitUntil(8000) { app.repo.state.value.catalog.links["app.spectra"]?.profile == "preset2" }
        open("HOME")
        open("APPS")
        rule.onNode(hasSetTextAction()).assertTextContains("app.spectra")
    }

    @Test fun appearanceAndLab() {
        ready()
        open("SETTINGS")
        find(R.string.theme_colors).performScrollTo().performClick()
        rule.onNodeWithContentDescription("Cyber Cyan").performScrollTo().performClick()
        find(R.string.save).performClick()
        rule.waitUntil(8000) { app.repo.state.value.prefs.accent == 0x00F5FF }
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text(R.string.lab)))
        find(R.string.lab).performClick()
        find(R.string.lab_hint).assertIsDisplayed()
        find(R.string.matrix).performScrollTo().performClick()
        rule.onNodeWithText(text(R.string.rgb_hint)).performScrollTo().assertIsDisplayed()
        val cell = rule.onNodeWithContentDescription(rule.activity.getString(R.string.coefficient,1,1))
        cell.performScrollTo().performTextReplacement("0.85")
        cell.assertTextContains("0.85")
        tag("primaryFooter").assertTextContains(text(R.string.close)).assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitUntil(5000) { app.repo.state.value.prefs.lab.cells.first() == "0.85" }
        openLab()
        find(R.string.matrix).performScrollTo().assertIsOn()
        rule.onNodeWithText("0.85").performScrollTo().assertIsDisplayed()
        tag("secondaryFooter").performClick()
        find(R.string.matrix).assertIsOff()
        tag("secondaryFooter").assertIsNotEnabled()
        tag("primaryFooter").performClick()
        rule.waitUntil(5000) { !app.repo.state.value.prefs.lab.matrix }
    }

    private fun openLab() {
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text(R.string.lab)))
        find(R.string.lab).performClick()
        find(R.string.lab_hint).assertIsDisplayed()
    }

    @Test fun homeBrandFitsBesideTheRealConnectionAndKeepsItsColors() {
        val name = tag("spectraWordmark").assertIsDisplayed()
            .assertContentDescriptionEquals(text(R.string.app_name))
        val status = tag("connectionBadge").assertHasClickAction().assertIsDisplayed()
        val brand = name.fetchSemanticsNode().boundsInRoot
        val badge = status.fetchSemanticsNode().boundsInRoot
        Assert.assertTrue(brand.right <= badge.left || brand.bottom <= badge.top)
        val pixels = name.captureToImage().toPixelMap()
        var cyan = false
        var lime = false
        var violet = false
        for (x in 0 until pixels.width / 4) for (y in 0 until pixels.height) {
            val c = pixels[x,y]
            cyan = cyan || (c.green > .7f && c.blue > .75f && c.red < .6f)
            lime = lime || (c.red > .65f && c.green > .8f && c.blue < .55f)
            violet = violet || (c.red > .55f && c.blue > .8f && c.green < .65f)
        }
        Assert.assertTrue("The launcher prism must stay multicolored", cyan && lime && violet)
    }

    @Test fun connectionAndDiagnosticsHaveSeparateScreens() {
        val before = app.controller.state.value
        val configured = app.repo.state.value.prefs.access
        tag("connectionBadge").performClick()
        tag("methodPicker").assertIsDisplayed().performClick()
        tag("method_${configured.name}").assertIsSelected()
        Access.entries.forEach { tag("method_${it.name}").assertExists() }
        find(R.string.cancel).performClick()
        tag("reconnect").performClick()
        rule.waitUntil(15000) { app.controller.state.value.checkedAt != before.checkedAt &&
            !app.controller.state.value.connection.busy }
        if (app.controller.state.value.connection.online) {
            tag("checkCompatibility").assertIsEnabled().performClick()
            rule.waitUntil(15000) { !app.controller.state.value.inspecting }
        } else {
            tag("checkCompatibility").assertIsNotEnabled()
            find(R.string.access_read_off).assertExists()
        }
        find(R.string.open_diagnostics).performScrollTo().performClick()
        tag("diagnosticsScreen").assertExists()
        tag("methodPicker").assertDoesNotExist()
        button(R.string.diag_back).performClick()
        open("SETTINGS")
        val list = rule.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasText(text(R.string.access)))
        find(R.string.access).performClick()
        tag("methodPicker").assertIsDisplayed()
        tag("diagnosticsScreen").assertDoesNotExist()
        androidx.test.espresso.Espresso.pressBack()
        rule.waitForIdle()
        list.performScrollToNode(hasText(text(R.string.enable_automation)))
        find(R.string.enable_automation).assertExists()
        list.performScrollToNode(hasText(text(R.string.diagnostics)))
        find(R.string.diagnostics).performClick()
        tag("diagnosticsScreen").assertExists()
        tag("methodPicker").assertDoesNotExist()
        Assert.assertEquals(before.requested,app.controller.state.value.requested)
        Assert.assertEquals(configured,app.repo.state.value.prefs.access)
        button(R.string.diag_back).performClick()
        find(R.string.diagnostics).assertIsDisplayed()
    }

    @Test fun systemAccessAllowsReadOnlyChecksAndSerializesTheButtons() {
        val link = Connection(Access.SYSTEM,1000,true,read=Reading(130,Problem.NONE))
        val state = MutableStateFlow(DisplayState(link,checkedAt=1L))
        val checking = Job()
        val reconnecting = Job()
        var reads = 0
        var connections = 0
        rule.runOnUiThread {
            rule.activity.setContent {
                SpectraTheme(Preferences(motion=false,haptics=false)) {
                    AccessPanel(Access.AUTO,state,{},reconnect={ connections++; reconnecting },
                        inspect={ reads++; checking },configure={ error("Unexpected change") },
                        diagnostics={},dismiss={})
                }
            }
        }
        find(R.string.system_name).assertIsDisplayed()
        find(R.string.auto).assertIsDisplayed()
        rule.onNodeWithText("UID 1000").assertIsDisplayed()
        val verify = tag("checkCompatibility")
        val reconnect = tag("reconnect")
        verify.assertIsEnabled().performClick()
        verify.assertIsNotEnabled()
        reconnect.assertIsNotEnabled()
        rule.runOnIdle {
            Assert.assertEquals(1,reads)
            Assert.assertEquals(0,connections)
            state.value = state.value.copy(checkedAt=2L)
            checking.complete()
        }
        val number = decimal(130,rule.activity.resources.configuration.locales[0])
        tag("compatibilityResult").assertTextEquals(rule.activity.getString(R.string.access_read_ok,number))
        reconnect.assertIsEnabled().performClick()
        reconnect.assertIsNotEnabled()
        verify.assertIsNotEnabled()
        rule.runOnIdle {
            Assert.assertEquals(1,connections)
            reconnecting.complete()
        }
        verify.assertIsEnabled()
    }

    @Test fun accessPanelShowsReadRetryAndReleasesControlsWhenTheReadingReturns() {
        val link = Connection(Access.SYSTEM,1000,true,read=Reading(problem=Problem.FILTER))
        val state = MutableStateFlow(DisplayState(link.copy(busy=true,readAttempt=1),checkedAt=1L))
        rule.runOnUiThread {
            rule.activity.setContent {
                SpectraTheme(Preferences(motion=false,haptics=false)) {
                    AccessPanel(Access.SYSTEM,state,{},reconnect={ error("Unexpected reconnect") },
                        inspect={ error("Unexpected read") },configure={ error("Unexpected change") },
                        diagnostics={},dismiss={})
                }
            }
        }
        find(R.string.access_retrying).assertIsDisplayed()
        tag("checkCompatibility").assertIsNotEnabled()
        tag("reconnect").assertIsNotEnabled()
        tag("compatibilityResult").assertTextEquals(rule.activity.getString(R.string.access_retry_detail,1,3))
        rule.runOnIdle { state.value = DisplayState(link,checkedAt=2L) }
        tag("compatibilityResult").assertTextEquals(text(R.string.filter))
        tag("checkCompatibility").assertIsEnabled()
        rule.runOnIdle { state.value = DisplayState(link.copy(read=Reading(120,Problem.NONE)),checkedAt=3L) }
        find(R.string.access_connected).assertIsDisplayed()
        find(R.string.access_retrying).assertDoesNotExist()
        tag("compatibilityResult").assertTextEquals(text(R.string.access_read_only))
        tag("reconnect").assertIsEnabled()
        tag("checkCompatibility").assertIsEnabled()
    }

    @Test fun screenColorsBadgeDistinguishesConfirmedAndTemporaryColors() {
        val link = Connection(Access.SYSTEM,1000,true,read=Reading(130,Problem.NONE),
            colors=ColorStatus(tuning=Tuning(listOf(120,100,100,100)),matrix=true))
        val state = androidx.compose.runtime.mutableStateOf(DisplayState(link))
        rule.runOnUiThread {
            rule.activity.setContent {
                SpectraTheme(Preferences()) {
                    ScreenColorsButton(state.value,state.value.trialSeconds > 0) {}
                }
            }
        }
        val button = tag("screenColorButton")
        button.assertIsEnabled().assertTextContains(text(R.string.screen_on))
        rule.runOnIdle { state.value = state.value.copy(trialSeconds=12) }
        button.assertIsNotEnabled().assertTextContains(text(R.string.screen_testing))
        find(R.string.screen_on).assertDoesNotExist()
        rule.runOnIdle { state.value = DisplayState(link.copy(online=false)) }
        find(R.string.screen_testing).assertDoesNotExist()
        find(R.string.screen_on).assertDoesNotExist()
    }

    @Test fun readOnlyDiagnosticsAndClipboard() {
        val initialState = app.controller.state.value
        open("SETTINGS")
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text(R.string.diagnostics)))
        find(R.string.diagnostics).performClick()
        rule.waitUntil(15000) { !app.controller.state.value.inspecting &&
            app.controller.state.value.checkedAt != initialState.checkedAt }
        val opened = app.controller.state.value.checkedAt
        tag("diagnosticsRefresh").assertIsEnabled().performClick()
        rule.waitUntil(15000) { !app.controller.state.value.inspecting &&
            app.controller.state.value.checkedAt != opened }
        if (initialState.connection.local) tag("diagnosticReading").assertTextEquals("—")
        button(R.string.original).performScrollTo().performClick()
        find(R.string.diag_original_info).assertIsDisplayed()
        find(R.string.ok).performClick()
        find(R.string.diag_manufacturer).assertDoesNotExist()
        find(R.string.diag_technical).performScrollTo().performClick()
        find(R.string.diag_manufacturer).assertExists()
        find(R.string.diag_recent).performScrollTo().performClick()
        find(R.string.diag_events_note).assertExists()
        tag("copyDiagnostics").performScrollTo().performClick()
        rule.waitForIdle()
        val copy = rule.runOnIdle {
            rule.activity.getSystemService(android.content.ClipboardManager::class.java)
                .primaryClip?.getItemAt(0)?.text.toString()
        }
        Assert.assertTrue(copy.contains("Spectra — "+text(R.string.diagnostics)))
        Assert.assertTrue(copy.contains(BuildConfig.VERSION_NAME))
        Assert.assertTrue(copy.contains(text(R.string.diag_updated)))
        Assert.assertFalse(copy.contains(text(R.string.diag_recent)))
        Assert.assertFalse(copy.contains("app.spectra"))
        Assert.assertEquals(initialState.requested,app.controller.state.value.requested)
        Assert.assertEquals(initialState.previous,app.controller.state.value.previous)
    }

    @Test fun colorsCommitAndCancel() {
        open("SETTINGS")
        val start = app.repo.state.value
        val before = app.controller.state.value
        fun appearance() = find(R.string.theme_colors).performScrollTo().performClick()
        appearance()
        tag("hex").performScrollTo().performTextReplacement("bad")
        tag("primaryFooter").assertIsNotEnabled()
        tag("hex").performTextReplacement("1234ab")
        button(R.string.favorite).performScrollTo().performClick()
        button(R.string.unfavorite).assertExists()
        Assert.assertEquals(start,app.repo.state.value)
        tag("secondaryFooter").performClick()
        Assert.assertEquals(start,app.repo.state.value)
        appearance()
        tag("hex").performScrollTo().performTextReplacement("1234Ab")
        button(R.string.favorite).performScrollTo().performClick()
        tag("primaryFooter").performClick()
        rule.waitUntil(6000) { app.repo.state.value.prefs.accent == 0x1234AB }
        val custom = app.repo.state.value.prefs
        Assert.assertTrue(custom.colors.contains(0x1234AB))
        Assert.assertEquals(0x1234AB,custom.recent.first())
        appearance()
        tag("hex").performScrollTo().assertTextContains("#1234AB")
        if (supportsDynamic(rule.activity)) {
            find(R.string.dynamic).performScrollTo().performClick()
            tag("hex").assertDoesNotExist()
            find(R.string.dynamic).performClick()
            tag("hex").performScrollTo().assertTextContains("#1234AB")
        }
        find(R.string.restore_palette).performScrollTo().assertIsEnabled().performClick()
        find(R.string.restore_palette).assertIsNotEnabled()
        tag("hex").performScrollTo().assertTextContains("#C1FF00")
        tag("primaryFooter").performClick()
        rule.waitUntil(6000) { app.repo.state.value.prefs.accent == ACID }
        val after = app.repo.state.value
        Assert.assertEquals(custom.colors,after.prefs.colors)
        Assert.assertEquals(custom.recent,after.prefs.recent)
        Assert.assertEquals(start.catalog,after.catalog)
        Assert.assertEquals(before.requested,app.controller.state.value.requested)
    }

    @Test fun androidDisplayReportReadsOnlySpectraForTheCurrentUser() {
        val report = TintReport.parse("""
            Global saturation:
              Activated: false
            Reduce bright colors:
              Activated: true
              mStrength = 30
            App Saturation:
              org.example.player:
                0:
                  mSaturationLevels: {other.app=40, app.spectra=60}
                10:
                  mSaturationLevels: {app.spectra=70}
        """.trimIndent(), 0)
        Assert.assertEquals(false,report.active)
        Assert.assertEquals(30,report.strength)
        Assert.assertEquals(mapOf("org.example.player" to 60),report.layers)
    }

    @Test fun screenColorsAreExplicitAndSeparateFromTheLab() {
        Assume.assumeTrue(app.controller.state.value.connection.method == Access.DEMO)
        val before = app.controller.state.value
        find(R.string.screen_colors).assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        find(R.string.matrix_needed).assertIsDisplayed()
        tag("primaryFooter").assertIsNotEnabled()
        val red = text(R.string.red) + " · "
        rule.onNode(hasContentDescription(red,substring=true)).performScrollTo().performClick()
        rule.onNode(hasSetTextAction()).performTextReplacement("0,60")
        find(R.string.confirm_number).performClick()
        find(R.string.screen_reset).performScrollTo().assertIsEnabled().performClick()
        find(R.string.screen_reset).assertIsNotEnabled()
        tag("secondaryFooter").performClick()
        open("SETTINGS")
        openLab()
        find(R.string.screen_open).assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        tag("primaryFooter").assertIsNotEnabled()
        tag("secondaryFooter").performClick()
        Assert.assertEquals(before.requested,app.controller.state.value.requested)
        Assert.assertEquals(before.current,app.controller.state.value.current)
    }

    @Test fun saveNewLabValuesAndLoadThemInScreenColors() {
        val before = app.controller.state.value
        open("SETTINGS")
        openLab()
        fun expand(id: Int) = find(id).performSemanticsAction(SemanticsActions.OnClick)
        fun edit(id: Int, number: String) {
            rule.onNode(hasContentDescription(text(id)+" · ",substring=true))
                .performSemanticsAction(SemanticsActions.OnClick)
            rule.onNode(hasSetTextAction()).performTextReplacement(number)
            find(R.string.confirm_number).performSemanticsAction(SemanticsActions.OnClick)
        }
        expand(R.string.edit_color)
        edit(R.string.color_temp,"-25")
        edit(R.string.color_hue,"-60")
        expand(R.string.edit_light)
        edit(R.string.black_point,"12")
        edit(R.string.extra_dim,"20")
        expand(R.string.edit_effects)
        find(R.string.effect_sepia).performSemanticsAction(SemanticsActions.OnClick)
        edit(R.string.effect_amount,"70")
        find(R.string.screen_open).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitUntil(6000) { app.repo.state.value.prefs.lab.edits.amount == 70 }
        val saved = app.repo.state.value.prefs.lab.edits
        Assert.assertEquals(ColorEdits(warmth=-25,hue=-60,black=12,dim=20,
            effect=Effect.SEPIA,amount=70),saved)
        find(R.string.screen_reset).assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        find(R.string.screen_reset).assertIsNotEnabled()
        Assert.assertEquals(saved,app.repo.state.value.prefs.lab.edits)
        Assert.assertEquals(before.requested,app.controller.state.value.requested)
        tag("secondaryFooter").performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test fun liveColorsKeepTheLastEditWhileTheDisplayIsBusy() {
        val connection = Connection(Access.SYSTEM,1000,true,read=Reading(120,Problem.NONE),
            colors=ColorStatus(matrix=true))
        val state = MutableStateFlow(DisplayState(connection.copy(read=Reading(problem=Problem.FILTER))))
        val writes = mutableListOf<Tuning>()
        val first = Job()
        val records = Records(prefs=Preferences(motion=false,haptics=false,realtime=false))
        fun complete(edit: Tuning) {
            state.value = DisplayState(connection.copy(colors=ColorStatus(tuning=edit,matrix=true)),trialSeconds=12)
        }
        // Simulate a slow display. This test never contacts a real privileged service.
        rule.runOnUiThread {
            rule.activity.setContent {
                SpectraTheme(records.prefs) {
                    ScreenColorEditor(state,LabSettings(),records,{ tuning ->
                        writes += tuning
                        if (writes.size == 1) {
                            state.value = state.value.copy(applying=true)
                            first
                        } else {
                            complete(tuning)
                            Job().apply { complete() }
                        }
                    },{ Job().apply { complete() } },{})
                }
            }
        }
        val toggle = tag("liveScreenColors")
        toggle.assertDoesNotExist()
        rule.runOnIdle { state.value = DisplayState(connection) }
        val top = toggle.assertIsOff().fetchSemanticsNode().boundsInRoot.top
        find(R.string.edit_light).performScrollTo().performClick()
        find(R.string.dim_help).performScrollTo().assertIsDisplayed()
        for (hint in listOf(R.string.brightness_help,R.string.black_help,R.string.white_help))
            find(hint).assertExists()
        Assert.assertEquals(top,toggle.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top,1f)
        val slider = button(R.string.extra_dim).performScrollTo()
        fun dim(value: Float) = slider.performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
        dim(.25f)
        rule.runOnIdle { Assert.assertTrue(writes.isEmpty()) }
        toggle.performClick().assertIsOn()
        rule.runOnIdle { Assert.assertEquals(20,writes.single().edits.dim) }
        dim(.5f)
        dim(.75f)
        dim(0f)
        tag("primaryFooter").assertIsNotEnabled()
        rule.runOnIdle {
            complete(writes.single())
            first.complete()
        }
        rule.waitForIdle()
        rule.runOnIdle { Assert.assertEquals(listOf(20,0),writes.map { it.edits.dim }) }
        tag("primaryFooter").assertIsEnabled()
        toggle.performClick().assertIsOff()
        dim(.5f)
        rule.runOnIdle { Assert.assertEquals(2,writes.size) }
        tag("primaryFooter").assertIsEnabled()
    }

    @Test fun labNumbersAndFullscreen() {
        open("SETTINGS")
        val before = app.controller.state.value
        openLab()
        button(R.string.preview_full).performClick()
        button(R.string.preview_exit).assertIsDisplayed().performClick()
        button(R.string.preview_exit).assertDoesNotExist()
        val red = text(R.string.red) + " · "
        rule.onNode(hasContentDescription(red,substring=true)).performScrollTo().performClick()
        val input = rule.onNode(hasSetTextAction())
        input.performTextReplacement("2.01")
        find(R.string.confirm_number).assertIsNotEnabled()
        input.performTextReplacement("0,97")
        find(R.string.confirm_number).assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        val savedRed = red + decimal(97,rule.activity.resources.configuration.locales[0])
        rule.onNodeWithContentDescription(savedRed).assertExists()
        // The IME can still be resizing the sheet. Use the same button action as the matrix test.
        tag("primaryFooter").assertIsEnabled().assertTextContains(text(R.string.close))
            .performSemanticsAction(SemanticsActions.OnClick)
        find(R.string.lab_hint).assertDoesNotExist()
        rule.waitUntil(6000) { app.repo.state.value.prefs.lab.levels[1] == 97 }
        openLab()
        rule.onNodeWithContentDescription(savedRed).performScrollTo().assertIsDisplayed()
        Assert.assertEquals(before.requested,app.controller.state.value.requested)
        Assert.assertEquals(before.selected,app.controller.state.value.selected)
    }

    @Test fun manualHslAndWheel() {
        open("SETTINGS")
        find(R.string.theme_colors).performScrollTo().performClick()
        tag("hex").performScrollTo().performTextReplacement("#FF0000")
        rule.onNodeWithText("0°").performScrollTo().performClick()
        rule.onNode(hasSetTextAction() and !hasTestTag("hex")).performTextReplacement("240")
        find(R.string.confirm_number).performClick()
        tag("hex").performScrollTo().assertTextContains("#0000FF")
        button(R.string.color_wheel).performScrollTo().performTouchInput {
            swipe(center,centerRight,durationMillis = 450)
        }
        tag("hex").performScrollTo().assertTextContains("#FF0000")
        tag("secondaryFooter").performClick()
    }

    @Test fun updateChoicesAndConsent() {
        open("SETTINGS")
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text(R.string.manage_updates)))
        find(R.string.manage_updates).performClick()
        find(R.string.update_wifi).performScrollTo().assertIsOn()
        find(R.string.update_install_auto).performScrollTo().assertIsOff().performClick()
        find(R.string.update_install_choice).assertIsDisplayed()
        find(R.string.cancel).performClick()
        find(R.string.update_install_auto).assertIsOff()
        find(R.string.update_beta).performScrollTo().performClick()
        rule.waitUntil(6000) { app.repo.state.value.prefs.updates.beta }
        find(R.string.update_auto).performScrollTo().performClick()
        rule.waitUntil(6000) { !app.repo.state.value.prefs.updates.automatic }
        find(R.string.update_fetch).performScrollTo().assertIsNotEnabled()
        button(R.string.close).performClick()
    }
}
