# Spectra test results

## 0.7.1

Build 18 passed 211 unit tests, including two in the Shell module. Release lint reported 25 warnings, one suggestion and no errors in Spectra. The signed APK has the same package name and signing certificate as 0.7.0. The updater accepted the proposed release metadata for build 17 with pre-releases enabled.

### Color sessions

We tested the modes on a phone through Shizuku with ADB shell access before changing the version number for release. The test video used a generated HDR10 pattern. We checked the display matrix at each step.

| Check | Result |
| --- | --- |
| Gaming and HDR playback | Saturation went from 1.35 to the system baseline of 1.45 during HDR playback and returned to 1.35 when the video ended. |
| Manual HDR protection | After a gaming adjustment to 1.22, protection restored 1.45. Ending protection brought back 1.22. |
| Photography mode | A temporary setting of 1.15 returned to 1.45 for photo review, then back to 1.15. |
| End of testing | The display matrix matched the initial reading. Android filter settings were unchanged. |

Five interface tests passed on an emulator before the version change. They covered both layouts and verified that opening the tools left the display and background services alone.

The phone did not report an HDR layer for a still image with a gain map. Manual protection remains available in this case. We did not test a live match, measure frame rates or run these sessions with System or root access on a phone.

## 0.7.0

Build 17 passed 202 unit tests, including two for Spectra Shell. Release lint reported 25 warnings, one suggestion and no errors in Spectra. It found no issues in the companion. Both APKs use the same signing certificate as Spectra 0.6.1.

### On a phone

We installed 0.7.0 over 0.6.1 without clearing app data. The initial test exposed a problem with removing the last ambient light assignment. You can now save an empty plan without starting the service. We installed the corrected APK, compared both installed packages with the release files by SHA-256 and repeated the light test.

| Check | Result |
| --- | --- |
| Light sensor with Shizuku in ADB shell mode | At 4 lx, the low light rule selected Vibrant. Saturation changed from 1.45 to 1.20. |
| History | Undo returned to 1.45. Redo returned to 1.20. After the final undo, all 16 matrix entries matched the starting values. |
| Remove the last light rule | After stopping the service, choosing None and saving, all three bands were empty on reopening. The service stayed off. |
| HSL preview and guided calibration | The preview changed while the system matrix stayed the same. We left calibration without applying it. |
| Edit Home | Reordered blocks, changed visibility and canceled. Reopening showed the original layout. |
| Return to the launcher | The original display matrix and all five Android color settings we checked were unchanged. |

Android recorded one janky frame out of 458 while scrolling the app group editor and nine out of 323 while dragging the HSL controls and comparison divider. The sampled frame intervals in both runs corresponded to 120 Hz. Some interactions were slower. Moving blocks and toggling options on Home produced five janky frames out of 72. These are short samples taken with ADB input.

The companion opened and requested its own Shizuku authorization. We tested the two connections with simulated transports. Simultaneous System and ADB shell access on a phone still needs verification. We also did not test changing light conditions, a reboot or the overlay on a physical phone in this round.

### On the emulator

64 distinct instrumented tests passed across multiple runs during development. Five covered the new tools. We ran those five in Portuguese at 411 dp and German at 320 dp with 130% font size. After fixing language cleanup in the test fixture, we repeated the three affected tests together. We did not rerun the full suite after the light rule fix.

We moved and minimized the floating panel, returned to the launcher and closed the panel. Its service stopped. Installing the signed evaluation build over 0.6.1 preserved a disabled real-time adjustment setting.

## 0.6.1

Build 16 passed all 187 unit tests. Release lint reported 25 warnings, one suggestion and no errors. The APK has the same package name and signing certificate as 0.6.0 (build 15).

On the emulator, 59 distinct instrumented tests passed across several runs. After the final change to window event delivery, we repeated seven tests covering focus, accessibility, diagnostics, contrast and navigation. All seven passed. We did not repeat the full suite after that change.

### App switching on a phone

The installed APK matched the release file byte for byte. Shizuku reported UID 0. The starting saturation was 1.20.

