package app.spectra

import app.spectra.domain.*
import org.junit.Assert.*
import org.junit.Test

class AutomationTest {
    private val prefs = Preferences(automation = true)
    private val catalog = Catalog(links = mapOf("a" to Link("preset2"), "b" to Link("preset5", false)), standard = "preset1")
    private val session = Session(109,135)
    @Test fun focusAndExit() {
        assertEquals(135, Automation.target("a",false,prefs,catalog,null)?.value)
        assertNull(Automation.target("b",false,prefs,catalog,null))
        assertEquals(Plan(109,done = true), Automation.target("b",false,prefs,catalog,session))
        assertEquals(120, Automation.target(null,false,prefs.copy(exit = Exit.DEFAULT),catalog,session)?.value)
        assertEquals(100, Automation.target(null,false,prefs.copy(exit = Exit.NEUTRAL),catalog,session)?.value)
    }
    @Test fun lockAndDisable() {
        assertEquals(109, Automation.target("a",true,prefs,catalog,session)?.value)
        assertNull(Automation.target("a",true,prefs.copy(lock = Lock.KEEP),catalog,session))
        assertEquals(100, Automation.target("a",true,prefs.copy(lock = Lock.NEUTRAL),catalog,session)?.value)
        assertEquals(Plan(109,done = true), Automation.target("a",false,Preferences(),catalog,session))
    }
}
