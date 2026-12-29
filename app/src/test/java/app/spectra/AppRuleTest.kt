package app.spectra

import app.spectra.data.Json
import app.spectra.domain.*
import app.spectra.domain.Parameter.*
import app.spectra.domain.Variant.*
import app.spectra.system.*
import app.spectra.ui.EditorAccess
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.TimeZone

class AppRuleTest {
    private val start = AppColors(125,Tuning())
    private val matrix = ColorStatus(matrix=true,base=DisplayBase(125,1f))
    private val utc = TimeZone.getTimeZone("UTC")
    private val prefs = Preferences(automation=true)
    private val a = Link("preset5",enterMs=1500,leaveMs=2500).withField(BASE,RED,91)
    private val b = Link().withField(BASE,BLUE,95)
    private val apps = Catalog(links=mapOf("game.app" to a,"media.app" to b))
    private fun plan(pkg: String?, old: Session? = null, catalog: Catalog = apps,
                     enabled: Preferences = prefs, locked: Boolean = false,
                     status: ColorStatus = matrix, approved: Boolean = true, now: Long = 100) =
        appPlan(pkg,locked,enabled,catalog,old,
            old?.let { AppColors(it.owned,it.ownedColors) } ?: start,status,now,false,null){ approved }
    private fun AppPlan.session() = Session(start.value,target.value,start.tuning,target.tuning,owner)

    @Test fun explicitNeutralAndResetRemainDifferentWhenBaseChanges() {
        val p = Profile("test",value=140,tuning=Tuning(listOf(130,92,95,101)))
        val rule = Link(p.id).withField(BASE,CONTRAST,100).withField(BASE,SATURATION,0)
        val edited = p.copy(value=160,tuning=Tuning(listOf(120,97,96,98)))
        assertEquals(130,p.tuning!!.levels.first())
        assertEquals(AppColors(0,Tuning(listOf(100,97,96,98))),rule.resolve(edited,start,listOf(BASE)))
        val inherited = rule.withField(BASE,CONTRAST,null).withField(BASE,SATURATION,null)
        assertEquals(Link(p.id),inherited)
        assertEquals(160,inherited.resolve(edited,start,listOf(BASE)).value)
        assertTrue(Link().withField(BASE,RED,100).withField(BASE,RED,null).empty)
    }

    @Test fun priorityIsPerFieldAndOrientationFollowsTime() {
        val rule = Link("preset1",times=DayTimes(),rotate=true)
            .withField(BASE,RED,85).withField(BASE,SATURATION,110)
            .withField(DAY,SATURATION,130).withField(NIGHT,SATURATION,40)
            .withField(PORTRAIT,GREEN,80).withField(LANDSCAPE,SATURATION,0)
        val base = apps.find(rule.profile)
        fun at(minute: Int, rotated: Boolean=false) =
            rule.resolve(base,start,rule.layers(minute*60000L,rotated,utc))
        assertEquals(4,rule.variants().size)
        assertEquals(40,at(419).value)
        assertEquals(130,at(420).value)
        assertEquals(40,at(1200).value)
        assertEquals(0,at(420,true).value)
        assertEquals(0,at(0,true).value)
        assertEquals(85,at(420,true)[RED])
        assertEquals(80,at(420)[GREEN])
        assertEquals(100,at(420,true)[GREEN])
        assertEquals(110,rule.copy(times=null,rotate=false).resolve(base,start,listOf(BASE)).value)
    }

    @Test fun clockAndPauseResolveAtOneBoundaryAndRespectZone() {
        val t = DayTimes(1200,420)
        assertEquals(420*60000L,t.period(0,utc).next)
        assertEquals(1200,t.period(0,utc).entry.minute)
        assertEquals(420,t.period(0,TimeZone.getTimeZone("GMT+09:00")).entry.minute)
        val paused = a.copy(times=t,pauseUntil=500)
        val catalog = apps.setLink("game.app",paused)
        assertEquals(500L,paused.nextBoundary(300))
        assertNull(plan("game.app",catalog=catalog))
        assertEquals(0,plan("game.app",catalog=catalog,now=500)!!.target.value)
        assertNull(paused.copy(enabled=false).nextBoundary(300))
        assertNull(a.nextBoundary(300))
    }

    @Test fun deletingProfileKeepsIndependentFieldsAndCopyHasNoSharedEdits() {
        val copied = apps.setLink("other.app",a).setLink("old.app",Link("preset5"))
        val edited = copied.setLink("other.app",a.withField(BASE,RED,50)).remove("preset5")
        assertNull(edited.links["old.app"])
        assertNull(edited.links["game.app"]!!.profile)
        assertEquals(91,plan("game.app",catalog=edited)!!.target[RED])
        assertEquals(50,plan("other.app",catalog=edited)!!.target[RED])
        assertEquals(edited,Json.catalog(Json.encode(edited)))
        assertFalse(edited.setLink("game.app",Link()).links.containsKey("game.app"))
    }

