package app.spectra

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.spectra.data.Records
import app.spectra.domain.*
import app.spectra.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class AppEditorTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.application as Spectra
    private val pkg = "app.spectra.test.editor"
    private lateinit var original: Catalog
    @Volatile private var closed = false

    @Before fun init() {
        rule.waitUntil(20000) { app.repo.state.value.ready }
        original = app.repo.state.value.catalog
    }
    @After fun reset() {
        if (::original.isInitialized) runBlocking { app.repo.catalog { original } }
    }

    private fun show(expressive: Boolean, lang: String, theme: Theme, scale: Float = 1f,
                     dynamic: Boolean=false, link: Link=Link()) {
        val prefs = Preferences(access=Access.DEMO,expressiveDesign=expressive,motion=false,
            theme=theme,haptics=false,dynamic=dynamic,accent=if (theme==Theme.LIGHT) 0x8B5CF6 else ACID)
        val data = Records(prefs,original.setLink(pkg,link))
        rule.runOnUiThread {
            val model = MainModel(app)
            val title = if (scale > 1f) "Anwendung mit einem ungewöhnlich langen Namen" else "Spectra"
            val icon = app.applicationInfo.loadIcon(app.packageManager).toBitmap(96,96).asImageBitmap()
            val config = Configuration(app.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(lang))
                fontScale=scale
            }
            val ctx = rule.activity.createConfigurationContext(config)
            rule.activity.setContent {
                val density = Density(LocalDensity.current.density,scale)
                CompositionLocalProvider(LocalConfiguration provides config,LocalContext provides ctx,
                    LocalDensity provides density) {
                    SpectraTheme(prefs) {
                        Surface {
                            if (lang=="en") AppEditor(model,data,pkg,mapOf(pkg to title),icon) { closed=true }
                            else AppEditorPanel(model,data,pkg,mapOf(pkg to title),icon) { closed=true }
                        }
                    }
                }
            }
        }
        rule.onNodeWithTag("appEditor").assertIsDisplayed()
        if (lang=="de") rule.onNodeWithTag("ruleTab1").assertTextEquals("Anpassen")
        if (lang=="pt-BR") rule.onNodeWithTag("ruleTab1").assertTextEquals("Personalizar")
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("screenshots") != "true") return
        val image = rule.onNodeWithTag("appEditor").captureToImage().asAndroidBitmap()
        File(rule.activity.cacheDir,"editor-$name.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG,100,it)
        }
    }
    private fun tab(n: Int) {
        val node = rule.onNodeWithTag("ruleTab$n")
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick().assertIsSelected()
    }
    private fun adjust(value: Int) {
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).onFirst().performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(value.toFloat()) }
        rule.waitForIdle()
    }

    @Test fun cancelDiscardsEveryTabWithoutWritingToTheDisplay() {
        show(true,"pt-BR",Theme.AMOLED,link=Link("preset1"))
        val before = app.controller.state.value.requested
        capture("profiles")
        tab(1)
        adjust(137)
        capture("colors")
        tab(2)
        capture("automation")
        rule.onNodeWithTag("appEnabled").performClick().assertIsOff()
        tab(0)
        rule.onNodeWithTag("secondaryFooter").performClick()
        rule.waitUntil(5000) { closed }
        assertEquals(original,app.repo.state.value.catalog)
        assertEquals(before,app.controller.state.value.requested)
    }

    @Test fun saveWithoutProfilePersistsExplicitNeutralAndOnlyThatField() {
        show(false,"en",Theme.LIGHT)
        tab(1)
        adjust(134)
        adjust(100)
        capture("classic")
        tab(0)
        rule.onNodeWithTag("primaryFooter").assertIsEnabled().performClick()
        rule.waitUntil(10000) { closed && pkg in app.repo.state.value.catalog.links }
        val catalog = app.repo.state.value.catalog
        assertEquals(original.profiles,catalog.profiles)
        assertEquals(Link().withField(Variant.BASE,Parameter.SATURATION,100),catalog.links[pkg])
    }

    @Test fun largeGermanTextKeepsActionsReachable() {
        show(true,"de",Theme.DARK,1.55f,dynamic=true,link=Link("preset2",enterMs=1500,rotate=true))
        tab(1)
        adjust(74)
        tab(2)
        capture("large")
        rule.onNodeWithTag("secondaryFooter").assertIsDisplayed()
        rule.onNodeWithTag("primaryFooter").assertIsEnabled().assertIsDisplayed()
        rule.onNodeWithTag("appEnabled").assertIsOn()
    }

    @Test fun daySwitchKeepsTimesInSameDraft() {
        val wanted = DayTimes(360,1350)
        show(true,"en",Theme.DARK,link=Link("preset1",times=wanted,enterMs=3500,leaveMs=5000))
        tab(2)
        for (label in listOf("Day and night","Fade in","Fade out")) repeat(2) {
            rule.onNodeWithText(label).performScrollTo().performClick()
            rule.waitForIdle()
        }
        rule.onNodeWithText("By orientation").performScrollTo().performClick()
        rule.onNodeWithTag("primaryFooter").performClick()
        rule.waitUntil(10000) { closed && pkg in app.repo.state.value.catalog.links }
        val current = app.repo.state.value.catalog.links.getValue(pkg)
        assertEquals(wanted,current.times)
        assertEquals(3500,current.enterMs)
        assertEquals(5000,current.leaveMs)
    }

    @Test fun automationRevealsDurationAndKeepsTimeAndOrientationOnSave() {
        show(true,"en",Theme.DARK)
        tab(2)
        rule.onNodeWithText("Duration").assertDoesNotExist()
        rule.onNodeWithText("Fade in").performScrollTo().performClick()
        rule.onNodeWithText("Duration").assertIsDisplayed()
        rule.onNodeWithText("Day and night").performScrollTo().performClick()
        rule.onNodeWithText("By orientation").performScrollTo().performClick()
        rule.onNodeWithTag("primaryFooter").performClick()
        rule.waitUntil(10000) { closed && pkg in app.repo.state.value.catalog.links }
        assertEquals(Link(enterMs=1800,times=DayTimes(),rotate=true),app.repo.state.value.catalog.links[pkg])
    }

    @Test fun resettingADraftNeverDeletesTheBaseProfile() {
        show(false,"en",Theme.SYSTEM,link=Link("preset4",delayMs=500))
        tab(2)
        rule.onNodeWithTag("resetRule").performScrollTo().performClick()
        rule.onNodeWithTag("appEnabled").assertIsOff().assertIsNotEnabled()
        rule.onNodeWithTag("primaryFooter").performClick()
        rule.waitUntil(10000) { closed }
        assertEquals(original.profiles,app.repo.state.value.catalog.profiles)
        assertFalse(pkg in app.repo.state.value.catalog.links)
    }
}
