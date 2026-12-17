#!/usr/bin/env python3
"""Christmas show for a 96×20 LED strip: falling snow, a snowman walks in and
waves, a tree with blinking lights, scrolling "MERRY CHRISTMAS".

    python3 tools/xmas_show.py [out.gif [preview.png]]
Without arguments writes gifs/snowman-christmas-96x20.gif and
gifs/snowman-christmas-preview.png. Prints the duration in seconds. Uses ffmpeg.
"""
import random
import subprocess
import sys
from pathlib import Path

W, H, FPS = 96, 20, 10
random.seed(7)

BLACK = (0, 0, 0)
WHITE = (255, 255, 255)
SNOW = (170, 190, 255)
COAL = (20, 20, 20)
ORANGE = (255, 110, 0)
BROWN = (130, 70, 20)
GREEN = (0, 170, 30)
DGREEN = (0, 110, 20)
RED = (230, 0, 0)
YELLOW = (255, 210, 0)
LIGHTS = [(255, 0, 0), (0, 120, 255), (255, 200, 0), (255, 0, 200), (0, 255, 120)]

# Snowman, 13×19. K = eyes/mouth/buttons (dark grey so it shows on black, outlined in white)
SNOWMAN = [
    "....B.B.B....",
    ".....BBB.....",
    "....WWWWW....",
    "...WWWWWWW...",
    "...WKWWWKW...",
    "...WWWWWWOOO.",
    "...WKWWWKW...",
    "....WKKKW....",
    ".....WWW.....",
    "....WWWWW....",
    "...WWWKWWW...",
    "....WWWWW....",
    "..WWWWWWWWW..",
    ".WWWWWKWWWWW.",
    ".WWWWWWWWWWW.",
    ".WWWWWKWWWWW.",
    "..WWWWWWWWW..",
    "...WW...WW...",
]
SNOWMAN_COL = {"W": WHITE, "K": COAL, "O": ORANGE, "B": BROWN}

FONT = {  # 5×7
    "M": ["10001", "11011", "10101", "10101", "10001", "10001", "10001"],
    "E": ["11111", "10000", "10000", "11110", "10000", "10000", "11111"],
    "R": ["11110", "10001", "10001", "11110", "10100", "10010", "10001"],
    "Y": ["10001", "10001", "01010", "00100", "00100", "00100", "00100"],
    "C": ["01110", "10001", "10000", "10000", "10000", "10001", "01110"],
    "H": ["10001", "10001", "10001", "11111", "10001", "10001", "10001"],
    "I": ["01110", "00100", "00100", "00100", "00100", "00100", "01110"],
    "S": ["01111", "10000", "10000", "01110", "00001", "00001", "11110"],
    "T": ["11111", "00100", "00100", "00100", "00100", "00100", "00100"],
    "A": ["01110", "10001", "10001", "11111", "10001", "10001", "10001"],
    " ": ["00000"] * 7,
}


class Frame:
    def __init__(self):
        self.px = [[BLACK] * W for _ in range(H)]

    def set(self, x, y, c):
        if 0 <= x < W and 0 <= y < H:
            self.px[y][x] = c

    def bytes(self):
        return bytes(v for row in self.px for p in row for v in p)


