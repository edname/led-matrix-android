# Vendor app LOY SPACE: structure, servers, privacy

Static analysis performed on 2026-12-17. The app was never run — neither on a computer nor in an emulator. The APK itself is not part of this repository.

## File

| | |
| --- | --- |
| Source | Downloaded from the vendor's website (72 MB) |
| SHA-256 | `8a98fd7431959932be767c03070f232b817599df7fbbef824c295797b5ad909d` |
| Package | `com.yskd.loywf` |
| Name, version | LOY SPACE 1.2.22 (code 12022) |
| Framework | DCloud **uni-app** (`__UNI__F2139F6`), compiler 5.26 |

All logic is in the JavaScript file `assets/apps/__UNI__F2139F6/www/app-service.js` (1.5 MB, minified webpack). The Java/DEX part is only the DCloud framework: `assets/39285EFA.dex` and `lib39285EFA.so` are the DCloud packer. Also bundled: ffmpeg-kit (video and GIF conversion), fresco and GIF libraries.

## Servers (`*.popled.cn`)

| Address | Used for |
| --- | --- |
| `https://wxbtapp-cdn.popled.cn/` (`urlForm`) | Main API: `login` (hard-coded public account name `pub_appout`), `device_check`, `query_pgm_log`, `pgm_log_add`, `dev_pgm_diy_update` / `dev_pgm_diy_del`, `query_material_list*`, `material_use`, `upload_res_nodb`, `get_config*`, `sole_agent_query_list` |
| `https://store-cdn.popled.cn/` (`urlpub`) | Animation / material catalogue, fonts, `api/device/save_device_info`, `get_device_info`, `get_new_upgrade`, `get_app_file`, feedback (`api/combine/feedback_*`) |
| `https://lmq6store.popled.cn/` | Old catalogue address, rewritten to `store-cdn` in responses |
| `https://auth.popled.cn/api/device/get_app_info` | App / device information |
| `https://app.popled.cn/loy/privacy/` | Privacy policy |
| `er.dcloud.net.cn`, `er.dcloud.io` | DCloud framework error reports |

Requests are signed with a `token` (MD5 over the parameters and a timestamp). The app contains a hard-coded `app_key` and `MD5_key`; they are deliberately not reproduced here — our app does not need them.

## What the app sends to the servers

- **`device_check`** — the device's `id_dev`, `cid`, `auth_id`. The server may answer 406 ("unauthorized") or 402, after which the app restricts functionality. This is a cloud "authorization" for a device that itself works over BLE without any internet connection.
- **`save_device_info`** — when a BLE password is set, a JSON containing the password (`pwd`) and the phone number or e-mail address the user entered is sent to the server **in plain text**.
- **`upload_res_nodb`** — the GIF you drew or selected (base64) is uploaded to their server for processing.
- **`query_pgm_log` / `pgm_log_add`** — the keys of programs stored on the device are linked to the device ID on the server.
- `getLocation` — GPS coordinates (wgs84) are stored in the app state. Where they are sent has not been investigated yet.

## Permissions (`AndroidManifest.xml`)

Needed for BLE: `BLUETOOTH*`, `BLUETOOTH_SCAN` / `CONNECT`; on older Android versions also location.

Many are excessive: `INSTALL_PACKAGES`, `REQUEST_INSTALL_PACKAGES` (can download and install APKs), `READ_PHONE_STATE`, `GET_ACCOUNTS`, `CAMERA`, `WRITE_SETTINGS`, `CHANGE_WIFI_STATE`, `ACCESS_FINE_LOCATION`, storage permissions.

## Voice control (car voice)

- The `config.car_voice` menu is shown when the `dev_info` version string contains `VOICE` and `CXB`. The tested device reports `EXYS-AS#CXB7VOICE4`.
- The device has a microphone and recognises phrases itself. For each phrase the app lets you assign a custom GIF, text or material (`preseKeysData`, file `<id_dev>_VoiceFile.json`).
- The vendor app downloads the default phrases and animations from `get_config_audio_public` (`model = VOICE number − 1`).
- Other features in the same group: `control` (remote control, `telecontrol`) and `linkage` (`car_linkage` — integration with the car).

## Other notes

- There is also a **Wi-Fi mode** (`CONNECT_MODE: "WIFI"`, UDP, default password `12345678`). The tested device uses BLE.
- Firmware upgrades go over BLE (`upgrade`, `TYPE=4`); the file is downloaded from the server. Our app does not do this.
- Conclusion for our app: drawing and animations **do not need the internet**. All server calls listed above are catalogue, bookkeeping and telemetry.