| Action | Observed result |
| --- | --- |
| Open Calculator while the keyboard is visible in Spectra | Calculator reached 0.60 on all three launches. The original matrix returned on each exit. |
| Switch directly from Calculator to Free Fire MAX | All 24 readings from 1.5 to 62.4 seconds after launch showed 0.00. Returning to Calculator restored 0.60. Going home restored 1.20. |
| Switch to the game and immediately back to Calculator | No game adjustment appeared in the Calculator samples. All 16 matrix entries matched the starting values after exit. |

These checks covered game startup. Gameplay, a reboot, loss of access, Shizuku with System or ADB shell permissions and direct root access remain untested on this build.

### Navigation

We compared two builds of 0.6.1 on the same phone at 120 Hz with animations set to 0.5×. Across 15 tab switches per layout in each build, the median time to complete the first frame fell from 45.97 to 32.24 ms in Classic and from 48.51 to 30.81 ms in Expressive. All 30 first frames in the final build still exceeded the 8.33 ms frame budget.

## 0.6.0

Build 15 passed 154 unit tests. Lint reported 27 warnings, one suggestion and no errors. The release APK uses the same signing certificate and requests the same permissions as 0.5.4.

The [app rule tests](../app/src/test/java/app/spectra/AppRuleTest.kt) cover inherited and explicit values, changes to a base profile, profile deletion, old links, backup round trips and conflicts between time and orientation. They also check direct app switches, lock and exit policies, pause expiry, ADB limits and interrupted transitions. The [display tests](../app/src/test/java/app/spectra/ColorPipelineTest.kt) use a simulated display to verify readback, rollback after approval, timeout and cancellation.

The [editor tests](../app/src/androidTest/java/app/spectra/AppEditorTest.kt) exercise all three tabs, including saving without a profile, canceling a draft, resetting an app and revealing transition settings. We checked Classic and Expressive, Brazilian Portuguese, English and German, including German text at 155%. An early build hid the profile name when a rule was switched off. The corrected row passed the 400-app list test.

The emulator exited partway through an earlier navigation run. On the final build, all six suites finished in a single session. All 50 Android tests passed. We also ran the five editor tests at 320 dp wide and on a large landscape display.

An early build applied Monochrome through the ADB shell but failed to restore color on exit. Android reported global saturation as unavailable while returning the expected native RGB transform with a zero bottom row. The regression tests cover this format during a reduction and after reconnecting. They also check that Spectra rejects unowned changes and mismatched coefficients.

### Signed update on an Android emulator

We installed the signed APK over 0.5.4. The first install time, the Shizuku grant, the accessibility service and the Monochrome assignment for Clock survived the update. We checked the following results in SurfaceFlinger with Shizuku running as the ADB shell.

| Action | Observed result |
| --- | --- |
| Open Clock, then return to the launcher or Spectra | Monochrome stayed on in Clock. Both exits restored the original matrix. |
| Switch directly from Clock to YouTube with a custom rule and no profile | Saturation changed from 0.00 to 0.45. |
| Rotate YouTube to landscape and back | Saturation changed to 0.23 and back to 0.45. Leaving restored 1.00. |
| Change the time zone from GMT to Asia/Tokyo and back with Clock in focus | The day override of 0.59 gave way to the inherited night value of 0.00. Returning to GMT restored 0.59. |
| Tap the global pause tile twice without leaving Clock | Saturation went from 0.59 to 1.00 and back to 0.59. |
| Pause Clock for 15 minutes, open it and resume manually from the Apps list | Clock stayed at 1.00 during the pause. Reopening it after resuming applied 0.59 again. |
| Switch quickly between both apps, ending in YouTube | The last app kept its setting of 0.45. |
| Pull down the notification shade over Clock | Monochrome stayed on. |
| Show Clock and Settings in split screen and move focus between the panes | The entire screen turned monochrome with Clock in focus, returned to 1.00 with Settings in focus and turned monochrome again when Clock regained focus. |
| Disable the automatic rule and set **Only this app** to 0% for Clock | Android recorded the 0% request for Clock. The Clock pane was grayscale, Settings kept its colors and the global matrix stayed at 1.00. |
| Turn the screen off and back on | The display returned to 1.00 while off and to Monochrome in Clock on wake. |
| Stop the Shizuku server in Clock, return home and restart the server | Monochrome persisted while access was missing. Spectra restored the original matrix on the launcher after reconnecting. |
| Reboot with a custom rule active | The launcher started at 1.00. After starting Shizuku again, Clock and YouTube retained their settings and both exits restored 1.00. |
| Set YouTube to 0.00 without a profile | All 43 samples after application stayed monochrome. Returning home restored 1.00. |

