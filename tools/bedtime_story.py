#!/usr/bin/env python3
"""Christmas bedtime story for a 96×20 LED strip - no text.

Scenes: night (moon, stars, snow, trees, a snowman) -> a bunny hops in ->
a deer walks in -> a sleigh flies across the sky -> Santa with a sack puts
presents under the tree -> everyone falls asleep, the screen fades out.

    python3 tools/bedtime_story.py [out.gif [preview.png]]
Without arguments writes gifs/bedtime-96x20.gif and gifs/bedtime-preview.png.
"""
import random
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from xmas_show import SNOWMAN, SNOWMAN_COL, LIGHTS, Frame, W, H  # noqa: E402

FPS = 10
random.seed(11)

PAL = {
    "W": (255, 255, 255), "w": (200, 200, 210), "K": (15, 15, 15), "P": (255, 120, 160),
    "D": (150, 85, 35), "d": (110, 60, 25), "B": (120, 70, 20), "N": (30, 20, 10),
    "R": (220, 0, 0), "S": (255, 190, 150), "Y": (255, 200, 0), "G": (140, 95, 45),
    "O": (255, 110, 0),
}
GROUND = (70, 80, 120)
MOON = (255, 240, 170)
STAR = (220, 220, 255)

BUNNY = [            # 8×7, facing right
    "..W.W...",
    "..WPWP..",
    "..WWWW..",
    ".WWWKWP.",
    "WWWWWW..",
    "WWWWWW..",
    ".W...W..",
]
BUNNY_SLEEP = [      # lying down, eyes closed
    "........",
    "........",
    "...WW...",
    "..WWWWW.",
    ".WWWWWWP",
    "WWWWWWW.",
    "........",
]
DEER = [             # 12×11, facing left
    "..B.B.......",
    "...BB.......",
    "..dDD.......",
    ".DKDD.......",
    "NDDDD.......",
    "...DDDDDDDD.",
    "...DDwwwwDDD",
    "...DDDDDDDD.",
    "...D.D..D.D.",
    "...D.D..D.D.",
    "...N.N..N.N.",
]
REINDEER = [         # 8×5, flying left
    "B.B.....",
    ".BDD....",
    "RDDDDDDD",
    "..DDDDD.",
    "..D...D.",
]
SLEIGH = [           # 12×8, Santa in the sleigh
    "....W.......",
    "....RR......",
    "...SSW......",
    "...WWW.GGG..",
    "RRRRRRRRRRR.",
    ".RRRRRRRRR..",
    "Y.........Y.",
    ".YYYYYYYYY..",
]
SANTA = [            # 13×14, walking with a sack on his back (facing left)
    ".....W.......",
    "....RR.......",
    "...RRRR......",
    "...WWWW......",
    "...SKSS......",
    "...SSSS.GGG..",
    "..WWWWWWGGGG.",
    "..WWWWWWGGGG.",
    ".RRWWWWRRGGG.",
    ".RRRRRRRR....",
    ".RRKKYKRR....",
    ".RRRRRRRR....",
    "..RR..RR.....",
    "..KK..KK.....",
]


def sprite(fr, rows, x0, y0, pal=PAL):
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch in pal:
                fr.set(x0 + x, y0 + y, pal[ch])


