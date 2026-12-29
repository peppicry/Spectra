package app.spectra

import app.spectra.domain.Access
import app.spectra.domain.Problem
import app.spectra.system.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class AccessibilityRecoveryTest {
    private val own = "app.spectra/app.spectra.system.FocusService"

    @Test fun appendsOnlySpectraAndPreservesOtherServices() = runTest {
        for (prior in listOf("null", "", "a.reader/.Read", "a.reader/.Read:b.org/b.org.Other")) {
            var list = prior
            var writes = 0
            val result = restoreFocusService("app.spectra", { true }, { list }) { writes++; list = it }
            assertEquals(ServiceRestore.ADDED, result)
            assertEquals(if (prior in listOf("null","")) own else "$prior:$own", list)
            assertEquals(ServiceRestore.PRESENT, restoreFocusService("app.spectra", { true }, { list }) { fail() })
            assertEquals(1, writes)
        }
    }

    @Test fun existingShortNameMalformedResponsesAndRevokedConsentDoNotWrite() = runTest {
        assertEquals(ServiceRestore.PRESENT,
            restoreFocusService("app.spectra", { true }, { "app.spectra/.system.FocusService" }) { fail() })
        for (bad in listOf("Failed to read", "null:", "a.b/.Reader::a/.B", "a.b/.Reader\nerror")) {
            assertEquals(ServiceRestore.SKIPPED, restoreFocusService("app.spectra", { true }, { bad }) { fail() })
        }
        assertEquals(ServiceRestore.SKIPPED, restoreFocusService("app.spectra", { false }, { error("read") }) { fail() })
        var consent = true
        assertEquals(ServiceRestore.SKIPPED, restoreFocusService("app.spectra", { consent },
            { consent = false; "null" }) { fail() })
    }

    @Test fun concurrentChangesOrUnconfirmedWritesNeverReportSuccess() = runTest {
        val reads = listOf("a.reader/.Read","a.reader/.Read:b.org/.Other").iterator()
        assertEquals(ServiceRestore.SKIPPED, restoreFocusService("app.spectra", { true }, reads::next) { fail() })
        var attempts = 0
        assertEquals(ServiceRestore.SKIPPED, restoreFocusService("app.spectra", { true }, { "null" }) { attempts++ })
        assertEquals(1, attempts)
    }

    @Test fun onlyAnAuthorizedLiveShizukuRouteCanRestore() {
        val system = Connection(Access.SYSTEM,1000,true)
        assertTrue(system.canRestoreService())
        assertTrue(Connection(Access.SHIZUKU,2000,true).canRestoreService())
        assertFalse(system.copy(uid=null).canRestoreService())
        assertFalse(system.copy(online=false).canRestoreService())
        assertFalse(system.copy(recoveryPending=true).canRestoreService())
        assertFalse(system.copy(problem=Problem.PERMISSION).canRestoreService())
        assertFalse(system.copy(busy=true).canRestoreService())
        assertFalse(system.copy(method=Access.ROOT).canRestoreService())
        assertFalse(system.copy(method=Access.DEMO).canRestoreService())
    }
}