After the reboot, the emulator displayed a System UI timeout and a notification permission dialog. We waited for System UI, dismissed the permission request and took the YouTube readings after the app regained focus.

### Signed update on a phone

The in-place update from 0.5.4 kept the existing app assignments, Shizuku permission and running accessibility service. The installed APK matched the signed file byte for byte. With System access, we brought Free Fire MAX to the foreground three times without entering a match. All 137 samples after activation stayed monochrome. Returning to Spectra twice and to the launcher once restored all 16 entries of the original display matrix, including the existing dimming factor.

Changing the game's draft to 1.17 saturation and 1.24 contrast updated the preview without changing the display matrix. Canceling and reopening the editor showed the inherited 0.00 saturation and 1.00 contrast again.

We set Calculator to 0.83 saturation and 1.05 contrast without a base profile. Letting the first trial expire restored the starting matrix. Approving the next trial saved the rule and restored the screen before leaving Spectra. Switching from Calculator to Free Fire MAX and back reproduced each app's matrix, including the contrast offsets. Exiting restored the original screen. We removed the Calculator rule and checked the display again.

The phone checks covered short foreground sessions with System access. We tested split screen, the server restart, the device reboot and YouTube on the emulator. We did not measure sustained frame rates, play a full match, test a physical root session or interrupt a write by cutting power. The display checks measure Android's reported transform, not light output from the panel.

## 0.5.4

Build 14 passed 139 unit tests and 45 Android tests. During emulator startup, Android stopped four test runs before they began. One simulated swipe on the color wheel also left the previous color selected. All five suites passed on rerun with the original timeouts. Lint reported 27 warnings, one suggestion and no errors.

On 0.5.3, the Monochrome profile sometimes switched off less than a second after it took effect, with Free Fire MAX still in the foreground. An early 0.5.4 build also hit a pattern error on Android. We replaced the pattern with a field parser and added [Android tests](../app/src/androidTest/java/app/spectra/WindowFocusAndroidTest.kt) for a floating window and a live window report.

We tested the signed APK with Shizuku running as System and the same profile assignment. We brought the game to the foreground three times. All 176 display readings after the profile took effect stayed monochrome until we left the game. The longest run lasted 42 seconds. We returned to Spectra twice and to the Android home screen once. Each time, the display matrix matched the one recorded before the test. We did not play a match.

## 0.5.3

Build 13 passed 131 unit tests and 43 Android tests. One demo test timed out waiting for a snackbar to disappear. We confirmed it closed on its own outside the test, advanced the Compose clock in the test and reran it successfully. Lint reported 27 warnings, one suggestion and no errors.

We installed the signed build over 0.5.2 on a phone with Root access. With automatic recovery enabled, we force-stopped Spectra and checked that Android had removed its service. Android reported a force stop on the next cold start. Spectra restored the service through Root and started receiving window events again. The other two accessibility services and the display matrix stayed unchanged.

We then turned off automatic recovery. The accessibility service stayed connected and app automation stayed on.

The [recovery tests](../app/src/test/java/app/spectra/AccessibilityRecoveryTest.kt) cover revoked access, a change of connection method with the same UID and nested class names in the service list.

## 0.5.2

Build 12 passed 128 [unit tests](../app/src/test/java/app/spectra) and 43 [Android tests](../app/src/androidTest/java/app/spectra). The Android 16 emulator timed out during startup and one profile test. Both passed on rerun with the original timeouts. Lint reported 27 warnings, one suggestion and no errors.

On a phone, we installed the signed APK over 0.5.1. The accessibility service stayed enabled. **Reconnect** worked through Shizuku with System access (UID 1000). **Check compatibility** confirmed the original reading. Opening the filter grid left the display matrix unchanged.

We tested force stops on the emulator with Shizuku running as Shell (UID 2000). After enabling recovery, we force-stopped Spectra twice. Both times, Android removed the service and bound it again when we opened Spectra. After we disabled the service ourselves, it stayed off on the next launch.