class Snow:
    def __init__(self, n=22):
        self.f = [[random.uniform(0, W), random.uniform(0, H), random.uniform(0.25, 0.6)] for _ in range(n)]

    def step_draw(self, fr: Frame, t):
        for s in self.f:
            s[1] += s[2]
            s[0] += 0.3 if (t // 6) % 2 else -0.3
            if s[1] >= H:
                s[0], s[1] = random.uniform(0, W), 0
            fr.set(int(s[0]) % W, int(s[1]), SNOW)


def draw_snowman(fr, x0, y0, wave):
    for y, row in enumerate(SNOWMAN):
        for x, ch in enumerate(row):
            if ch in SNOWMAN_COL:
                fr.set(x0 + x, y0 + y, SNOWMAN_COL[ch])
    # twig arms from the body (row 10), waving: up / down
    ay = y0 + 10
    for i in range(1, 4):
        dy = -i if wave else (i // 2)
        fr.set(x0 + 2 - i, ay + dy, BROWN)
        fr.set(x0 + 10 + i, ay + (-i if not wave else i // 2), BROWN)
    fr.set(x0 - 2, ay + (-4 if wave else 1), BROWN)        # fingers
    fr.set(x0 + 14, ay + (-4 if not wave else 1), BROWN)


def draw_tree(fr, cx, t):
    top = 2
    for y in range(top, 17):
        half = (y - top) // 2 + 1
        for x in range(cx - half, cx + half + 1):
            fr.set(x, y, GREEN if (x + y) % 3 else DGREEN)
    for y in range(17, 20):
        fr.set(cx, y, BROWN)
        fr.set(cx - 1, y, BROWN)
    fr.set(cx, 1, YELLOW)                                    # star
    fr.set(cx - 1, 1, YELLOW if t % 4 < 2 else BLACK)
    fr.set(cx + 1, 1, YELLOW if t % 4 < 2 else BLACK)
    fr.set(cx, 0, YELLOW if t % 4 < 2 else BLACK)
    rnd = random.Random(42)
    for k in range(14):
        y = rnd.randint(top + 2, 16)
        half = (y - top) // 2
        x = cx + rnd.randint(-half, half)
        fr.set(x, y, LIGHTS[(k + t // 3) % len(LIGHTS)])


def text_columns(text, scale=2):
    cols = []
    for i, ch in enumerate(text):
        g = FONT[ch]
        color = RED if i % 2 == 0 else GREEN
        for cx in range(5):
            col = [g[r][cx] == "1" for r in range(7)]
            cols += [(col, color)] * scale
        cols += [([False] * 7, color)] * scale
    return cols


def draw_text(fr, cols, xoff, y0, scale=2):
    for i, (col, color) in enumerate(cols):
        x = xoff + i
        if not 0 <= x < W:
            continue
        for r, on in enumerate(col):
            if on:
                for sy in range(scale):
                    fr.set(x, y0 + r * scale + sy, color)


def build():
    frames = []
    snow = Snow()
    t = 0
    # A: the snowman walks in and waves (4 s)
    for i in range(40):
        fr = Frame()
        snow.step_draw(fr, t)
        x = -13 + int(i * 33 / 39)
        draw_snowman(fr, x, 2 - ((i // 2) % 2), (i // 3) % 2)
        frames.append(fr); t += 1
    # B: the snowman next to the tree (4 s)
    for i in range(40):
        fr = Frame()
        snow.step_draw(fr, t)
        draw_tree(fr, 62, t)
        draw_snowman(fr, 20, 2, (i // 3) % 2)
        frames.append(fr); t += 1
    # C: MERRY CHRISTMAS (scrolls right to left)
    cols = text_columns("MERRY CHRISTMAS")
    span = W + len(cols)
    for i in range(0, span, 3):
        fr = Frame()
        snow.step_draw(fr, t)
        draw_text(fr, cols, W - i, 3)
        frames.append(fr); t += 1
    # D: everyone together, the snowman waves (3 s)
    for i in range(30):
        fr = Frame()
        snow.step_draw(fr, t)
        draw_tree(fr, 80, t)
        draw_snowman(fr, 40, 2, (i // 3) % 2)
        draw_tree(fr, 12, t + 5)
        frames.append(fr); t += 1
    return frames


def main():
    gifs = Path(__file__).resolve().parent.parent / "gifs"
    out = sys.argv[1] if len(sys.argv) > 1 else str(gifs / "snowman-christmas-96x20.gif")
    if len(sys.argv) > 2:
        preview = sys.argv[2]
    else:
        preview = None if len(sys.argv) > 1 else str(gifs / "snowman-christmas-preview.png")
    frames = build()
    raw = b"".join(f.bytes() for f in frames)
    subprocess.run([
        "ffmpeg", "-loglevel", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgb24",
        "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
        "-filter_complex", "split[a][b];[a]palettegen=max_colors=32:reserve_transparent=0:stats_mode=full[p];[b][p]paletteuse=dither=none",
        "-loop", "0", out,
    ], input=raw, check=True)
    if preview:  # preview: every 8th frame, scaled up
        pick = frames[::8]
        sheet = b"".join(p.bytes() for p in pick)
        subprocess.run([
            "ffmpeg", "-loglevel", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgb24",
            "-s", f"{W}x{H}", "-r", "1", "-i", "-",
            "-vf", f"scale={W*4}:{H*4}:flags=neighbor,pad={W*4}:{H*4+4}:0:0:gray,tile=2x{(len(pick)+1)//2}",
            "-frames:v", "1", preview,
        ], input=sheet, check=True)
    print(f"{out} {len(frames)} frames, {len(frames) / FPS:.1f} s")


if __name__ == "__main__":
    main()
