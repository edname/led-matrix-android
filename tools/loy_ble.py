#!/usr/bin/env python3
"""Experimental LOY SPACE LED strip control over BLE from a Mac.

Run from the project root:
    .venv/bin/python tools/loy_ble.py scan
    .venv/bin/python tools/loy_ble.py info            [--addr ADDR]
    .venv/bin/python tools/loy_ble.py live-test       [--addr ADDR]
    .venv/bin/python tools/loy_ble.py draw-test       [--addr ADDR]
    .venv/bin/python tools/loy_ble.py clear           [--addr ADDR]
    .venv/bin/python tools/loy_ble.py light N         [--addr ADDR]
    .venv/bin/python tools/loy_ble.py power on|off    [--addr ADDR]

Without --addr the first device whose name starts with YS/TL or that
advertises service FFF0 is used.
All sent and received bytes are written to captures/mac-<time>.log.
"""
import argparse
import asyncio
import sys
import math
import time
from datetime import datetime
from pathlib import Path

from bleak import BleakClient, BleakScanner

sys.path.insert(0, str(Path(__file__).resolve().parent))
import loy_proto as P  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
LOG = ROOT / "captures" / f"mac-{datetime.now():%Y%m%d-%H%M%S}.log"


def log(line: str):
    stamp = f"{time.time():.3f} {line}"
    print(stamp)
    LOG.parent.mkdir(exist_ok=True)
    with LOG.open("a") as f:
        f.write(stamp + "\n")


async def scan(timeout=8.0):
    found = await BleakScanner.discover(timeout=timeout, return_adv=True)
    hits = []
    for dev, adv in found.values():
        name = adv.local_name or dev.name or ""
        uuids = [u.lower() for u in adv.service_uuids]
        match = name.startswith(P.BLE_NAME_PREFIXES) or P.SERVICE in uuids
        if match:
            hits.append(dev)
        mark = "  <== LOY?" if match else ""
        if name or match:
            log(f"SCAN {dev.address} rssi={adv.rssi} name={name!r} uuids={uuids}{mark}")
    return hits


class Link:
    def __init__(self, client: BleakClient):
        self.c = client
        self.sno = 1
        self.buf = bytearray()
        self.frames: asyncio.Queue = asyncio.Queue()

    def on_notify(self, _char, data: bytearray):
        log(f"RX  {bytes(data).hex(' ')}")
        self.buf += data
        # frames: AA 55 FF FF LEN(2) ...; total length = 6 + LEN
        while True:
            i = self.buf.find(b"\xAA\x55")
            if i < 0:
                self.buf.clear()
                return
            if i:
                del self.buf[:i]
            if len(self.buf) < 6:
                return
            total = 6 + int.from_bytes(self.buf[4:6], "little")
            if len(self.buf) < total:
                return
            fr = bytes(self.buf[:total])
            del self.buf[:total]
            self.frames.put_nowait(fr)
            log(f"FRAME sno={int.from_bytes(fr[6:8], 'little')} flags={fr[8]:#04x} type={fr[9]} "
                f"payload={fr[10:-2].hex(' ')} sum_ok={sum(fr[:-2]) & 0xFFFF == int.from_bytes(fr[-2:], 'little')}")

    async def send(self, payload: bytes, ptype=P.TYPE_SET, wait=2.0):
        fr = P.frame(payload, self.sno, ptype)
        self.sno += 1
        return await self.send_frame(fr, wait)

    async def send_frame(self, fr: bytes, wait=2.0):
        char = self.c.services.get_characteristic(P.CHAR_WRITE)
        with_resp = "write" in char.properties
        size = min(P.WRITE_CHUNK, max(20, self.c.mtu_size - 3))
        sno = int.from_bytes(fr[6:8], "little")
        shown = fr.hex(" ") if len(fr) <= 64 else fr[:48].hex(" ") + f" … ({len(fr)} B)"
        log(f"TX  sno={sno} {shown}  (chunks={size}, response={with_resp})")
        for part in P.chunks(fr, size):
            await self.c.write_gatt_char(P.CHAR_WRITE, part, response=with_resp)
            await asyncio.sleep(0.01)
        # wait for a reply with the same SNO and TYPE bit 0x80; unsolicited messages
        # from the strip (TYPE 6 "upload", e.g. a pgm_play change) are only logged
        loop = asyncio.get_event_loop()
        end = loop.time() + wait
        try:
            while True:
                r = await asyncio.wait_for(self.frames.get(), max(0.01, end - loop.time()))
                if r[9] & 0x80 and int.from_bytes(r[6:8], "little") == sno:
                    return r
                log(f"    (unsolicited message type={r[9]} payload={r[10:-2].hex(' ')})")
        except asyncio.TimeoutError:
            log("    (no reply)")
            return None