The [session test](../app/src/androidTest/java/app/spectra/SessionTest.kt) simulates a server replacement while the original Binder still responds. The [filter tests](../app/src/androidTest/java/app/spectra/ExpressivePolishTest.kt) cover all six choices, large text, narrow and wide layouts, and opening the panel with live preview on.

## 0.5.1

Build 11 passed 118 [unit tests](../app/src/test/java/app/spectra) and 39 [Android tests](../app/src/androidTest/java/app/spectra). The Android 16 emulator restarted during the first run and later closed during a test. We reran the interrupted batches and counted each passing test once. Lint reported 27 warnings, one suggestion and no errors.

The [new interface tests](../app/src/androidTest/java/app/spectra/ExpressivePolishTest.kt) cover the connection label in English, German and Brazilian Portuguese, text scaling up to 160% and a list of 400 sample apps. They also check that tapping a switch in the list leaves the profile picker closed.

We measured scrolling on a phone at 120 Hz with animation scales set to 0.5×. This run used the same interface in a preview APK still labeled 0.5.0 (build 10). Android flagged 16 of 871 frames in eight swipes, compared with 17 of 874 in the published 0.5.0. That difference is too small to draw a conclusion about speed.

## 0.5.0

Build 10 passed 118 [unit tests](../app/src/test/java/app/spectra) and 33 [Android tests](../app/src/androidTest/java/app/spectra). The Android tests ran in three batches on an Android 16 emulator. Lint reported 27 warnings, one suggestion and no errors. The APK passed the alignment check and uses the same signing certificate as 0.4.3.

At 320 dp wide with German labels and 130% text, the Home screen used to stop scrolling before the last favorite. We checked that the last favorite stays within reach in both Classic and Expressive.

On a phone, the signed update kept the AMOLED theme, custom accent color and default profile. We switched between Saturation and Contrast, opened the profile editor and canceled a preview of Classic. The display readings stayed at 1.20 saturation and 1.00 contrast, and the color matrix was unchanged.

At 120 Hz with animation duration set to 0.5×, Android reported 12 late frames out of 322 when switching controls and 15 out of 342 when switching tabs. The first frame after each switch missed its deadline in both runs.

## 0.4.3

Build 9 passed 99 [unit tests](../app/src/test/java/app/spectra) and 21 [Android tests](../app/src/androidTest/java/app/spectra/FlowsTest.kt). Lint reported 25 warnings, one suggestion and no errors. The APK passed the alignment check and uses the same signing certificate as 0.4.2.

The [read recovery tests](../app/src/test/java/app/spectra/ReadRecoveryTest.kt) used simulated services. They covered a missing reading, conflicting results, a revoked permission, a change of UID and a connection that stopped responding. When the first read after an adjustment failed, the service received the adjustment only once.

On the emulator, we turned on **Real-time adjustment** in the signed 0.4.2 app and installed 0.4.3 over it. The switch stayed on. With Shizuku absent, **Reconnect** left the service warning visible and the button available.

On a phone, 0.4.2 reported limited access even though Shizuku had System permissions. After the update, 0.4.3 read 1.20 without a new permission request. The update restarted the app, so that observation alone doesn’t explain the earlier failure.

We then used Android’s shell to turn on a separate saturation filter at 99% while Spectra was running. We restored the filter to 100% shortly after tapping **Refresh**. The event log showed the reading recover at 1.20 two seconds after the first inconclusive result, in the same app process.

With the filter on for eight seconds, Diagnostics showed **Inconclusive** and a dash for the current value. After we removed the filter, one refresh brought back 1.20. Using the controls in Spectra, we raised saturation to 1.21 and returned it to 1.20. All 16 entries in the display matrix matched the starting values. Shizuku stayed authorized throughout the phone tests.

## 0.4.2

All 84 [unit tests](../app/src/test/java/app/spectra) and 20 [Android tests](../app/src/androidTest/java/app/spectra/FlowsTest.kt) passed on build 8. The Android suite ran on an emulator. Lint reported 25 warnings, one suggestion and no errors. The APK passed the alignment check and uses the same signing certificate as 0.4.1.

