package app.spectra

import app.spectra.domain.*
import app.spectra.system.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ShizukuSessionTest {
    private class Service(var uid: Int = 1000, var registered: Boolean = true, var allowed: Boolean = true) {
        var attaches = 0
        fun identify(systemOnly: Boolean): Connection {
            check(registered)
            return shizukuIdentity(systemOnly, allowed, uid.takeIf { allowed })
        }
        fun attach() {
            attaches++
            registered = true
        }
    }

    @Test fun liveHandleWithMissingClientRegistersOnceAndChecksEffectiveIdentity() {
        val service = Service(registered = false)
        repeat(2) { attempt ->
            val result = openSession(false, { service }, { it.identify(false) }, Service::attach)
            assertSame(service, result.server)
            assertEquals(Problem.NONE, result.connection.problem)
            assertEquals(1000, result.connection.uid)
            assertEquals(Access.SYSTEM, result.connection.method)
            assertEquals(attempt == 0, result.connection.sessionRenewed)
            assertFalse(result.connection.online) // compositor read still outstanding
        }
        assertEquals(1, service.attaches)
    }

    @Test fun successfulRegistrationDoesNotGrantPermissionOrChangeTheChosenRoute() {
        val service = Service(2000, registered = false, allowed = false)
        val missing = openSession(true, { service }, { it.identify(true) }, Service::attach).connection
        assertEquals(Problem.PERMISSION, missing.problem)
        assertTrue(missing.canRequest)
        assertNull(missing.uid)
        assertEquals(Problem.PERMISSION, openSession(true, { service }, { it.identify(true) }, Service::attach).connection.problem)
        assertEquals(1, service.attaches)
        service.allowed = true
        assertEquals(Problem.WRONG_UID, openSession(true, { service }, { it.identify(true) }, Service::attach).connection.problem)
        val shell = openSession(false, { service }, { it.identify(false) }, Service::attach).connection
        assertEquals(Access.SHIZUKU, shell.method)
        assertEquals(2000, shell.uid)
        assertEquals(1, service.attaches)
    }

    @Test fun replacementDuringRegistrationDiscardsPreviousGrant() {
        val old = Service(registered = false)
        val fresh = Service(2000, allowed = false)
        var current = old
        val result = openSession(false, { current }, { it.identify(false) }) {
            it.attach()
            current = fresh
        }
        assertSame(fresh, result.server)
        assertEquals(Problem.PERMISSION, result.connection.problem)
        assertFalse(result.connection.sessionRenewed)
        assertNull(result.connection.uid)
        assertEquals(0, fresh.attaches)
    }

    @Test fun absentOrRetiredServiceNeverLooksConnected() {
        var current: Service? = null
        fun probe() = openSession(false, { current }, { it.identify(false) }) { it.attaches++ }
        assertEquals(Problem.NO_SERVICE, probe().connection.problem)
        val retired = Service(registered = false)
        current = retired
        val result = probe()
        assertEquals(1, retired.attaches)
        assertFalse(result.connection.online || result.connection.canRequest)
        assertEquals(Problem.SESSION_EXPIRED, result.connection.problem)
        assertEquals(Check.UNAVAILABLE, DisplayState(result.connection).capabilities(true).write)
    }

    @Test fun deniedOrCancelledChecksNeverAttemptRegistration() {
        val server = Service()
        val denied = openSession(false, { server }, { throw SecurityException() }, Service::attach)
        assertEquals(Problem.DENIED, denied.connection.problem)
        assertThrows(CancellationException::class.java) {
            openSession(true, { server }, { throw CancellationException() }, Service::attach)
        }
        assertEquals(0, server.attaches)
    }

    @Test fun reconnectRenewsWithoutWritingOrReplayingAnEdit() = runTest {
        val service = Service()
        var probes = 0
        var sends = 0
        val controller = DisplayController(backgroundScope, { fail() }, { fail() }) { mode ->
            object : Transport {
                override suspend fun probe(): Connection {
                    probes++
                    val link = openSession(mode == Access.SYSTEM, { service },
                        { it.identify(true) }, Service::attach).connection
                    return link.copy(online = true, read = read())
                }
                override suspend fun read() = Reading(120, Problem.NONE)
                override suspend fun send(value: Int) { sends++ }
                override suspend fun accessIssue() = service.identify(true).problem.takeUnless { it == Problem.NONE }
            }
        }
        controller.connect(Access.SYSTEM)
        controller.select(135, false)
        service.registered = false
        controller.connect(Access.SYSTEM, serviceEvent = true)
        controller.connect(Access.SYSTEM, serviceEvent = true)
        assertEquals(2, probes)
        assertEquals(1, service.attaches)
        assertEquals(EventKind.SESSION_RENEWED, controller.events.value.first().kind)
        assertEquals(120, controller.state.value.identified)
        assertEquals(135, controller.state.value.selected)
        assertEquals(0, sends)
        assertEquals(Write.UNKNOWN, controller.state.value.saturationWrite)
    }
}
