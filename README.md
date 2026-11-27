# Lernstift

Lernstift lets you draw and annotate over other Android apps with a floating pen toolbar. The interface is available in English and German. Switch languages on the start screen.

## Use Lernstift

1. Open Lernstift and grant the Android permission to display over other apps.
2. Start Lernstift to open the floating toolbar.
3. Use the toolbar to draw or erase. Close it to stop the overlay.

## Privacy

Lernstift runs offline. It processes pen and touch input on its own drawing surface and keeps strokes in memory until you clear or close the overlay. Language, pen color and stroke width are saved locally as app preferences.

Android asks you to grant permission to draw over other apps. Lernstift uses that permission to show its drawing surface and toolbar. It has no screen capture or accessibility service. Visible strokes may appear if you take a screenshot or share your screen.

## Build

Lernstift requires Android 12 or later. To build the APK, use JDK 17, Android SDK Platform 34, and Build Tools 34.0.0. Set `ANDROID_SDK_ROOT` to your SDK directory and run `./build.sh`. The script creates `Lernstift.apk` in the project directory.
