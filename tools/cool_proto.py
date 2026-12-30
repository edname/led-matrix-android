"""CoolLEDU LED panels (vendor app CoolLED1248): frames, commands, programs. See docs/protocol-coolled.md.

No I/O here; tools/cool_ble.py talks to a real panel.
"""
SERVICE = "0000fff0-0000-1000-8000-00805f9b34fb"
CHAR = "0000fff1-0000-1000-8000-00805f9b34fb"      # both write and notify
CHUNK = 1024
WINDOW, LONGEST, THRESHOLD = 512, 18, 2            # LZSS ring size, longest match, shortest useful match - 1


def frame(payload: bytes) -> bytes:
    """01 | length (2, BE) + payload with bytes 1..3 escaped as 02, b^4 | 03"""
    out = bytearray([1])
    for b in len(payload).to_bytes(2, "big") + payload:
        out += bytes([2, b ^ 4]) if 1 <= b <= 3 else bytes([b])
    return bytes(out + b"\x03")


def unframe(data: bytes) -> bytes | None:
    """The payload of one complete frame, None if it is damaged."""
    if len(data) < 4 or data[0] != 1 or data[-1] != 3:
        return None
    out, esc = bytearray(), False
    for b in data[1:-1]:
        if esc:
            out.append(b ^ 4); esc = False
        elif b == 2:
            esc = True
        else:
            out.append(b)
    return bytes(out[2:]) if len(out) >= 2 and int.from_bytes(out[:2], "big") == len(out) - 2 else None


def get_info() -> bytes: return frame(b"\x1f")
def power(on: bool) -> bytes: return frame(bytes([5, int(on)]))
def light(v: int) -> bytes: return frame(bytes([4, v]))
def mirror(on: bool) -> bytes: return frame(bytes([0x0C, int(on)]))


def crc32(data: bytes) -> int:
    """CRC-32/MPEG-2 (no reflection, no final XOR) as computed by the vendor app."""
    c = 0xFFFFFFFF
    for b in data:
        # The vendor feeds every byte as a 32-bit word: 24 zero bits, then the byte.
        for k in range(31, -1, -1):
            top = c >> 31
            c = (c << 1) & 0xFFFFFFFF
            if top: c ^= 0x04C11DB7
            if b >> k & 1: c ^= 0x04C11DB7
    return c


def compress(d: bytes) -> bytes:
    """LZSS, 512-byte ring starting at 494 and filled with zeros; flag bit 1 = literal, LSB first."""
    out, flags, body, bit = bytearray(), 0, bytearray(), 0
    last: dict[bytes, list[int]] = {}
    i = 0
    while i < len(d):
        best, at = 0, 0
        for p in reversed(last.get(d[i:i + 3], [])[-64:]):
            if p <= i - (WINDOW - LONGEST): break
            n = 3
            while n < LONGEST and i + n < len(d) and d[p + n] == d[i + n]: n += 1
            if n > best:
                best, at = n, p
                if n == LONGEST: break
        n = best if best > THRESHOLD else 1
        if n == 1:
            flags |= 1 << bit; body.append(d[i])
        else:
            pos = (at + WINDOW - LONGEST) % WINDOW
            body += bytes([pos & 255, (pos >> 4 & 0xF0) | (n - 3)])
        for k in range(i, i + n): last.setdefault(d[k:k + 3], []).append(k)
        i += n; bit += 1
        if bit == 8:
            out.append(flags); out += body; flags, body, bit = 0, bytearray(), 0
    if bit:
        out.append(flags); out += body
    return bytes(out)


def decompress(d: bytes) -> bytes:
    ring, r, out, i = bytearray(WINDOW), WINDOW - LONGEST, bytearray(), 0
    def put(b):
        nonlocal r
        out.append(b); ring[r] = b; r = (r + 1) % WINDOW
    while i < len(d):
        flags = d[i]; i += 1
        for bit in range(8):
            if i >= len(d): break
            if flags >> bit & 1:
                put(d[i]); i += 1
            else:
                pos = d[i] | (d[i + 1] & 0xF0) << 4; n = (d[i + 1] & 15) + 3; i += 2
                for k in range(n): put(ring[(pos + k) % WINDOW])
    return bytes(out)


def level(v: int) -> int:
    """8-bit colour channel -> 4 bits, same curve as the vendor app."""
    return 15 if v >= 238 else 0 if v <= 30 else (v - 30) // 15 + 1


def pixels(px, w, h) -> bytes:
    """0xRRGGBB, row by row -> column by column, two bytes 0R GB per pixel."""
    out = bytearray()
    for x in range(w):
        for y in range(h):
            c = px[y * w + x]
            out += bytes([level(c >> 16 & 255), level(c >> 8 & 255) << 4 | level(c & 255)])
    return bytes(out)


def u16(v): return v.to_bytes(2, "big")
def u32(v): return v.to_bytes(4, "big")


def animation(frames, w, h, ms) -> bytes:
    """Content block 3: frames of 0xRRGGBB pixels, `ms` per frame."""
    data = b"".join(pixels(f, w, h) for f in frames)
    body = b"\x03" + bytes(7) + b"\x01" + u16(0) + u16(0) + u16(w) + u16(h) + b"\x00" + u16(ms) + u32(len(data)) + data
    return u32(len(body) + 4) + body


def program(*contents: bytes, loops: int = 1) -> bytes:
    return bytes(8) + bytes([len(contents), loops]) + b"".join(contents)


def upload(prog: bytes, index: int = 0, count: int = 1) -> tuple[bytes, list[bytes]]:
    """The start frame and the data frames of one program."""
    start = frame(b"\x02" + u32(crc32(prog)) + u32(len(prog)) + bytes([index, count]))
    z = compress(prog)
    out = []
    for i in range(0, len(z), CHUNK):
        part = z[i:i + CHUNK]
        body = b"\x00" + u32(len(z)) + u16(i // CHUNK) + u16(len(part)) + part
        x = 0
        for b in body: x ^= b
        out.append(frame(b"\x03" + body + bytes([x])))
    return start, out
