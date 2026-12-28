package app.spectra

import app.spectra.domain.*
import app.spectra.system.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class DiagnosticsTest {
    private class Port : Transport {
        var saturation = 125
        var probes = 0
        var sends = 0
        var reads = 0
        var fail = false
        var revoked = false
        override suspend fun accessIssue() = if (revoked) Problem.PERMISSION else null
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun probe(): Connection {
            probes++
            return Connection(Access.SYSTEM,1000,true,read=read())
        }
        override suspend fun read(): Reading {
            reads++
            gate?.await()
            if (fail) error("read")
            return Reading(saturation,Problem.NONE)
        }
        override suspend fun send(value: Int) {
            sends++
            saturation=value
        }
    }

    @Test fun inspectionNeverWritesOrConfusesConnectionWithWriteAccess() = runTest {
        val port = Port()
        val captured = mutableListOf<Int>()
        val ctrl = DisplayController(backgroundScope,{ captured += it },{}) { port }
        ctrl.connect(Access.AUTO)
        val connected = ctrl.state.value
        assertEquals(Access.SYSTEM,connected.connection.method)
        assertEquals(1000,connected.connection.uid)
        assertTrue(ctrl.inspect())
        val checks = ctrl.state.value.capabilities(false)
        assertEquals(Check.AVAILABLE,checks.read)
        assertEquals(Check.UNTESTED,checks.write)
        assertEquals(Check.UNAVAILABLE,checks.automation)
        assertEquals(Check.UNTESTED,ctrl.state.value.capabilities(true).automation)
        assertEquals(Check.FAILED,ctrl.state.value.copy(saturationWrite=Write.REFUSED,
            connection=connected.connection.copy(write=Write.VERIFIED)).capabilities(true).automation)
        assertEquals(Check.UNAVAILABLE,checks.restore)
        assertEquals(0,port.sends)
        assertEquals(1,port.probes)
        assertTrue(captured.isEmpty())
        assertNull(ctrl.state.value.requested)
        assertNull(ctrl.state.value.confirmed)
        assertTrue(ctrl.apply(125))
        assertEquals(Check.UNTESTED,ctrl.state.value.capabilities(false).write)
        assertTrue(ctrl.apply(130))
        assertTrue(ctrl.inspect())
        val state = ctrl.state.value
        assertEquals(Check.AVAILABLE,state.capabilities(true).write)
        assertEquals(Check.UNTESTED,state.capabilities(true).restore)
        assertEquals(130,state.requested)
        assertEquals(130,state.confirmed)
        assertEquals(125,state.previous)
        assertEquals(listOf(125),captured)
        assertTrue(ctrl.apply(125))
        assertEquals(Check.AVAILABLE,ctrl.state.value.capabilities(false).restore)
        assertEquals(2,port.sends)
        assertTrue(ctrl.events.value.any { it.kind == EventKind.CONFIRMED })
    }

    @Test fun overlappingReadsAreSkippedAndFailureNeverPresentsACachedValue() = runTest {
        val port = Port()
        val ctrl = DisplayController(backgroundScope,{},{}) { port }
        ctrl.connect(Access.SYSTEM)
        ctrl.apply(135)
        val gate = CompletableDeferred<Unit>()
        port.gate = gate
        val first = async { ctrl.inspect() }
        kotlinx.coroutines.yield()
        assertTrue(ctrl.state.value.inspecting)
        assertFalse(ctrl.inspect())
        gate.complete(Unit)
        assertTrue(first.await())
        port.fail = true
        assertFalse(ctrl.inspect())
        assertEquals(135,ctrl.state.value.confirmed)
        assertNull(ctrl.state.value.identified)
        assertEquals(Check.FAILED,ctrl.state.value.capabilities(true).read)
        assertFalse(ctrl.state.value.inspecting)
        assertEquals(EventKind.READ_FAILED,ctrl.events.value.first().kind)
        port.revoked = true
        assertFalse(ctrl.inspect())
        assertFalse(ctrl.state.value.connection.online)
        assertTrue(ctrl.state.value.connection.canRequest)
        assertEquals(Check.UNAVAILABLE,ctrl.state.value.capabilities(true).permission)
        assertEquals(Check.AVAILABLE,ctrl.state.value.capabilities(true).service)
        ctrl.disconnect()
        assertFalse(ctrl.inspect())
        assertEquals(Check.UNAVAILABLE,ctrl.state.value.capabilities(false).read)
        assertEquals(1,port.sends)
    }

    @Test fun historyIsBoundedAndDoesNotHoldPackageNames() = runTest {
        val port = Port()
        val ctrl = DisplayController(backgroundScope,{},{}) { port }
        ctrl.connect(Access.AUTO)
        repeat(13) { ctrl.apply(130+it) }
        assertTrue(ctrl.apply(110,"private.profile",expected=142))
        assertEquals(20,ctrl.events.value.size)
        assertEquals(EventKind.AUTOMATION,ctrl.events.value.first().kind)
        assertFalse(ctrl.events.value.toString().contains("private"))
    }

    @Test fun capabilitiesUseActualEvidenceAndOneUiIsOptional() {
        val demo = DisplayState(Connection(method=Access.DEMO,write=Write.LOCAL))
        assertEquals(Check.UNAVAILABLE,demo.capabilities(true).read)
        assertEquals(Check.UNAVAILABLE,demo.capabilities(true).permission)
        val permission = Connection(Access.DEMO,problem=Problem.PERMISSION,canRequest=true)
        assertEquals(Check.AVAILABLE,DisplayState(permission).capabilities(false).service)
        assertEquals(Check.UNAVAILABLE,DisplayState(permission).capabilities(false).permission)
        val shell = Connection(Access.SHIZUKU,2000,true,read=Reading(problem=Problem.FILTER))
        assertEquals(Check.INCOMPATIBLE,shell.availability(Access.SYSTEM))
        assertEquals(Check.UNTESTED,shell.availability(Access.ROOT))
        assertEquals(Check.INCONCLUSIVE,DisplayState(shell).capabilities(false).read)
        assertEquals("8.0",oneUiVersion("80000"))
        assertEquals("6.1.1",oneUiVersion("60101"))
        assertNull(oneUiVersion(""))
        assertNull(oneUiVersion("unknown"))
        assertNull(oneUiVersion("0"))
    }
}
