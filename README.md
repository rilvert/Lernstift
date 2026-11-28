# Lernstift

Lernstift lets you draw and annotate over other Android apps with a floating pen toolbar. It is optimized for BOOX E Ink devices with native low-latency stylus input. The interface is available in English and German. Switch languages on the start screen.

## Use Lernstift

1. Open Lernstift and grant the Android permission to display over other apps.
2. Start Lernstift to open the floating toolbar.
3. Use the toolbar to draw or erase. Close it to stop the overlay.

On BOOX devices, use the lightning button to toggle native stylus acceleration in Draw or Stylus only. The hand button gives input back to the app underneath and pauses acceleration until you return to a pen tool.

Long-press the eraser to set its width and switch between erasing pixels and removing entire strokes.

## Build

Lernstift requires Android 12 or later. To build the APK, use JDK 17, Android SDK Platform 34, and Build Tools 34.0.0. Set `ANDROID_SDK_ROOT` to your SDK directory and run `./build.sh`. The script creates `Lernstift.apk` in the project directory.

The build uses `curl` and `sha256sum` to download and verify the pinned BOOX SDK and its runtime dependencies. It caches the downloads under `.build/dependencies`.
