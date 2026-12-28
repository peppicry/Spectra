package app.spectra

import app.spectra.domain.*
import app.spectra.lab.*
import app.spectra.data.Json
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.*

class Spectra050Test {
    @Test fun liveDefaultsAndSavedOptOut() {
        assertTrue(Preferences().realtime)
        val old = JSONObject(Json.encode(Preferences(realtime=false)))
        assertFalse(Json.preferences(old.toString()).realtime)
        old.remove("realtime")
        assertTrue(Json.preferences(old.toString()).realtime)
    }

    @Test fun channelEndpointsAreIndependent() {
        repeat(3) { c ->
            val x = List(3) { if (it==c) 50 else 0 }
            val edits = listOf(ColorEdits(shadows=x),ColorEdits(highlights=x))
            edits.forEachIndexed { index, e ->
                val t = Tuning(edits=e)
                val m = t.affine(1f)
                repeat(3) { i ->
                    val black = m[4*i+3]
                    val white = m[4*i+i]+black
                    assertEquals(if (index==0 && i==c) .1f else 0f,black,.00001f)
                    assertEquals(if (index==1 && i==c) 1.1f else 1f,white,.00001f)
                }
                assertEquals(t,Json.tuning(Json.tuning(t)))
                assertEquals(t,t.lab().asTuning())
                assertEquals(e,Json.preferences(Json.encode(Preferences(lab=t.lab()))).lab.edits)
            }
        }
        assertFalse(Json.tuning(Tuning(edits=ColorEdits(warmth=1))).getJSONObject("edits").has("shadows"))
    }

    @Test fun intensityHasFixedReferenceAndPreservesAbsentTuning() {
        val origin = Reference(120,Tuning(edits=ColorEdits(hue=170)))
        val p = Profile("test","B",140,tuning=Tuning(listOf(110,90,120,110),
            edits=ColorEdits(hue=-170,highlights=listOf(40,0,-10),effect=Effect.CINEMA)))
        val half = origin.mix(p,50)
        assertEquals(130,half.value)
        assertEquals(listOf(105,95,110,105),half.tuning!!.levels)
        assertEquals(listOf(20,0,-5),half.tuning.edits.highlights)
        assertEquals(-180,half.tuning.edits.hue)
        assertEquals(50,half.tuning.edits.amount)
        assertEquals(origin.tuning,origin.mix(p,0).tuning)
        assertEquals(p,origin.mix(p,100))
        repeat(101) { val t=origin.mix(p,it).tuning!!; assertEquals(t,Json.tuning(Json.tuning(t))) }
        assertEquals(half,origin.mix(p,50))
        assertNull(origin.mix(p.copy(tuning=null),50).tuning)
    }

    @Test fun sharingIsIsolatedAndValidated() {
        val p=Profile("private_id","Vivid",130,favorite=true,tuning=Tuning().withContrast(121))
        val shared = Json.share(p,p.name)
        assertFalse(shared.contains("private_id"))
        assertTrue(listOf("favorite","links","access","standard","package").none { shared.contains(it) })
        val copy=Json.single(shared)
        assertNotEquals(p.id,copy.id)
        assertNotEquals(Json.single(shared).id,copy.id)
        assertEquals(p.copy(id=copy.id,favorite=false),copy)
        assertThrows(IllegalArgumentException::class.java) { Json.single(JSONObject(shared).put("value",201).toString()) }
        assertThrows(IllegalArgumentException::class.java) { Json.single(Json.encode(Catalog())) }
    }

    private val cube = "LUT_3D_SIZE 2\n0 0 0\n1 0 0\n0 1 0\n1 1 0\n0 0 1\n1 0 1\n0 1 1\n1 1 1\n"
    @Test fun lutInterpolationAndEquivalence() {
        val identity=Cube.read(cube.reader())
        assertEquals(Tuning(),identity.equivalent())
        val values=floatArrayOf(.25f,.75f,1f)
        identity.map(values)
        assertArrayEquals(floatArrayOf(.25f,.75f,1f),values,.00001f)
        val nonlinear = Cube.read(cube.replace("1 1 1","0 1 1").reader())
        assertNull(nonlinear.equivalent())
        val mid=floatArrayOf(.5f,.5f,.5f)
        nonlinear.map(mid)
        assertArrayEquals(floatArrayOf(.375f,.5f,.5f),mid,.00001f)
        val dim = cube.lines().joinToString("\n") { if (it.startsWith("1 ")) "0.95"+it.drop(1) else it }
        assertEquals(.95f,Cube.read(dim.reader()).equivalent()!!.mix.first())
    }
    @Test fun rejectsIncompleteAndAmbiguousCubes() {
        listOf(cube.dropLast(10),cube+"0 0 0",cube.replace("1 1 1","NaN 1 1"),
            "LUT_3D_SIZE 65536","DOMAIN_MAX 2 2 2\n"+cube).forEach {
            assertThrows(IllegalArgumentException::class.java) { Cube.read(it.reader()) }
        }
    }
    @Test fun clippingCountsBeforeClamp() = runTest {
        val image = intArrayOf(0xff000000.toInt(),0xffffffff.toInt(),0xff808080.toInt())
        val normal = renderProof(image,3,Reference(100,Tuning()),Grade(),false)
        assertArrayEquals(image,normal.pixels)
        assertEquals(0,normal.dark+normal.bright)
        val result = renderProof(image,3,Reference(100,Tuning().withContrast(120)),Grade(),true)
        assertEquals(1,result.dark)
        assertEquals(1,result.bright)
    }
    @Test fun toneAndVibrance() = runTest {
        assertEquals(.5f,Grade(gamma=200).response(.25f),.00001f)
        assertEquals(.7f,Grade(middle=100).response(.5f),.00001f)
        val samples = intArrayOf(0xffff0000.toInt(),0xff999999.toInt(),0xff908080.toInt())
        val result=renderProof(samples,3,Reference(100,Tuning()),Grade(vibrance=100),false)
        assertEquals(samples[0],result.pixels[0])
        assertEquals(samples[1],result.pixels[1])
        assertNotEquals(samples[2],result.pixels[2])
    }
    @Test fun dailyScheduleWrapsAndRespectsDst() {
        val zone = TimeZone.getTimeZone("Europe/Berlin")
        fun time(day:Int,hour:Int) = Calendar.getInstance(zone).apply {
            clear()
            set(2026,Calendar.MARCH,day,hour,0)
        }.timeInMillis
        val plan = listOf(Daily(22*60,"night"),Daily(8*60,"day"))
        val window = plan.window(time(29,1),zone)!!
        assertEquals("night",window.entry.profile)
        assertEquals(time(28,22),window.start)
        assertEquals(time(29,8),window.next)
        assertEquals(9*3600000L,window.next-window.start)
        assertEquals("day",plan.window(time(29,8),zone)!!.entry.profile)
        assertNull(emptyList<Daily>().window(0))
    }
    @Test fun suggestionsUseActualProfiles() {
        assertEquals(Symbol.READ,suggestProfile(10f,defaults())!!.symbol)
        assertEquals(Symbol.VIVID,suggestProfile(5000f,defaults())!!.symbol)
        assertNull(suggestProfile(10f,emptyList()))
    }
}
