# Status / development log

Legend: **verified** = tested on the real device; *static* = derived from the vendor app's code only; *observed* = reported by the owner from what was visible on the matrix.

## 2026-12-17

### Vendor app analysis (static)

- Vendor APK obtained: **LOY SPACE 1.2.22** (`com.yskd.loywf`), uni-app. Unpacked with `apktool` / `jadx` locally (not in the repo); the protocol encoder is webpack module `d714` in `app-service.js`.
- BLE protocol decoded from the JS — [protocol.md](protocol.md): frame `AA 55 …` with checksum, power/light/rotate/time commands, **live drawing** (`rt_draw`), animation upload structure (GIFs are sent without re-encoding).
- Servers, telemetry and permissions — [original-app.md](original-app.md). Our app does not need the internet.
- [`tools/loy_proto.py`](../tools/loy_proto.py) — Python encoder; `demo` prints example packets.

### First live test from a Mac

- `.venv` with `bleak` 3.1.0, [`tools/loy_ble.py`](../tools/loy_ble.py).
- The agent app lacks the macOS Bluetooth permission (Python is killed by TCC: `NSBluetoothAlwaysUsageDescription`), so BLE scripts are run via Terminal.app: arguments go to `tools/run.args`, then `open -a Terminal tools/run.command`. Output is written to local BLE logs (not committed).
- Device `YSxxxxxxxxxx`: **96×20 RGB**, firmware `V2.9.1#V15`.
- **Verified:** frame, checksum, `get dev_info_all`, time sync, `game 16`, `rt_draw` (rectangle and points) — all got ACK `00`. No BLE password was required. *Observed:* the picture on the matrix is correct (colours, position, orientation).

### GIF upload

- `tools/make_test_gif.py` (ffmpeg) created `gifs/test-96x20.gif` — a rainbow and a moving white square, 24 frames, 2 s.
- **Verified:** `loy_ble.py gif … --slot 1` uploaded it to program slot 1; all 15 frames got ACK `00`. Sequence in [protocol.md](protocol.md).
- *Observed:* the GIF played once, then the vendor animation returned. Cause: `dispatch` shows a program only once, and the device playlist was `model=1 index=2` (program 3). `loy_ble.py play 1` set `model=1 index=0` (program 1). Occupied slots: 1 (ours), 2, 3, 4 (vendor programs). To restore: `play 3`.
- *Observed:* after `play 1` our GIF loops.

### Unexpected "cheers" animation

- Later a "cheers" animation appeared on the matrix, although `query` showed the playlist unchanged (`model=1 index=0`).
- Hypothesis 1 — **voice control**: the device is `CXB7VOICE4`, `FONT:en_US04`, and the vendor app has a `car_voice` menu (phrase → animation; phrase list from the server `get_config_audio_public`, `model = VOICE number − 1 = 3`). The owner doubts it (voice seems to work only via the phone). Where voice animations are stored on the device and how to change them is not investigated.
- Hypothesis 2 — **remote control** (a button was pressed). Supported by device data: remote buttons 1–17 are mapped to programs 76–92, and all 17 slots hold factory animations. A button shows the animation temporarily; the playlist does not change. Can be confirmed with `loy_ble.py listen 30` while pressing the remote.
- Later "cheers" was looping while `pgm_play` still reported program 1. Re-sending `play 1` brought our animation back (*observed*).

### Brightness and power

- **Verified:** `light 2,15,8` — all ACK `00`. The 1–15 range is confirmed in code. There is no per-LED brightness command; it is set by the pixel colour.
- **Verified (protocol level):** `loy_ble.py power off,on` — `04 02 00 00` → ACK, read back `04 02 00 00`; after 5 s `04 02 00 01` → read back `04 02 00 01`. Whether the screen actually turned off and on has not been visually confirmed yet.

### Snowman Christmas show

- [`tools/xmas_show.py`](../tools/xmas_show.py) → `gifs/snowman-christmas-96x20.gif` (46 KB, 202 frames, 20 s, 32 colours): snow, a snowman arriving and waving, a tree with lights, scrolling "MERRY CHRISTMAS", the snowman between trees. Preview: `gifs/snowman-christmas-preview.png`.
- **Verified:** uploaded to slot 1 — 52 frames, ~7 s; then `play 1` and `light 8` (medium).
- Lesson: after the currently playing program is deleted, the device sends an unsolicited `TYPE 6` message (`36 02 01 01` — pgm_play switched to index 1). `loy_ble.py` now matches ACKs by SNO and `TYPE & 0x80`.
- `run.command` runs only one window at a time: run commands sequentially.

### Bedtime story

- Goal: a short animated film rather than text — animals, a snowman, trees, Santa Claus, a sack, presents.
- [`tools/bedtime_story.py`](../tools/bedtime_story.py) → `gifs/bedtime-96x20.gif` (54 KB, 420 frames, 42 s, 48 colours). Scenes: night lights up → bunny → deer → sleigh across the sky → Santa leaves 4 presents → good night (fade out).
- **Verified:** uploaded to slot 1 (replacing the snowman show) — 60 frames, ~8 s; the unsolicited message was correctly skipped; `play 1`.

### Android app 0.1

- First version of the Android app — [app.md](app.md), `android/`. Kotlin, no third-party libraries, no internet permission. Built under a working name; later renamed to **"LED Matrix"** (`io.github.edname.ledmatrix`).
- Tabs: Draw (finger drawing, 10 colours, eraser, thick / thin, clear, "Back to the movie"), Movies (bedtime story, snowman Christmas show, rainbow — preview and "Show on the strip"), Strip (brightness 1–15, on / off, ID / model / firmware).
- **Verified (off-device):** 13 JVM tests — the Kotlin encoder produces **the same bytes** the device accepted (dev_info, time, drawing, clear, pgm_play, the full 15-frame GIF upload — SHA-256 matches the Python output); lint — 0 errors; Android 10 emulator — all three tabs, GIF previews animate, finger drawing works.
- **Not yet tested with the real device from a phone** (the emulator has no Bluetooth).

