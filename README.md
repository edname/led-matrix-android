# LED Matrix

An open-source Android app and Python tools for the cheap Bluetooth LED matrix panels sold with the **LOY SPACE**
app (BLE name `YS…` / `TL…`) or the **CoolLED1248** app (BLE name `CoolLEDU`). Draw live, upload your own animations, set brightness and power —
without the vendor app, without an account and without internet.

| GIFs | Draw | Settings |
|:---:|:---:|:---:|
| <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="240" alt="Built-in GIFs with animated previews"> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="240" alt="Live drawing canvas with colour palette"> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="240" alt="Brightness and power controls"> |

<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="720" alt="Big drawing mode with the phone turned sideways">

<img src="docs/images/music.gif" width="720" alt="Four of the music visuals: bars, mirror, hearts and dancing people">

<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="720" alt="Colouring book: outlines of a bear, a puppy and a cat, coloured in">

## Why

The vendor app talks to servers in China, uploads your pictures, collects GPS location and asks for many unrelated
permissions ([docs/original-app.md](docs/original-app.md)). The panel itself needs none of that: everything works
over Bluetooth Low Energy.

## Features

- **Live drawing** with your finger — pixels appear on the panel immediately. 10 colours, eraser, thick/thin brush.
  Turn the phone sideways for a **big full-screen canvas** — easy for children.
- **Live music**: the phone listens and the strip dances — bars, mirror, wave, hearts, dancing people, sparks and more.
  Sound is only analysed on the phone, never recorded or sent.
- **Animated text**: type your own sign, pick a colour or rainbow and one of six animations (fly in, one by one, drop,
  sparkle, scroll, blink), or keep it always on, with a frame or running lights around it if you like; the strip keeps
  looping it without the phone.
- **Store**: choose which built-in animations and ready-made signs are on the GIFs tab; everything is inside the app.
  Tabs you do not use can be switched off in Settings.
- **Colouring book**: white outlines (bear, puppy, cat, bunny, fish, flower, house, car, tree, snowman, heart, star)
  to colour in; the outlines cannot be painted over, and a fill tool colours a whole area with one tap.
- **Two kinds of strips** (new in 0.8.0): LOY SPACE and CoolLEDU (sold with the CoolLED1248 app, tried on
  96×24). "Find strips" shows the model and size before connecting. A CoolLEDU shows drawings when you pause and has its
  own five music styles. See [docs/protocol-coolled.md](docs/protocol-coolled.md).
- **Your photo, GIF or video** (up to 10 s): drag a frame over the part you want, see the preview, send it to the strip.
  The picture is converted on the phone and goes nowhere else.
- **GIFs**: upload a built-in animation to the panel with one tap; it keeps looping after the phone disconnects.
  Built in: a Christmas bedtime story, a snowman's Christmas and a rainbow test.
- **Brightness** (1–15) and **power** on/off.
- Reads the panel's size, model and firmware.
- No internet permission, no tracking, no dependencies. Free software (GPL-3.0).

## Install

Download the APK from [Releases](../../releases), or add `https://github.com/edname/led-matrix-android` to
[Obtainium](https://obtainium.imranr.dev) to get updates. F-Droid is planned.
Android 10 or newer with Bluetooth LE. Close the vendor app first: the panel accepts only one connection.

## Tested hardware

- LOY SPACE: a 96×20 RGB panel, model `EXYS-AS#CXB7VOICE4`, firmware `V2.9.1#V15`.
- CoolLEDU: a 96×24 RGB panel, version 4.

Other sizes should work for drawing (the app
reads the size from the panel); the built-in GIFs are 96×20. Reports about other models are welcome.

## Protocol and tools

The BLE protocol is documented in [docs/protocol.md](docs/protocol.md): frame format and checksum, power,
brightness, live drawing, GIF program upload, playlist, remote-control keys and responses — verified on hardware.

`tools/` has a Python implementation ([bleak](https://github.com/hbldh/bleak)) for experiments from a computer:

```bash
python3 -m venv .venv && .venv/bin/pip install bleak
.venv/bin/python tools/loy_ble.py scan
.venv/bin/python tools/loy_ble.py draw-test
.venv/bin/python tools/loy_ble.py gif gifs/bedtime-96x20.gif --slot 1
.venv/bin/python tools/loy_ble.py play 1
```

`tools/xmas_show.py` and `tools/bedtime_story.py` generate the built-in animations as pixel art (needs `ffmpeg`).

## Build

```bash
cd android && ./gradlew testDebugUnitTest assembleDebug
```

JDK 21 and the Android SDK (API 36). Details: [docs/app.md](docs/app.md); releases: [docs/release.md](docs/release.md).

## Legal

The protocol was reverse-engineered from the publicly downloadable vendor app for interoperability. This repository
contains no vendor code, keys or assets. Not affiliated with the panel's manufacturer or the LOY SPACE app.

## License

[GPL-3.0](LICENSE)
