# How Spectra adjusts display colors

See the [display controls guide](display-controls.md) for the 0.4.0 filters, the two types of inversion and the limits of each connection.

## Reading the display

Android’s [SurfaceFlinger](https://android.googlesource.com/platform/frameworks/native/+/refs/heads/android17-release/services/surfaceflinger/SurfaceFlinger.cpp) combines color transforms before the image reaches the display. Spectra looks for a single 4 × 4 matrix in the compositor output. It keeps only the matrix lines.

The [reader](../app/src/main/java/app/spectra/domain/Saturation.kt) estimates a common brightness multiplier from the three RGB row sums. It then derives saturation from the diagonal and checks the result against every matrix entry. This is how it can distinguish a uniform reduction in brightness from a reduction in saturation.

If several matrices or another filter prevent Spectra from isolating saturation, Diagnostics shows **Inconclusive**. Spectra leaves the filter in place.

With Shizuku, a missing or ambiguous reading triggers up to three more checks. Spectra waits 300 ms, 700 ms and 1.5 seconds between attempts. The checks share a 7.5-second limit. Each attempt uses the same access method and checks the permission and effective UID with the running service. A revoked permission requires your approval again.

The controls become available as soon as Spectra gets a valid reading. If a check fails before an adjustment, tap **Apply** again once the value returns. If the command already went through, Spectra reads the result without sending it again. When a color test or a restore is pending, the normal recovery procedure takes priority.

### Diagnostics

A Shizuku server can still respond while its client registration has expired. On reconnect, Spectra [checks the live session](../app/src/main/java/app/spectra/system/ShizukuSession.kt) and tries to register once if the server has lost the client. A new server handle replaces the old one even if both respond. Spectra checks permission and the effective UID again before using the connection.

**Access method** shows the method you picked and the identity that actually connected. For example, **Automatic** can connect through **System** with UID 1000. **Check compatibility** and **Diagnostics** read the same connection. Opening or refreshing Diagnostics never sends a test adjustment, captures a new starting value or restores a pending color trial.

The [controller](../app/src/main/java/app/spectra/system/DisplayController.kt) tracks saturation changes separately from color filters. A successful read or a confirmed contrast adjustment leaves **Global adjustment** untested. Returning to the previous saturation has its own check. A missing reading appears as a dash even if Spectra still knows the last confirmed value.

**Recent events** keeps up to 20 entries in memory until the app process exits. Each entry holds a timestamp, an event type and, where relevant, a saturation value. **Copy diagnostics** leaves out the event list, app and profile names, and device identifiers such as the serial number.

## Applying a change

When you select **Shizuku · System**, [Spectra checks](../app/src/main/java/app/spectra/system/Access.kt) whether Shizuku is already running with System permissions (UID 1000). Spectra can’t grant those permissions itself. The [Shizuku API](https://github.com/RikkaApps/Shizuku-API) reports connection and permission changes. For root access, Spectra checks the UID inside the root session.

With System or root access the saturation control uses SurfaceFlinger transaction 1022. It’s an internal Android interface, so a connection alone can’t tell you whether the device will accept the adjustment. The app checks the result by reading the matrix again.

### What the ADB shell can change

Android’s [color shell interface](https://android.googlesource.com/platform/frameworks/base/%2B/d89039534ac6/services/core/java/com/android/server/display/color/ColorDisplayShellCommand.java#106) takes an integer from 0 to 100. At 100 the [global controller](https://android.googlesource.com/platform/frameworks/base/%2B/refs/heads/main/services/core/java/com/android/server/display/color/GlobalSaturationTintController.java#55) removes its tint. Increasing a starting value of 1.20 to 2.00 would require a separate control. Even with a base of 2.00, the shell offers 101 positions, about 0.02 apart. The tint and compositor use slightly different luminance coefficients. Spectra calculates the composite matrix for each request and checks the actual result.

The [per-app controller](https://android.googlesource.com/platform/frameworks/base/%2B/refs/heads/main/services/core/java/com/android/server/display/color/AppSaturationController.java#165) tracks requests by caller and target. Spectra attributes its own requests to `app.spectra` and checks that entry for the current Android user. The lowest requested level wins. Clearing one request leaves other callers’ settings in place.

Some phones offer more vivid colors through a preset. Android’s [Boosted mode](https://android.googlesource.com/platform/frameworks/base/%2B/refs/heads/master/services/core/java/com/android/server/display/color/DisplayTransformManager.java#272) has a fixed factor of 1.10 in AOSP. [Wide gamut](https://developer.android.com/training/wide-color-gamut/index.html) changes the color space available to an activity. The [preferred display mode](https://android.googlesource.com/platform/frameworks/base/%2B/refs/heads/android14-gsi/services/core/java/com/android/server/display/DisplayManagerShellCommand.java) selects resolution and refresh rate. None of these supplies a continuous saturation slider for the display.

### Screen colors

The [color pipeline](../app/src/main/java/app/spectra/system/ColorPipeline.kt) checks a single readable display, current color filters, and the actual Extra dim coefficients before applying an affine matrix. The [calculation](../app/src/main/java/app/spectra/domain/DisplayColor.kt) uses the same mid-gray pivot as the Lab. The offset is normalized for the compositor. With a uniform dimming matrix D, a user transform L and a separate saturation matrix S, Spectra sends D × L and checks D × L × S. Sending the entire readback would apply saturation twice.

The [Android framework](https://android.googlesource.com/platform/frameworks/base/%2B/refs/heads/master/services/core/java/com/android/server/display/color/DisplayTransformManager.java#154) also writes this matrix when color filters change. Spectra checks the last owned state before restoring it. The on-device journal is separate from profile exports.

Spectra estimates whether the confirmation controls will stay legible by sampling shades of gray through the combined matrix. The check accounts for clipping, saturation and the measured Extra dim factor. When you test an Android filter, Spectra checks the result again using the strength reported by the display service. That strength can differ from the slider position. Panel brightness and ambient light still affect what you see.

### After a restart

If **Apply after restart** is on, a [one-time job](../app/src/main/java/app/spectra/system/BootProfileJob.kt) waits for access for up to three minutes after Spectra receives the boot broadcast. The Shizuku connection callback wakes it up. A few spaced checks cover missed callbacks. Spectra reads the current value, applies the selected startup profile, then checks the result. The choices are last applied, last chosen manually and default. Manual selections and automatic applications update separate references, so an app rule can never replace the last manual choice. The manual option falls back to the default until a manual choice exists. A daily schedule takes priority at startup. It skips the write when the screen already matches. A new adjustment or an automatic profile switch takes priority.

### Interrupted changes

Before a color trial or a profile change that replaces the screen matrix, Spectra saves the starting state and the expected steps on the device. It reads the display back after each change. If the final check fails, it tries to undo both steps in reverse order. It won't write over a matrix it can't identify. For Android filters, it restores the settings it changed and leaves other edits alone.

The [local journal](../app/src/main/java/app/spectra/data/ScreenJournal.kt) records the active method and effective UID with the values needed for recovery. In Automatic mode, Spectra tries the original method. It checks the current connection against that record before restoring anything. Older entries lack these fields and still use the display and settings checks. The journal stays out of exports.

The 12-second countdown runs in the app. A separate [Android alarm](https://developer.android.com/develop/background-work/services/alarms/schedule) can start [recovery](../app/src/main/java/app/spectra/system/RecoveryReceiver.kt) if the process exits. Each background attempt has up to a minute to reconnect, restore and read back the result. If the journal still has a pending change, Spectra requests another attempt with increasing delays. Android controls when these tasks run. Spectra also checks after an update, a reboot or a new connection. If you force stop the app, open it again. If access was revoked, restore access and reconnect first.

Command timeouts cover process creation, both output streams and the wait for exit. Spectra limits how long the display queue waits for a Binder call. Android can still finish a submitted call after that deadline. If Spectra can't read its settings, it retries three times. **Try again** reopens the same store without clearing your data.

The [display controller](../app/src/main/java/app/spectra/system/DisplayController.kt) tracks the slider position, the requested value, the last confirmed value and the current reading separately. Values are stored in hundredths. During a drag, the controller keeps the most recent pending value and waits 100 ms between writes. It discards requests that belong to an old connection.

Before the first change, Spectra saves the starting value if it can read it. Restoring that value successfully clears the saved copy. A later adjustment then starts a new session.

## Photo preview

When Android is already applying saturation, the preview uses the ratio between the selected value and the current display value. For example, with both set to 1.20, the photo needs no extra saturation. A grayscale display has already lost the color information needed for a full comparison.

## App profiles

The optional [accessibility service](../app/src/main/java/app/spectra/system/FocusService.kt) uses window change events to trigger a [focus check](../app/src/main/java/app/spectra/system/WindowFocus.kt). Window content retrieval is [disabled](../app/src/main/res/xml/focus.xml). There’s no polling loop.

Spectra asks for immediate delivery because [Android can replace a pending event with a later one of the same type](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/accessibility/java/com/android/server/accessibility/AbstractAccessibilityServiceConnection.java#1770). A keyboard closing during launch can otherwise obscure an activity change. Spectra filters keyboard and dialog events first, then groups launch events by package and display. The first event starts the configured wait. A different app or display cancels the pending work. The activity owner still determines which rule runs.

[Automatic recovery](../app/src/main/java/app/spectra/system/AccessibilityRecovery.kt) is a separate choice stored on this device. You can enable it only while automation and the accessibility service are active. Turning off automation or disconnecting the accessibility service clears that choice. Backups cannot turn it on.

On the first foreground launch after [a reported force stop](https://developer.android.com/reference/android/app/ApplicationStartInfo#wasForceStopped()), Spectra waits for the selected connection. It uses the current Shizuku session or an authorized Root connection. Each Root command checks for UID 0. Recovery stops if the method or UID changes. It never switches methods to obtain access.

Spectra reads the current Android user's enabled services twice and skips the write if the list changed or could not be parsed. It adds only its own entry and checks that the service actually connects. If recovery fails, open **Apps** and follow the link to Accessibility.

After the configured delay, Spectra checks which activity owns focus on the relevant display through the active Shizuku or Root connection. It filters the window report as it arrives, keeping only the display, Android user and package for the decision. It does not save the report. An overlay can trigger a check while the same app keeps its profile.

Spectra checks again after 160 ms if an app appears to have lost focus or the activity is changing. If focus remains unclear, it waits for another event. A newer event can cancel the pending switch. On systems without a focus report, Spectra checks whether the event names an activity declared by the app. A profile changes the entire display.

When leaving an app, Spectra checks whether the current value still matches what it applied. If another tool changed the setting, Spectra leaves that change alone. A lost connection can delay restoration until access returns.

## App rules

Each package has one optional [link](../app/src/main/java/app/spectra/domain/AppRule.kt). Older backups containing only a profile ID and an enabled flag still load. The profile backup also carries each app’s overrides, times, pause deadline and automation choices. Screen test approvals stay on the device. Deleting a profile detaches its links and keeps any independent settings. A link with nothing left is removed.

The [planner](../app/src/main/java/app/spectra/system/AppAutomation.kt) resolves each field independently, from lowest to highest priority.

1. Start with the display snapshot taken before the first app took focus.
2. Read the current base profile, if any. A saturation-only profile inherits the snapshot’s other colors.
3. Apply the app’s own values. An explicit neutral value replaces the inherited value.
4. Apply the current local day or night values. The start minute belongs to the new period. Times may cross midnight.
5. Apply portrait or landscape values. Missing fields keep the value from the previous step.

Global pause suspends automation, including any queued transitions. A disabled or paused rule supplies neither a delay nor an exit, lock or transition override. On lock, the outgoing app’s active rule takes precedence over the global setting. On a direct switch, the incoming app uses the original snapshot and its own entry transition. On exit to an unconfigured app, an active daily schedule takes priority, followed by the app’s exit policy or the global default. A focused rule outside the current connection’s capabilities cannot block the schedule. The last rule outcome and saturation reading are held in memory without an app identifier.

Window changes invalidate pending work. A single timer tracks the focused rule’s next time boundary or pause expiry. Clock, time zone and orientation changes can also trigger a new decision. Transitions use at most six absolute steps spaced according to measured write latency. A slow connection can reduce a transition to a single verified change. Filters that cannot blend switch at the endpoint.

Before each write, Spectra records the old and intended values, the incoming owner and whether the step ends the session. A new focus event waits for readback. On restart the observed value determines which owner’s policy to use. A conflicting reading ends the session without overwriting an outside change.

A new endpoint needs local approval and a readability check. Review uses the temporary test and restores the display before saving. Only bounded interpolation between approved endpoints can use an intermediate matrix without separate approval. Each step still passes readability and ownership checks. Resuming a paused transition rechecks the restored display and replans from the current foreground app. It never approves the intermediate matrix.

Deleting a profile removes its links to apps and scheduled times in the same DataStore transaction. Undo restores those references if they are still free. Importing profiles retains local times for profile IDs that still exist. Each unmatched time requires an explicit reassignment or removal. If the schedule changes during review, the import aborts before replacing the catalog. The scheduler and display recovery use distinct Android job IDs.

The native [Android layer control](https://android.googlesource.com/platform/frameworks/base/+/d89039534ac6/services/core/java/com/android/server/display/color/ColorDisplayShellCommand.java) accepts 0–100% saturation for one package. Spectra only offers it when the active connection exposes it. It is independent of the focus rule. All other adjustments operate on the display. The ADB route keeps supported reductions and ignores unavailable matrix settings without deleting them. A requested saturation beyond the measured range is skipped.

Android’s [global saturation controller](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/display/color/GlobalSaturationTintController.java) starts with a zero-filled matrix. Reducing saturation writes the RGB block. Restoring 100% sets the identity matrix. This leaves the last coefficient at zero on some first reductions and one on subsequent reductions. Spectra accepts both forms for a recorded reduction if all other coefficients and the dimming gain match. A missing capability report alone cannot establish ownership, and an explicit contradictory status still prevents a match.

## Color controls

The [color picker](../app/src/main/java/app/spectra/ui/ColorPicker.kt) uses HSL for the wheel and all three sliders. It keeps the floating-point selection alongside the RGB value so repeated edits don’t accumulate rounding errors. Grays retain the previous hue. The HEX swatch shows the chosen RGB value even when the theme needs a lighter or darker tone for text.

The [Lab](../app/src/main/java/app/spectra/lab/Laboratory.kt) and the screen editor share the same [color calculations](../app/src/main/java/app/spectra/domain/ColorEdits.kt). Tap **Close** to save your Lab adjustments, filter, photo and transition profile on your device. Swiping the sheet away discards your edits. Changing the theme or Lab settings doesn’t send a saturation command to the display.

## Publishing an update

1. Increase `versionCode` and set `versionName` in [app/build.gradle.kts](../app/build.gradle.kts).
2. Sign the release APK with the existing Spectra key. For version `1.2.3`, use the tag `v1.2.3` and attach `Spectra-1.2.3-release.apk` to the GitHub release. The version in the file name needs to match the APK and tag.
3. Use a pre-release for testing. Enable **Include pre-releases** on the test device. Open **Settings → App updates → Check now** to check the published asset.

The [updater](../app/src/main/java/app/spectra/updates) checks the asset size and GitHub digest, inspects the package and signing certificates, and asks Android’s package installer to update Spectra. A manual install requires confirmation. Automatic installation is opt-in. If the installer requests user action, open **App updates** to continue. Settings exports omit update permissions and channel choices.
