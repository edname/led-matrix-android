#!/usr/bin/env python3
"""BLE protocol encoder for the LOY SPACE LED matrix.

Reconstructed from the original app `com.yskd.loywf` 1.2.22 (uni-app,
`app-service.js`, module `d714`). See docs/protocol.md.
Static analysis only - NOT yet verified against a real strip.

Usage:
    python3 tools/loy_proto.py demo        # example packets as hex
"""
import sys
from datetime import datetime

SERVICE = "0000fff0-0000-1000-8000-00805f9b34fb"
CHAR_WRITE = "0000fff2-0000-1000-8000-00805f9b34fb"
CHAR_NOTIFY = "0000fff1-0000-1000-8000-00805f9b34fb"
BLE_NAME_PREFIXES = ("YS", "TL")
WRITE_CHUNK = 180          # the app writes 180 B at a time, 10 ms pause
FLAGS_ACK = 0xC1           # 0x80 = checksum present, 0x40 = ACK requested
TYPE_SET, TYPE_GET = 2, 3


def le(v: int, n: int) -> bytes:
    return int(v).to_bytes(n, "little")


def tlv_len(n: int) -> bytes:
    """Length encoding (JS function z): <128 - 1 B, <256 - 0x81 n, else 0x82 lo hi."""
    if n < 128:
        return bytes([n])
    if n < 256:
        return bytes([0x81, n])
    return bytes([0x82, n & 0xFF, (n >> 8) & 0xFF])


def frame(payload: bytes, sno: int, ptype: int = TYPE_SET, flags: int = FLAGS_ACK) -> bytes:
    """BLE frame (JS function ve, n=1, without the 2 B container prefix)."""
    has_sum = flags >> 7 == 1
    body_len = len(payload) + (2 if has_sum else 0)
    f = b"\xAA\x55" + b"\xFF\xFF" + le(body_len + 4, 2) + le(sno & 0xFFFF, 2) + bytes([flags, ptype]) + payload
    if has_sum:
        f += le(sum(f) & 0xFFFF, 2)
    return f


def chunks(f: bytes, size: int = WRITE_CHUNK):
    return [f[i:i + size] for i in range(0, len(f), size)]


def rgb(r: int, g: int, b: int) -> int:
    """The app's rbg_to_color: r + g<<8 + b<<16 -> bytes R, G, B on the air."""
    return r + (g << 8) + (b << 16)


# ---- commands (payload TLV) ----

def cmd_power(on: bool) -> bytes:
    return bytes([0x04, 0x02, 0x00, 1 if on else 0])


def cmd_light(value: int) -> bytes:
    """Brightness; the app replaces 0 with 15. Range presumably 1-15."""
    return bytes([0x06, 0x02, 0x00, value or 15])