    @Test fun allParametersAndVariantsSurviveBackupAndRestore() {
        val changes = Variant.entries.associateWith { variant ->
            Parameter.entries.associateWith { if (variant==DAY) it.range.last else it.range.first }
        }
        val link = Link(null,false,changes,300,2000,3000,Exit.DEFAULT,Lock.NEUTRAL,
            DayTimes(180,1350),true,1_900_000_000_000L)
        val catalog = apps.setLink("backup.test",link)
        val restored = Json.catalog(Json.encode(catalog))
        assertEquals(catalog,restored)
        val extremes = restored.links.getValue("backup.test").resolve(null,start,listOf(DAY))
        for (p in Parameter.entries) assertEquals(p.range.last,extremes[p])
    }

    @Test fun legacyLinkFormatAndCorruptOverride() {
        val obj = JSONObject("""{"profile":"preset1","enabled":false}""")
        assertEquals(Link("preset1",false),Json.link(obj))
        assertEquals(setOf("profile","enabled"),Json.link(Link("preset1")).keys().asSequence().toSet())
        for ((key,bad) in listOf("RED" to 201,"DIM" to 81,"HUE" to -181,"BLUE" to "50","FILTER" to 99)) {
            val invalid = JSONObject().put("BASE",JSONObject().put(key,bad))
            assertTrue(runCatching { Json.link(obj.put("changes",invalid)) }.isFailure)
        }
    }

    @Test fun directSwitchAndHomeUseSnapshotBeforeFirstApp() {
        val one = plan("game.app")!!
        assertEquals(1500,one.duration)
        val two = plan("media.app",one.session())!!
        assertEquals(125,two.target.value)
        assertEquals(listOf(100,100,100,95),two.target.tuning.levels)
        assertEquals(two,plan("media.app",two.session()))
        assertEquals(start,plan("home",two.session())!!.target)
        assertTrue(plan("home",two.session())!!.finish)
        assertEquals(2500,plan("home",one.session())!!.duration)
        assertEquals(0,plan("game.app",enabled=prefs.copy(motion=false))!!.duration)
        assertEquals(start,plan("game.app",one.session(),enabled=Preferences())!!.target)
    }

    @Test fun individualLockExitAndUnlock() {
        val old = plan("game.app")!!.session()
        val rules = apps.setLink("game.app",a.copy(lock=Lock.KEEP,exit=Exit.NEUTRAL))
        assertNull(plan(null,old,rules,locked=true))
        assertEquals(100,plan("launcher",old,rules)!!.target.value)
        val restored = plan(null,old,locked=true)!!
        assertFalse(restored.finish)
        assertEquals(start,restored.target)
        assertEquals(0,plan("game.app",restored.session())!!.target.value)
        val disabled = apps.setLink("game.app",a.copy(enabled=false))
        assertEquals(start,plan("game.app",old,disabled)!!.target)
    }

    @Test fun shellStillAllowsMonochromeAndReductionWithoutChangingSavedMatrix() {
        val shell = ColorStatus(relative=true,shellMax=125)
        assertEquals(AppColors(0,Tuning()),plan("game.app",status=shell)!!.target)
        assertEquals(91,apps.links.getValue("game.app").changes[BASE]!![RED])
        val reduced = apps.setLink("game.app",Link("preset4"))
        assertEquals(30,plan("game.app",catalog=reduced,status=shell)!!.target.value)
        assertNull(plan("game.app",catalog=apps.setLink("game.app",Link("preset2")),status=shell))
        assertNull(plan("game.app",status=ColorStatus(relative=true)))
        assertNull(EditorAccess.from(DisplayState(),Access.SYSTEM).max)
        assertTrue(EditorAccess.from(DisplayState(),Access.DEMO).demo)
    }

    @Test fun untestedOrUnreadableTargetDoesNotLeakPreviousApp() {
        assertNull(plan("game.app",approved=false))
        val one = plan("game.app")!!.session()
        assertEquals(start,plan("media.app",one,approved=false)!!.target)
        val invalid = apps.setLink("media.app",b.withField(BASE,CONTRAST,0))
        assertNull(plan("media.app",catalog=invalid))
    }

    @Test fun absoluteFramesAreBoundedAndForeignChangesEndOwnership() {
        val goal = plan("game.app")!!
        val transition = AppFade(start,goal.target,5)
        assertEquals(100,transition.frame(1).value)
        assertEquals(transition.frame(3),transition.frame(3))
        assertEquals(goal.target,transition.frame(5))
        assertEquals(6,fadeSteps(10000,150))
        assertEquals(1,fadeSteps(1000,2500))
        val checkpoint = goal.session().copy(inFlight=transition.frame(1))
        assertNull(checkpoint.reconcile(start.copy(value=75)))
        assertEquals(goal.session(),checkpoint.reconcile(goal.target))
        assertEquals(100,checkpoint.reconcile(transition.frame(1))!!.owned)
    }
}