### Public repository

- Published 2026-12-17 as the public GitHub repository https://github.com/edname/led-matrix-android (GPL-3.0, English only): the vendor APK, its decompiled code and BLE capture logs stay local (`.gitignore`); "Olaf" renamed to a generic snowman; device serial and local addresses removed.
- Android app renamed to "LED Matrix", package `io.github.edname.ledmatrix`, version 0.1.0, English UI; F-Droid-style build (unsigned release, `vcsInfo.include = false`, no dependency blob), own release key, `scripts/release.sh`, fastlane listing with screenshots — [release.md](release.md).
- **Verified:** 13 unit tests, lint 0 errors, emulator screenshots of all three tabs.
- Tag `v0.1.0`; signed `dist/led-matrix-0.1.0.apk` (certificate SHA-256 `4b8abc5a…f49a`) to be attached to the GitHub release by hand.

### Android app 0.2.0 – big drawing mode

- Request: a child likes drawing; turning the phone sideways should give a big grid that is easy to draw on.
- Draw tab in landscape → full-screen canvas with large colour and tool buttons; strokes interpolated — [app.md](app.md).
- **Verified:** emulator (Android 10), lint 0 errors, 13 unit tests. Not yet tried on the phone with the strip.

### Android app 0.3.0

- Requests: the child pressed Disconnect by accident → button moved to the Strip tab; in landscape the canvas should
  use the whole screen → stretched full-screen canvas.
- Observed by the owner: after a remote-control button starts a factory animation, drawing still appears on top of
  it, but each loop of the animation wipes the drawing. Fix: re-enter `game 16` and re-send the whole picture on the
  next stroke after a pause or a device message — [app.md](app.md). The vendor app has no such protection (its
  `dispatch … ignore_pgm_cmd` is only used for Wi-Fi next/previous program).
- **Verified:** 14 unit tests, lint 0 errors, emulator. Not yet on hardware.

### Android app 0.4.0 – colouring book

- Request: a button that shows outlines (teddy bear, puppy, …) in white for the child to colour in.
- 12 figures on 4 pages, locked outlines, plus a fill (bucket) tool — [app.md](app.md).
- **Verified:** emulator, lint 0 errors, 14 unit tests. Not yet on hardware.

### Android app 0.5.0 – animated text

- Request: type a text and let its letters come and go one by one, in a loop, like a small advertising sign.
- New Text tab: GIF built on the phone, uploaded to slot 1 and looped by the strip — [app.md](app.md).
- **Verified:** 21 unit tests, lint 0 errors, emulator. Not yet on hardware.

### Live music (2026-12-22, Android app 0.6.0)

- Request: the phone's microphone hears the music and the strip shows different live visuals.
- **Verified on the strip** (`loy_ble.py live-test`): 43 packets/s with 3 unconfirmed packets, all acknowledged —
  [protocol.md](protocol.md). App: 28 unit tests, lint 0 errors, emulator — [app.md](app.md).
- Not yet: the app with real music on the strip.

- 0.6.1: tabs renamed at the owner's request, Movies → GIFs and Strip → Settings.

### Own photos, GIFs and videos (2026-12-22, Android app 0.7.0)

- Request: compare with the vendor app and take over what is missing; this was the biggest gap.
- **Verified:** 36 unit tests, lint 0 errors, emulator — [app.md](app.md). Not yet on hardware.

### What the vendor app has and ours does not (read from its code, 2026-12-22)

- Several programs in a playlist (up to 60 slots; `pgm_play model 0`), saved drafts.
- Own animations for remote buttons, voice phrases and car signals (slots 67–71; needs the vendor's accessory).
- Rotation (`2F`), Bluetooth password (`pwd`), up to 8 screen partitions, text fonts and backgrounds, online gallery.
- Clock (`ani_num`): the vendor app shows it only if `dev_info` lists `CLOCK:`; the tested strip does not.
- Brightness by time of day (`light type 1`) exists in the encoder; no screen for it was found.
- Ideas from Ape Labs lighting apps: strobe while a button is held, preset folders, PIN lock.
- Uploads probably wear the flash, so a rotation should live in several slots instead of being re-sent
  (advice from the [loy-pixel](https://github.com/WahdanZ/loy-pixel) project, which targets similar 64×64 displays).

## Open questions

- What is the largest GIF the strip accepts? 54 KB works; long scrolling texts can reach about 150 KB.

- Does `game 16` stop an animation started from the remote? Does the remote send any BLE notification (`loy_ble.py listen 30` while pressing it)?

- Does the `play 1` setting (program in slot 1) survive a power cycle (unplugging the matrix)?
- Voice feature: where are phrase animations stored (separate program slots? `pgm_key`?), and how can it be disabled or mapped to custom animations?
- Did `power off` actually blank the screen?
- Where does the vendor app send GPS coordinates (`getLocation`)?

## Next steps

1. Install the Android app on a phone (vendor app closed, Mac scripts not running — the device accepts only one connection) and test: connect, draw, upload a film, brightness, power.
2. Power-cycle check: unplug and replug the matrix → `loy_ble.py query` (are slot 1 and `pgm_play model=1 index=0` preserved?).
3. Saved creations (drawings, texts, pictures) in several slots, played in turn.
4. Own animations on remote buttons and voice phrases; rotation, night brightness, password; try the clock command.
