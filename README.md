# Spectra

**Run Shizuku with System permissions (UID 1000) for the full color editor and the 0.00–2.00 saturation range.** With the ADB shell, you can lower saturation and use the [Android filters](docs/display-controls.md) your phone supports.

Spectra lets you adjust the colors of your screen and set different colors for each app. You can warm up the screen for reading, switch to 1.35 saturation in a game and go back to your previous colors when you leave.

**[Download Spectra 0.7.0](https://github.com/peppicry/Spectra/releases/download/v0.7.0/Spectra-0.7.0-release.apk)** · [Pre-release notes](https://github.com/peppicry/Spectra/releases/tag/v0.7.0) · [Test results](docs/testing.md#070)

[Spectra Shell](https://github.com/peppicry/Spectra/releases/download/v0.7.0/Spectra-Shell-1.0-release.apk) is optional. [Set up hybrid access](docs/tools.md#optional-shell-companion) if you want to use System and ADB shell together.

<p align="center">
  <img src="docs/screenshots/home.png" width="31%" alt="Saturation and contrast controls, photo preview and favorite profiles">
  <img src="docs/screenshots/profiles.png" width="31%" alt="Profiles with their saturation values">
  <img src="docs/screenshots/lab.png" width="31%" alt="Lab photo preview with separate red, green and blue sliders">
</p>

## Try it first

Open Spectra in **Demo mode**. Pick a photo, move the slider and hold the photo to compare it with the original. Only the preview changes. No special permissions are needed.

The slider runs from **0.00** (grayscale) to **2.00**, in steps of 0.01. **1.00** is neutral. Tap the number to enter a value directly.

## Set up Shizuku

1. Start Shizuku with **System permissions (UID 1000)**.
2. Open Spectra and tap the connection indicator on the Home screen. Tap **Allow Shizuku** and approve the request if prompted.
3. Check that the panel shows **System** and **UID 1000**. You can leave **Selected method** set to **Automatic**.

If Spectra loses its connection after a Shizuku update, tap **Reconnect**. Spectra checks its session with the running service. If Shizuku needs your approval again, tap **Allow Shizuku**.

**UID 2000** means Shizuku is using the ADB shell. The slider follows the available range. For example, with a base of 1.20, 95% gives about 1.14. Choose **Restore → Base value** to remove the reduction. To raise saturation above the base, select **System (UID 1000)** for `app.spectra` in Shizuku if available, then reopen Spectra.

If you already have root access, you can select **Root** in Spectra instead.

If Spectra loses the saturation reading, it checks the Shizuku connection and tries again up to three times. If **Settings → Diagnostics** still shows **Inconclusive**, another display or a color filter may be affecting the reading. After disconnecting the display or turning off the filter, tap **Refresh**.

## Check your first adjustment

1. Tap the connection indicator and choose **Check compatibility**. This reads the current saturation without changing it. If the reading fails, Spectra can’t reliably save your starting point.
2. On Home, select **Saturation** and turn **Real-time adjustment** off. Change the value by 0.01 and tap **Apply**.
3. Go to **Settings → Diagnostics**. **Global adjustment** changes from **Untested** to **Available** once Spectra reads back the value you set.
4. Tap **Restore → Original value** to return to your starting point.

**Previous value** goes back one adjustment. **Neutral** sets 1.00. The **Original** preset also sets 1.00, which may be different from the setting your phone had when you opened Spectra.

## Screen colors

To change contrast on its own, tap **Contrast** on Home. Move the slider or tap the number for a precise value. The red, green and blue gains stay where you left them.

Open **Home → Screen colors**. For a warmer picture, try **Temperature** at +25 under **White balance and hue**. You can leave saturation where it is. To see how that looks with a film effect, open **Filters** and select **Cinema**. Use **Intensity** to dial it back.

Under **Light levels**, you can adjust digital brightness, lift the blacks, change the white level or dim the picture further. For more contrast alone, raise **Contrast** and leave all three RGB gains at 1.00.

Real-time adjustment starts on for new installations. Home and Screen colors share your choice. For contrast and other display colors, tap **Keep** within 12 seconds of your last change. **Cancel** restores your previous colors. If real-time adjustment is off, use **Test on screen** first.

Use **RGB black and white points** to adjust each channel independently. For example, lower the blue black point to reduce blue in the shadows while keeping white fixed.

## Compare profiles

Open **Profiles → Compare profiles**. Pick a reference on the left and a profile on the right, then drag the divider. At 0% the right side starts at the display reading captured when you opened the comparison. At 100% it uses the profile. You can save the mix as a copy. Dragging only changes the preview.

Choose **Use my photo** to work with a local sample. **Show lost detail** marks shadows in cyan and highlights in pink. The percentages estimate how many pixels in the right image exceed the RGB range. They don’t measure the panel or HDR output.

Gamma, tone curves, vibrance and 3D LUTs run in the photo preview. Spectra accepts normalized RGB `.cube` files with 2–65 points per axis. **Use as a matrix** appears only if every grid point matches a readable display matrix within numerical tolerance. Conversion replaces the mix with that matrix at 1.00 saturation. Test it on screen before keeping it.

**Suggest a profile** samples the light sensor for three seconds while the dialog is open. The suggestion opens in Compare so you can decide whether to use it.

Keep Shizuku connected during a test. If Android stops Spectra or access drops, the previous colors may take longer to return. If you see a pending restore, reconnect with the same access method. Spectra checks the display before undoing a change. [How recovery works](docs/implementation.md#interrupted-changes)

When Shizuku runs as the ADB shell, look for **Home → Android filters**. Depending on your phone, you may see **Extra dim**, **Color inversion**, **Vividness**, **Adaptive color tone** and **Eye comfort shield**. These change Android settings and stay separate from your profiles. [Compare the two access methods](docs/display-controls.md).

## Colors for one app

Open **Apps** and tap the app you want to change. You can search by name or package, including preinstalled apps.

- **Profiles** — Pick a starting profile or leave it blank. Tap **Save** if that’s all you need.
- **Customize** — Adjust saturation, contrast, individual channels, white balance, brightness, shadows, highlights and filters. Hold the photo to compare. The sliders only change the photo. Spectra asks you to test new screen colors before using them automatically and restores your previous colors after the test.
- **Automation** — Set a delay, transitions, lock and exit behavior, or a pause. Enable day and night or screen orientation to get separate controls in **Customize**. You can also copy another app’s settings.

Changes apply to this app’s rule. If you change a shared profile later, the app picks up any changes to controls you left alone. Tap the reset arrow beside a control to follow the profile again. A switch in the app list lets you turn a rule off and keep its settings.

**Only this app** is a separate Android control for reducing saturation in the app’s own windows. The other automatic adjustments change the whole screen while that app has focus. [How Spectra picks the active settings](docs/implementation.md#app-rules)

## Profiles and shortcuts

- In **Settings**, choose which profile to use when you open Spectra or restart your phone. You can use the last profile applied, the last one you chose manually, or your default. With **Apply after restart** enabled, Spectra waits up to three minutes for access after you unlock your phone. A manual adjustment cancels the wait.
- In **Profiles**, edit any of the six presets or create your own. Star a profile to show it on the Home screen.
- Select **Include screen colors** to save your color adjustments and filter with a profile. Existing saturation profiles leave your other display settings alone. Test imported colors in **Screen colors → Load profile colors** before using them automatically.
- In **Apps**, tap an app. If Android offers **Only this app** for your connection, you can reduce saturation for that app’s windows without the accessibility service. Set it to 100% and tap **Apply** to clear the adjustment. Some devices expose this filter to the ADB shell while keeping it unavailable to System.
- For automatic changes, turn on **Enable automation** in **Apps** and allow Spectra’s accessibility service. The focused app controls the whole screen, including both windows in split screen. An overlay that leaves focus with the same app keeps its colors.
- Android can disable the accessibility service when you force stop Spectra. To restore it automatically, turn on **Automatically re-enable accessibility** in **Apps** while the service is running. The next time you open Spectra after Android reports a force stop, it tries to restore its own service through your authorized Shizuku or Root connection. This option is off by default. Turning off automation or disabling the service yourself clears it.
- In **Settings**, choose what happens when you leave an app or lock the screen. You can also export profiles and settings to separate JSON files.
- **Scheduled profiles** switches profiles daily at approximate local times. A manual adjustment takes priority until the next time slot. An eligible app rule takes priority while the app is in use. **Diagnostics → Recent events** shows the last rule decision and the screen reading without recording the app name.
- **Pause Spectra** in Quick Settings suspends global adjustments and automation. Spectra only reverts a change it can verify as its own. If the screen changes while paused, resuming keeps those changes. The original tile still cycles through favorites.
- Choose **Share profile** from a profile’s menu to send one JSON file. **Import a copy** adds a new profile without replacing existing profiles or copying app assignments.

## Tools

Open **Tools** from Home or the overflow menu. Reorder the home screen, set up a floating panel, map light levels to profiles or pin a profile across apps. An app with its own rule takes priority over its group.

The HSL mixer works on a photo preview. Guided calibration uses test patterns and opens a review before any display change. The inspector and history show what Spectra could verify in the current session.

[Tool guide and optional Shell setup](docs/tools.md)

## Appearance and Lab

New installations open in **Expressive**. You’ll see separate cards for saturation and contrast on supported displays, quick settings and a floating navigation bar on phones. To switch layouts, open **Settings → Theme and colors** and choose **Classic** or **Expressive**. Updates keep your saved choice. Backups from before the design picker open in Classic.

Pick a preset, paste a HEX code or use the color wheel. Tap a number to set the hue, saturation or lightness. Star a color to keep it handy. Spectra remembers the last eight custom colors you saved.

<p align="center">
  <img src="docs/screenshots/appearance.png" width="31%" alt="AMOLED theme with the Acid Green preset selected">
  <img src="docs/screenshots/hsl.png" width="31%" alt="Color wheel and gradients for hue, saturation and lightness">
</p>

Tap **Save** to keep your theme. **Cancel** or swipe down to discard your changes. If you turn on **Dynamic colors**, Spectra keeps your manual palette for when you switch back.

In **Lab**, try a filter on a photo, edit the 3 × 3 color matrix or preview a gradual transition to a profile. Hold the photo to compare it with the original, or tap the top-right button to see it full screen. **Close** saves your Lab settings locally. **Edit screen colors** copies them to the screen editor for a separate test.

## Updates and privacy

To get the next pre-release, go to **Settings → App updates** and turn on **Include pre-releases**. Tap **Check now** to see what’s available.

By default, Spectra checks GitHub for stable releases about every six hours and downloads updates over Wi-Fi. Android schedules the checks, so the timing can vary. You can turn off automatic checks or enable **Install automatically**. Android may still ask you to confirm. Spectra checks the APK’s SHA-256 digest, package name, version and signing certificate before installation.

Display controls and profiles work offline. Update requests go to GitHub without your profiles, settings or app list. There are no ads or analytics. Profile backups include the package names of apps you’ve assigned.

With app automation enabled, the accessibility service listens for window changes. Spectra uses your existing Shizuku or Root connection to [check which app has focus](docs/implementation.md#app-profiles). It doesn’t read screen content, save window reports or keep a usage history.

Available in English, Brazilian Portuguese and German.

## Build

Use JDK 21, Android SDK Platform 37 and the included Gradle wrapper.

```sh
./gradlew test lintDebug assembleDebug
```

On Windows, run `.\gradlew.bat test lintDebug assembleDebug`. The debug APK is written to `app/build/outputs/apk/debug/`. The optional Shell companion is built in `shell/build/outputs/apk/debug/`. The `assembleRelease` task produces unsigned APKs. Use the same signing key for both packages.

[How it works](docs/implementation.md) · [Test results](docs/testing.md) · [Third-party credits](app/src/main/assets/credits.txt)

## License

The original code of Spectra is licensed under the [Apache License 2.0](LICENSE).
Third-party components and photos retain their own licenses. See the [credits and image sources](app/src/main/assets/credits.txt), the [Shizuku API license](app/src/main/assets/shizuku.txt) and the [Unsplash License](https://unsplash.com/license).
