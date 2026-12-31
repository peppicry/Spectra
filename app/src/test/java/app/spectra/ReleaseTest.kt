package app.spectra

import app.spectra.domain.Preferences
import app.spectra.updates.*
import app.spectra.data.Json
import java.net.URI
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class ReleaseTest {
    private val hash = "ab".repeat(32)
    private fun release(v: String, preview: Boolean = false): JSONObject {
        val name = "Spectra-$v-release.apk"
        return JSONObject().put("tag_name","v$v").put("draft",false).put("prerelease",preview)
            .put("assets",JSONArray().put(JSONObject().put("name",name).put("size",100)
                .put("digest","sha256:$hash").put("state","uploaded")
                .put("browser_download_url","$REPOSITORY/releases/download/v$v/$name")))
    }

    @Test fun dataTimeoutDoesNotCancelTheLaterRetry() = kotlinx.coroutines.test.runTest {
        val settings = kotlinx.coroutines.CompletableDeferred<Unit>()
        assertFalse(settings.awaitUpdateSettings())
        assertFalse(settings.isCancelled)
        settings.complete(Unit)
        assertTrue(settings.awaitUpdateSettings())
    }

    @Test fun pendingUploadIsNotACorruptApk() {
        val feed = release("0.6.1",true)
        val file = feed.getJSONArray("assets").getJSONObject(0)
        fun latest() = Releases.read(JSONArray().put(feed).toString()).single()
        file.put("state","new")
        assertTrue(latest().pendingAsset)
        assertNull(latest().asset)
        file.put("state","uploaded")
        assertFalse(latest().pendingAsset)
        assertEquals(hash,latest().asset?.hash)
        file.put("digest","")
        assertFalse(latest().pendingAsset)
        assertNull(latest().asset)
        feed.put("assets",JSONArray())
        assertTrue(latest().pendingAsset)
    }

    @Test fun channelAndOrdering() {
        val releases = Releases.read(JSONArray().put(release("0.3.0-beta.2"))
            .put(release("0.2.9")).put(release("0.2.10")).put(release("1.0.0",true))
            .put(release("3.0.0").put("draft",true)).put(release("0.3.0-beta.10")).toString())
        assertEquals(5,releases.size)
        assertEquals("0.2.10",Releases.next(releases,"0.2.0",false)?.name)
        assertEquals("1.0.0",Releases.next(releases,"0.2.0",true)?.name)
        assertEquals("0.3.0-beta.10",releases[1].name)
        assertEquals(hash,releases.first().asset?.hash)
        assertTrue(Version.parse("0.2.0")!! > Version.parse("0.2.0-rc.1")!!)
        assertNull(Releases.next(releases,"1.0.0",true))
        assertNull(Releases.next(releases,"0.2.10",false))
        assertNull(Version.parse("v0.2.3/../../other"))
    }

    @Test fun rejectUnverifiedOrAmbiguousAssets() {
        for ((key,value) in listOf("digest" to "none","state" to "new","size" to -1,
            "size" to 999999999L,"browser_download_url" to "https://example.com/a.apk",
            "name" to "Spectra-0.2.2-debug.apk")) {
            val item = release("0.2.2")
            item.getJSONArray("assets").getJSONObject(0).put(key,value)
            assertNull(Releases.read(JSONArray().put(item).toString()).single().asset)
        }
        val duplicate = release("0.2.2")
        val assets = duplicate.getJSONArray("assets")
        assets.put(assets.getJSONObject(0))
        assertNull(Releases.read(JSONArray().put(duplicate).toString()).single().asset)
        assertTrue(Releases.trustedRedirect(URI("https://release-assets.githubusercontent.com/path?q=1")))
        for (u in listOf("http://objects.githubusercontent.com/", "https://objects.githubusercontent.com.example.org/",
            "https://example.com@objects.githubusercontent.com/a","https://objects.githubusercontent.com:8443/path")) {
            assertFalse(Releases.trustedRedirect(URI(u)))
        }
    }

    @Test fun requireNewerPackageAndIdenticalSigningIdentity() {
        fun ok(pkg:String="app.spectra", name:String="0.3.0", code:Long=3, keys:Set<String> = setOf("A")) =
            isSelfUpdate(pkg,"app.spectra",name,"0.3.0",code,2,keys,setOf("A"))
        assertTrue(ok())
        assertFalse(ok(pkg="app.other"))
        assertFalse(ok(name="0.1.0"))
        assertFalse(ok(code=2))
        assertFalse(ok(code=1))
        assertFalse(ok(keys=emptySet()))
        assertFalse(ok(keys=setOf("B")))
        assertFalse(ok(keys=setOf("A","B")))
    }

    @Test fun preferencesDefaultAndPersist() {
        val p = Preferences(updates = UpdateOptions(automatic=false,beta=true,install=true))
        assertEquals(p, Json.preferences(Json.encode(p)))
        val legacy = JSONObject(Json.encode(p)).apply { remove("lab"); remove("updates") }
        val settings = Json.preferences(legacy.toString())
        assertEquals(Preferences(),settings)
        assertFalse(settings.updates.install)
        assertFalse(settings.updates.beta)
    }
}