def cmd_rotate(deg: int) -> bytes:
    return bytes([0x2F, 0x01, (deg // 90) % 4])


def cmd_game(game_id: int) -> bytes:
    """game id 16 = "free draw" mode (the app sends it before drawing)."""
    return bytes([0x30, 0x01, game_id + 128])


def cmd_time_sync(t: datetime | None = None) -> bytes:
    t = t or datetime.now()
    return bytes([0x05, 0x09]) + le(t.year - 2000, 2) + bytes([t.month, t.day, t.hour, t.minute, t.second]) + le(t.microsecond // 1000, 2)


def cmd_get_dev_info_all() -> bytes:
    """dev_info + param_dev + power + light (send with TYPE_GET)."""
    return bytes([0x0A, 0x00, 0x1B, 0x00, 0x04, 0x00, 0x06, 0x00])


def cmd_get_pgm_play() -> bytes:
    """Playlist (TYPE_GET). Reply: 36 len model index ids_pro-1..."""
    return bytes([0x36, 0x00])


def cmd_get_pgm_key(ids) -> bytes:
    """Which program slots are occupied (TYPE_GET). Reply: 35 len [id-1, 20 B key]..."""
    ids = list(ids)
    return bytes([0x35, len(ids)] + [i - 1 for i in ids])


def cmd_pgm_play(model: int, ids_pro, index: int = 255) -> bytes:
    """JS me(): model 0 - play the list, 1 - play one (index), 2 - ids_pro."""
    ids = [i - 1 for i in ids_pro]
    return bytes([0x36]) + tlv_len(len(ids) + 2) + bytes([model, index] + ids)


def cmd_delete_all() -> bytes:
    return bytes([0x08, 0x02, 0x00, 0xFF])


def cmd_fill_rect(color: int, x0: int, y0: int, x1: int, y1: int) -> bytes:
    """rt_draw type 1: fill a rectangle (the app clears the screen this way, with black)."""
    return bytes([0x32, 13, 0x01]) + le(color, 3) + b"\x00" + le(x0, 2) + le(y0, 2) + le(x1, 2) + le(y1, 2)


def cmd_draw_points(color: int, points) -> bytes:
    """rt_draw type 16: single-colour points -> bitmap in the bounding rectangle (JS function he)."""
    xs = [p[0] for p in points]
    ys = [p[1] for p in points]
    x0, y0, x1, y1 = min(xs), min(ys), max(xs), max(ys)
    w, h = x1 - x0 + 1, y1 - y0 + 1
    pts = set(map(tuple, points))
    bits = bytearray()
    for row in range(h):
        acc, shift = 0, 7
        for col in range(w):
            if (x0 + col, y0 + row) in pts:
                acc |= 1 << shift
            if shift == 0:
                bits.append(acc)
                acc, shift = 0, 7
            else:
                shift -= 1
        if shift < 7:
            bits.append(acc)
    body = b"\x00" + le(color, 3) + le(x0, 2) + le(y0, 2) + le(x1, 2) + le(y1, 2) + bytes(bits)
    return b"\x32" + tlv_len(len(body)) + body


# ---- program (animation) upload: pkts_program, JS functions ie/ae/te/M/B/ne ----

CHUNK = 960            # JS y
SINGLE_FRAME_MAX = 997  # JS b = y + 37: up to this size everything fits in one frame


def _a(tag: int, val: int) -> bytes:  # JS A()
    return bytes([tag, 1, val & 0xFF])


def build_gif_program(gif: bytes, w: int, h: int, id_pro: int = 1, play_loop: int = 1,
                      time_sync: int = 3, speed: int = 14, show_now: bool = True,
                      data_save: int = 0) -> list[bytes]:
    """Return the list of TLV blocks in send order (like the JS list after ne() reverses it).

    Matches the UI's getProgramData(): one full-screen region, one graphic
    element with isGif=1, info_animate {speed:14, model_normal:1}. The GIF is sent
    as-is, not re-encoded (JS G() -> M()). id_res / pgm_key are not attached (as in WIFI mode).
    """
    if not gif.startswith(b"GIF"):
        raise ValueError("not a GIF file")
    pro = id_pro - 1
    rect, item = 0, 0
    keep = 1 - data_save
    blocks = []

    # ae(): program header
    hdr = bytes([0x08, 0x02, 0x00, pro])                 # first delete this program
    hdr += _a(0x09, keep) + _a(0x0C, pro)
    hdr += bytes([0x1C, 6, 0, 0]) + le(play_loop, 2) + le(time_sync, 2)   # type_bg 0, loop
    # te(): region 0 covering the whole screen
    hdr += bytes([0x0D, 0x01, rect, 0x1D, 9]) + le(0, 2) + le(0, 2) + le(w, 2) + le(h, 2) + b"\x00"
    blocks.append(hdr)

    # M() + F(): element descriptor
    type_ani, spd, time_stay = 1, speed - 1, 3
    item_hdr = _a(0x09, keep) + _a(0x0C, pro) + _a(0x0D, rect) + _a(0x0E, item)
    item_hdr += bytes([0x14, 3, type_ani, spd, time_stay])
    item_hdr += bytes([0x11, 4, 0, 1, 0, 10])            # L(): play_loop 1; 10 = GIF
    blocks.append(item_hdr)

    # B(): GIF in 960 B parts
    count = (len(gif) + CHUNK - 1) // CHUNK
    for idx in range(count):
        part = gif[idx * CHUNK:(idx + 1) * CHUNK]
        b = _a(0x09, keep) + _a(0x0C, pro) + _a(0x0D, rect) + _a(0x0E, item)
        b += bytes([0x12, 7]) + le(count, 2) + le(idx, 2) + le(CHUNK, 2) + b"\x00"
        b += b"\x13" + tlv_len(len(part)) + part
        blocks.append(b)

    # O(): show_now -> dispatch so it is shown immediately
    if show_now:
        blocks.append(bytes([0x18, 4, 2, pro, 0, 0xFF]))
    return blocks


def program_frames(blocks: list[bytes], sno: int) -> list[bytes]:
    """JS ne(): if everything is <= 997 B - one frame, else each block in its own frame (SNO++)."""
    total = sum(len(b) for b in blocks)
    if total <= SINGLE_FRAME_MAX:
        return [frame(b"".join(blocks), sno)]
    return [frame(b, sno + i) for i, b in enumerate(blocks)]


def demo():
    red = rgb(255, 0, 0)
    examples = [
        ("get dev_info_all", frame(cmd_get_dev_info_all(), 1, TYPE_GET)),
        ("time sync", frame(cmd_time_sync(datetime(2026, 12, 17, 20, 0, 0)), 2)),
        ("power on", frame(cmd_power(True), 3)),
        ("brightness 12", frame(cmd_light(12), 4)),
        ("free draw mode (game 16)", frame(cmd_game(16), 5)),
        ("clear 64x64 black", frame(cmd_fill_rect(0, 0, 0, 63, 63), 6)),
        ("red pixels (0,0),(1,1)", frame(cmd_draw_points(red, [(0, 0), (1, 1)]), 7)),
    ]
    for name, f in examples:
        print(f"{name:28} {f.hex(' ')}")


if __name__ == "__main__":
    if len(sys.argv) > 1 and sys.argv[1] == "demo":
        demo()
    else:
        print(__doc__)
