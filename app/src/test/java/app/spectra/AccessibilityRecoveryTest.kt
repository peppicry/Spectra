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

    @Test fun onlyAnAuthorizedLiveRouteCanRestore() {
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

    @Test fun rootRequiresAConfirmedRootSessionAndNeverSubstitutesForShizuku() {
        val root = Connection(Access.ROOT, 0, true)
        assertTrue(root.canRestoreService(Access.ROOT))
        assertTrue(root.canRestoreService(Access.AUTO))
        assertFalse(root.canRestoreService(Access.SYSTEM))
        assertFalse(root.canRestoreService(Access.SHIZUKU))
        assertFalse(root.canRestoreService(Access.DEMO))
        for (uid in listOf(null, -1, 1000, 2000)) assertFalse(root.copy(uid = uid).canRestoreService(Access.ROOT))
        assertFalse(root.copy(problem = Problem.NO_SU).canRestoreService(Access.ROOT))
        assertFalse(root.copy(online = false).canRestoreService(Access.ROOT))
        assertFalse(root.copy(busy = true).canRestoreService(Access.ROOT))
        assertFalse(root.copy(recoveryPending = true).canRestoreService(Access.ROOT))
        assertFalse(root.copy(method = Access.SHIZUKU).canRestoreService(Access.ROOT))
        assertTrue(Connection(Access.SYSTEM, 1000, true).canRestoreService(Access.SHIZUKU))
        assertFalse(Connection(Access.SHIZUKU, 2000, true).canRestoreService(Access.SYSTEM))
    }

    @Test fun sameUidThroughADifferentMethodStopsRecoveryBeforeWriting() = runTest {
        val root = Connection(Access.ROOT, 0, true)
        var link = root
        val route = requireNotNull(RecoveryAccess.from(root))
        val result = restoreFocusService("app.spectra", { route.matches(link) && link.canRestoreService() },
            { link = root.copy(method = Access.SHIZUKU); "a.reader/.Read" }) { fail() }
        assertEquals(ServiceRestore.SKIPPED, result)
    }

    @Test fun rootKeepsExistingNestedServiceNamesLiteralAndRejectsShellSyntax() = runTest {
        val prior = "a.reader/.Tools\$Reader:b.voice/.Speak"
        var list = prior
        val result = restoreFocusService("app.spectra", { true }, { list }) {
            val command = rootCommand(arrayOf("/system/bin/settings", "--user", "10",
                "put", "secure", "enabled_accessibility_services", it))
            assertTrue(command.startsWith("test \"$(/system/bin/id -u)\" = 0 && exec /system/bin/settings --user 10 "))
            assertTrue(command.endsWith(" '$prior:$own'"))
            list = it
        }
        assertEquals(ServiceRestore.ADDED, result)
        for (bad in listOf("two words", "a'b", "a\nb", "a;b", "a|b", "$(id)", "a&b", "")) {
            assertThrows(IllegalArgumentException::class.java) { rootCommand(arrayOf("/system/bin/settings", bad)) }
        }
    }
}
