# LOY SPACE BLE protocol

Source: static analysis of the vendor app `com.yskd.loywf` 1.2.22 (2026-12-17), file `assets/apps/__UNI__F2139F6/www/app-service.js`. The encoder lives in webpack module `d714` of that file; byte helpers are in module `71f7`.

**Status:** derived from code. On 2026-12-17 the following was **verified on real hardware** from a Mac (`tools/loy_ble.py`, bleak): frame layout, checksum, `get dev_info_all`, time sync, `game 16`, `rt_draw` types 1 and 16 — all acknowledged by the device (ACK `00`). The owner visually confirmed the output is correct: colour order R G B, coordinates from the top-left corner, bitmap MSB first. GIF upload was verified later the same day (see below). Reference implementation: [`tools/loy_proto.py`](../tools/loy_proto.py).

## Tested device (from `get dev_info_all`, 2026-12-17)

| Field | Value |
| --- | --- |
| BLE name / ID | `YSxxxxxxxxxx` / `xxxxxxxxxx` (`YS` + 10-digit device ID) |
| Model | `EXYS-AS#CXB7VOICE4` |
| Firmware | `V2.9.1#V15` |
| Features | `server,tc,212c090805040501,pwd,remote,car_linkage,HS,FONT:en_US04,MTU:512,power` |
| Screen | **96×20**, `type_color 3` (RGB) |
| State | power `1` (on), light `8` |
| MTU | 512 (macOS); `FFF2` supports `write-without-response` only |

## BLE

| Item | Value |
| --- | --- |
| Device name | starts with `YS` or `TL` (`bleNameArray`) |
| Service | `0000FFF0-0000-1000-8000-00805F9B34FB` |
| Write | `FFF2` |
| Notifications (responses) | `FFF1` (notify) |
| Write chunk | 180 B (`size_ble`), 10 ms between writes (`write_time`) |
| Default screen | 64×64 (`sizeW`/`sizeH`); the real size comes from `param_dev` |

After connecting, the vendor app enables notifications, then sends `get dev_info_all` (together with `dev_key` if a BLE password is set) and a time sync (`timing`).

If a response starts with `AT`, the controller is in AT command mode and the app shows a different connection screen.

## Frame

All integers are **little-endian**.

```
AA 55 | FF FF | LEN(2) | SNO(2) | FLAGS | TYPE | PAYLOAD… | SUM(2)
```

| Field | Meaning |
| --- | --- |
| `LEN` | `len(PAYLOAD) + 2 (SUM) + 4` |
| `SNO` | Sequence number, incremented for every command; the response echoes the same SNO |
| `FLAGS` | `0xC1`: bit 7 = `SUM` present, bit 6 = ACK requested (without ACK: `0x81`) |
| `TYPE` | `2` = set / command, `3` = `get` query, `4` = firmware upgrade |
| `SUM` | Sum of all frame bytes from `AA` to the end of `PAYLOAD`, `& 0xFFFF` |

Internally the vendor app keeps frames as a list of `[length 2 B][frame]…` (`lvdata_to_arr`, `get_pkt_by_idx`), but writes them to BLE without this prefix — **verified**: the device accepts a frame starting with `AA 55`.

`PAYLOAD` is one or more TLVs: `tag, length, value`. Length encoding: up to 127 — 1 byte; up to 255 — `0x81 n`; larger — `0x82 lo hi`.

## Simple commands

| JSON in the app | TLV | Notes |
| --- | --- | --- |
| `power:{type}` | `04 02 00 t` | `1` = on, `0` = off (inferred from `openSwitch`) |
| `light:{type:0,value_fix}` | `06 02 00 v` | Global brightness of the whole matrix, **1–15** (the app slider has 15 steps). `0` is replaced with 15. Verified: 2 → 15 → 8, all ACK `00`. There is no per-LED brightness command — it is determined by the pixel RGB value. There is also `type 1`: time-based brightness (`value_period`) |
| `rotate:deg` | `2F 01 deg/90` | |
| `show_dev:v` | `29 01 v` | |
| `game:{id}` | `30 01 id+128` | `id 16` = live drawing mode; `opt`: left 37, up 38, right 39, down 40, start 115, pause 112, done 100, exit 101 |
| `timing:1` | `05 09 YY(2, year−2000) MM DD hh mm ss ms(2)` | Time sync |
| `get:"dev_info_all"` | `0A 00 1B 00 04 00 06 00` | `TYPE=3`; requests `dev_info`, `param_dev`, `power`, `light` |
| `get:"param_dev"` / `"power"` / `"light"` / `"rotate"` | `1B 00` / `04 00` / `06 00` / `2F 00` | `TYPE=3` |
| `delete:{del_all:1}` | `08 02 00 FF` | Deletes all programs |
| `delete:{del_ids:[…]}` | `08 len 00 id-1…` | |
| `delete:{format:1}` | `08 01 03` | Formats storage |
| `pgm_play:{model,index,ids_pro}` | `36 len model index id-1…` | Program playback |

