package app.spectra

import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.spectra.data.Records
import app.spectra.domain.*
import app.spectra.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.*
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ExpressiveUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.application as Spectra
    private val repo get() = app.repo
    private lateinit var initial: Records
    private fun tag(id: String) = rule.onNodeWithTag(id)
    private fun text(id: Int) = rule.onNodeWithText(rule.activity.getString(id))
    private fun open(name: String) {
        tag("nav_"+name).performClick()
        rule.waitForIdle()
        tag("nav_"+name).assertIsSelected()
    }
    private fun style(enabled: Boolean) {
        runBlocking { repo.preferences { it.copy(expressiveDesign=enabled) } }
        rule.waitUntil(8000) { repo.state.value.prefs.expressiveDesign == enabled }
        rule.waitForIdle()
    }
    @Before fun start() {
        rule.waitUntil(20000) { repo.state.value.ready && !app.controller.state.value.connection.busy }
        initial = repo.state.value
        style(false)
    }
    @After fun reset() {
        if (::initial.isInitialized) runBlocking { repo.preferences { initial.prefs } }
    }

    @Test fun previewCancelSaveAndRecreate() {
        open("SETTINGS")
        val before = repo.state.value
        val display = app.controller.state.value
        fun openPicker() = text(R.string.theme_colors).performScrollTo().performClick()
        openPicker()
        tag("classicStyle").assertIsSelected()
        tag("expressiveStyle").performScrollTo().performClick().assertIsSelected()
        tag("classicStyle").assertIsNotSelected().performScrollTo().performClick().assertIsSelected()
        tag("expressiveStyle").assertIsNotSelected().performScrollTo().performClick().assertIsSelected()
        assertEquals(before,repo.state.value)
        tag("secondaryFooter").performClick()
        rule.waitForIdle()
        assertEquals(before,repo.state.value)
        tag("floatingNavigation").assertDoesNotExist()
        openPicker()
        tag("expressiveStyle").performScrollTo().performClick()
        tag("primaryFooter").performClick()
        rule.waitUntil(8000) { repo.state.value.prefs.expressiveDesign }
        rule.waitForIdle()
        assertEquals(before.copy(prefs=before.prefs.copy(expressiveDesign=true)),repo.state.value)
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        tag("expressiveSettings").assertExists()
        tag("category_PALETTE").performScrollTo().performClick()
        tag("expressiveStyle").assertIsSelected()
        tag("classicStyle").performScrollTo().performClick()
        tag("primaryFooter").performClick()
        rule.waitUntil(8000) { !repo.state.value.prefs.expressiveDesign }
        rule.waitForIdle()
        tag("expressiveSettings").assertDoesNotExist()
        assertEquals(before,repo.state.value)
        assertEquals(display.requested,app.controller.state.value.requested)
        assertEquals(display.previous,app.controller.state.value.previous)
    }

    @Test fun backupKeepsDesignAndOldBackupsUseClassic() {
        style(true)
        val file = File.createTempFile("spectra-style-",".json",app.cacheDir)
        try {
            val uri = Uri.fromFile(file)
            runBlocking { repo.transfer(uri,false,false) }
            val raw = org.json.JSONObject(file.readText())
            assertTrue(raw.getBoolean("expressiveDesign"))
            style(false)
            runBlocking { repo.transfer(uri,true,false) }
            rule.waitUntil(8000) { repo.state.value.prefs.expressiveDesign }
            raw.remove("expressiveDesign")
            file.writeText(raw.toString())
            runBlocking { repo.transfer(uri,true,false) }
            rule.waitUntil(8000) { !repo.state.value.prefs.expressiveDesign }
            assertEquals(initial.prefs.copy(expressiveDesign=false),repo.state.value.prefs)
            assertEquals(initial.catalog,repo.state.value.catalog)
        } finally { file.delete() }
    }

    @Test fun cardsAndNumericDialogLeaveTheDisplayAloneOnCancel() {
        Assume.assumeTrue(app.controller.state.value.connection.method == Access.DEMO)
        style(true)
        val before = app.controller.state.value
        val left = tag("selectSaturation").assertIsSelected().assertHeightIsAtLeast(48.dp)
        val right = tag("selectContrast").assertIsNotSelected().assertHeightIsAtLeast(48.dp)
        assertTrue(left.fetchSemanticsNode().boundsInRoot.right <= right.fetchSemanticsNode().boundsInRoot.left)
        right.performClick().assertIsSelected()
        left.assertIsNotSelected()
        tag("manual").assertHeightIsAtLeast(48.dp).performClick()
        rule.onNode(hasSetTextAction()).performTextReplacement("1,37")
        text(R.string.cancel).performClick()
        left.performClick().assertIsSelected()
        left.performClick()
        rule.onNode(hasSetTextAction()).assertExists()
        text(R.string.cancel).performClick()
        tag("displayScale").assertExists()
        assertEquals(before,app.controller.state.value)
    }

    @Test fun overflowAndThemeSubmenuKeepSelectionUntilSave() {
        style(true)
        val before = repo.state.value
        rule.onNodeWithContentDescription(rule.activity.getString(R.string.more)).performClick()
        text(R.string.appearance).assertHeightIsAtLeast(48.dp).performClick()
        tag("expressiveStyle").assertIsSelected()
        text(R.string.theme).performClick()
        rule.onNode(isSelected() and hasAnyAncestor(isPopup())).assertHeightIsAtLeast(48.dp).performClick()
        rule.onNode(isPopup()).assertDoesNotExist()
        repeat(2) {
            tag("classicStyle").performClick().assertIsSelected()
            tag("expressiveStyle").performClick().assertIsSelected()
        }
        tag("classicStyle").performClick().assertIsSelected()
        tag("secondaryFooter").performClick()
        rule.waitForIdle()
        assertEquals(before,repo.state.value)
        tag("nav_HOME").assertIsSelected()
    }

    @Test fun scheduledProfilesUseTheSamePickerAndCancelKeepsTheTime() {
        style(true)
        val before = repo.state.value
        open("SETTINGS")
        tag("expressiveSettings").performScrollToNode(hasTestTag("category_AUTOMATION"))
        tag("category_AUTOMATION").performScrollTo().performClick()
        text(R.string.schedule_title).performClick()
        tag("scheduleTime").performScrollTo().performClick()
        text(R.string.cancel).performClick()
        text(R.string.time_profile).performClick()
        rule.onNode(isSelected() and hasAnyAncestor(isPopup())).assertIsDisplayed().performClick()
        rule.onNode(isPopup()).assertDoesNotExist()
        assertEquals(before,repo.state.value)
    }

    @Test fun navigationAndSearchSurviveTheSwitchWithMotionOff() {
        runBlocking { repo.preferences { it.copy(motion=false) } }
        style(true)
        val original = repo.state.value
        for (page in Page.entries) {
            tag("nav_"+page.name).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }
        open("APPS")
        rule.onNode(hasSetTextAction()).performTextReplacement("spectra-0-empty")
        rule.waitUntil(8000) { rule.onAllNodesWithText(rule.activity.getString(R.string.no_apps)).fetchSemanticsNodes().isNotEmpty() }
        open("SETTINGS")
        tag("category_GENERAL").performScrollTo().performClick()
        text(R.string.language).assertExists()
        rule.onNodeWithContentDescription(rule.activity.getString(R.string.close)).performClick()
        rule.waitUntil(5000) { rule.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        style(false)
        tag("floatingNavigation").assertDoesNotExist()
        open("APPS")
        rule.waitUntil(6000) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasSetTextAction()).assertTextContains("spectra-0-empty")
        style(true)
        rule.onNode(hasSetTextAction()).assertTextContains("spectra-0-empty")
        open("PROFILES")
        text(R.string.new_profile).assertExists()
        open("HOME")
        tag("displayScale").assertExists()
        assertEquals(original,repo.state.value)
    }

    @Test fun quickTilesUseTheSamePreferences() {
        style(true)
        open("SETTINGS")
        val p = repo.state.value.prefs
        fun toggle(id: Int, expected: (Preferences) -> Boolean) {
            text(id).performScrollTo().performClick()
            rule.waitUntil(6000) { expected(repo.state.value.prefs) }
            rule.waitForIdle()
        }
        toggle(R.string.motion) { it.motion != p.motion }
        toggle(R.string.haptics) { it.haptics != p.haptics }
        if (supportsDynamic(app)) toggle(R.string.dynamic) { it.dynamic != p.dynamic }
        assertEquals(p.accent,repo.state.value.prefs.accent)
        assertEquals(p.recent,repo.state.value.prefs.recent)
        tag("category_PALETTE").performScrollTo().performClick()
        val inSheet = rule.onNode(hasText(rule.activity.getString(R.string.motion)) and hasAnyAncestor(isDialog()))
        if (p.motion) inSheet.performScrollTo().assertIsOff() else inSheet.performScrollTo().assertIsOn()
        tag("secondaryFooter").performClick()
    }

    @Test fun tabsReuseVisitedContentAndStopHiddenObservers() {
        val selected = mutableStateOf(Page.HOME)
        val created = mutableListOf<Page>()
        val owners = mutableMapOf<Page, androidx.lifecycle.LifecycleOwner>()
        val moving = mutableStateOf(false)
        rule.runOnUiThread {
            rule.activity.setContent {
                SpectraTheme(Preferences(motion=moving.value)) {
                    PageHost(selected.value,false) { page, _ ->
                        val owner = LocalLifecycleOwner.current
                        DisposableEffect(page,owner) {
                            created.add(page)
                            owners[page] = owner
                            onDispose { owners.remove(page) }
                        }
                        Box(Modifier.fillMaxSize().testTag("screen_${page.name}"))
                    }
                }
            }
        }
        rule.waitForIdle()
        assertEquals(listOf(Page.HOME),created)
        for (page in listOf(Page.PROFILES,Page.HOME,Page.APPS,Page.SETTINGS,Page.HOME)) {
            rule.runOnIdle { selected.value = page }
            rule.waitForIdle()
            tag("screen_${page.name}").assertIsDisplayed()
            rule.runOnIdle {
                for ((key,owner) in owners) {
                    assertEquals(if (key == page) Lifecycle.State.RESUMED else Lifecycle.State.CREATED,
                        owner.lifecycle.currentState)
                }
                moving.value = true
            }
            Page.entries.filterNot { it == page }.forEach { tag("screen_${it.name}").assertDoesNotExist() }
        }
        assertEquals(Page.entries.toList(),created)
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
        assertEquals(setOf(Page.HOME),owners.keys)
    }

    @Test fun fixedHomeBarLetsBothStylesScrollByTouch() {
        val modern = mutableStateOf(false)
        val scroll = ScrollState(0)
        val snack = SnackbarHostState()
        rule.runOnUiThread {
            rule.activity.setContent {
                SpectraTheme(Preferences(expressiveDesign=modern.value,motion=false)) {
                    Navigation(Page.HOME,{},snack,{}) { _,_ ->
                        Box(Modifier.fillMaxSize().testTag("scrollArea").verticalScroll(scroll)) {
                            Box(Modifier.height(3000.dp))
                        }
                    }
                }
            }
        }
        for (design in listOf(false,true)) {
            rule.runOnIdle { modern.value = design }
            val before = rule.runOnIdle { scroll.value }
            tag("scrollArea").performTouchInput { swipeUp(durationMillis=600) }
            rule.waitForIdle()
            assertTrue(scroll.value > before)
        }
    }

    @Test fun narrowNavigationKeepsTargetsSeparateWithLargeText() {
        val selected = mutableStateOf(Page.HOME)
        rule.runOnUiThread {
            rule.activity.setContent {
                val density = Density(LocalDensity.current.density,1.6f)
                CompositionLocalProvider(LocalDensity provides density) {
                    SpectraTheme(Preferences(expressiveDesign=true,motion=false)) {
                        Box(Modifier.width(310.dp)) {
                            FloatingNavigation(selected.value) { selected.value = it }
                        }
                    }
                }
            }
        }
        for (page in Page.entries) {
            tag("nav_"+page.name).performClick().assertIsSelected()
            val bounds = Page.entries.map { item ->
                tag("nav_"+item.name).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
                    .assertContentDescriptionEquals(rule.activity.getString(item.label))
                    .fetchSemanticsNode().boundsInRoot
            }
            assertTrue(bounds.zipWithNext().all { (left,right) -> left.right <= right.left })
        }
    }

    @Test fun lastCategoryIsReachableAndBackDiscardsTheDraft() {
        style(true)
        open("SETTINGS")
        val before = repo.state.value
        val list = tag("expressiveSettings")
        list.performScrollToNode(hasTestTag("category_ABOUT"))
        tag("category_ABOUT").performScrollTo().assertIsDisplayed()
        val bottom = tag("category_ABOUT").fetchSemanticsNode().boundsInRoot.bottom
        if (rule.onAllNodesWithTag("floatingNavigation").fetchSemanticsNodes().isNotEmpty())
            assertTrue(bottom <= tag("floatingNavigation").fetchSemanticsNode().boundsInRoot.top)
        list.performScrollToNode(hasTestTag("category_PALETTE"))
        tag("category_PALETTE").performScrollTo().performClick()
        tag("classicStyle").performScrollTo().performClick()
        androidx.test.espresso.Espresso.pressBack()
        rule.waitUntil(8000) { rule.onAllNodesWithTag("classicStyle").fetchSemanticsNodes().isEmpty() }
        tag("expressiveSettings").assertExists()
        assertEquals(before,repo.state.value)
    }

    @Test fun allCategoryPairsRemainReadableAcrossSeedsAndModes() {
        val ctx = app
        for (theme in Theme.entries) for (dynamic in listOf(false,true)) {
            for (dark in when(theme) {
                Theme.SYSTEM -> listOf(false,true)
                Theme.LIGHT -> listOf(false)
                else -> listOf(true)
            }) for (accent in swatches + listOf(0,0xFFFFFF,0x777777,0x020003,0x00FF00)) {
                val p = Preferences(theme=theme,accent=accent,dynamic=dynamic,expressiveDesign=true)
                val base = scheme(ctx,p,dark)
                val scheme = expressiveScheme(base)
                assertEquals(base.background,scheme.background)
                for ((fg,bg) in listOf(scheme.primary to scheme.surfaceContainerHigh,
                    scheme.onSurfaceVariant to scheme.surfaceContainerHigh,
                    scheme.onPrimary to scheme.primary,scheme.onPrimaryContainer to scheme.primaryContainer)) {
                    assertTrue(ColorUtils.calculateContrast(fg.toArgb(),bg.toArgb()) >= 4.5)
                }
                if (theme==Theme.AMOLED) assertEquals(android.graphics.Color.BLACK,scheme.background.toArgb())
                for (facet in Facet.entries) {
                    val t = facetColors(scheme.primary,dark,facet)
                    for (color in listOf(t.text,t.detail,t.accent)) {
                        assertTrue(ColorUtils.calculateContrast(color.toArgb(),t.surface.toArgb()) >= 4.5)
                    }
                }
            }
        }
    }
}
