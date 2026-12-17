# Documentation: controlling a LOY SPACE LED matrix without the vendor app

Started 2026-12-17.

## Goal

The device is an LED matrix strip with a BLE controller that normally requires the vendor's LOY SPACE Android app. The goal is to work out the BLE protocol from the vendor APK and build an independent app that can:

1. **Draw live** — pixels appear on the matrix immediately (like the vendor app's "free draw").
2. **Create custom pictures / animations** and upload them to the matrix.

The vendor app's downloadable animation catalogue is out of scope; the focus is on creating your own content.

## Known facts about the device and the vendor app

| Fact | Source |
| --- | --- |
| The controller connects over BLE | Owner: the vendor app asks for location and "Nearby devices" permissions |
| It has a "free draw" mode — pixels appear on the matrix while drawing | Owner |
| Ready-made animations can be downloaded; the app fetches them from its server and then uploads them to the matrix | Owner |
| The APK was downloaded from the vendor's website | Owner |
| App **LOY SPACE** 1.2.22 (`com.yskd.loywf`, uni-app), BLE service `FFF0`, default screen 64×64, RGB | Static APK analysis |
| Tested unit: model `EXYS-AS#CXB7VOICE4`, firmware `V2.9.1#V15`, **96×20 RGB** | Verified on hardware (`get dev_info_all`) |

## Documents

| Document | Contents |
| --- | --- |
| [Status / development log](status.md) | What has been done and verified, open questions, next steps |
| [BLE protocol](protocol.md) | Frame format, commands, live drawing, animation upload, playlist, responses |
| [Vendor app](original-app.md) | Structure, servers, what it sends to the vendor, permissions |
| [Android app](app.md) | Our Android app "LED Matrix" (`io.github.edname.ledmatrix`): build, structure, usage |
| [Releases and F-Droid](release.md) | Versioning, signing, GitHub releases, F-Droid |

## Approach

1. Static analysis of the vendor APK with `jadx` / `apktool` → BLE service/characteristic UUIDs and packet construction. The APK is never run.
2. Two separate paths to understand:
   - **live drawing** — which packet is sent for a single pixel or a whole frame;
   - **animation upload** — file format (GIF or proprietary), chunking, acknowledgements, checksums.
3. If static analysis is not enough — capture real traffic with the Android Bluetooth HCI snoop log.
4. Document the protocol in [protocol.md](protocol.md).
5. Test tool in `tools/`, verified against real hardware.
6. Own app in `android/`.

## Repository layout

| Folder | Purpose |
| --- | --- |
| `docs/` | Documentation |
| `tools/` | Python test scripts: protocol encoder, BLE client, GIF generators |
| `gifs/` | Generated 96×20 animations and previews |
| `android/` | Android app "LED Matrix" |
| `fastlane/` | Store listing (F-Droid): texts, icon, screenshots |
| `scripts/` | `release.sh` – signed release APK |

The vendor APK, its unpacked / decompiled code and BLE capture logs are kept only locally and are never committed.

## Tip: BLE scripts on macOS

macOS only grants Bluetooth access to apps that declare `NSBluetoothAlwaysUsageDescription`. If Python is launched from an app without it (some IDEs and agent apps), it is killed by TCC on the first BLE call. Workaround: run the script from Terminal.app — `tools/run.command` reads its arguments from `tools/run.args` and starts `tools/loy_ble.py` (`open -a Terminal tools/run.command`). Only one BLE connection to the matrix is possible at a time, so run commands sequentially and close the vendor app.
