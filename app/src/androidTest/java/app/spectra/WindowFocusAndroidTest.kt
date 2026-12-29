package app.spectra

import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.spectra.system.WindowFocus
import app.spectra.system.focusRecords
import app.spectra.system.parseFocus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WindowFocusAndroidTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun androidRuntimeKeepsTheActivityOwnerUnderAFloatingWindow() {
        val records = focusRecords(sequenceOf(
            "  Display: mDisplayId=0 (organized)",
            "  mCurrentFocus=Window{f33 u0 com.example.overlay/.FloatingPanel}",
            "  mFocusedApp=ActivityRecord{11414 u0 com.example.viewer/com.example.base.Activity t16779}"
        ))
        assertEquals(WindowFocus.App("com.example.viewer"), parseFocus(records, 0, 0))
    }

    @Test fun focusedActivityMatchesTheRunningAppOnAndroid() {
        rule.waitUntil(15_000) { rule.activity.hasWindowFocus() }
        val display = rule.runOnIdle { rule.activity.window.decorView.display.displayId }
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val pipe = automation.executeShellCommand("/system/bin/dumpsys window displays")
        val records = ParcelFileDescriptor.AutoCloseInputStream(pipe).bufferedReader().useLines(::focusRecords)
        assertEquals(WindowFocus.App(rule.activity.packageName),
            parseFocus(records, Process.myUserHandle().hashCode(), display))
    }
}