Full command list (index = `case` number in the encoder): rt_show, get, delete, param_dev, power, light, param_gprs, param_net, param_wifi, baudrate, config_pgm, dispatch, pgm_play, param_svr, upgrade, tab_scan, text_part_update, sync, param_timing, expend, play_list, cancel, param_inspect, param_io, set_id, gamma, delay_start, pgm_flicker, show_dev, ts_pgm_upload, rotate, game, rt_draw, ani_num, bluetooth, delay_hide, power_model, telecontrol, timing, global_ani, channel_color, mirror, pwd, sensor, dev_info_ex, test.

## Live drawing (`rt_draw`)

The vendor app (DIY / free draw page):

1. Enables drawing mode: `game:{id:16}` → `30 01 90`.
2. Clears the screen with a black rectangle covering the whole canvas: `rt_draw type 1`.
3. While drawing, collects points `[x,y]` and sends a single-colour packet with up to 129 points: `rt_draw type 16`.

Colour: `r + (g<<8) + (b<<16)`, written as 3 bytes little-endian, so on the wire the bytes are **R G B**.

### `type 1` — filled rectangle

```
32 0D 01 R G B 00 x0(2) y0(2) x1(2) y1(2)
```

### `type 0` / `16` — single-colour bitmap

The points are converted to a 1-bit bitmap over their bounding rectangle (coordinates inclusive). Rows go top to bottom, bits most-significant first (MSB first), and each row is padded to a whole byte.

```
32 LEN 00 R G B x0(2) y0(2) x1(2) y1(2) BITMAP…
```

`LEN = 12 + height × ceil(width/8)`, encoded with the TLV length rule.

Example — red points (0,0) and (1,1), SNO 7:

```
aa 55 ff ff 16 00 07 00 c1 02 32 0e 00 ff 00 00 00 00 00 00 01 00 01 00 80 40 de 05
```

### Live speed (verified 2026-12-22, `loy_ble.py live-test`, Mac)

Moving equalizer bars, one packet per colour with all changed cells (more than 129 points, up to the whole screen, are
accepted), 5 s per run:

| Unconfirmed packets at once | Packets/s | Reply (median / worst) | Refused / lost |
| --- | --- | --- | --- |
| 1 (stop-and-wait) | 16 | 59 / 150 ms | 0 / 0 |
| 3 (like the vendor app) | 43 | 60 / 116 ms | 0 / 0 |
| 6 | 61 | 90 / 150 ms | 0 / 0 |

3 is the best choice for live pictures: much faster than 1 and no extra delay.

## Animation and image upload (`pkts_program`)

The more complex path. The structure below was first read from code; the GIF path was then verified on hardware (next section).

- The UI builds a "program": `{pkts_program:{id_pro, property_pro:{width,height,send_gif_src:1,show_now:1}, list_region:[{info_pos:{x,y,w,h}, list_item:[{type_item:"graphic", isGif:1, info_animate:{speed:14, model_normal:1}, gamma:1.6}]}]}, id_res, ts_update, sno}`. The file bytes are passed separately.
- **If the file starts with `GIF`, it is sent as is** (function `M`, item type `10`), so the GIF is decoded by the device itself. For custom animations it is enough to prepare a GIF of the right size.
- Other images (BMP frames) are encoded in a proprietary `YSTP01` format: header `"YSTP01" w(2) h(2) frames(2) param(2) bits/px`, followed by a palette and indexed pixels. Default gamma is 1.6.
- Data is split into 960-byte chunks (`y`): `12 07 count(2) index(2) 960(2) 00 13 LEN data`. It is preceded by program header TLVs (`08`/`19`, `09`, `0C`, `1C`, `0D`/`1D` region, `11` item, `14` animation).
- If the program is larger than 997 B, each TLV block goes in its own frame with an increasing SNO. The vendor app sends with a sliding window (`swnd_max: 3`) and waits for ACKs by SNO (`dealParseDataBuff`).
- At the end, `show_now` / `dispatch` (`18 …`) starts the program.

### Verified sequence (2026-12-17, `loy_ble.py gif`, 11,217-byte 96×20 GIF, slot 1)

Implementation: `loy_proto.build_gif_program()` + `program_frames()`. Each frame is sent separately and we wait for ACK `00` (stop-and-wait; the vendor app uses a window of 3). All 15 frames were acknowledged; duration ~2.3 s.

