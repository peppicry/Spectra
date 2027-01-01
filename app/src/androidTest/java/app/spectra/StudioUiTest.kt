package app.spectra

import android.graphics.Bitmap
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.spectra.system.LiveService
import app.spectra.domain.HomeLayout
import app.spectra.domain.Preferences
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class StudioUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.application as Spectra
    private val repo get() = app.repo
    private lateinit var saved: Preferences
    private fun text(id: Int) = rule.onNodeWithText(rule.activity.getString(id))
    private fun tag(id: String) = rule.onNodeWithTag(id)
    private fun open(id: Int) = text(id).performScrollTo().performClick()
    private fun capture(name: String) {
        rule.waitForIdle()
        if (InstrumentationRegistry.getArguments().getString("studioProof") != "yes") return
        android.os.SystemClock.sleep(480) // Let the last ripple finish before capturing the optional proof.
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        try {
            File(rule.activity.getExternalFilesDir(null), "studio-$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { bitmap.recycle() }
    }

    @Before fun init() {
        rule.waitUntil(25000) { repo.state.value.ready && !app.controller.state.value.connection.busy }
        saved = repo.state.value.prefs
        val language = InstrumentationRegistry.getArguments().getString("studioLanguage") ?: saved.language
        runBlocking { repo.preferences {
            it.copy(home=HomeLayout(), expressiveDesign=true, motion=false, language=language)
        } }
        rule.waitUntil(16000) { repo.state.value.prefs.home==HomeLayout() && !repo.state.value.prefs.motion &&
            (language.isEmpty() || rule.activity.resources.configuration.locales[0].toLanguageTag().startsWith(language)) }
        rule.waitForIdle()
    }

    @After fun reset() {
        if (!::saved.isInitialized) return
        val changedLanguage = repo.state.value.prefs.language != saved.language
        runBlocking { repo.preferences { saved } }
        if (changedLanguage) {
            // A locale change recreates MainActivity. Complete it before the next test can install a fixture.
            rule.waitUntil(20000) {
                repo.state.value.prefs.language == saved.language &&
                    AppCompatDelegate.getApplicationLocales().toLanguageTags() == saved.language
            }
            rule.waitForIdle()
        }
    }

    private fun assertTools() {
        listOf(R.string.edit_home, R.string.overlay_title, R.string.ambient_auto_title, R.string.pin_title,
            R.string.app_groups, R.string.inspect_title, R.string.trail_title, R.string.guide_title,
            R.string.game_title, R.string.photo_mode_title, R.string.hdr_title,
            R.string.mix_hsl).forEach { text(it).assertExists() }
        listOf("Acesso híbrido", "Hybrid access", "Hybridzugriff", "Spectra Shell").forEach {
            rule.onNodeWithText(it, substring = true).assertDoesNotExist()
        }
    }

    @Test fun homeToolsAreReachableAndPersistOnlyAfterSave() {
        val before = app.controller.state.value.requested
        open(R.string.studio)
        assertTools()
        capture("tools")
        open(R.string.edit_home)
        text(R.string.small_photo).performClick()
        capture("edit")
        tag("secondaryFooter").performClick()
        rule.waitForIdle()
        assertFalse(repo.state.value.prefs.home.compact)
        open(R.string.studio)
        open(R.string.edit_home)
        text(R.string.small_photo).performClick()
        tag("primaryFooter").performClick()
        rule.waitUntil(8000) { repo.state.value.prefs.home.compact }
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        assertTrue(repo.state.value.prefs.home.compact)
        assertEquals(before,app.controller.state.value.requested)
    }

    @Test fun allHueBandsRemainLocalAndCancelKeepsTheOriginal() {
        val before = repo.state.value.prefs.mixer
        val requested = app.controller.state.value.requested
        open(R.string.studio)
        open(R.string.mix_hsl)
        val marks=listOf(R.string.red,R.string.hsl_orange,R.string.hsl_yellow,R.string.green,
            R.string.hsl_cyan,R.string.blue,R.string.hsl_purple,R.string.hsl_pink)
        for (id in marks) {
            val label=rule.activity.getString(id)
            rule.onNodeWithContentDescription(label).performScrollTo().performClick().assertIsSelected()
        }
        capture("hsl")
        tag("secondaryFooter").performClick()
        rule.waitForIdle()
        assertEquals(before,repo.state.value.prefs.mixer)
        assertEquals(requested,app.controller.state.value.requested)
    }

    @Test fun guideDoesNotApplyAndClassicModeHasTheSameTools() {
        runBlocking { repo.preferences { it.copy(expressiveDesign=false) } }
        rule.waitUntil(8000) { !repo.state.value.prefs.expressiveDesign }
        val display = app.controller.state.value.requested
        open(R.string.studio)
        assertTools()
        capture("classic")
        open(R.string.guide_title)
        for (hint in listOf(R.string.guide_black,R.string.guide_white,R.string.guide_temp)) {
            text(hint).assertExists()
            tag("primaryFooter").performClick()
        }
        text(R.string.guide_contrast).assertExists()
        capture("calibration")
        text(R.string.save_to_lab).performScrollTo().assertIsDisplayed()
        assertEquals(display,app.controller.state.value.requested)
    }

    @Test fun openingTheLiveToolsNeverStartsAServiceOrAPin() {
        val before = app.controller.state.value.requested
        val pinned = app.controller.pinned.value
        val live = LiveService.state.value
        for ((title,copy) in listOf(
            R.string.game_title to R.string.game_note,
            R.string.photo_mode_title to R.string.photo_note,
            R.string.hdr_title to R.string.hdr_note,
            R.string.overlay_title to R.string.panel_note,
            R.string.ambient_auto_title to R.string.ambient_note,
            R.string.pin_title to R.string.pin_note,
            R.string.trail_title to R.string.session_only,
            R.string.inspect_title to R.string.inspect_note)) {
            open(R.string.studio)
            open(title)
            text(copy).assertExists()
            if (title==R.string.ambient_auto_title) capture("light")
            rule.onNodeWithContentDescription(rule.activity.getString(R.string.close)).performClick()
            rule.waitForIdle()
        }
        assertEquals(pinned,app.controller.pinned.value)
        assertEquals(before,app.controller.state.value.requested)
        assertEquals(live.panel,LiveService.state.value.panel)
        assertEquals(live.light,LiveService.state.value.light)
        assertEquals(live.hdr,LiveService.state.value.hdr)
    }

    @Test fun newGroupCancelNeverChangesCatalog() {
        val original = repo.state.value.catalog
        open(R.string.studio)
        open(R.string.app_groups)
        text(R.string.new_group).performClick()
        tag("primaryFooter").assertIsNotEnabled()
        rule.waitForIdle()
        val members = rule.onAllNodesWithTag("groupMember")
        if (members.fetchSemanticsNodes().isNotEmpty()) members[0].performClick().assertIsOn()
        capture("groups")
        tag("secondaryFooter").performClick()
        text(R.string.new_group).assertExists()
        assertEquals(original,repo.state.value.catalog)
    }
}
