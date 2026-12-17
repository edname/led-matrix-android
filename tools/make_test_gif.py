#!/usr/bin/env python3
"""Generate a W×H test GIF animation (rainbow bars + a moving white square).

    python3 tools/make_test_gif.py out.gif [W H]
Uses ffmpeg (palette via palettegen/paletteuse).
"""
import colorsys
import subprocess
import sys

out = sys.argv[1]
W = int(sys.argv[2]) if len(sys.argv) > 2 else 96
H = int(sys.argv[3]) if len(sys.argv) > 3 else 20
FRAMES, FPS = 24, 12

raw = bytearray()
for f in range(FRAMES):
    bx = int((W - 6) * f / (FRAMES - 1))
    for y in range(H):
        for x in range(W):
            if bx <= x < bx + 6 and H // 2 - 3 <= y < H // 2 + 3:
                raw += bytes([255, 255, 255])
            elif y < 3 or y >= H - 3:
                r, g, b = colorsys.hsv_to_rgb(((x / W) + f / FRAMES) % 1.0, 1, 1)
                raw += bytes([int(r * 255), int(g * 255), int(b * 255)])
            else:
                raw += bytes([0, 0, 0])

subprocess.run([
    "ffmpeg", "-loglevel", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgb24",
    "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
    "-filter_complex", "split[a][b];[a]palettegen=max_colors=64:reserve_transparent=0[p];[b][p]paletteuse=dither=none",
    "-loop", "0", out,
], input=bytes(raw), check=True)
print(out, f"{W}x{H}", f"{FRAMES} frames, {FRAMES / FPS:.1f} s")
