package app.spectra

import androidx.activity.compose.setContent
import app.spectra.ui.ReviewProfiles
import app.spectra.ui.SpectraTheme
import app.spectra.ui.title
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.spectra.system.*
import app.spectra.data.Records
import app.spectra.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class RestorationTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.application as Spectra
    private lateinit var original: Catalog
    @Before fun init() {
        rule.waitUntil(20000) { app.repo.state.value.ready }
        old = app.repo.state.value
        runBlocking { app.repo.preferences { it.copy(access=Access.DEMO,motion=false) } }
        rule.waitUntil(20000) { app.repo.state.value.prefs.access == Access.DEMO }
        rule.waitForIdle()
        original=old.catalog
    }
    private lateinit var old: Records
    @After fun reset() {
        if (::old.isInitialized) runBlocking {
            app.repo.catalog { old.catalog }
            app.repo.schedule(611,old.schedule.firstOrNull { it.minute==611 }?.profile)
            app.repo.preferences { old.prefs }
        }
    }
    @Test fun unmatchedTimesRequireAnExplicitImportChoice() {
        val missing = original.profiles.first()
        val incoming = original.remove(missing.id)
        val chosen = incoming.profiles.first()
        val time = Daily(611,missing.id)
        val review = ProfileImport(incoming,listOf(time))
        val choices = mutableListOf<Map<Int,String?>?>()
        fun show(expressive: Boolean) {
            rule.runOnUiThread {
                rule.activity.setContent {
                    SpectraTheme(Preferences(expressiveDesign=expressive,motion=false)) {
                        ReviewProfiles(review,original) { choices.add(it) }
                    }
                }
            }
        }
        show(false)
        rule.onNodeWithTag("primaryFooter").assertIsNotEnabled()
        rule.onNodeWithTag("secondaryFooter").performClick()
        assertNull(choices.single())
        assertEquals(original,app.repo.state.value.catalog)
        show(true)
        rule.onNodeWithText(rule.activity.getString(R.string.import_choose)).performClick()
        rule.onNodeWithText(chosen.title(rule.activity)).performClick()
        rule.onNodeWithTag("primaryFooter").assertIsEnabled().performClick()
        assertEquals(mapOf(611 to chosen.id),choices.last())
    }

    @Test fun dataStoreRoundTripsBothSidesOfAnInterruptedTransition() = runBlocking {
        val prior = app.repo.session()
        try {
            val frame = AppColors(87,Tuning().withContrast(110))
            val restored = AppColors(100,Tuning())
            val incoming = Session(120,50,owner="first").checkpoint(frame,"second",false)
            app.repo.session(incoming)
            assertEquals(incoming,app.repo.session())
            app.repo.resumeFade(frame,restored)
            val actual = app.repo.session()!!
            assertEquals(Session(120,100,owner="second"),actual)
            app.repo.session(actual.checkpoint(AppColors(120,Tuning()),null,true))
            assertTrue(app.repo.session()!!.completedExit(AppColors(120,Tuning())))
            app.repo.session(null)
            assertNull(app.repo.session())
        } finally { app.repo.session(prior) }
    }

    @Test fun coexistenceWithPendingRecovery() {
        val scheduler = app.getSystemService(JobScheduler::class.java)
        val recovery=ComponentName(app,RecoveryJob::class.java)
        val daily=ComponentName(app,ScheduleJob::class.java)
        val id=Jobs.RECOVERY
        val delayed=JobInfo.Builder(id,recovery).setMinimumLatency(600_000L).build()
        try {
            assertEquals(JobScheduler.RESULT_SUCCESS,scheduler.schedule(delayed))
            assertEquals(recovery,scheduler.getPendingJob(id)?.service)
            val active = rule.runOnUiThread {
                app.timetable.enqueue()
                scheduler.allPendingJobs.map { it.service }
            }
            assertTrue("jobs: "+active, active.contains(recovery) && active.contains(daily))
        } finally {scheduler.cancel(id)}
    }
    @Test fun undoThroughProfilesRestoresSchedule() {
        val key=original.profiles.first().id
        runBlocking { app.repo.schedule(611,key) }
        rule.waitUntil(10000) { app.repo.state.value.schedule.any {it.minute==611 && it.profile==key} }
        rule.onNodeWithTag("nav_PROFILES").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithContentDescription(rule.activity.getString(R.string.more)).onFirst().performClick()
        val del=rule.activity.getString(R.string.delete_item)
        rule.onNodeWithText(del).performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText(del).filter(hasClickAction()).onLast().performClick()
        rule.waitUntil(8000){app.repo.state.value.catalog.find(key)==null}
        rule.waitForIdle()
        rule.onNodeWithText(rule.activity.getString(R.string.undo)).performClick()
        rule.waitUntil(8000){app.repo.state.value.catalog.find(key)!=null}
        val latest=app.repo.state.value
        assertEquals(original.profiles,latest.catalog.profiles)
        assertTrue("restored profile "+key+"; schedule = "+latest.schedule, latest.schedule.any { it.minute==611 && it.profile==key })
    }
    @Test fun importTheSameProfilesAgain() {
        val key=original.profiles.first().id
        val file=File.createTempFile("profiles",".json",app.cacheDir)
        val uri=android.net.Uri.fromFile(file)
        runBlocking { app.repo.schedule(611,key) }
        rule.waitUntil(10000) { app.repo.state.value.schedule.any { it.minute==611 && it.profile==key } }
        runBlocking {
            app.repo.transfer(uri,false,true)
            app.repo.catalog {it.remove(original.profiles.last().id)}
        }
        rule.waitUntil(10000) { app.repo.state.value.catalog != original }
        assertTrue(app.repo.state.value.schedule.any { it.minute==611 })
        try { runBlocking { app.repo.transfer(uri,true,true) } } finally { file.delete() }
        rule.waitUntil(10000) { app.repo.state.value.catalog == original }
        assertTrue("linked profile still exists; schedule = "+app.repo.state.value.schedule, app.repo.state.value.schedule.any {it.minute==611 && it.profile==key})
    }
}
