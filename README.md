# Spectra

Spectra adjusts screen saturation on Android. You can set it once for the whole display or save profiles for individual apps. For example, you can keep photos at 1.00, switch to 1.35 in a game and go back to your previous setting when you leave.

**[Download the signed APK](https://github.com/peppicry/Spectra/releases/download/v0.1.0/Spectra-0.1.0-release.apk)** · [0.1.0 pre-release](https://github.com/peppicry/Spectra/releases/tag/v0.1.0) · [Test results](docs/testing.md)

<p align="center">
  <img src="docs/screenshots/home.png" width="31%" alt="Saturation slider, photo preview and favorite profiles">
  <img src="docs/screenshots/profiles.png" width="31%" alt="Profiles with their saturation values">
  <img src="docs/screenshots/appearance.png" width="31%" alt="AMOLED theme, accent colors and color wheel">
</p>

## Try it first

Open Spectra in **Demo mode**. Pick a photo, move the slider and hold the photo to compare it with the original. Only the preview changes. No special permissions are needed.

The slider runs from **0.00** (grayscale) to **2.00**, in steps of 0.01. **1.00** is neutral. Tap the number to enter a value directly.

## Adjust the whole screen

To change the whole screen, Spectra needs permission to adjust Android’s display compositor. You can use Shizuku or root. Some connections can read the current value but can’t change it.

1. Tap the connection indicator on the Home screen. If you use Shizuku, tap **Allow Shizuku** and approve the request in the manager.
2. Check **System value**. If it’s unavailable, Spectra can’t reliably save your starting point.
3. Leave **Real-time adjustment** off for the first test. Increase the value by 0.01 and tap **Apply**.
4. Open the connection indicator again. Look for **Confirmed by readback** under **Global adjustment**.
5. Tap **Restore → Original value** to return to your starting point.

**Previous value** goes back one adjustment. **Neutral** sets 1.00. The **Original** preset also sets 1.00, which may be different from the setting your phone had when you opened Spectra.

### Shizuku One

On a Galaxy S24 Ultra, Shizuku One’s automatic mode picked ADB (UID 2000). Spectra could read the current value, but applying a change failed.

If you see the same thing, open **Apps** in Shizuku One, find `app.spectra` and open its connection settings. Select **System only (UID 1000)** for Spectra, save and reopen the app. You can leave **Access method** in Spectra set to **Automatic**.

## Profiles and shortcuts

- In **Profiles**, edit any of the six presets or create your own. Star a profile to show it on the Home screen.
- In **Apps**, assign a profile to an app. To switch automatically, enable **App automation** and allow Spectra’s accessibility service. In split screen, the focused app’s profile affects both windows.
- In **Settings**, choose what happens when you leave an app or lock the screen. You can also export profiles and settings to separate JSON files.
- The Quick Settings tile cycles through favorites. Home screen widgets give you quick access to profiles and saturation controls.

## Appearance and privacy

Spectra runs offline, with no ads or analytics. The optional accessibility service uses window change events to identify the focused app. It doesn’t read screen content or keep a usage history. Profile backups include the package names of apps you’ve assigned.

The theme and accent color affect Spectra’s interface only. Contrast, RGB gain and custom matrices in **Lab** are limited to the preview.

Available in English, Brazilian Portuguese and German.

## Build

Use JDK 21, Android SDK Platform 37 and the included Gradle wrapper.

```sh
./gradlew test lintDebug assembleDebug
```

On Windows, run `.\gradlew.bat test lintDebug assembleDebug`. The debug APK is written to `app/build/outputs/apk/debug/`. The `assembleRelease` task produces an unsigned APK.

[How it works](docs/implementation.md) · [Test results](docs/testing.md) · [Third-party credits](app/src/main/assets/credits.txt)
