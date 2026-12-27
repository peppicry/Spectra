# Spectra

**To adjust screen saturation without root, you need to run Shizuku with System permissions (UID 1000).**

Spectra lets you set saturation for the whole display or save profiles for individual apps. For example, you can keep photos at 1.00, switch to 1.35 in a game and go back to your previous setting when you leave.

**[Download Spectra 0.2.0](https://github.com/peppicry/Spectra/releases/download/v0.2.0/Spectra-0.2.0-release.apk)** · [Pre-release notes](https://github.com/peppicry/Spectra/releases/tag/v0.2.0) · [Test results](docs/testing.md)

If you’re using 0.1.0, install the signed APK over your current copy to keep your profiles and settings. This is the first version with an in-app updater.

<p align="center">
  <img src="docs/screenshots/home.png" width="31%" alt="Saturation slider, photo preview and favorite profiles">
  <img src="docs/screenshots/profiles.png" width="31%" alt="Profiles with their saturation values">
  <img src="docs/screenshots/lab.png" width="31%" alt="Lab photo preview with separate red, green and blue sliders">
</p>

## Try it first

Open Spectra in **Demo mode**. Pick a photo, move the slider and hold the photo to compare it with the original. Only the preview changes. No special permissions are needed.

The slider runs from **0.00** (grayscale) to **2.00**, in steps of 0.01. **1.00** is neutral. Tap the number to enter a value directly.

## Set up Shizuku

1. Start Shizuku with **System permissions (UID 1000)**.
2. Open Spectra and tap the connection indicator on the Home screen. Tap **Allow Shizuku** and approve the request if prompted.
3. Check that Spectra shows **System connected** and **Effective UID** reads **1000**. You can leave **Access method** set to **Automatic**.

If you see **UID 2000**, Shizuku is using the ADB shell. Spectra may be able to read saturation but fail to change it. If your Shizuku manager offers per-app settings, select **System (UID 1000)** for `app.spectra`, then reopen Spectra.

If you already have root access, you can select **Root** in Spectra instead.

## Check your first adjustment

1. Check **System value**. If it’s unavailable, Spectra can’t reliably save your starting point.
2. Leave **Real-time adjustment** off. Change the value by 0.01 and tap **Apply**.
3. Tap the connection indicator again. Look for **Confirmed by readback** under **Global adjustment**.
4. Tap **Restore → Original value** to return to your starting point.

**Previous value** goes back one adjustment. **Neutral** sets 1.00. The **Original** preset also sets 1.00, which may be different from the setting your phone had when you opened Spectra.

## Profiles and shortcuts

- In **Profiles**, edit any of the six presets or create your own. Star a profile to show it on the Home screen.
- In **Apps**, assign a profile to an app. To switch automatically, enable **App automation** and allow Spectra’s accessibility service. In split screen, the focused app’s profile affects both windows.
- In **Settings**, choose what happens when you leave an app or lock the screen. You can also export profiles and settings to separate JSON files.
- The Quick Settings tile cycles through favorites. Home screen widgets give you quick access to profiles and saturation controls.

## Appearance and Lab

In **Settings → Theme and colors**, pick a preset, paste a HEX code or use the color wheel. Tap a number to set the hue, saturation or lightness. Star a color to keep it handy. Spectra remembers the last eight custom colors you saved.

<p align="center">
  <img src="docs/screenshots/appearance.png" width="31%" alt="AMOLED theme with the Acid Green preset selected">
  <img src="docs/screenshots/hsl.png" width="31%" alt="Color wheel and gradients for hue, saturation and lightness">
</p>

Tap **Save** to keep your theme. **Cancel** or swipe down to discard your changes. If you turn on **Dynamic colors**, Spectra keeps your manual palette for when you switch back.

In **Lab**, try different contrast and RGB levels, edit the color matrix or preview a gradual transition to a profile. Hold the photo to compare it with the original, or tap the top-right button to see it full screen. **Close** saves your Lab settings. These adjustments only affect the preview.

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
