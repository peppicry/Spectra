package app.spectra

import app.spectra.data.Json
import app.spectra.domain.*
import app.spectra.system.*
import org.junit.Assert.*
import org.junit.Test

class AutomationRegressionTest {
    private val mono = AppColors(0,Tuning())
    private val shell = ColorStatus(relative=true,shellMax=100)
    private val prefs = Preferences(automation=true,lock=Lock.RESTORE,exit=Exit.PREVIOUS)
    private val warm = Profile("p","A",45,tuning=Tuning().withContrast(105))
    private fun work(pkg: String?, book: Catalog, prior: Session?, locked: Boolean = false, slot: Profile? = null) =
        appPlan(pkg,locked,prefs,book,prior,AppColors(prior?.owned ?: 100, Tuning()),shell,100L,false,slot){it.neutral}
    @Test fun shellEnterControl() {
        val c = Catalog(profiles=listOf(warm),links=mapOf("a" to Link("p")),standard="p")
        assertEquals(45,work("a",c,null)!!.target.value)
    }
    @Test fun shellScheduledExitKeepsAvailableReduction() {
        val c = Catalog(profiles=listOf(warm),links=mapOf("a" to Link("p")),standard="p")
        assertEquals(45,work("launcher",c,Session(100,0,owner="a"),slot=warm)!!.target.value)
    }
    @Test fun shellDefaultExitKeepsAvailableReduction() {
        val c = Catalog(profiles=listOf(warm),links=mapOf("a" to Link("p",exit=Exit.DEFAULT)),standard="p")
        assertEquals(45,work("launcher",c,Session(100,0,owner="a"))!!.target.value)
    }
    @Test fun pausedLockUsesGlobal() {
        val c = Catalog(links=mapOf("a" to Link("preset5",lock=Lock.KEEP,pauseUntil=500L)))
        assertFalse(c.links.getValue("a").active(100L))
        assertEquals(100,work(null,c,Session(100,0,owner="a"),locked=true)?.target?.value)
    }
    @Test fun disabledExitUsesGlobal() {
        val c = Catalog(links=mapOf("a" to Link("preset5",enabled=false,exit=Exit.NEUTRAL)))
        assertEquals(80,work("a",c,Session(80,0,owner="a"))?.target?.value)
    }
    @Test fun handoffAfterCheckpointUsesIncomingOwnerLock() {
        val c = Catalog(links=mapOf("a" to Link("preset4",lock=Lock.KEEP),"b" to Link("preset5",lock=Lock.RESTORE)))
        val old = Session(100,30,owner="a")
        val plan = work("b",c,old)!!
        assertEquals("b",plan.owner)
        val saved = old.checkpoint(plan.target,plan.owner,plan.finish)
        val reconciled = saved.reconcile(mono)!!
        assertEquals("actual owner after reconcile = "+reconciled.owner, 100,work(null,c,reconciled,locked=true)?.target?.value)
    }
    @Test fun unrecognizedExternalEditEndsOwnershipControl() {
        assertNull(Session(100,30,owner="a",inFlight=mono).reconcile(AppColors(65,Tuning())))
    }
    @Test fun aCompletedExitIsNotAStaleSession() {
        val session = Session(110,40,owner="app")
        val end = AppColors(110,Tuning())
        val pending = session.checkpoint(end,null,true)
        assertTrue(pending.completedExit(end))
        assertNull(pending.reconcile(end))
        assertEquals(session,pending.reconcile(AppColors(40,Tuning())))
    }

    @Test fun undoKeepsReassignedSlotsAndLinks() {
        val base = Catalog(links=mapOf("a" to Link("preset1"),"b" to Link("preset1"),
            "c" to Link("preset1",enabled=false)),manual="preset1")
        val deletion = ProfileRemoval(base,listOf(Daily(61,"preset1"),Daily(120,"preset1")),base.find("preset1")!!)
        val changed = base.remove("preset1").setLink("b",Link("preset2"))
        val (restored,slots) = deletion.restore(changed,listOf(Daily(61,"preset2")))
        assertEquals(listOf(Daily(61,"preset2"),Daily(120,"preset1")),slots)
        assertEquals(base.setLink("b",Link("preset2")),restored)
    }

