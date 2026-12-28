@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
package app.spectra

import app.spectra.domain.*
import app.spectra.system.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

class ReadRecoveryTest {
    private val unclear = Reading(problem = Problem.FILTER)
    private fun valid(value: Int = 120) = Reading(value, Problem.NONE)

    private inner class Device(scope: TestScope) {
        var current = 120
        var reads: suspend () -> Reading = { valid(current) }
        var identity: (Int) -> Pair<Access,Int> = { Access.SYSTEM to 1000 }
        var permission: suspend (Int) -> Problem? = { null }
        var firstFailureAfterWrite = false
        val routes = mutableListOf<Access>()
        val sends = mutableListOf<Pair<Int,Int>>()
        val applied = mutableListOf<String>()
        val captured = mutableListOf<Int>()
        val controller = DisplayController(scope.backgroundScope, { captured += it }, { applied += it }) { route ->
            routes += route
            val index = routes.size
            object : Transport {
                override suspend fun probe(): Connection {
                    val (method,uid) = identity(index)
                    return Connection(method,uid,true,read = read())
                }
                override suspend fun accessIssue() = permission(index)
                override suspend fun read(): Reading {
                    if (firstFailureAfterWrite && sends.isNotEmpty()) {
                        firstFailureAfterWrite = false
                        return unclear
                    }
                    return reads()
                }
                override suspend fun send(value: Int) {
                    sends += index to value
                    current = value
                }
            }
        }
    }

    @Test fun liveIdentityRequiresAPresentGrantAndTheEffectiveUid() {
        val denied = shizukuIdentity(true,false,1000)
        assertTrue(denied.canRequest)
        assertNull(denied.uid)
        assertEquals(Problem.PERMISSION,denied.problem)
        assertEquals(Problem.LOST,shizukuIdentity(false,true,-1).problem)
        assertEquals(Problem.WRONG_UID,shizukuIdentity(true,true,2000).problem)
        assertEquals(Access.SHIZUKU,shizukuIdentity(false,true,2000).method)
        assertEquals(Access.SYSTEM,shizukuIdentity(false,true,1000).method)
    }

    @Test fun onlyExplicitAbsenceCountsAsAnUnavailableCompositor() {
        assertNull(compositorIssue("Service SurfaceFlinger: found"))
        assertEquals(Problem.NO_COMPOSITOR,compositorIssue("Service SurfaceFlinger: not found"))
        assertEquals(Problem.LOST,compositorIssue(null))
        assertEquals(Problem.LOST,compositorIssue("permission denied"))
    }

    @Test fun firstConnectionRecoversWithAFreshTransportAndNoWrite() = runTest {
        val d = Device(this)
        var count = 0
        d.reads = { if (++count < 3) unclear else valid(d.current) }
        d.controller.connect(Access.AUTO)
        assertEquals(1_000L,currentTime)
        assertEquals(listOf(Access.AUTO,Access.SYSTEM,Access.SYSTEM),d.routes)
        with(d.controller.state.value) {
            assertEquals(120,identified)
            assertEquals(120,selected)
            assertTrue(connection.usable)
            assertEquals(LinkState.ONLINE,connection.linkState)
            assertEquals(Check.UNTESTED,capabilities(true).write)
            assertNull(confirmed)
        }
        assertTrue(d.sends.isEmpty() && d.captured.isEmpty())
        assertTrue(d.controller.apply(125))
        assertEquals(listOf(3 to 125),d.sends)
    }

    @Test fun inspectRechecksWithoutOverwritingConfirmedValuesOrUserDraft() = runTest {
        val d = Device(this)
        d.controller.connect(Access.SYSTEM)
        assertTrue(d.controller.apply(125,"favorite"))
        d.controller.select(133,false)
        var count = 0
        d.reads = { if (++count == 1) unclear else valid(125) }
        val check = async { d.controller.inspect() }
        runCurrent()
        with(d.controller.state.value) {
            assertEquals(1,connection.readAttempt)
            assertEquals(Check.CHECKING,capabilities(true).read)
            assertFalse(connection.usable)
            assertNull(identified)
            assertEquals(125,confirmed)
        }
        assertFalse(d.controller.inspect())
        assertTrue(check.await())
        with(d.controller.state.value) {
            assertEquals(133,selected)
            assertEquals(125,identified)
            assertEquals("favorite",active)
            assertEquals(120,previous)
            assertEquals(Check.AVAILABLE,capabilities(true).write)
            assertEquals(0,connection.readAttempt)
        }
        assertEquals(listOf(1 to 125),d.sends)
        assertEquals(listOf("favorite"),d.applied)
        assertEquals(listOf(120),d.captured)
        assertTrue(d.controller.events.value.any { it.kind == EventKind.READ_RECOVERED && it.value == 125 })
    }

    @Test fun persistentAmbiguityIsNotIncompatibilityAndDoesNotPoll() = runTest {
        val d = Device(this)
        d.controller.connect(Access.SYSTEM)
        d.reads = { unclear }
        assertFalse(d.controller.inspect())
        assertEquals(2_500L,currentTime)
        assertEquals(4,d.routes.size)
        with(d.controller.state.value) {
            assertNull(identified)
            assertFalse(connection.usable)
            assertEquals(Check.INCONCLUSIVE,capabilities(true).read)
            assertEquals(Check.UNAVAILABLE,capabilities(true).write)
            assertEquals(Check.UNAVAILABLE,capabilities(true).automation)
        }
        advanceTimeBy(300_000)
        assertEquals(4,d.routes.size)
        d.reads = { valid(127) }
        assertTrue(d.controller.inspect())
        assertTrue(d.controller.state.value.connection.usable)
        assertEquals(127,d.controller.state.value.identified)
        assertTrue(d.sends.isEmpty())
    }

