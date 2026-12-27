# Spectra 0.1.0 test results

## Galaxy S24 Ultra

The signed release ran on Android 17 with One UI 9.0. The phone started at 1.20 with Extra dim on. Shizuku One 0.2.97 had both System and ADB running.

| Action | Saturation reported by SurfaceFlinger |
| --- | --- |
| Read the initial value through ADB (UID 2000) | 1.20 |
| Try to apply 1.21 through ADB | Write failed. The value stayed at 1.20. |
| Select System (UID 1000) for Spectra in Shizuku One and reopen the app | 1.20 |
| Select 1.21 with real-time adjustment off | 1.20 |
| Tap Apply | 1.21 |
| Restore the original value | 1.20 |
| Turn on real-time adjustment and tap minus once | 1.19 |
| Restore the original value and turn off real-time adjustment | 1.20 |

Both restores matched all 16 entries of the initial color matrix at the precision reported by SurfaceFlinger. Extra dim stayed on. The persistent saturation property remained at 1.20 throughout the checks.

Spectra reads the transform Android applies during composition. Measuring color accuracy at the panel would require a colorimeter.

## Emulators and automated tests

- All 19 [unit tests](../app/src/test/java/app/spectra) passed. The matrix tests cover all 201 slider positions at two brightness levels.
- All five [instrumented tests](../app/src/androidTest/java/app/spectra/FlowsTest.kt) passed on an Android 17 emulator. They cover demo adjustments, profiles, app assignments, backups, themes and language changes.
- On the Android 17 emulator, the shell could read the matrix but could not change it. A separate root check outside Spectra exercised [eight saturation values](../app/src/test/resources/surface-android17.txt) and restored the starting value.
- The [README screenshots](screenshots) come from the signed APK running in English on a clean Android 16 emulator.

## Still to check

The physical test covered small manual steps and real-time adjustments. It did not cover HDR, multiple displays, continuous dragging, losing access during a write, or the full automation cycle through screen lock and reboot. The in-app root connection also needs a test with an authorized root manager.

If an adjustment fails, include the access method, effective UID, system value and requested value in your issue. Leave out device serial numbers, pairing codes and full system logs.
