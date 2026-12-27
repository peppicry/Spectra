@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
package app.spectra

import app.spectra.data.Records
import app.spectra.domain.*
import app.spectra.system.*
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

class BootProfileTest {
    private val natural = Profile("natural", value = 125)
    private val records = Records(Preferences(boot = true),
        Catalog(profiles = defaults() + natural, standard = natural.id), ready = true)

    private inner class Fixture(scope: TestScope) : Transport {
        val data = MutableStateFlow(records)
        var online = false
        var readable = true
        var refuse = false
        var current = 120
        var probes = 0
        var problem = Problem.NO_SERVICE
        var colors = ColorStatus()
        var duringRead: () -> Unit = {}
        val applied = mutableListOf<String>()
        val writes = mutableListOf<Int>()
        val controller = DisplayController(scope.backgroundScope, {}, { applied.add(it) }) { this }
        val restore = BootProfileRestore(data, controller, { scope.testScheduler.currentTime }) { mode, valid ->
            controller.connect(mode, bootPending = valid)
        }
        suspend fun run() = restore.run(natural, data.value.prefs.access, BOOT_WINDOW_MS)
        override suspend fun probe(): Connection {
            probes++
            return if (online) Connection(Access.SYSTEM, 1000, true, read = reading(), colors = colors)
                else Connection(Access.SHIZUKU, problem = problem)
        }
        private fun reading() = if (readable) Reading(current, Problem.NONE) else Reading()
        override suspend fun read(): Reading {
            duringRead()
            return reading()
        }
        override suspend fun send(value: Int) {
            writes += value
            if (!refuse) current = value
        }
    }

    @Test fun delayedBinderAfterUnlockRestoresAndConfirmsOnlyOnce() = runTest {
        val f = Fixture(this)
        val boot = async { f.run() }
        advanceTimeBy(11_000)
        assertTrue(f.controller.state.value.connection.local)
        assertTrue(f.writes.isEmpty())
        f.online = true
        f.controller.connect(Access.AUTO)
        assertTrue(boot.await())
        assertTrue(currentTime < 12_000)
        f.controller.connect(Access.AUTO)
        assertFalse(f.run())
        assertEquals(listOf(125), f.writes)
        assertEquals(listOf(natural.id), f.applied)
        with(f.controller.state.value) {
            assertEquals(125, confirmed)
            assertEquals(125, identified)
            assertEquals(125, selected)
            assertEquals(120, previous)
            assertEquals(natural.id, active)
        }
        assertFalse(f.controller.events.value.any { it.kind == EventKind.AUTOMATION })
    }

    @Test fun missedCallbackGetsASecondChanceWithoutPollingForever() = runTest {
        val f = Fixture(this)
        val boot = async { f.run() }
        advanceTimeBy(11_000)
        f.online = true
        assertTrue(boot.await())
        assertEquals(3, f.probes)
        assertEquals(listOf(125), f.writes)
    }

    @Test fun expiresAndDoesNotApplyOnALateReconnect() = runTest {
        val f = Fixture(this)
        assertFalse(f.run())
        assertEquals(BOOT_WINDOW_MS, currentTime)
        assertEquals(5, f.probes)
        f.online = true
        f.controller.connect(Access.AUTO)
        assertFalse(f.run())
        assertTrue(f.writes.isEmpty())
    }

    @Test fun manualSelectionDuringWaitWins() = runTest {
        val f = Fixture(this)
        val boot = async { f.run() }
        advanceTimeBy(6_000)
        f.controller.select(139, false)
        assertFalse(boot.await())
        assertEquals(6_000L, currentTime)
        f.online = true
        f.controller.connect(Access.AUTO)
        assertTrue(f.writes.isEmpty())
    }

    @Test fun adjustmentDuringFinalReadCancelsTheWrite() = runTest {
        val f = Fixture(this)
        f.online = true
        f.duringRead = { f.controller.select(132, false) }
        assertFalse(f.run())
        assertEquals(132, f.controller.state.value.selected)
        assertTrue(f.writes.isEmpty())
    }

    @Test fun automatedOrManualApplicationTakesPriority() = runTest {
        val f = Fixture(this)
        f.online = true
        f.controller.connect(Access.AUTO)
        assertTrue(f.controller.apply(135, "preset2", expected = 120))
        assertFalse(f.run())
        assertEquals(listOf(135), f.writes)
    }