    @Test fun anInitialAmbiguousReadingDoesNotLeaveTheSliderAtNeutralAfterRefresh() = runTest {
        val d = Device(this)
        d.reads = { unclear }
        d.controller.connect(Access.SYSTEM)
        assertFalse(d.controller.state.value.connection.usable)
        d.reads = { valid(128) }
        assertTrue(d.controller.inspect())
        assertEquals(128,d.controller.state.value.selected)
        assertTrue(d.sends.isEmpty())
    }

    @Test fun expiredGrantStopsBeforeTheFirstRetry() = runTest {
        val d = Device(this)
        d.controller.connect(Access.SYSTEM)
        d.reads = { unclear }
        d.permission = { Problem.PERMISSION }
        assertFalse(d.controller.inspect())
        assertEquals(0L,currentTime)
        assertEquals(1,d.routes.size)
        assertTrue(d.controller.state.value.connection.canRequest)
        assertTrue(d.sends.isEmpty())
    }

    @Test fun initialIdentityCheckSharesTheRetryDeadline() = runTest {
        val d = Device(this)
        d.controller.connect(Access.SYSTEM)
        d.reads = { unclear }
        d.permission = { awaitCancellation() }
        assertFalse(d.controller.inspect())
        assertEquals(7_500L,currentTime)
        assertFalse(d.controller.state.value.connection.usable)
        assertTrue(d.sends.isEmpty())
    }

    @Test fun lossOfPermissionEndsAttemptsAndAllowsAnExplicitRequest() = runTest {
        val d = Device(this)
        d.controller.connect(Access.SYSTEM)
        d.reads = { if (d.routes.size == 1) unclear else valid() }
        d.permission = { if (it == 2) Problem.PERMISSION else null }
        assertFalse(d.controller.inspect())
        assertEquals(2,d.routes.size)
        with(d.controller.state.value) {
            assertFalse(connection.online)
            assertTrue(connection.canRequest)
            assertEquals(Check.UNAVAILABLE,capabilities(true).permission)
            assertNull(identified)
        }
        assertTrue(d.sends.isEmpty())
    }

    @Test fun changedUidOrMethodCannotReuseAnExistingGrant() = runTest {
        for (replacement in listOf(Access.SYSTEM to 1001,Access.SHIZUKU to 2000,Access.ROOT to 0)) {
            val d = Device(this)
            d.controller.connect(Access.SYSTEM)
            d.reads = { if (d.routes.size == 1) unclear else valid() }
            d.identity = { replacement }
            assertFalse(d.controller.inspect())
            assertFalse(d.controller.state.value.connection.online)
            assertFalse(d.controller.apply(130))
            assertTrue(d.sends.isEmpty())
            assertEquals(listOf(Access.SYSTEM,Access.SYSTEM),d.routes)
        }
    }

    @Test fun noSilentRootOrDemoFallbackWhenShellNeedsToReconnect() = runTest {
        val d = Device(this)
        d.identity = { Access.SHIZUKU to 2000 }
        d.controller.connect(Access.AUTO)
        d.reads = { if (d.routes.size < 3) Reading() else valid() }
        assertTrue(d.controller.inspect())
        assertEquals(listOf(Access.AUTO,Access.SHIZUKU,Access.SHIZUKU),d.routes)
        assertEquals(2000,d.controller.state.value.connection.uid)
        assertTrue(d.sends.isEmpty())
    }

    @Test fun staleResultCannotResurrectADisconnectedSession() = runTest {
        val d = Device(this)
        d.controller.connect(Access.SYSTEM)
        val gate = CompletableDeferred<Unit>()
        d.reads = { if (d.routes.size == 1) unclear else { gate.await(); valid() } }
        val check = async { d.controller.inspect() }
        advanceTimeBy(500)
        d.controller.disconnect()
        gate.complete(Unit)
        assertFalse(check.await())
        with(d.controller.state.value) {
            assertEquals(Problem.LOST,connection.problem)
            assertFalse(connection.online || connection.busy || inspecting)
            assertEquals(0,connection.readAttempt)
        }
        assertFalse(d.controller.events.value.any { it.kind == EventKind.READ_RECOVERED })
    }

    @Test fun stalledProbeIsBoundedAndReleasesTheDisplayLock() = runTest {
        val d = Device(this)
        d.controller.connect(Access.SYSTEM)
        d.reads = { if (d.routes.size == 1) unclear else awaitCancellation() }
        assertFalse(d.controller.inspect())
        assertEquals(7_500L,currentTime)
        assertFalse(d.controller.state.value.connection.busy)
        d.reads = { valid() }
        assertTrue(d.controller.inspect())
    }

    @Test fun failedPreflightNeverQueuesTheAdjustmentForLater() = runTest {
        val d = Device(this)
        d.controller.connect(Access.SYSTEM)
        d.reads = { if (d.routes.size == 1) Reading() else valid() }
        assertFalse(d.controller.apply(150,"other"))
        assertTrue(d.controller.state.value.connection.usable)
        assertEquals(120,d.controller.state.value.identified)
        assertTrue(d.sends.isEmpty() && d.applied.isEmpty() && d.captured.isEmpty())
    }

    @Test fun lostReadbackRechecksTheValueWithoutRepeatingTheWrite() = runTest {
        val d = Device(this)
        d.controller.connect(Access.SYSTEM)
        d.firstFailureAfterWrite = true
        assertTrue(d.controller.apply(135,"profile"))
        assertEquals(listOf(1 to 135),d.sends)
        assertEquals(listOf("profile"),d.applied)
        assertEquals(135,d.controller.state.value.confirmed)
        assertEquals(120,d.controller.state.value.previous)
    }
}
