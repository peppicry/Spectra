# Spectra

**Run Shizuku with System permissions (UID 1000) for the full color editor and the 0.00–2.00 saturation range.** With the ADB shell, you can lower saturation and use the [Android filters](docs/display-controls.md) your phone supports.

Spectra lets you adjust the colors of your whole screen or save a profile for each app. You can warm up the screen for reading, switch to 1.35 saturation in a game and go back to your previous colors when you leave.

**[Download Spectra 0.4.3](https://github.com/peppicry/Spectra/releases/download/v0.4.3/Spectra-0.4.3-release.apk)** · [Pre-release notes](https://github.com/peppicry/Spectra/releases/tag/v0.4.3) · [Test results](docs/testing.md)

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

**UID 2000** means Shizuku is using the ADB shell. The slider follows the available range. For example, with a base of 1.20, 95% gives about 1.14. Choose **Restore → Base value** to remove the reduction. To raise saturation above the base, select **System (UID 1000)** for `app.spectra` in Shizuku if available, then reopen Spectra.

If you already have root access, you can select **Root** in Spectra instead.

If Spectra loses the saturation reading, it checks the Shizuku connection and tries again up to three times. If **Settings → Diagnostics** still shows **Inconclusive**, another display or a color filter may be affecting the reading. After disconnecting the display or turning off the filter, tap **Refresh**.

## Check your first adjustment

1. Tap the connection indicator and choose **Check compatibility**. This reads the current saturation without changing it. If the reading fails, Spectra can’t reliably save your starting point.
2. On Home, select **Saturation** and leave **Real-time adjustment** off. Change the value by 0.01 and tap **Apply**.
3. Go to **Settings → Diagnostics**. **Global adjustment** changes from **Untested** to **Available** once Spectra reads back the value you set.
4. Tap **Restore → Original value** to return to your starting point.

**Previous value** goes back one adjustment. **Neutral** sets 1.00. The **Original** preset also sets 1.00, which may be different from the setting your phone had when you opened Spectra.

## Screen colors

To change contrast on its own, tap **Contrast** on Home. Move the slider or tap the number for a precise value. The red, green and blue gains stay where you left them.

Open **Home → Screen colors**. For a warmer picture, try **Temperature** at +25 under **White balance and hue**. You can leave saturation where it is. To see how that looks with a film effect, open **Filters** and select **Cinema**. Use **Intensity** to dial it back.

Under **Light levels**, you can adjust digital brightness, lift the blacks, change the white level or dim the picture further. For more contrast alone, raise **Contrast** and leave all three RGB gains at 1.00.

Tap **Test on screen** or turn on **Live preview** to see changes as you drag. Tap **Keep** within 12 seconds of your last change. Tap **Cancel** to go back. To remove an adjustment later, tap **Reset screen colors**, test the change and keep it.

Keep Shizuku connected during a test. If Android stops Spectra or access drops, the previous colors may take longer to return. If you see a pending restore, reconnect with the same access method. Spectra checks the display before undoing a change. [How recovery works](docs/implementation.md#interrupted-changes)

When Shizuku runs as the ADB shell, look for **Home → Android filters**. Depending on your phone, you may see **Extra dim**, **Color inversion**, **Vividness**, **Adaptive color tone** and **Eye comfort shield**. These change Android settings and stay separate from your profiles. [Compare the two access methods](docs/display-controls.md).

## Profiles and shortcuts

- Turn on **Settings → Apply after restart** to bring back your last profile. If it’s gone, Spectra uses your default. After you unlock your phone, Spectra waits up to three minutes for access. Moving the slider or applying another profile cancels the wait.
- In **Profiles**, edit any of the six presets or create your own. Star a profile to show it on the Home screen.
- Select **Include screen colors** to save your color adjustments and filter with a profile. Existing saturation profiles leave your other display settings alone. Test imported colors in **Screen colors → Load profile colors** before using them automatically.
- In **Apps**, tap an app. If Android offers **Only this app** for your connection, you can reduce saturation for that app’s windows without the accessibility service. Set it to 100% and tap **Apply** to clear the adjustment. Some devices expose this filter to the ADB shell while keeping it unavailable to System.
- In **Apps**, assign a profile to an app. To switch automatically, turn on **Enable automation** and allow Spectra’s accessibility service. In split screen, the focused app’s profile affects both windows.
- In **Settings**, choose what happens when you leave an app or lock the screen. You can also export profiles and settings to separate JSON files.
- The Quick Settings tile cycles through favorites. Home screen widgets give you quick access to profiles and saturation controls.

## Appearance and Lab

In **Settings → Theme and colors**, pick a preset, paste a HEX code or use the color wheel. Tap a number to set the hue, saturation or lightness. Star a color to keep it handy. Spectra remembers the last eight custom colors you saved.

<p align="center">
  <img src="docs/screenshots/appearance.png" width="31%" alt="AMOLED theme with the Acid Green preset selected">
  <img src="docs/screenshots/hsl.png" width="31%" alt="Color wheel and gradients for hue, saturation and lightness">
</p>

Tap **Save** to keep your theme. **Cancel** or swipe down to discard your changes. If you turn on **Dynamic colors**, Spectra keeps your manual palette for when you switch back.

In **Lab**, try a filter on a photo, edit the 3 × 3 color matrix or preview a gradual transition to a profile. Hold the photo to compare it with the original, or tap the top-right button to see it full screen. **Close** saves your Lab settings locally. **Edit screen colors** copies them to the screen editor for a separate test.

## Updates and privacy

To get the next pre-release, go to **Settings → App updates** and turn on **Include pre-releases**. Tap **Check now** to see what’s available.

By default, Spectra checks GitHub for stable releases about every six hours and downloads updates over Wi-Fi. Android schedules the checks, so the timing can vary. You can turn off automatic checks or enable **Install automatically**. Android may still ask you to confirm. Spectra checks the APK’s SHA-256 digest, package name, version and signing certificate before installation.

Display controls and profiles work offline. Update requests go to GitHub without your profiles, settings or app list. There are no ads or analytics. The optional accessibility service uses window change events to identify the focused app. It doesn’t read screen content or keep a usage history. Profile backups include the package names of apps you’ve assigned.

Available in English, Brazilian Portuguese and German.

## Build

Use JDK 21, Android SDK Platform 37 and the included Gradle wrapper.

```sh
./gradlew test lintDebug assembleDebug
```

On Windows, run `.\gradlew.bat test lintDebug assembleDebug`. The debug APK is written to `app/build/outputs/apk/debug/`. The `assembleRelease` task produces an unsigned APK.

[How it works](docs/implementation.md) · [Test results](docs/testing.md) · [Third-party credits](app/src/main/assets/credits.txt)

## License

The original code of Spectra is licensed under the [Apache License 2.0](LICENSE).
Third-party components and photos retain their own licenses. See the [credits and image sources](app/src/main/assets/credits.txt), the [Shizuku API license](app/src/main/assets/shizuku.txt) and the [Unsplash License](https://unsplash.com/license).