| # | Block | TLV |
| --- | --- | --- |
| 1 | Program header (`ae` + `te`) | `08 02 00 pro` (clear the slot) · `09 01 01` · `0C 01 pro` · `1C 06 type_bg u loop(2) time_sync(2)` · `0D 01 rect` · `1D 09 x y w h bg` |
| 2 | Item (`M` + `F`) | `09 01 01` · `0C 01 pro` · `0D 01 rect` · `0E 01 item` · `14 03 type_ani speed-1 time_stay` · `11 04 00 01 00 0A` (0A = GIF) |
| 3…n | GIF chunk (`B`) | the same `09/0C/0D/0E` · `12 07 count(2) index(2) C0 03 00` · `13 82 lo hi <≤960 B>` |
| n+1 | `show_now` (`O`) | `18 04 02 pro 00 FF` — show immediately |

`pro`, `rect`, `item` are 0-based (`id_pro − 1`). The vendor app additionally appends `35 19 pro <20 B id_res> ts(4)` at the end (a program key used for server-side bookkeeping) and sends `pgm_play` for the playlist. We do neither.

### Playlist and program slots (verified 2026-12-17)

- `get pgm_play` (`36 00`, TYPE 3) → `36 len model index ids_pro-1…`. Before the test the device had `model=1 index=2`, `ids_pro` 1–60: "play one" — program 3 (a vendor default).
- `get pgm_key` (`35 n id-1…`, TYPE 3, up to 20 at a time) → `35 82 lo hi` + 21 B per slot: `id-1, 20 B key` (all zeros = empty slot). Occupied slots were 1 (ours; without `id_res` the device stores `01…01`), 2, 3, 4.
- **`show_now` / `dispatch` shows the program only once**, after which the device returns to `pgm_play` (observed: the GIF played once, then the vendor animation came back).
- To make a program loop continuously — as the vendor app's `sendOnePlay` does: `pgm_play model 1, index = slot position in the list, same ids_pro` → `36 3E 01 00 00 01 … 3B`. Verified: afterwards `model=1 index=0`. To restore the previous state: `loy_ble.py play 3`.
- `model 0` = cycle through the list (`sendPlayData`); `model 2` = play the given `ids_pro`.

### Remote control, factory animations, car signals (verified 2026-12-17)

- `get telecontrol` `34 03 02 AA BC` (TYPE 3) → `34 4C 02 AA BF 12` + 18 buttons × 4 B: `index, val, p1, p2`.
  - `AA BF` = remote `model 2`.
  - `val 2` = play program `p1+1`; `p2` bits: `0x20` = reset, `>>6` = playback mode.
  - On the tested device: button 0 → `val 3`; **buttons 1–17 → programs 76–92**.
- `get telecontrol` `34 03 04 AA BC` (bind) → `34 04 04 AA BC 00`: `bind_state 0` = not bound (`1` = binding, `2` = bound + 6 B MAC). Probably a BLE remote; `model 2` may be IR, which needs no binding.
- `pgm_key` 61–100: slots **76–92** are occupied (17 factory animations). 67–71 are empty. Keys start with the program number (e.g. `76000000…`).
- In the vendor app, slots **67–71 = `linkage`** (`car_linkage`): turn left / right, brake, hazard lights, reverse.
- A remote button can start a factory animation in a loop without changing `pgm_play`: `get pgm_play` still reports program 1. Re-sending `pgm_play model 1 index 0` stops that loop and brings our program back (confirmed visually).
- Verified: after deleting the currently playing program (upload header `08 02 00 pro`), the device sent `flags C1 type 06 payload 36 02 01 01` — the playlist switched to `index 1`. Such a message can arrive between ACKs, so ACKs must be matched by SNO.
- Response `TYPE 0x06` = an unsolicited device message ("upload"): e.g. `36 …` pgm_play change, `0A 05 …` game result. To listen: `loy_ble.py listen N`.

## Responses (verified)

Responses arrive on `FFF1` in the same frame format: `FLAGS = 0x81`, `TYPE = 0x80 | request TYPE`, `SNO` equal to the request's.

- Command acknowledgement: `TYPE 0x82`, payload `00` (success).
- `get` response: `TYPE 0x83`, payload is TLV, e.g.:
  - `0A len "id,model,firmware,…"` — dev_info (comma-separated ASCII);
  - `1B len 00 W(2) H(2) … type_color …` — param_dev (`width = bytes 1–2`, `height = 3–4`, LE; JS decoder `read_param` case 27);
  - `04 02 00 t` — power;
  - `06 02 00 v` — light.

The full JS decoder is `parse_ack_ex` / `read_param` (around offset 1110000 in `app-service.js`).
