#!/usr/bin/env python3
"""Talks to a CoolLEDU panel over BLE. Close the vendor app first: one connection at a time.

  cool_ble.py info         read the device info (changes nothing)
  cool_ble.py test         upload a small colour test animation (replaces the shown program)
"""
import argparse, asyncio, sys, time
from pathlib import Path
from bleak import BleakClient, BleakScanner
sys.path.insert(0, str(Path(__file__).parent))
import cool_proto as P

T0 = time.time()
def say(*a): print(f"{time.time() - T0:7.3f}", *a, flush=True)


class Link:
    def __init__(self, c): self.c, self.q, self.buf = c, asyncio.Queue(), bytearray()

    def on_data(self, _, d):
        say("RX", bytes(d).hex(" "))
        self.buf += d
        while 3 in self.buf:
            i = self.buf.index(3) + 1
            p = P.unframe(bytes(self.buf[:i])); del self.buf[:i]
            if p is not None: self.q.put_nowait(p)

    async def send(self, fr, timeout=5.0, label=""):
        say("TX", label or fr.hex(" "))
        for i in range(0, len(fr), 180):
            await self.c.write_gatt_char(P.CHAR, fr[i:i + 180], response=False)
            await asyncio.sleep(0.015)
        try: return await asyncio.wait_for(self.q.get(), timeout)
        except asyncio.TimeoutError: say("no reply"); return None


def test_frames(w, h):
    """Red, green, blue and white bars with a bright line moving over them; the top left LED is yellow."""
    bars = [0xFF0000, 0x00FF00, 0x0000FF, 0xFFFFFF]
    out = []
    for t in range(12):
        f = [bars[x * 4 // w] if y > 3 else 0 for y in range(h) for x in range(w)]
        for y in range(h): f[y * w + t * w // 12] = 0xFF00FF
        f[0] = 0xFFFF00
        out.append(f)
    return out


async def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("cmd", choices=["info", "test"])
    a = ap.parse_args()
    found = await BleakScanner.find_device_by_filter(lambda d, ad: (ad.local_name or d.name) == "CoolLEDU", timeout=15, )
    if not found: return say("CoolLEDU not found")
    async with BleakClient(found) as c:
        ch = c.services.get_characteristic(P.CHAR)
        say("connected, mtu", c.mtu_size, "properties", ch.properties)
        link = Link(c)
        await c.start_notify(P.CHAR, link.on_data)
        await asyncio.sleep(0.5)
        r = await link.send(P.get_info())
        say("info:", r and r.hex(" "))
        if a.cmd == "test":
            start, data = P.upload(P.program(P.animation(test_frames(96, 24), 96, 24, 200)))
            r = await link.send(start)
            if r and r[:2] == b"\x02\x00":
                for i, fr in enumerate(data):
                    r = await link.send(fr, label=f"data {i + 1}/{len(data)}, {len(fr)} B")
                    if not r or r[-1]: say("refused", r and r.hex(" ")); break
        await asyncio.sleep(1)
    say("DONE")

asyncio.run(main())
