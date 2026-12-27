package app.spectra

import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.spectra.domain.*
import app.spectra.ui.scheme
import app.spectra.ui.supportsDynamic
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.runBlocking
import app.spectra.data.Records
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
    }
    @After fun reset() {
        val records = initial ?: return
        val repository = app.repo
        runBlocking {
            repository.preferences { records.prefs }
            repository.catalog { records.catalog }
        }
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
        rule.waitUntil(10000) { notice.fetchSemanticsNodes().isEmpty() }
        find(R.string.restore).performScrollTo().performClick()
        val number = decimal(100,rule.activity.resources.configuration.locales[0])
        val neutral = hasText(text(R.string.neutral) + " · " + number) and hasClickAction()
        rule.waitUntil(7000) { rule.onAllNodes(neutral).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(neutral).performClick()
        rule.waitUntil(4000) { app.controller.state.value.confirmed == 100 }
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
        find(R.string.confirm_number).performClick()
        tag("primaryFooter").performClick()
        rule.waitUntil(6000) { app.repo.state.value.prefs.lab.levels[1] == 97 }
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
