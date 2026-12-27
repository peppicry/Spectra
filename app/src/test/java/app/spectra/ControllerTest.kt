@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
package app.spectra

import app.spectra.domain.*
import app.spectra.system.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

class ControllerTest {
    class Port : Transport {
        var current = 110
        var ignore = false
        val writes = mutableListOf<Int>()
        override suspend fun probe() = Connection(Access.SYSTEM, 1000, true, read = read())
        override suspend fun read() = Reading(current, Problem.NONE)
        override suspend fun send(value: Int) { writes += value; if (!ignore) current = value }
    }
    @Test fun coalesceAndRestore() = runTest {
        val p = Port()
        val controller = DisplayController(backgroundScope, {}, {}) { p }
        controller.connect(Access.SYSTEM)
        repeat(201) { controller.select(it, true); advanceTimeBy(2) }
        controller.finishGesture()
        advanceTimeBy(900)
        assertTrue(p.writes.size in 2..5)
        assertEquals(200, p.writes.last())
        assertEquals(110, controller.state.value.previous)
        controller.apply(110)
        assertEquals(110, controller.state.value.confirmed)
        assertEquals(200, controller.state.value.previous)
    }
    @Test fun readbackIsRequired() = runTest {
        val port = Port().also { it.ignore = true }
        val controller = DisplayController(backgroundScope, {}, {}) { port }
        controller.connect(Access.SYSTEM)
        assertFalse(controller.apply(133))
        with(controller.state.value) {
            assertEquals(133, selected)
            assertEquals(133, requested)
            assertNull(confirmed)
            assertEquals(110, identified)
        }
        assertFalse(controller.apply(99, expected = 133))
        assertEquals(1, port.writes.size)
    }
    @Test fun disconnectDiscardsQueued() = runTest {
        val p = Port()
        val controller = DisplayController(backgroundScope, {}, {}) { p }
        controller.connect(Access.SYSTEM)
        controller.select(30, true)
        controller.disconnect()
        advanceTimeBy(1000)
        assertTrue(p.writes.isEmpty())
        assertFalse(controller.state.value.connection.usable)
    }
}