    @Test fun anImportNeedsAChoiceForEveryOrphanAndMustNotOverwriteLaterEdits() {
        val times = listOf(Daily(120,"preset1"),Daily(300,"custom"),Daily(400,"custom"))
        val review = ProfileImport(Catalog(),times)
        assertEquals(1,review.kept)
        assertTrue(runCatching { review.resolve(times,emptyMap()) }.isFailure)
        val choices = mapOf(300 to "preset4",400 to null)
        assertTrue(runCatching { review.resolve(times.drop(1),choices) }.isFailure)
        assertEquals(listOf(times.first(),Daily(300,"preset4")),review.resolve(times,choices))
    }

    @Test fun pausedRulesInheritTheGlobalDelay() {
        val rule = Link("preset1",pauseUntil=500L,delayMs=1500)
        assertNull(rule.activeDelay(100L))
        assertEquals(1500,rule.activeDelay(500L))
        assertNull(rule.copy(enabled=false).activeDelay(501L))
    }

    @Test fun skippedRuleReportsTheActualLimitAndDoesNotClaimTheScreen() {
        val link = Link("preset2")
        val catalog = Catalog(links=mapOf("game" to link))
        val skipped = mutableListOf<RuleResult>()
        val plan = appPlan("game",false,prefs,catalog,null,AppColors(100,Tuning()),shell,0,false,null,
            skipped={ skipped.add(it) }) { it.neutral }
        assertNull(plan)
        assertEquals(listOf(RuleResult.LIMIT),skipped)
        assertEquals(RuleResult.UNAVAILABLE, shell.copy(shellMax=null).restriction(mono) { true })
        assertNull(shell.restriction(mono) { false })
    }

    @Test fun aHandoffWithMatchingSaturationUsesTheVerifiedMatrixToChooseAnOwner() {
        val a = Tuning().withContrast(90)
        val b = Tuning().withContrast(110)
        val prior = Session(120,100,ownedColors=a,owner="first")
        val pending = prior.checkpoint(AppColors(100,b),"next",false)
        assertEquals(prior,pending.reconcile(AppColors(100,a)))
        assertEquals("next",pending.reconcile(AppColors(100,b))?.owner)
        assertNull(pending.reconcile(AppColors(100,Tuning())))
    }

    @Test fun anExistingOversizedLocalCatalogCanShrinkButCannotGrow() {
        val profiles = List(Json.MAX_PROFILES+1) { Profile("p$it","OK") }
        val prior = Catalog(profiles,standard=null)
        val raw = Json.encode(prior,prior)
        assertEquals(prior,Json.localCatalog(raw))
        assertTrue(runCatching { Json.catalog(raw) }.isFailure)
        assertTrue(runCatching { Json.encode(prior.copy(profiles=profiles+Profile("p","next")),prior) }.isFailure)
        val smaller = prior.remove("p0")
        assertEquals(smaller,Json.catalog(Json.encode(smaller,prior)))
    }

    @Test fun oneMoreProfileIsRejectedBeforeSave() {
        val c = Catalog(List(2048){ Profile("p$it","OK") },standard=null)
        assertEquals(2048, Json.catalog(Json.encode(c)).profiles.size)
        assertTrue(runCatching { Json.encode(c.copy(profiles=c.profiles + Profile("next","OK"))) }.isFailure)
    }
    @Test fun oneMoreLinkIsRejectedBeforeSave() {
        val c=Catalog(links=(1..5000).associate {"dev.app$it" to Link("preset5")})
        assertEquals(5000,Json.catalog(Json.encode(c)).links.size)
        assertTrue(runCatching { Json.encode(c.setLink("extra.app",Link("preset4"))) }.isFailure)
    }
}
