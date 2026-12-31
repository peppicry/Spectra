package app.spectra

import app.spectra.domain.*
import app.spectra.system.*
import org.junit.Assert.*
import org.junit.Test

internal fun planFor(pkg: String?, locked: Boolean, prefs: Preferences, catalog: Catalog, prior: Session?) =
    appPlan(pkg,locked,prefs,catalog,prior,AppColors(prior?.owned ?: 100,Tuning()),ColorStatus(),
        0L,false,null) { it.neutral }

class AutomationTest {
    private val prefs = Preferences(automation = true)
    private val catalog = Catalog(links = mapOf("a" to Link("preset2"), "b" to Link("preset5", false)), standard = "preset1")
    private val session = Session(109,135)
    @Test fun focusAndExit() {
        assertEquals(135, planFor("a",false,prefs,catalog,null)?.target?.value)
        assertNull(planFor("b",false,prefs,catalog,null))
        assertEquals(AppPlan(AppColors(109,Tuning()),finish=true), planFor("b",false,prefs,catalog,session))
        assertEquals(120, planFor(null,false,prefs.copy(exit = Exit.DEFAULT),catalog,session)?.target?.value)
        assertEquals(100, planFor(null,false,prefs.copy(exit = Exit.NEUTRAL),catalog,session)?.target?.value)
    }
    @Test fun lockAndDisable() {
        assertEquals(109, planFor("a",true,prefs,catalog,session)?.target?.value)
        assertNull(planFor("a",true,prefs.copy(lock = Lock.KEEP),catalog,session))
        assertEquals(100, planFor("a",true,prefs.copy(lock = Lock.NEUTRAL),catalog,session)?.target?.value)
        assertEquals(AppPlan(AppColors(109,Tuning()),finish=true), planFor("a",false,Preferences(),catalog,session))
    }
}
