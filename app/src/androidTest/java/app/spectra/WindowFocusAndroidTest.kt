package app.spectra

import android.os.ParcelFileDescriptor
import android.os.Process
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.spectra.system.WindowFocus
import app.spectra.system.FocusService
import app.spectra.system.focusRecords
import app.spectra.system.parseFocus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WindowFocusAndroidTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun activityHintsAreNotBatchedWithKeyboardEventsByTheFramework() {
        val context = rule.activity
        val component = ComponentName(context,FocusService::class.java)
        val config = context.getSystemService(AccessibilityManager::class.java)
            .installedAccessibilityServiceList.single { ComponentName.unflattenFromString(it.id) == component }
        assertEquals(0L,config.notificationTimeout)
        // FocusService.listen enables window events only while automation is ready.
        // A disabled service must not be required to subscribe to any events.
        assertEquals(0,config.eventTypes and AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED.inv())
        assertEquals(0,config.capabilities and AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT)
    }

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