def tlvs(b: bytes):
    """TLV with length encoding: <128 - 1 B, 0x81 n, 0x82 lo hi."""
    i = 0
    while i + 2 <= len(b):
        t, n, hl = b[i], b[i + 1], 1
        if n == 0x81:
            n, hl = b[i + 2], 2
        elif n == 0x82:
            n, hl = b[i + 2] | (b[i + 3] << 8), 3
        yield t, b[i + 1 + hl:i + 1 + hl + n]
        i += 1 + hl + n


async def connect(addr):
    if not addr:
        hits = await scan()
        if not hits:
            log("Strip not found. Is it powered on and is the vendor app disconnected?")
            return None
        addr = hits[0].address
    log(f"Connecting to {addr} ...")
    client = BleakClient(addr, timeout=20.0)
    await client.connect()
    log(f"Connected, MTU={client.mtu_size}")
    for s in client.services:
        log(f"SVC {s.uuid}")
        for ch in s.characteristics:
            log(f"    CHR {ch.uuid} {ch.properties}")
    link = Link(client)
    await client.start_notify(P.CHAR_NOTIFY, link.on_notify)
    await asyncio.sleep(0.3)
    return link


async def live_test(link, w, h, window, seconds=5.0):
    """Streams equalizer bars; every packet holds the changed cells of one colour (at most `window` unconfirmed)."""
    await link.send(P.cmd_game(16))
    loop = asyncio.get_event_loop()
    colors = [P.rgb(0, 0, 0), P.rgb(0, 208, 64), P.rgb(255, 216, 0), P.rgb(255, 0, 0)]
    shown, flying, rtt = [None] * (w * h), {}, []
    sent = bad = lost = turn = 0
    start = loop.time()
    while loop.time() - start < seconds or flying:
        while not link.frames.empty():
            r = link.frames.get_nowait()
            t = flying.pop(int.from_bytes(r[6:8], "little"), None)
            if t is not None:
                rtt.append(loop.time() - t)
                bad += r[10:-2] != b"\x00"
        for k in [k for k, t in flying.items() if loop.time() - t > 1.0]:
            del flying[k]
            lost += 1
        t = loop.time() - start
        if t < seconds and len(flying) < window:
            want = []
            for y in range(h):
                for x in range(w):
                    top = (0.5 + 0.5 * math.sin(t * 5 + (x // 4) * 0.6)) * h
                    up = h - 1 - y
                    on = up < top and x % 4 < 3
                    want.append(0 if not on else 1 if up < h * 0.5 else 2 if up < h * 0.8 else 3)
            for k in range(4):
                c = (turn + k) % 4
                pts = [(i % w, i // w) for i in range(w * h) if want[i] == c and shown[i] != c]
                if pts:
                    break
            turn = c + 1
            if pts:
                for x, y in pts:
                    shown[y * w + x] = c
                fr = P.frame(P.cmd_draw_points(colors[c], pts), link.sno)
                flying[link.sno] = loop.time()
                link.sno += 1
                sent += 1
                for part in P.chunks(fr, min(P.WRITE_CHUNK, link.c.mtu_size - 3)):
                    await link.c.write_gatt_char(P.CHAR_WRITE, part, response=False)
        await asyncio.sleep(0.002)
    rtt.sort()
    mid = f"{rtt[len(rtt) // 2] * 1000:.0f} ms, worst {rtt[-1] * 1000:.0f} ms" if rtt else "-"
    log(f"LIVE window={window}: {sent / seconds:.1f} packets/s, confirmed {len(rtt)}/{sent}, refused {bad}, lost {lost}, reply {mid}")


async def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("cmd", choices=["scan", "info", "draw-test", "clear", "light", "power", "gif", "query", "play", "get", "listen", "live-test"])
    ap.add_argument("arg", nargs="?")
    ap.add_argument("--addr", help="BLE address/UUID (default: first device named YS*/TL* or advertising FFF0)")
    ap.add_argument("--size", type=int, default=64, help="strip width/height used for clearing")
    ap.add_argument("--slot", type=int, default=1, help="program slot (id_pro) for GIF upload")
    ap.add_argument("--seconds", type=int, default=3, help="GIF duration (time_sync)")
    a = ap.parse_args()
    log(f"=== {' '.join(sys.argv[1:])}  log={LOG}")

    if a.cmd == "scan":
        await scan(10.0)
        return

    link = await connect(a.addr)
    if not link:
        return
    try:
        # what the app does after connecting: get dev_info_all + time sync
        info = await link.send(P.cmd_get_dev_info_all(), P.TYPE_GET)
        w = h = a.size
        if info:
            for tag, val in tlvs(info[10:-2]):
                if tag == 0x0A:
                    log(f"DEV_INFO {val.decode(errors='replace')}")
                elif tag == 0x1B and len(val) >= 5:
                    w, h = int.from_bytes(val[1:3], "little"), int.from_bytes(val[3:5], "little")
                    log(f"PARAM_DEV {w}x{h} type_color={val[7] if len(val) > 7 else '?'}")
                elif tag == 0x04:
                    log(f"POWER {val.hex(' ')}")
                elif tag == 0x06:
                    log(f"LIGHT {val.hex(' ')}")
        await link.send(P.cmd_time_sync())
        if a.cmd == "draw-test":
            await link.send(P.cmd_game(16))
            await link.send(P.cmd_fill_rect(0, 0, 0, w - 1, h - 1))
            await link.send(P.cmd_draw_points(P.rgb(255, 0, 0), [(0, 0), (1, 1), (2, 2), (3, 3)]))
            await link.send(P.cmd_draw_points(P.rgb(0, 255, 0), [(4, 0), (5, 0), (6, 0), (7, 0)]))
            await link.send(P.cmd_draw_points(P.rgb(0, 0, 255), [(0, 4), (0, 5), (0, 6), (0, 7)]))
            await link.send(P.cmd_fill_rect(P.rgb(255, 255, 0), 10, 10, 15, 15))
        elif a.cmd == "clear":
            await link.send(P.cmd_game(16))
            await link.send(P.cmd_fill_rect(0, 0, 0, w - 1, h - 1))
        elif a.cmd == "gif":
            gif = Path(a.arg).read_bytes()
            blocks = P.build_gif_program(gif, w, h, id_pro=a.slot, time_sync=a.seconds)
            frames = P.program_frames(blocks, link.sno)
            link.sno += len(frames)
            log(f"GIF {a.arg} {len(gif)} B → {len(frames)} frames, slot {a.slot}")
            for i, fr in enumerate(frames):
                ack = await link.send_frame(fr, wait=4.0)
                if ack is None:
                    log(f"    retrying frame {i}")
                    ack = await link.send_frame(fr, wait=4.0)
                if ack is None or ack[10:-2] != b"\x00":
                    log(f"STOP: frame {i} got no ACK 00 ({ack.hex(' ') if ack else 'nothing'})")
                    break
            else:
                log("GIF uploaded: all frames acknowledged")
            await asyncio.sleep(2.0)
        elif a.cmd == "query":
            r = await link.send(P.cmd_get_pgm_play(), P.TYPE_GET)
            if r:
                for tag, val in tlvs(r[10:-2]):
                    if tag == 0x36 and len(val) >= 2:
                        log(f"PGM_PLAY model={val[0]} index={val[1]} ids_pro={[x + 1 for x in val[2:]]}")
            for start in (1, 21, 41):
                r = await link.send(P.cmd_get_pgm_key(range(start, start + 20)), P.TYPE_GET, wait=3.0)
                if r:
                    for tag, val in tlvs(r[10:-2]):
                        if tag == 0x35:
                            for i in range(0, len(val) - 20, 21):
                                if any(val[i + 1:i + 21]):
                                    log(f"PGM_KEY id_pro={val[i] + 1} key={val[i + 1:i + 21].hex()}")
        elif a.cmd == "play":
            # like the vendor app's sendOnePlay: model 1, same ids_pro list, index = slot position
            r = await link.send(P.cmd_get_pgm_play(), P.TYPE_GET)
            val = next((v for t, v in tlvs(r[10:-2]) if t == 0x36), None) if r else None
            if not val:
                log("STOP: no playlist received")
                return
            ids = [x + 1 for x in val[2:]]
            log(f"BEFORE: model={val[0]} index={val[1]} ids_pro={ids}")
            slot = int(a.arg)
            await link.send(P.cmd_pgm_play(1, ids, ids.index(slot)))
            r = await link.send(P.cmd_get_pgm_play(), P.TYPE_GET)
            val = next((v for t, v in tlvs(r[10:-2]) if t == 0x36), None) if r else None
            if val:
                log(f"AFTER: model={val[0]} index={val[1]} (program {[x + 1 for x in val[2:]][val[1]]})")
        elif a.cmd == "get":
            # arbitrary GET request: payload hex, e.g. "34 03 02 aa bc" (remote-control keys)
            for hx in a.arg.split(","):
                await link.send(bytes.fromhex(hx), P.TYPE_GET, wait=3.0)
        elif a.cmd == "listen":
            secs = int(a.arg or 30)
            log(f"LISTEN {secs} s - press buttons on the remote")
            end = asyncio.get_event_loop().time() + secs
            while asyncio.get_event_loop().time() < end:
                try:
                    await asyncio.wait_for(link.frames.get(), 1.0)
                except asyncio.TimeoutError:
                    pass
        elif a.cmd == "live-test":
            # how fast live pictures can go: moving bars for 5 s with 1, 3 and 6 unconfirmed packets on the way
            for window in (1, 3, 6):
                await live_test(link, w, h, window)
            # back to the strip's own program
            r = await link.send(P.cmd_get_pgm_play(), P.TYPE_GET)
            val = next((v for t, v in tlvs(r[10:-2]) if t == 0x36), None) if r else None
            if val:
                await link.send(P.cmd_pgm_play(val[0], [x + 1 for x in val[2:]], val[1]))
        elif a.cmd == "light":
            # "light 8" or a sequence "light 2,15,8" (3 s between values); range 1-15
            vals = [int(v) for v in a.arg.split(",")]
            for i, v in enumerate(vals):
                log(f"LIGHT → {v}")
                await link.send(P.cmd_light(v))
                if i < len(vals) - 1:
                    await asyncio.sleep(3.0)
            r = await link.send(bytes([0x06, 0x00]), P.TYPE_GET)  # get light
            if r:
                log(f"LIGHT now: {r[10:-2].hex(' ')}")
        elif a.cmd == "power":
            # "power off" or a sequence "power off,on" (5 s between)
            vals = a.arg.split(",")
            for i, v in enumerate(vals):
                log(f"POWER → {v}")
                await link.send(P.cmd_power(v == "on"))
                r = await link.send(bytes([0x04, 0x00]), P.TYPE_GET)
                if r:
                    log(f"POWER now: {r[10:-2].hex(' ')}")
                if i < len(vals) - 1:
                    await asyncio.sleep(5.0)
        await asyncio.sleep(1.0)
    finally:
        await link.c.disconnect()
        log("Disconnected")


if __name__ == "__main__":
    asyncio.run(main())
