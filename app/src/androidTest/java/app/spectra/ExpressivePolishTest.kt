package app.spectra

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.spectra.data.Records
import app.spectra.domain.*
import app.spectra.lab.MoreColors
import app.spectra.lab.ScreenColorEditor
import app.spectra.system.ColorStatus
import app.spectra.system.Connection
import app.spectra.system.DisplayState
import app.spectra.system.linkState
import app.spectra.ui.*
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExpressivePolishTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val system = Connection(Access.SYSTEM,1000,true,read=Reading(120,Problem.NONE),
        colors=ColorStatus(matrix=true))
    private val modern = Preferences(expressiveDesign=true,motion=false,haptics=false)
    private fun show(content: @Composable () -> Unit) {
        rule.runOnUiThread { rule.activity.setContent(content=content) }
    }

    @Composable private fun Sample(language: String, width: Int, scale: Float, prefs: Preferences,
                                   content: @Composable () -> Unit) {
        val ctx = LocalContext.current
        val actual = LocalConfiguration.current
        val config = remember(actual,language,scale) { Configuration(actual).apply {
            setLocale(Locale.forLanguageTag(language))
            fontScale=scale
        } }
        val localized = remember(ctx,config) { ctx.createConfigurationContext(config) }
        BoxWithConstraints {
            val density = Density(minOf(LocalDensity.current.density,constraints.maxWidth / width.toFloat()),scale)
            CompositionLocalProvider(LocalConfiguration provides config, LocalContext provides localized,
                LocalDensity provides density) {
                SpectraTheme(prefs) { Surface(Modifier.width(width.dp).testTag("sample"),color=cs.background) { content() } }
            }
        }
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("screenshots") != "true") return
        val bitmap = rule.onNodeWithTag("sample").captureToImage().asAndroidBitmap()
        File(rule.activity.cacheDir,"$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG,100,it)
        }
    }

    private fun SemanticsNodeInteraction.layout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val layout = results.single()
        val bounds = fetchSemanticsNode().boundsInRoot
        val text = layout.layoutInput.text.text
        val last = layout.lineCount - 1
        val report = "$text in $bounds, size ${layout.size}, paragraph ${layout.multiParagraph.width} x " +
            "${layout.multiParagraph.height}, ${layout.lineCount} lines, overflow=${layout.hasVisualOverflow}"
        // The semantics paragraph can include unused horizontal room. Check the
        // actual line extents and the visible text node, including parent clipping.
        assertEquals(report,text.length,layout.getLineEnd(last))
        assertTrue(report,layout.size.width <= bounds.width+1f && layout.size.height <= bounds.height+1f)
        for (i in 0..last) {
            assertFalse(report,layout.isLineEllipsized(i))
            assertTrue(report,layout.getLineLeft(i) >= -1f &&
                layout.getLineRight(i)-layout.getLineLeft(i) <= bounds.width+1f)
            assertTrue(report,layout.getLineBottom(i) <= bounds.height+1f)
        }
        return layout
    }

    @Test fun connectionTracksTheEffectiveMethodAndProtectsTheWordmark() {
        val link = mutableStateOf(system)
        val lang = mutableStateOf("pt-BR")
        val width = mutableIntStateOf(450)
        val scale = mutableFloatStateOf(1f)
        var opened = 0
        show {
            Sample(lang.value,width.intValue,scale.floatValue,modern) {
                ExpressiveHomeBar(link.value,{ opened++ }) {
                    Action(R.drawable.ic_more_vert,R.string.more) {}
                }
            }
        }
        fun check(text: String, lines: Int?=null) {
            val badge = rule.onNodeWithTag("connectionBadge").assertHasClickAction().assertIsDisplayed()
            capture("bar-${lang.value}-${width.intValue}-${link.value.method}-${link.value.linkState}")
            val label = rule.onNodeWithTag("connectionText",true).layout()
            assertEquals(text,label.layoutInput.text.text)
            if (lines != null) assertEquals(lines,label.lineCount)
            val bounds = badge.fetchSemanticsNode().boundsInRoot
            val logo = rule.onNodeWithTag("spectraWordmark").fetchSemanticsNode().boundsInRoot
            assertTrue(logo.right <= bounds.left || logo.bottom <= bounds.top)
            assertEquals(616f/122f,logo.width/logo.height,.12f)
        }
        check("System · Conectado",1)
        rule.onNodeWithTag("connectionBadge").performClick()
        assertEquals(1,opened)
        rule.runOnIdle { lang.value="en"; link.value=system.copy(method=Access.SHIZUKU,uid=2000) }
        check("ADB · Connected",1)
        rule.runOnIdle { link.value=link.value.copy(colors=ColorStatus(relative=true,shellMax=120)) }
        check("ADB · Limited access",1)
        rule.runOnIdle { link.value=system.copy(online=false,uid=null,problem=Problem.LOST) }
        check("Disconnected",1)
        rule.runOnIdle { link.value=system; lang.value="de"; width.intValue=390 }
        check("System\nVerbunden",2)
        rule.runOnIdle { width.intValue=320; scale.floatValue=1.6f }
        check("System · Verbunden",1)
        rule.runOnIdle { link.value=system.copy(read=Reading()) }
        check("System\nEingeschränkter Zugriff")
        rule.runOnIdle { link.value=system.copy(busy=true) }
        check("Verbindung wird hergestellt")
        rule.runOnIdle { link.value=system.copy(problem=Problem.DENIED) }
        check("System · Fehler")
    }

    @Test fun filtersRemainIndependentAtLargeFontSizes() {
        val assigned = mutableStateOf(false)
        val systemApps = mutableStateOf(false)
        val lang = mutableStateOf("pt-BR")
        show {
            Sample(lang.value,320,1.5f,modern.copy(theme=Theme.LIGHT,accent=0xFFFFFF)) {
                AppFilters(assigned.value,systemApps.value,{assigned.value=it},{systemApps.value=it})
            }
        }
        rule.onNodeWithText("Todos").assertIsSelected()
        rule.onNodeWithText("Configurados").performClick().assertIsSelected()
        rule.onNodeWithText("Apps do sistema").assertIsOff().performClick().assertIsOn()
        rule.runOnIdle { lang.value="de" }
        rule.onNodeWithText("Zugewiesen").assertIsSelected()
        rule.onNodeWithText("Alle").performClick().assertIsSelected()
        rule.onNodeWithText("System-Apps").assertIsOn()
        capture("filters-de")
        val bounds = listOf("Alle","Zugewiesen","System-Apps").map {
            rule.onNodeWithText(it,useUnmergedTree=true).layout()
            rule.onNodeWithText(it).assertHeightIsAtLeast(48.dp).fetchSemanticsNode().boundsInRoot
        }
        bounds.forEachIndexed { index, a -> bounds.drop(index+1).forEach { b -> assertFalse(a.overlaps(b)) } }
    }

    @Test fun effectChoicesStayInPlaceAndKeepOtherEdits() {
        val start = ColorEdits(warmth=20,black=-15,effect=Effect.SEPIA,amount=38)
        val edits = mutableStateOf(start)
        val writes = mutableListOf<ColorEdits>()
        show {
            Sample("pt-BR",390,1f,modern.copy(theme=Theme.AMOLED,accent=0xFF5700)) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    MoreColors(edits.value) { edits.value=it; writes+=it }
                }
            }
        }
        rule.onNodeWithText("Filtros").performClick()
        val labels = listOf("Nenhum","Escala de cinza","Sépia","Cinema","Filme fosco","Negativo")
        fun option(text: String) = rule.onNode(hasText(text) and isSelectable())
        val bounds = labels.map { option(it).assertHeightIsAtLeast(48.dp).fetchSemanticsNode().boundsInRoot }
        assertEquals(2,bounds.map { it.left }.distinct().size)
        assertEquals(3,bounds.map { it.top }.distinct().size)
        capture("effects-pt")
        option("Sépia").assertIsSelected().performClick()
        assertEquals(start,edits.value)
        assertTrue(writes.isEmpty())
        labels.forEachIndexed { index, text ->
            val effect = Effect.entries[index]
            option(text).performClick().assertIsSelected()
            rule.onAllNodes(isSelected()).assertCountEquals(1)
            assertEquals(start.copy(effect=effect,amount=100),edits.value)
            assertEquals(bounds[index],option(text).fetchSemanticsNode().boundsInRoot)
            rule.onNode(hasText(text) and hasAnyAncestor(isSelectable()),true).layout()
            val amount = rule.onNodeWithText("Intensidade")
            if (edits.value.blendable) amount.assertIsDisplayed() else amount.assertDoesNotExist()
            if (index == 0) capture("effects-pt-none")
        }
        rule.onNodeWithText("Filtros").performClick()
        rule.onAllNodes(isSelectable()).assertCountEquals(0)
        rule.onNodeWithText("Filtros").performClick()
        option("Negativo").assertIsSelected()
        assertEquals(6,writes.size)
    }

    @Test fun effectsFitLargeTypeWideLayoutsAndClassicMode() {
        val width = mutableIntStateOf(320)
        val classic = mutableStateOf(false)
        val edits = mutableStateOf(ColorEdits())
        show {
            val small = width.intValue == 320
            Sample(if (small) "de" else "en",width.intValue,if (small) 1.55f else 1f,
                modern.copy(theme=if (small) Theme.LIGHT else Theme.DARK,
                    dynamic=!small,expressiveDesign=!classic.value)) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                    MoreColors(edits.value) { edits.value=it }
                }
            }
        }
        rule.onNodeWithText("Filter").performClick()
        val options = rule.onAllNodes(isSelectable())
        options.assertCountEquals(6)
        listOf("Kein Filter","Graustufen","Sepia","Kino","Mattfilm","Negativ").forEach { label ->
            rule.onNode(hasText(label) and isSelectable()).performScrollTo().assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
            rule.onNode(hasText(label) and hasAnyAncestor(isSelectable()),true).layout()
        }
        capture("effects-de-large")
        rule.runOnIdle { width.intValue=720 }
        rule.onNode(hasText("Grayscale") and isSelectable()).performClick().assertIsSelected()
        rule.onNodeWithText("Intensity").assertIsDisplayed()
        assertEquals(3,options.fetchSemanticsNodes().map { it.boundsInRoot.left }.distinct().size)
        capture("effects-en-wide")
        rule.runOnIdle { classic.value=true }
        rule.onNodeWithText("Cinema").performClick()
        assertEquals(Effect.CINEMA,edits.value.effect)
        capture("effects-en-classic")
    }

    @Test fun expandingTheFilterSheetDoesNotStartALiveAdjustment() {
        val state = MutableStateFlow(DisplayState(system))
        val prefs = modern.copy(accent=0xFF5700,realtime=true)
        val sent = mutableListOf<Tuning>()
        show {
            SpectraTheme(prefs) {
                ScreenColorEditor(state,LabSettings(),Records(prefs=prefs),
                    { sent+=it; Job().apply { complete() } },{ Job().apply { complete() } },{})
            }
        }
        // A modal sheet has its own window and follows the actual activity locale.
        fun label(id: Int) = rule.activity.getString(id)
        rule.onNodeWithText(label(R.string.edit_effects)).performScrollTo().performClick()
        rule.onNodeWithText(label(R.string.effect_negative)).performScrollTo().assertIsDisplayed()
        rule.onNode(hasText(label(R.string.effect_none)) and isSelected()).assertIsDisplayed()
        rule.onNodeWithTag("liveScreenColors").assertIsOn()
        rule.onNodeWithText(label(R.string.close)).assertIsDisplayed()
        rule.runOnIdle { assertTrue(sent.isEmpty()) }
        if (InstrumentationRegistry.getArguments().getString("screenshots") == "true") {
            // ModalBottomSheet draws into a separate Android window above the activity.
            rule.waitForIdle()
            val bitmap = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
            val language = rule.activity.resources.configuration.locales[0].language
            File(rule.activity.cacheDir,"effects-sheet-$language.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG,100,it)
            }
        }
    }

    @Test fun automationAndSearchChangeToneWithoutChangingFilters() {
        val active = mutableStateOf(false)
        val query = mutableStateOf("")
        val prefs = mutableStateOf(modern.copy(theme=Theme.AMOLED,accent=0xFF5797))
        show {
            Sample("pt-BR",390,1f,prefs.value) {
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    AutomationCard(active.value,null,{active.value=it}) { _,_ -> }
                    AppSearch(query.value) { query.value=it }
                    AppFilters(false,false,{},{})
                }
            }
        }
        val panel = rule.onNodeWithText("Ativar automação")
        val field = rule.onNode(hasSetTextAction())
        fun color(node: SemanticsNodeInteraction) = node.captureToImage().toPixelMap().let {
            it[it.width/2,it.height/5]
        }
        for (theme in listOf(Theme.AMOLED,Theme.LIGHT,Theme.DARK,Theme.SYSTEM)) {
            rule.runOnIdle { prefs.value=prefs.value.copy(theme=theme,dynamic=theme==Theme.SYSTEM) }
            val before = color(panel)
            panel.assertIsOff().performClick().assertIsOn()
            capture("automation-$theme")
            assertNotEquals(before,color(panel))
            panel.performClick().assertIsOff()
        }
        val unfocused = color(field)
        field.performClick().assertIsFocused()
        assertNotEquals(unfocused,color(field))
        field.performTextInput("example.app")
        field.performImeAction()
        field.assertIsNotFocused().assertTextContains("example.app")
        rule.onNodeWithText("Todos").assertIsSelected()
        rule.onNodeWithText("Apps do sistema").assertIsOff()
    }

    @Test fun longRowsRemainReachableAndLinkSwitchDoesNotOpenThePicker() {
        val enabled = mutableStateOf(false)
        val app = "Bildschirmfarben und Helligkeit für den Nachtmodus"
        val profile = Profile("test","Abendlicht",130,Symbol.READ,0x000000)
        var chosen = -1
        show {
            Sample("de",320,1.3f,modern.copy(theme=Theme.DARK,accent=0)) {
                LazyColumn(Modifier.testTag("testList")) {
                    items(400,key={ it }) { index ->
                        val linked = index==399
                        AppRow(if (linked) app else "App $index","de.example.app$index",null,
                            profile.takeIf { linked },if (index==398) 87 else null,
                            if (linked) enabled.value else null,{enabled.value=it}) {chosen=index}
                    }
                }
            }
        }
        rule.onNodeWithTag("testList").performScrollToIndex(399)
        capture("long-rows-de")
        rule.onNodeWithText(app,useUnmergedTree=true).layout()
        rule.onNodeWithText(profile.name,useUnmergedTree=true).assertIsDisplayed().layout()
        rule.onNodeWithText("1,30").assertIsDisplayed()
        rule.onNode(isToggleable()).assertIsOff().performClick().assertIsOn()
        assertEquals(-1,chosen)
        rule.onNodeWithText(app).performClick()
        assertEquals(399,chosen)
        rule.onNodeWithText("87%",substring=true).performClick()
        assertEquals(398,chosen)
        rule.onNodeWithTag("testList").performScrollToIndex(0)
        val first = rule.onNodeWithText("App 0")
        val action = first.fetchSemanticsNode().config[SemanticsActions.OnClick]
        assertFalse(action.label.isNullOrBlank())
        first.performClick()
        assertEquals(0,chosen)
    }

    @Test fun expressiveThumbFollowsEachSwitchIncludingDisabledOnes() {
        val prefs = mutableStateOf(modern)
        val active = mutableStateOf(false)
        var count = 0
        show {
            SpectraTheme(prefs.value) {
                Column {
                    Toggle(R.string.live,active.value) { active.value=it; count++ }
                    Toggle(R.string.dynamic,true,enabled=false) { count++ }
                    Toggle(R.string.haptics,false,enabled=false) { count++ }
                }
            }
        }
        val marks = rule.onAllNodesWithTag("checkedThumb",true)
        marks.assertCountEquals(1)
        rule.onNodeWithText(rule.activity.getString(R.string.dynamic)).assertIsNotEnabled().assertIsOn()
        rule.onNodeWithText(rule.activity.getString(R.string.haptics)).assertIsNotEnabled().assertIsOff()
        rule.onNodeWithText(rule.activity.getString(R.string.live)).assertIsOff().performClick().assertIsOn()
        marks.assertCountEquals(2)
        assertEquals(1,count)
        rule.runOnIdle { prefs.value=modern.copy(expressiveDesign=false) }
        marks.assertCountEquals(0)
        rule.onNodeWithText(rule.activity.getString(R.string.live)).assertIsOn()
    }

    @Test fun screenColorsLiveSwitchUsesTheSameMarkAndRespectsBusyState() {
        val state = MutableStateFlow(DisplayState(system,applying=true))
        val saved = mutableListOf<Boolean>()
        show {
            SpectraTheme(modern) {
                ScreenColorEditor(state,LabSettings(),Records(prefs=modern.copy(realtime=false)),
                    { Job().apply { complete() } },{ Job().apply { complete() } },{},saveLive={saved+=it})
            }
        }
        val live = rule.onNodeWithTag("liveScreenColors")
        val mark = rule.onNode(hasTestTag("checkedThumb") and hasAnyAncestor(hasTestTag("liveScreenColors")),true)
        live.assertIsNotEnabled().assertIsOff()
        mark.assertDoesNotExist()
        rule.runOnIdle { state.value=DisplayState(system) }
        live.assertIsEnabled().performClick().assertIsOn()
        mark.assertIsDisplayed()
        live.performClick().assertIsOff()
        mark.assertDoesNotExist()
        assertEquals(listOf(true,false),saved)
    }
}
