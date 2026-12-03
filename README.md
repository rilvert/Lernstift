# Lernstift

Lernstift lets you draw and annotate over other Android apps with a floating pen toolbar. It is optimized for BOOX E Ink devices with native low-latency stylus input. The interface is available in English and German. Switch languages on the start screen.

## Use Lernstift

1. Open Lernstift and grant the Android permission to display over other apps.
2. Start Lernstift to open the floating toolbar.
3. Use the toolbar to draw or erase. Close it to stop the overlay.

Long-press the pen for color, width, and stylus-only input. Stylus-only starts enabled. On BOOX, the fast pen starts automatically. With stylus-only enabled, the pen and the pointing hand can both be active, so the pen writes on the overlay and fingers operate the app underneath.

The toolbar stays outside the accelerated writing area. If the native pen stops reporting a stroke, Lernstift switches back to regular Android pen input.

Long-press the eraser to set its width and switch between erasing pixels and removing entire strokes.

## Saved boards

Tap **Boards** in the floating toolbar and choose a saved board or **Temporary drawing surface**. Both use the same overlay and drawing tools. Temporary ink stays available while you switch boards within the current overlay session and disappears when you close the overlay.

- Use **New board** or **New folder** to organize your boards in nested folders. The menu next to each entry lets you rename, move, or delete it.
- Lernstift saves completed pen and eraser gestures on the 3,200 × 3,200 board. The open hand in the lower row lets you pan with one or more fingers and pinch to zoom. Tap it again to return to the previous tool.
- **Center all** brings your handwriting into view. Long-press it for zoom controls. The minimap jumps to another part of the board.
- The eye toggles handwriting, and the paper icon toggles a white background. Long-press **Graph paper** or **Lined paper** to choose the pattern and line spacing for the on-screen guide.
- In the board hand mode, touch and hold a spot to save a named marker. The pin opens the current board's markers. Tap a name to jump to it or use the trash icon to delete it.
- Choose **Export → Export whole board** or **Export → Export an area**. For an area, drag a rectangle and tap **Next**. Choose **PDF** or **PNG image**, then select a destination in Android's file picker.

## Build

Lernstift requires Android 12 or later. To build the APK, use JDK 17, Android SDK Platform 34, and Build Tools 34.0.0. Set `ANDROID_SDK_ROOT` to your SDK directory and run `./build.sh`. The script creates `Lernstift.apk` in the project directory.

The build uses `curl` and `sha256sum` to download and verify the pinned BOOX SDK and its runtime dependencies. It caches the downloads under `.build/dependencies`.