- **Restart** — On a phone running the first test build, the display read 1.20 before unlock. With **Apply after restart** on and a 1.25 profile selected, it returned to 1.25 before we opened either app. The display matrix matched all 16 entries recorded before the restart. Build 8 added checks for opening Spectra during the wait and for an interrupted color test. Those cases ran in the automated suite.
- **Confirmation timer** — On build 8, we raised contrast from 1.00 to 1.01 and let the timer run out. We observed the original matrix 13.4 seconds after tapping **Test on screen**, including the time to apply and read back the change. Saturation stayed at 1.25.
- **Recovery** — Simulated services covered a different UID or access method, a 24-second recovery, repeated failures, an unresponsive process and a late handle. The Android tests reopened the journal and checked both System and shell entries. We also simulated an Extra dim setting that reduced brightness more than the slider suggested.

The phone tests kept Shizuku connected during the color trial. They don’t establish a deadline for recovery after a process stops or permissions change. We didn’t measure physical panel luminance.

## 0.4.1

All 63 [unit tests](../app/src/test/java/app/spectra) and 20 [Android tests](../app/src/androidTest/java/app/spectra/FlowsTest.kt) passed. The Android suite ran on an emulator. Android lint reported 25 warnings, one suggestion and no errors. The release APK passed the alignment check and uses the same signing certificate as 0.4.0 and 0.4.1-preview.1.

- **Recovery** — The tests interrupt a profile change after each step, fail the last read, revoke access during a trial and restore access with a new controller. They check the original matrix and saturation and verify that Spectra leaves an unrelated change alone. These failure cases use simulated display services.
- **Storage and processes** — The suite covers a stalled first read, automatic and manual retries, a failed read after a successful one, and output pipes that stay open after the command exits.
- **Interface** — The Android tests cover the Home wordmark, independent contrast and saturation controls, live preview, the two access screens, clipboard contents and reopening the recovery journal. An emulator upgrade from 0.4.0 kept the default profile and haptic feedback setting.

The tests can't predict when Android will deliver an alarm after the process stops. The [legibility check](implementation.md#screen-colors) estimates the effect of the color transform. We didn't measure panel luminance or cut off Shizuku during a live adjustment on a phone.

## 0.4.0

All 44 [unit tests](../app/src/test/java/app/spectra) and 12 [Android UI tests](../app/src/androidTest/java/app/spectra/FlowsTest.kt) passed. The UI tests ran on an emulator. Android lint reported 24 warnings, one suggestion and no errors. The signed APK passed alignment and signature checks and installed over 0.3.0 with the same signing certificate.

