# Display controls in Spectra 0.4.0

## What each connection can do

With **Shizuku running as System**, open **Home → Screen colors**. Leave **Real-time adjustment** off while you set up the colors. Tap **Test on screen**, then tap **Keep** within 12 seconds. You can also try the effect on a single photo in **Lab** and choose **Edit screen colors** to copy it over.

With **Shizuku running as the ADB shell**, the saturation slider runs from grayscale to the current base value. **Home → Android filters** shows the settings available on your phone. Android keeps the settings you confirm, even when you switch profiles.

| Control | System | ADB shell |
| --- | --- | --- |
| Saturation | 0.00 to 2.00 | 0% to 100% of the base |
| Contrast, RGB and custom matrix | Separate controls for contrast and each channel, plus a 3 × 3 matrix | The shell couldn’t write a custom matrix in our tests |
| White balance, tint and hue | Temperature and tint adjust channel gains. Hue rotates colors by up to 180° in either direction. | Adaptive color tone where available |
| Blue light | Adjustable reduction of the blue channel | Eye comfort shield where available, following the phone’s schedule |
| Digital brightness, black and white levels | Adjust the picture while keeping the phone’s brightness setting | No equivalent in the shell commands tested |
| Extra dim | Dim the picture by up to 80% | Android’s switch and intensity setting |
| Grayscale | Filter, or set saturation to 0.00 | Set saturation to 0.00 |
| Negative and inversion | Negative reverses each RGB channel | Android’s accessibility inversion reverses brightness while retaining color information |
| Sepia, Cinema and Faded film | Adjustable filter strength | No custom matrix |
| Vividness | The panel setting was unavailable in our System test | Three levels on supported displays |

If whites look green, move **Tint** toward magenta. If dark areas are hard to see, raise **Black level** slightly to lighten them while keeping white in place. The sliders use relative values. Measuring color temperature in kelvin or brightness in nits would require a calibrated display.

## How we checked the results

The [Android color service](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/display/color/ColorDisplayService.java) combines multiple [display transforms](https://android.googlesource.com/platform/frameworks/base/%2B/refs/heads/master/services/core/java/com/android/server/display/color/DisplayTransformManager.java). [SurfaceFlinger](https://android.googlesource.com/platform/frameworks/native/+/refs/heads/main/services/surfaceflinger/SurfaceFlinger.cpp#6458) accepts a 4 × 4 matrix in column order. Spectra checks all 16 entries, including the offset column, against its prediction. The calculation preserves the device’s existing saturation and Extra dim factor. For hue we use the [W3C hue rotation coefficients](https://www.w3.org/TR/filter-effects-1/#feColorMatrixElement).

A physical test with Shizuku and UID 1000 covered 21 temporary changes. Every change matched the expected matrix and every restore matched the starting matrix. The [regression tests](../app/src/test/java/app/spectra/ColorEditsTest.kt) use readings from those trials. The 12-second timer runs in Spectra. A forced stop or a lost connection can delay recovery until the next authorized connection.

On UID 2000, [Android’s shell commands](https://android.googlesource.com/platform/frameworks/base/%2B/d89039534ac6/services/core/java/com/android/server/display/color/ColorDisplayShellCommand.java#106) allowed saturation changes. The compositor refused a direct matrix request. We verified grayscale, Extra dim, inversion and combinations using display readback. A transition was still in progress at 1.2 seconds. Spectra now waits for the predicted result before reporting a mismatch.

We also checked the display service while changing [Vividness](https://news.samsung.com/za/samsung-announces-galaxy-s24-series-update-offering-galaxy-users-more-choices) and [Adaptive color tone](https://www.samsung.com/ph/support/mobile-devices/what-is-adaptive-color-tone-feature/). The panel driver received all three vividness positions and a sequence of white balance adjustments. Eye comfort shield reported the switch state. Its schedule can delay a visible change. These controls can leave the compositor matrix unchanged. Spectra reads the settings back and does not read system logs.

## Limits

A single matrix applies the same arithmetic to every pixel. Changing a black or white endpoint affects the whole range. Selective shadows, highlights, gamma and vibrance need a nonlinear calculation. Sharpening also needs nearby pixels. A film preset here uses a matrix.

Android provides [lookup tables](https://developer.android.com/reference/android/hardware/DisplayLuts) for [individual layers](https://developer.android.com/reference/android/view/SurfaceControl.Transaction#setLuts(android.view.SurfaceControl,%20android.hardware.DisplayLuts)) and [shaders](https://developer.android.com/reference/android/graphics/RuntimeShader) for content that an app draws. We found no verified whole-display control for those effects through either connection. The tests did not measure the light emitted by the panel, HDR playback or behavior after a reboot.
