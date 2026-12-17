# Android app "LED Matrix"

Controls the matrix without the vendor app and without any connection to the vendor's servers. The app has **no
`INTERNET` permission** and no dependencies (plain Android SDK, Kotlin).

## Structure (`android/app/src/main/java/io/github/edname/ledmatrix/`)

| File | Purpose |
| --- | --- |
| `proto/Loy.kt` | Protocol, a faithful port of `tools/loy_proto.py`: frame, commands, drawing, GIF program, response reassembly (`Assembler`), `dev_info` and `pgm_play` parsing |
| `ble/LedLink.kt` | BLE: scan (name prefix `YS`/`TL` or service `FFF0`), MTU 512, notifications on `FFF1`, write-without-response on `FFF2` in ≤ 180-byte pieces. One worker thread: send a frame, wait for the response with the same SNO (unsolicited TYPE 6 messages are only logged). After connecting: `dev_info_all` (size, brightness, power) and time sync. The last strip's address is remembered and preferred |
| `ui/DrawView.kt` | W×H canvas (size read from the strip), finger drawing, every new pixel → `LedLink.drawPixel` |
| `ui/MainActivity.kt` | One screen with three tabs: Draw, Movies, Strip. Views are built in code |
| `assets/gifs/` | Built-in movies (copies of `gifs/*.gif`) |
| `test/.../LoyTest.kt` | Golden frames: the exact bytes the real strip acknowledged |

Behaviour:

- **Draw:** opening the tab sends `game 16` (free-draw mode) and clears the screen (`rt_draw type 1`, black). Points are
  grouped by colour and sent in batches of ≤ 128 (`rt_draw` bitmap), so the finger never waits for BLE.
  "Back to the movie" re-sends `pgm_play` for slot 1.
- **Big drawing mode:** only the Draw tab follows the phone's rotation (`SCREEN_ORIENTATION_SENSOR`, works even with
  auto-rotate off); the other tabs stay portrait so a movie is never interrupted by accident. Turned sideways, the same
  `DrawView` (with its pixels) moves into a full-screen layout: canvas across the whole width, one row of colours and
  one row of tools, system bars hidden, padded for a camera cut-out. Turning back restores the normal screen.
- Strokes are interpolated cell by cell between touch events, so fast finger movements leave no gaps.
- **Movies:** the GIF size must match the strip (96×20 for the built-in ones). Uploaded to program slot 1
  (`programFrames`, one ACK per frame, one retry), duration (`time_sync`) taken from the GIF frame delays, then
  `pgm_play model 1` with the strip's current program list (like the vendor app's "play one"), so the strip keeps
  looping it.
- **Strip:** brightness 1–15 (`06`), power on/off (`04`), model and firmware from `dev_info`.
- Permissions: Android 12+ `BLUETOOTH_SCAN` (`neverForLocation`) and `BLUETOOTH_CONNECT`; Android 10–11 location
  (the system requires it for BLE scans).

## Build and test

```bash
cd android && ./gradlew testDebugUnitTest lintDebug assembleDebug
```

- JDK 21, Gradle 9.9.4 (wrapper, pinned with `distributionSha256Sum`), AGP 9.5.3, `compileSdk`/`targetSdk` 36,
  `minSdk` 29.
- Lint must report 0 errors: `grep -c 'severity="Error"' app/build/reports/lint-results-debug.xml`.
- The unit tests need no hardware. On a real strip: close the vendor app (the strip accepts one connection), open the
  app, wait for "🟢 YS… · 96×20", then try each tab.

## Versions

**0.2.0** – big drawing mode in landscape (for children), unbroken fast strokes.
- Verified on the Android 10 emulator: rotate on the Draw tab → full-screen canvas, colours and tools work, the
  drawing survives rotating back and forth; fast strokes are continuous. Lint 0 errors, 13 unit tests.

**0.1.0** – first public version: live drawing, three built-in movies, brightness, power.
- Verified: 13 unit tests (bytes identical to those the strip acknowledged from the Python tool), lint 0 errors,
  emulator (Android 10): layout, GIF previews, drawing, permission request.
- An earlier private build of the same code (working name, Lithuanian UI) was handed to the phone on 2026-12-17.
  Not yet verified with the real strip from a phone.
