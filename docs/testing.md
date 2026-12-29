# Spectra test results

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
