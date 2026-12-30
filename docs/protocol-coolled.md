# CoolLEDU protocol (vendor app CoolLED1248)

A second kind of strip, seen on 2026-12-30: name `CoolLEDU`, 96×24, full colour, version 4. **Verified** means tried on
that strip; everything else is read from the vendor app's code only. Tools: `tools/cool_proto.py`, `tools/cool_ble.py`.

## Before connecting (verified)

The name is the model. Manufacturer data (after its 2 ID bytes, which hold a device number, not a company):
`ff, 5 bytes (partly a device number) | rows | columns (2, BE) | colour type | version`, here `18 | 00 60 | 02 | 04`.
Colour types: 0 one colour, 1 seven colours, 2 full colour, 3 CoolLEDUX, 4 iLedClock. Other models of the family
(CoolLEDX, S, M, A, UX, iLedClock…) use the same layout according to the code, but different commands.

## Link

- Service `FFF0`, one characteristic `FFF1` for both writing and notifications (verified; MTU 247). LOY strips use the
  same service but write to `FFF2`, so the service alone does not tell the two apart.
- Frame (verified): `01`, then length (2, BE) and payload with every byte 1–3 written as `02, byte ^ 4`, then `03`.
  Writes of at most 180 bytes, 15 ms apart.

## Commands

| Payload | Meaning |
| --- | --- |
| `1F` | Get info (verified) → `1F on brightness mirror has-mic mic-on ?`; the strip answered `1F 01 FF 00 01 00 01` |
| `04 v` | Brightness 5–255 (verified: answers `04 v`) |
| `05 0/1` | Power (verified: answers `05 0/1`) |
| `0C 0/1` | Mirror |
| `01 style 8×level` | Music: style 1–5, levels 0–rows, drawn by the strip itself; not answered |
| `06 n` | Style for the strip's own microphone |
| `0D …`, `0E …` | Check / set the password |
| `02 crc(4) size(4) index count` | Start of a program → `02 00` send the data, `02 01` already stored |
| `03 00 size(4) n(2) len(2) data xor` | One data part, ≤ 1024 bytes → `03 00 n(2) status`, 0 = fine |

A program is `8 zeros, number of contents, loops, contents…`; the CRC and size are of the plain program, the parts carry
it LZSS-compressed (512-byte window, start 494, zero filled, matches of 3–18). An animation content is
`length(4) 03, 7 zeros, 01, x y w h (2 each), 00, ms per frame (2), data size (4), pixels`; pixels go column by column,
two bytes `0R GB` each. No command for drawing single pixels live was found.

Verified on 2026-12-30: colours, orientation and speed of an uploaded animation (seen on the strip); a one-frame picture
takes about 0.5 s; 202 frames as 6 programs (131 KB packed) were accepted in 28 s, about 4.5 KB/s. The vendor app allows
40 frames per animation and nine programs at a time; larger ones were not tried. Not checked by eye yet: how smoothly
several programs follow each other, the music styles, and what the strip shows when the levels stop coming.