    @Test fun permissionResultCanWakeTheJobWithoutRepeatedRequests() = runTest {
        val f = Fixture(this)
        f.problem = Problem.PERMISSION
        val boot = async { f.run() }
        advanceTimeBy(60_000)
        assertEquals(1, f.probes)
        f.online = true
        f.controller.connect(Access.AUTO)
        assertTrue(boot.await())
        assertEquals(listOf(125), f.writes)
    }

    @Test fun changedSettingsOrRemovedProfileEndTheWait() = runTest {
        for (replacement in listOf(
            records.copy(prefs = records.prefs.copy(boot = false)),
            records.copy(prefs = records.prefs.copy(access = Access.SYSTEM)),
            records.copy(catalog = records.catalog.remove(natural.id)),
            records.copy(catalog = records.catalog.copy(last = "preset2"))
        )) {
            val f = Fixture(this)
            val boot = async { f.run() }
            runCurrent()
            f.data.value = replacement
            assertFalse(boot.await())
            assertEquals(0L, currentTime)
            assertTrue(f.writes.isEmpty())
        }
    }

    @Test fun localOrDisabledNeverStartsAndLastProfileHasPriority() {
        assertNull(records.copy(prefs = records.prefs.copy(boot = false)).bootProfile())
        assertNull(records.copy(prefs = records.prefs.copy(access = Access.DEMO)).bootProfile())
        assertNull(records.copy(ready = false).bootProfile())
        assertEquals(natural, records.bootProfile())
        assertEquals(natural, records.copy(catalog = records.catalog.copy(last = "missing")).bootProfile())
        assertEquals("preset1", records.copy(catalog = records.catalog.copy(last = "preset1")).bootProfile()?.id)
    }

    @Test fun noWriteUntilARealReadingIsAvailable() = runTest {
        val f = Fixture(this)
        f.online = true
        f.readable = false
        val boot = async { f.run() }
        advanceTimeBy(7_000)
        assertTrue(f.writes.isEmpty())
        f.readable = true
        assertTrue(boot.await())
        assertEquals(120, f.controller.state.value.previous)
    }

    @Test fun startupDoesNotConsumeBootWhileOfflineOrRecovering() {
        val both = records.copy(prefs = records.prefs.copy(startup = true),
            catalog = records.catalog.copy(last = natural.id))
        val link = Connection(Access.SYSTEM,1000,true,read = Reading(120,Problem.NONE))
        assertNull(both.startupProfile(DisplayState(Connection())))
        assertNull(both.startupProfile(DisplayState(link.copy(recoveryPending = true))))
        assertEquals(natural,both.startupProfile(DisplayState(link)))
        assertEquals(natural,both.copy(prefs = both.prefs.copy(access = Access.DEMO))
            .startupProfile(DisplayState(Connection())))
    }

    @Test fun userAdjustmentCancelsTheScheduledJobOnce() = runTest {
        var cancellations = 0
        val controller = DisplayController(backgroundScope,{},{},cancelBoot = { cancellations++ })
        repeat(30) { controller.select(it,false) }
        assertEquals(1,cancellations)
    }

    @Test fun alreadyAppliedIsReadBackWithoutSendingACommand() = runTest {
        val f = Fixture(this)
        f.online = true
        f.current = 125
        assertTrue(f.run())
        assertTrue(f.writes.isEmpty())
        assertEquals(125, f.controller.state.value.confirmed)
    }

    @Test fun refusesToReplayAnUnconfirmedWrite() = runTest {
        val f = Fixture(this)
        f.online = true
        f.refuse = true
        assertFalse(f.run())
        assertFalse(f.run())
        assertNull(f.controller.state.value.confirmed)
        assertTrue(f.applied.isEmpty())
        assertEquals(listOf(125), f.writes)
    }

    @Test fun limitedConnectionCannotTruncateProfileOrPartiallyApplyIt() {
        val link = Connection(Access.SHIZUKU, 2000, true, read = Reading(120, Problem.NONE),
            colors = ColorStatus(relative = true, shellMax = 120))
        assertFalse(DisplayState(link).canRestore(natural))
        assertFalse(DisplayState(link.copy(recoveryPending = true)).canRestore(natural.copy(value = 100)))
        assertFalse(DisplayState(link, trialSeconds = 4).canRestore(natural.copy(value = 100)))
    }
}
