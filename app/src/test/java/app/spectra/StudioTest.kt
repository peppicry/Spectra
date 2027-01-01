package app.spectra

import app.spectra.data.Json
import app.spectra.domain.*
import app.spectra.lab.*
import app.spectra.system.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.test.runTest

class StudioTest {
    private val group=AppGroup("games","Games","preset2",setOf("app.foo","app.other"))
    @Test fun groupIsLiveAndNeverMutatesPersonalRules() {
        val personal=Link("preset4",delayMs=800)
        val c=Catalog(links=mapOf("app.foo" to personal)).putGroup(group)
        assertEquals(personal,c.rules["app.foo"])
        assertEquals("preset2",c.rules["app.other"]?.profile)
        val next=c.putGroup(group.copy(profile="preset5"))
        assertEquals("preset5",next.rules["app.other"]?.profile)
        assertEquals(personal,next.rules["app.foo"])
        val inherited=next.setLink("app.foo",Link())
        assertEquals("preset5",inherited.rules["app.foo"]?.profile)
        assertFalse(inherited.toggleMember("app.foo",false).rules.getValue("app.foo").enabled)
        assertTrue(inherited.links.isEmpty())
    }

    @Test fun groupAndScheduleUndoAreIndependent() {
        val book=Catalog(groups=listOf(group))
        val profile=book.find("preset2")!!
        val removal=ProfileRemoval(book,emptyList(),profile)
        val after=book.remove(profile.id)
        assertTrue(after.rules.isEmpty())
        assertEquals(group.members,after.groups.single().members)
        assertEquals(book,removal.restore(after,emptyList()).first)
        val reassigned=after.putGroup(group.copy(profile="preset3"))
        assertEquals("preset3",removal.restore(reassigned,emptyList()).first.groupFor("app.foo")?.profile)
    }

    @Test fun groupBackupPreservesMuteAndRejectsDuplicateMembers() {
        val c=Catalog(groups=listOf(group)).toggleMember("app.other",false)
        assertEquals(c,Json.catalog(Json.encode(c)))
        val old=JSONObject(Json.encode(c)).apply {remove("groups")}
        assertEquals(Catalog(),Json.catalog(old.toString()))
        assertThrows(IllegalArgumentException::class.java) { c.putGroup(group.copy(id="other",name="Books")) }
        assertThrows(IllegalArgumentException::class.java) { Json.encode(c.copy(groups=listOf(group.copy(profile="unknown")))) }
    }

    @Test fun layoutAndLightPlanRoundTrip() {
        val layout=HomeLayout(compact=true).move(HomeBlock.TOOLS,0).move(HomeBlock.COLORS,100)
        val p=Preferences(home=layout,light=LightPlan(listOf(null,"preset0","preset2"),50,1300),
            mixer=List(24){it-12})
        assertEquals(p,Json.preferences(Json.encode(p)))
        val old=JSONObject(Json.encode(p)).apply {
            for(k in listOf("homeOrder","homeHidden","homeCompact","hslBands","lux","lightProfiles")) remove(k)
        }
        assertEquals(Preferences(),Json.preferences(old.toString()))
        assertThrows(IllegalArgumentException::class.java) {layout.copy(hidden=setOf(HomeBlock.ADJUST))}
        assertThrows(IllegalArgumentException::class.java) {layout.copy(order=layout.order.drop(1))}
    }

    @Test fun ambientLightUsesHysteresisInBothDirections() {
        val p=LightPlan()
        assertEquals(LightBand.LOW,p.band(5f,null))
        assertEquals(LightBand.LOW,p.band(43f,LightBand.LOW))
        assertEquals(LightBand.ROOM,p.band(37f,LightBand.ROOM))
        assertEquals(LightBand.ROOM,p.band(850f,LightBand.ROOM))
        assertEquals(LightBand.SUN,p.band(775f,LightBand.SUN))
        assertEquals(LightBand.SUN,p.band(4000f,LightBand.LOW))
        assertEquals(LightBand.LOW,p.band(0f,LightBand.SUN))
        assertThrows(IllegalArgumentException::class.java){p.band(Float.NaN,null)}
    }

    @Test fun hueMixerPreservesGraysAndDistantColors() = runTest {
        val g=Grade(bands=plainBands.toMutableList().apply { set(0,HueEdit(120)) })
        val p=intArrayOf(0xffff0000.toInt(),0xff999999.toInt(),0xff0000ff.toInt(),0xffffffff.toInt(),0xff000000.toInt())
        val result=renderProof(p,5,Reference(100,Tuning()),g,false)
        assertArrayEquals(p.copyOf().apply {set(0,0xff00ff00.toInt())},result.pixels)
        assertFalse(g.clear)
        assertArrayEquals(p,renderProof(p,5,Reference(100,Tuning()),Grade(),false).pixels)
    }

    @Test fun mixerSeamAndAllBands() {
        for(i in centers.indices) {
            val m=HueMixer(plainBands.toMutableList().apply { set(i,HueEdit(saturation=-100)) })
            val color=Hsl(centers[i].toFloat(),1f,.5f).toRgb()
            val rgb=FloatArray(3){ ((color shr (16-8*it)) and 255)/255f }
            m.map(rgb)
            assertArrayEquals(FloatArray(3){.5f},rgb,.002f)
        }
        val seam=HueMixer(plainBands.toMutableList().apply { set(0,HueEdit(30)) })
        val a=floatArrayOf(1f,0f,.001f)
        val b=floatArrayOf(1f,.001f,0f)
        seam.map(a);seam.map(b)
        assertArrayEquals(a,b,.004f)
    }

    @Test fun timelineCoalescesDragAndInvalidatesRedoOnBranchOrExternalChange() {
        fun point(n:Int)=Adjustment(RecoveryAccess(Access.SYSTEM,1000),n,Tuning(),DisplayBase(n,1f),100)
        val s=ColorSource.MANUAL
        val t=ColorTimeline().record(point(100),point(110),s,7).record(point(110),point(130),s,7)
        assertEquals(listOf(100,130),t.points.map {it.adjustment.value})
        val branch=t.move(0).record(point(100),point(120),s)
        assertEquals(listOf(100,120),branch.points.map {it.adjustment.value})
        val outside=branch.record(point(133),point(135),s)
        assertEquals(listOf(133,135),outside.points.map {it.adjustment.value})
        var long=ColorTimeline()
        repeat(90){long=long.record(point(it),point(it+1),s)}
        assertEquals(32,long.points.size)
        assertEquals(31,long.index)
    }
}
