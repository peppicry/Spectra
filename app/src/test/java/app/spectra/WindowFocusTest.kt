package app.spectra

import app.spectra.domain.*
import app.spectra.system.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class WindowFocusTest {
    private val player = "example.video"
    private val editor = "example.editor"
    private val overlay = WindowHint("example.overlay", "android.view.ViewGroup", 0)
    private val prefs = Preferences(automation = true)
    private val catalog = Catalog(links = mapOf(player to Link("preset5"), editor to Link("preset2")))

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun startupSurfacesShareOneDeadlineAndOnlyTheLatestActivityIsUsed() = runTest {
        val first = WindowHint(player,"Splash",0)
        val batch = FocusBurst(first)
        val latest = first.copy(activity = "Main")
        val start = testScheduler.currentTime
        val work = async(start = CoroutineStart.UNDISPATCHED) {
            delay(remainingSettleMs(250,start,testScheduler.currentTime))
            confirmedFocus(null,false,batch.latest,{ WindowFocus.Unavailable },{ it == latest })
        }
        delay(130)
        assertTrue(batch.accept(first.copy(activity = "RenderSurface")))
        delay(100)
        assertTrue(batch.accept(latest))
        assertEquals(player,work.await())
        assertEquals(250L,testScheduler.currentTime)
        assertEquals(0L,remainingSettleMs(250,start,testScheduler.currentTime+10))
        assertEquals(120L,remainingSettleMs(250,20,150))
    }

    @Test fun burstsNeverJoinOtherAppsOrDisplaysAndDoNotMaskAnUnsettledRead() {
        val observed = WindowHint(player,"Splash",0)
        val batch = FocusBurst(observed)
        assertFalse(batch.accept(observed.copy(pkg=editor)))
        assertFalse(batch.accept(observed.copy(display=1)))
        assertFalse(batch.accept(observed.copy(display=null)))
        assertFalse(batch.needsRetry(observed,null))
        assertTrue(batch.accept(observed.copy(activity="Game")))
        assertFalse(batch.needsRetry(observed,player))
        assertTrue(batch.needsRetry(observed,editor))
        assertTrue(batch.needsRetry(observed,null))
        assertFalse(batch.needsRetry(batch.latest,null))
    }

    @Test fun packageComesFromTheActivityOwnerEvenWhenTheClassUsesAnotherNamespace() {
        val report = focusRecords(sequenceOf(
            "  Display: mDisplayId=0 (organized)",
            "  mCurrentFocus=Window{f6d2 u0 example.overlay/.Panel}",
            "  mFocusedApp=ActivityRecord{11414 u0 example.video/example.player.Main t998}",
            "  mSomeOtherField=private.window.Title"
        ))
        assertEquals("0 0 example.video\n", report)
        assertEquals(WindowFocus.App(player), parseFocus(report, 0, 0))
        assertEquals(WindowFocus.App(player), parseFocus(report, 0, null))
        assertEquals(WindowFocus.Changing, parseFocus(report, 10, 0))
    }

    @Test fun displaysAndUsersStaySeparateAndTransientWindowsHaveNoOwner() {
        val report = focusRecords(sequenceOf(
            "Display: mDisplayId=0", "mFocusedApp=ActivityRecord{abc u0 example.video/.Player t1}",
            "Display: mDisplayId=2", "mFocusedApp=ActivityRecord{def u10 example.editor/.Editor t2}"
        ))
        assertEquals(WindowFocus.App(editor), parseFocus(report, 10, 2))
        assertEquals(WindowFocus.Changing, parseFocus(report, 0, 2))
        assertEquals(WindowFocus.Changing, parseFocus(report, 0, null))
        assertEquals(WindowFocus.Changing, parseFocus(report, 0, 19))
        for (line in listOf("mFocusedApp=null", "mFocusedApp=ActivityRecord{bad}")) {
            assertEquals(WindowFocus.Changing, parseFocus(focusRecords(sequenceOf(line)), 0, null))
        }
        assertEquals(WindowFocus.Unavailable, parseFocus("", 0, null))
    }

    @Test fun floatingWindowsCannotCancelAnEntryOrRestoreWhileTheSameAppIsFocused() = runTest {
        val session = Session(120, 0)
        for (current in listOf(null, session)) {
            val target = confirmedFocus(if (current == null) null else player, current != null,
                overlay, { WindowFocus.App(player) }, { error("Report takes priority") })
            assertEquals(AppPlan(AppColors(0,Tuning()), "preset5",player), planFor(target, false, prefs, catalog, current))
        }
    }

    @Test fun rotationAndTransientLauncherKeepTheProfileAndUnknownFocusDefersAWrite() = runTest {
        for (sample in listOf(WindowFocus.Changing, WindowFocus.App("example.launcher"))) {
            val before = listOf(sample, WindowFocus.App(player)).iterator()
            val owner = confirmedFocus(player, true, overlay, { before.next() }, { false })
            assertEquals(player, owner)
            assertFalse(before.hasNext())
        }
        var calls = 0
        assertNull(confirmedFocus(player, true, overlay, { calls++; WindowFocus.Changing }, { true }))
        assertEquals(2, calls)
    }

    @Test fun actualExitRestoresTheBaselineAndDirectSwitchAppliesTheNextProfile() = runTest {
        suspend fun transition(to: String): AppPlan? {
            val target = confirmedFocus(player, true, overlay, { WindowFocus.App(to) }, { false })
            return planFor(requireNotNull(target), false, prefs, catalog, Session(114, 0))
        }
        assertEquals(AppPlan(AppColors(114,Tuning()), finish=true), transition("example.home"))
        assertEquals(AppPlan(AppColors(135,Tuning()), "preset2",editor), transition(editor))
    }

    @Test fun missingReportUsesOnlyAnEventFromADeclaredActivity() = runTest {
        val valid = WindowHint(editor, "example.tools.Editor", null)
        for (hint in listOf(overlay, valid, null)) {
            val actual = confirmedFocus(player, true, hint, { WindowFocus.Unavailable }, { it == valid })
            assertEquals(if (hint == valid) editor else null, actual)
        }
    }

    @Test fun cancellationDuringAnExitDoesNotIssueAnotherProbeOrFinishAnOldPlan() = runTest {
        var probes = 0
        val task = launch(start = CoroutineStart.UNDISPATCHED) {
            confirmedFocus(player, true, overlay, { probes++; WindowFocus.App(editor) }, { true })
            fail("Stale exit was not cancelled")
        }
        task.cancelAndJoin()
        assertEquals(1, probes)
    }

    @Test fun focusChecksAreReadOnlyBoundedAndUseTheActiveConnection() = runTest {
        var calls = 0
        val transport = object : Transport {
            override suspend fun probe() = Connection(Access.ROOT, 0, true, read = read())
            override suspend fun read() = Reading(120, Problem.NONE)
            override suspend fun send(value: Int) = fail("Focus check wrote saturation")
            override suspend fun focusReport(): String = when (++calls) {
                1 -> throw IOException()
                2 -> awaitCancellation()
                else -> "0 0 example.video\n"
            }
        }
        val controller = DisplayController(backgroundScope, {}, {}, factory = { transport })
        assertEquals(WindowFocus.Changing, controller.windowFocus(0))
        controller.connect(Access.ROOT)
        val snapshot = controller.state.value
        assertEquals(WindowFocus.Unavailable, controller.windowFocus(0))
        assertEquals(WindowFocus.Unavailable, controller.windowFocus(0))
        assertEquals(WindowFocus.App(player), controller.windowFocus(0))
        assertEquals(3, calls)
        assertEquals(snapshot, controller.state.value)
    }
}
