# How Spectra adjusts saturation

## Reading the display

Android’s [SurfaceFlinger](https://android.googlesource.com/platform/frameworks/native/+/refs/heads/android17-release/services/surfaceflinger/SurfaceFlinger.cpp) combines color transforms before the image reaches the display. Spectra looks for a single 4 × 4 matrix in the compositor output. It keeps only the matrix lines.

The [reader](../app/src/main/java/app/spectra/domain/Saturation.kt) estimates a common brightness multiplier from the three RGB row sums. It then derives saturation from the diagonal and checks the result against every matrix entry. This is how it can distinguish a uniform reduction in brightness from a reduction in saturation.

If the output contains several matrices or an incompatible filter, Spectra can’t isolate the saturation setting. The app leaves the filter in place. If there is no reading at all, the diagnostics show that the system value is unavailable.

## Applying a change

When you select **Shizuku · System**, [Spectra checks](../app/src/main/java/app/spectra/system/Access.kt) whether Shizuku is already running with System permissions (UID 1000). Spectra can’t grant those permissions itself. The [Shizuku API](https://github.com/RikkaApps/Shizuku-API) reports connection and permission changes. For root access, Spectra checks the UID inside the root session.

The saturation control uses SurfaceFlinger transaction 1022. It’s an internal Android interface, so a connection alone can’t tell you whether the device will accept the adjustment. The app checks the result by reading the matrix again.

The [display controller](../app/src/main/java/app/spectra/system/DisplayController.kt) tracks the slider position, the requested value, the last confirmed value and the current reading separately. Values are stored in hundredths. During a drag, the controller keeps the most recent pending value and waits 100 ms between writes. It discards requests that belong to an old connection.

Before the first change, Spectra saves the starting value if it can read it. Restoring that value successfully clears the saved copy. A later adjustment then starts a new session.

## Photo preview

When Android is already applying saturation, the preview uses the ratio between the selected value and the current display value. For example, with both set to 1.20, the photo needs no extra saturation. A grayscale display has already lost the color information needed for a full comparison.

## App profiles

The optional [accessibility service](../app/src/main/java/app/spectra/system/FocusService.kt) uses the package and class from window change events. Window content retrieval is [disabled](../app/src/main/res/xml/focus.xml). There’s no polling loop.

When focus changes, Spectra waits for the configured focus delay. Another event during that delay replaces the pending choice. The last eligible app takes precedence, even when several windows are visible. A profile changes the entire display.

When leaving an app, Spectra checks whether the current value still matches what it applied. If another tool changed the setting, Spectra leaves that change alone. A lost connection can delay restoration until access returns.

## Color controls

The [color picker](../app/src/main/java/app/spectra/ui/ColorPicker.kt) uses HSL for the wheel and all three sliders. It keeps the floating-point selection alongside the RGB value so repeated edits don’t accumulate rounding errors. Grays retain the previous hue. The HEX swatch shows the chosen RGB value even when the theme needs a lighter or darker tone for text.

The [Lab](../app/src/main/java/app/spectra/lab/Laboratory.kt) builds a color matrix for the preview. Tap **Close** to save the four levels, matrix, photo and transition profile on your device. Swiping the sheet away discards your edits. Changing the theme or Lab settings doesn’t send a saturation command to the display.

## Publishing an update

1. Increase `versionCode` and set `versionName` in [app/build.gradle.kts](../app/build.gradle.kts).
2. Sign the release APK with the existing Spectra key. For version `1.2.3`, use the tag `v1.2.3` and attach `Spectra-1.2.3-release.apk` to the GitHub release. The version in the file name needs to match the APK and tag.
3. Use a pre-release for testing. Enable **Include pre-releases** on the test device. Open **Settings → App updates → Check now** to check the published asset.

The [updater](../app/src/main/java/app/spectra/updates) checks the asset size and GitHub digest, inspects the package and signing certificates, and asks Android’s package installer to update Spectra. A manual install requires confirmation. Automatic installation is opt-in. If the installer requests user action, open **App updates** to continue. Settings exports omit update permissions and channel choices.
