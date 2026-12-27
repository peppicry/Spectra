package app.spectra

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.spectra.domain.*
import app.spectra.ui.scheme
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
            for (dark in listOf(true,false)) {
                val scheme = scheme(base,Preferences(accent = c, theme = if (dark) Theme.AMOLED else Theme.LIGHT),dark)
                val ratio = androidx.core.graphics.ColorUtils.calculateContrast(scheme.onPrimary.toArgb(),scheme.primary.toArgb())
                Assert.assertTrue(ratio >= 4.5)
            }
        }
    }

    @Test fun demoAdjustAndRestore() {
        ready()
        Assume.assumeTrue(app.controller.state.value.connection.method == Access.DEMO)
        button(R.string.increment).performClick()
        rule.waitUntil(4000) { app.controller.state.value.selected == 101 }
        tag("manual").performClick()
        rule.onNode(hasSetTextAction()).performTextReplacement("1,35")
        find(R.string.ok).performClick()
        find(R.string.apply).performScrollTo().performClick()
        rule.waitUntil(4000) { app.controller.state.value.confirmed == 135 }
        find(R.string.restore).performClick()
        val number = decimal(100,rule.activity.resources.configuration.locales[0])
        rule.onNode(hasText(text(R.string.neutral) + " · " + number) and hasClickAction()).performClick()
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
        find(R.string.local_only).assertIsDisplayed()
        find(R.string.matrix).performScrollTo().performClick()
        rule.onNodeWithText(text(R.string.rgb_hint)).performScrollTo().assertIsDisplayed()
    }
}