def snowman(fr, x0, y0, wave):
    sprite(fr, SNOWMAN, x0, y0, SNOWMAN_COL)
    ay = y0 + 10
    br = SNOWMAN_COL["B"]
    for i in range(1, 4):
        fr.set(x0 + 2 - i, ay + (-i if wave else i // 2), br)
        fr.set(x0 + 10 + i, ay + (i // 2), br)
    fr.set(x0 - 2, ay + (-4 if wave else 1), br)


def tree(fr, cx, top, t, lights_on=1.0):
    for y in range(top, 18):
        half = (y - top) // 2 + 1
        for x in range(cx - half, cx + half + 1):
            fr.set(x, y, (0, 150, 30) if (x + y) % 3 else (0, 100, 20))
    fr.set(cx, 18, PAL["B"]); fr.set(cx - 1, 18, PAL["B"])
    fr.set(cx, top - 1, PAL["Y"])
    rnd = random.Random(cx)
    for k in range((18 - top) * 2 // 3):
        y = rnd.randint(top + 2, 17)
        half = (y - top) // 2
        x = cx + rnd.randint(-half, half)
        c = LIGHTS[(k + t // 4) % len(LIGHTS)]
        fr.set(x, y, tuple(int(v * lights_on) for v in c))


def present(fr, x, y, body, ribbon):
    for dy in range(4):
        for dx in range(4):
            fr.set(x + dx, y + dy, ribbon if dx == 1 or dy == 1 else body)
    fr.set(x, y - 1, ribbon); fr.set(x + 2, y - 1, ribbon)


class Sky:
    def __init__(self):
        self.stars = [(random.randrange(W), random.randrange(0, 9), random.randrange(20)) for _ in range(18)]
        self.snow = [[random.uniform(0, W), random.uniform(0, 19), random.uniform(0.15, 0.4)] for _ in range(16)]

    def draw(self, fr, t):
        for x, y, ph in self.stars:
            if (t + ph) % 20 < 15:
                fr.set(x, y, STAR)
        mx, my = 16, 3                                   # moon
        for dy in range(-3, 4):
            for dx in range(-3, 4):
                if dx * dx + dy * dy <= 9 and not ((dx + 1.5) ** 2 + (dy - 1) ** 2 <= 5):
                    fr.set(mx + dx, my + dy, MOON)
        for x in range(W):
            fr.set(x, 19, GROUND)
        for s in self.snow:
            s[1] += s[2]
            if s[1] >= 19:
                s[0], s[1] = random.uniform(0, W), 0
            fr.set(int(s[0]) % W, int(s[1]), PAL["w"])


PRESENTS = [(61, 15, (220, 0, 0), (255, 210, 0)), (66, 15, (0, 110, 255), (255, 255, 255)),
            (79, 15, (0, 170, 60), (220, 0, 0)), (84, 15, (200, 0, 200), (255, 210, 0))]


def build():
    sky = Sky()
    frames = []
    st = {"bunny": None, "deer": None, "presents": 0}

    def scene(t, wave=False, bunny_x=None, bunny_y=12, deer_x=None, santa_x=None,
              sleigh_x=None, lights=1.0, sleepy=False):
        fr = Frame()
        sky.draw(fr, t)
        tree(fr, 7, 8, t, lights)
        tree(fr, 74, 3, t, lights)
        snowman(fr, 34, 1, wave)
        for p in PRESENTS[:st["presents"]]:
            present(fr, *p)
        if deer_x is not None:
            sprite(fr, DEER, deer_x, 8)
        if bunny_x is not None:
            sprite(fr, BUNNY_SLEEP if sleepy else BUNNY, bunny_x, bunny_y)
        if santa_x is not None:
            sprite(fr, SANTA, santa_x, 5)
        if sleigh_x is not None:
            for i, ox in enumerate((0, 10)):
                sprite(fr, REINDEER, sleigh_x + ox, 1 + (t // 3 + i) % 2)
            sprite(fr, SLEIGH, sleigh_x + 19, 0)
            for k in range(1, 12):                       # sparkling trail
                if (t + k) % 3 == 0:
                    fr.set(sleigh_x + 31 + k * 2, 6 + (k % 2), PAL["Y"])
        return fr

    t = 0
    # 1. night, fade in (4 s)
    for i in range(40):
        fr = scene(t); fr.dim = min(1.0, i / 12); frames.append(fr); t += 1
    # 2. the bunny hops in (8 s): one hop per 5 frames
    bx = -8
    for i in range(80):
        hop = i % 5
        if bx < 22:
            bx += 1
            by = 12 - (0, 2, 3, 2, 0)[hop]
        else:
            by = 12
        frames.append(scene(t, wave=(bx >= 22 and (i // 3) % 2 == 0), bunny_x=bx, bunny_y=by)); t += 1
    # 3. the deer walks in from the right (6 s)
    dx = 96
    for i in range(60):
        if dx > 50 and i % 2 == 0:
            dx -= 1
        frames.append(scene(t, bunny_x=22, deer_x=dx)); t += 1
    # 4. sleigh across the sky (6 s): right to left
    for i in range(60):
        sx = 96 - int(i * (96 + 45) / 59)
        frames.append(scene(t, bunny_x=22, deer_x=50, sleigh_x=sx)); t += 1
    # 5. Santa with the sack, presents (10 s)
    for i in range(100):
        if i < 30:
            px = 96 - int(i * 10 / 29)
        elif i < 78:
            px = 86
            if i in (36, 46, 56, 66):
                st["presents"] += 1
        else:
            px = 86 + int((i - 78) * 12 / 21)
        frames.append(scene(t, wave=(i // 4) % 2 == 0 and i >= 30, bunny_x=22, deer_x=50, santa_x=px)); t += 1
    # 6. good night (8 s): the bunny falls asleep, lights dim, the screen fades out
    for i in range(80):
        lights = max(0.0, 1 - i / 50)
        fr = scene(t, bunny_x=22, deer_x=50, lights=lights, sleepy=i > 15)
        fr.dim = 1.0 if i < 50 else max(0.0, 1 - (i - 50) / 28)
        frames.append(fr); t += 1
    return frames


def raw(frames):
    out = bytearray()
    for f in frames:
        k = getattr(f, "dim", 1.0)
        for row in f.px:
            for p in row:
                out += bytes(int(v * k) for v in p)
    return bytes(out)


def main():
    gifs = Path(__file__).resolve().parent.parent / "gifs"
    out = sys.argv[1] if len(sys.argv) > 1 else str(gifs / "bedtime-96x20.gif")
    if len(sys.argv) > 2:
        preview = sys.argv[2]
    else:
        preview = None if len(sys.argv) > 1 else str(gifs / "bedtime-preview.png")
    frames = build()
    subprocess.run([
        "ffmpeg", "-loglevel", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgb24",
        "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
        "-filter_complex", "split[a][b];[a]palettegen=max_colors=48:reserve_transparent=0:stats_mode=full[p];[b][p]paletteuse=dither=none",
        "-loop", "0", out,
    ], input=raw(frames), check=True)
    if preview:  # preview: every 14th frame, scaled up
        pick = frames[5::14]
        subprocess.run([
            "ffmpeg", "-loglevel", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgb24",
            "-s", f"{W}x{H}", "-r", "1", "-i", "-",
            "-vf", f"scale={W*4}:{H*4}:flags=neighbor,pad={W*4}:{H*4+4}:0:0:gray,tile=2x{(len(pick)+1)//2}",
            "-frames:v", "1", preview,
        ], input=raw(pick), check=True)
    print(f"{out} {len(frames)} frames, {len(frames) / FPS:.1f} s")


if __name__ == "__main__":
    main()