With Shizuku running as System, all 21 [display tests](display-controls.md#how-we-checked-the-results) matched the expected matrix. The starting saturation was 1.20 with Extra dim on. In the signed app, selecting **Cinema** left the display unchanged until we tapped **Test on screen**. The timer restored all 16 entries. We tried **Cinema** again with **Temperature** at +25 and got the same original values back after tapping **Cancel**.

The ADB shell test ran the release build’s color code from a computer connected to the phone. It changed Extra dim intensity, Color inversion, Vividness, Adaptive color tone and Eye comfort shield together, then restored the original settings and matrix. The phone’s display service registered the Eye comfort shield switch. Its schedule can delay the visible effect.

The signed app stayed connected to Shizuku as System. We still need to check the **Android filters** screen with Shizuku running as the shell, along with HDR playback, root access and behavior after a reboot. The readings come from Android and the display driver. We didn’t measure light output with a colorimeter.

## 0.3.0

All 37 [unit tests](../app/src/test/java/app/spectra) and 11 [Android tests](../app/src/androidTest/java/app/spectra/FlowsTest.kt) passed. The new tests cover the saturation steps available to the shell, RGB channel isolation, the reset timer, reconnecting during a test and reading the current user’s app settings. Android lint reported 23 warnings and no errors. The APK passed alignment and signature checks with the same certificate as 0.1.0 and 0.2.0.

On a physical display with Extra dim enabled, the starting saturation was 1.20. With Shizuku running as System, raising each RGB gain to 1.04 in turn changed only its own row in the display matrix. Waiting for the timer or tapping **Cancel** restored all 16 entries. After keeping contrast at 1.04, reopening **Screen colors** showed all three gains at 1.00. Resetting the controls and keeping the change restored the starting matrix.

The [shell test](implementation.md#what-the-adb-shell-can-change) used the release build’s color calculations and a host-side ADB connection with UID 2000. At 95%, Spectra read 1.14. Returning to 100% restored 1.20. Android recorded a 60% request for a test app without changing the display matrix. Clearing that request removed the entry. The shell returned a valid help page with exit code 255. Spectra now reads the command list in that case and still checks the exit code of each write.

The signed app connected through Shizuku with System permissions. That connection exposed the global matrix controls and did not offer the native per-app filter. We tested the shell separately over ADB and left the Shizuku configuration in place.

These are Android readbacks. We haven’t measured panel output, checked HDR playback or tested root access on a physical device.

## 0.2.0

All 27 [unit tests](../app/src/test/java/app/spectra) passed on a clean build. They cover color conversion, gradient endpoints, neutral colors, settings migration, the local preview, display controls, automation and update selection. The RGB round trip samples over 66,000 colors.

On an Android 16 emulator, all nine [UI tests](../app/src/androidTest/java/app/spectra/FlowsTest.kt) passed. They include changing and canceling a custom palette, saving favorites, reopening the Lab, editing matrix values, expanding a photo, and changing update preferences. The layout was also checked in portrait and landscape with gesture navigation and with the keyboard open in the Lab.

The emulator fetched the public release history and identified 0.1.0 as a pre-release. Android registered a periodic job. A separate local test used a cached debug APK signed with the same debug key and a matching test release entry. Spectra checked the APK and submitted it to Android. After confirmation, Android reported `app.spectra` as the installer.

The signed 0.2.0 APK passed signature and alignment checks. Its certificate matches 0.1.0. Updating the signed 0.1.0 installation in place preserved both the Brazilian Portuguese language setting and the selected Cyber Cyan accent (`#00F5FF`). Android lint reported 20 warnings and no errors. The [screenshots](screenshots) show the signed APK running in English in Demo mode.

The test did not cover unattended installation or downloading a newer signed release from GitHub. Those checks need an eligible device and a new release. Haptics, sustained high-refresh-rate dragging and privileged display changes still need a physical device for 0.2.0.

## 0.1.0

### Manual and real-time adjustments

The test started at 1.20 with Extra dim on. Shizuku could read the value over ADB. Changing it required System permissions (UID 1000).

| Action | Saturation reported by SurfaceFlinger |
| --- | --- |
| Read the initial value through ADB (UID 2000) | 1.20 |
| Try to apply 1.21 through ADB | Write failed. The value stayed at 1.20. |
| Switch Shizuku to System (UID 1000) for Spectra and reopen the app | 1.20 |
| Select 1.21 with real-time adjustment off | 1.20 |
| Tap Apply | 1.21 |
| Restore the original value | 1.20 |
| Turn on real-time adjustment and tap minus once | 1.19 |
| Restore the original value and turn off real-time adjustment | 1.20 |

Both restores matched all 16 entries of the initial color matrix at the precision reported by SurfaceFlinger. Extra dim stayed on. The persistent saturation property remained at 1.20 throughout the checks.

Spectra reads the transform Android applies during composition. Measuring color accuracy at the panel would require a colorimeter.

### Emulators and automated tests

- All 19 [unit tests](../app/src/test/java/app/spectra) passed. The matrix tests cover all 201 slider positions at two brightness levels.
- All five [instrumented tests](../app/src/androidTest/java/app/spectra/FlowsTest.kt) passed on an Android 17 emulator. They cover demo adjustments, profiles, app assignments, backups, themes and language changes.
- On the Android 17 emulator, the shell could read the matrix but could not change it. A separate root check outside Spectra exercised [eight saturation values](../app/src/test/resources/surface-android17.txt) and restored the starting value.

### Still to check

The physical test covered small manual steps and real-time adjustments. It did not cover HDR, multiple displays, continuous dragging, losing access during a write, or the full automation cycle through screen lock and reboot. The in-app root connection also needs a test with an authorized root manager.

If an adjustment fails, include the access method, effective UID, system value and requested value in your issue. Leave out device serial numbers, pairing codes and full system logs.
