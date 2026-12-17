#!/usr/bin/env python3
"""Colouring-book outlines for a 96×20 strip: 12 figures, each in a 32×20 cell, drawn from simple shapes.

Writes android/app/src/main/java/io/github/edname/ledmatrix/ui/Outlines.kt (figure bitmaps as strings) and a
preview PNG. Every figure's outline is closed, so the app's fill tool colours one part at a time.

    python3 tools/make_outlines.py [preview.png]
"""
import math
import os
import struct
import sys
import zlib

W, H = 32, 20
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
KT = os.path.join(ROOT, "android/app/src/main/java/io/github/edname/ledmatrix/ui/Outlines.kt")


# ---- shapes: functions (x, y) -> inside? (cell centres) ----

def circle(cx, cy, r):
    return lambda x, y: (x - cx) ** 2 + (y - cy) ** 2 <= r * r


def ellipse(cx, cy, rx, ry):
    return lambda x, y: ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2 <= 1


def rect(x0, y0, x1, y1):
    return lambda x, y: x0 <= x <= x1 and y0 <= y <= y1


def poly(*pts):
    def inside(x, y):
        c = False
        n = len(pts)
        for i in range(n):
            (x1, y1), (x2, y2) = pts[i], pts[(i + 1) % n]
            if (y1 > y) != (y2 > y) and x < (x2 - x1) * (y - y1) / (y2 - y1) + x1:
                c = not c
        return c
    return inside


def union(*fs):
    return lambda x, y: any(f(x, y) for f in fs)


def mask(f):
    return {(x, y) for y in range(H) for x in range(W) if f(x, y)}


def edge(m):
    """Cells of the mask that touch a cell outside it (4-neighbourhood): a closed one-cell outline."""
    return {(x, y) for (x, y) in m if any((x + dx, y + dy) not in m for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)))}


def outline(*fs):
    """Outline of the union of the shapes."""
    return edge(mask(union(*fs)))


def line(x0, y0, x1, y1):
    n = max(abs(x1 - x0), abs(y1 - y0))
    return {(round(x0 + (x1 - x0) * i / n), round(y0 + (y1 - y0) * i / n)) for i in range(n + 1)}


def dots(*pts):
    return set(pts)


# ---- figures ----

def bear():
    head = circle(15.5, 12, 7.2)
    s = outline(head, circle(8.5, 4.5, 3.4), circle(22.5, 4.5, 3.4))
    s |= edge(mask(head)) & {(x, y) for x in range(W) for y in range(9)}  # head line between the ears
    s |= edge(mask(ellipse(15.5, 14.5, 3.5, 2.6)))        # snout
    s |= dots((12, 10), (19, 10), (15, 13), (16, 13))     # eyes, nose
    return s


def puppy():
    head = ellipse(15.5, 10.5, 6, 8)
    ear_l, ear_r = ellipse(8.5, 8.5, 2.8, 6.5), ellipse(22.5, 8.5, 2.8, 6.5)
    s = outline(head, ear_l, ear_r)
    s |= edge(mask(head))                                  # head line over the ears: ears fill separately
    s |= edge(mask(ellipse(15.5, 14.5, 3, 2.3)))          # muzzle
    s |= dots((13, 9), (18, 9), (15, 13), (16, 13))
    return s


def cat():
    s = outline(circle(15.5, 11.5, 7), poly((8.5, 8), (9.5, 0.5), (14, 5)), poly((17, 5), (21.5, 0.5), (22.5, 8)))
    s |= dots((12, 10), (19, 10), (15, 13), (16, 13), (14, 14), (17, 14))
    s |= line(3, 12, 9, 13) | line(3, 15, 9, 14) | line(22, 13, 28, 12) | line(22, 14, 28, 15)  # whiskers
    return s


def bunny():
    s = outline(circle(15.5, 13, 6), ellipse(12, 5, 2.2, 5.5), ellipse(19, 5, 2.2, 5.5))
    s |= edge(mask(ellipse(12, 5, 0.9, 3.5))) | edge(mask(ellipse(19, 5, 0.9, 3.5)))  # inner ears
    s |= dots((13, 12), (18, 12), (15, 15), (16, 15))
    return s


def fish():
    s = outline(ellipse(13, 10, 10, 6.5), poly((21, 10), (30.5, 3), (30.5, 17)))
    s |= line(8, 5, 8, 15)                                 # gill
    s |= dots((6, 8))
    return s


def flower():
    petals = [circle(15.5 + 4.5 * math.cos(a), 7 + 4.5 * math.sin(a), 3) for a in
              (i * math.pi / 3 for i in range(6))]
    s = outline(*petals, circle(15.5, 7, 3))
    s |= edge(mask(circle(15.5, 7, 2.6)))                  # centre
    s |= outline(rect(15, 12, 16, 19))                     # stem
    s |= edge(mask(ellipse(11, 16, 3, 1.5)))               # leaf
    return s


def house():
    s = outline(rect(6, 9, 25, 19), poly((3, 9.5), (15.5, -0.5), (28, 9.5)))
    s |= edge(mask(rect(9, 13, 13, 19)))                   # door
    s |= edge(mask(rect(17, 11, 22, 15)))                  # window
    s |= line(19, 11, 19, 15) | line(17, 13, 22, 13)
    return s


def car():
    s = outline(rect(1, 9, 30, 15), poly((7, 9.5), (10, 3), (22, 3), (26, 9.5)))
    s |= line(16, 4, 16, 9)                                # window divider
    s |= edge(mask(poly((9, 9), (11, 5), (15, 5), (15, 9)))) | edge(mask(poly((17, 9), (17, 5), (21, 5), (24, 9))))
    s |= edge(mask(circle(8, 15.5, 3.4))) | edge(mask(circle(24, 15.5, 3.4)))
    return s


def tree():
    s = outline(poly((15.5, -0.5), (21, 6), (10, 6)), poly((15.5, 3), (24, 11), (7, 11)),
                poly((15.5, 7), (27, 16.5), (4, 16.5)), rect(14, 16, 17, 19))
    return s


def snowman():
    s = outline(circle(15.5, 5, 3.6), circle(15.5, 13.5, 5.8))
    s |= dots((14, 4), (17, 4), (15, 6), (16, 6), (15, 11), (15, 14), (15, 17))
    s |= line(10, 11, 5, 7) | line(21, 11, 26, 7)          # arms
    return s


def heart():
    return outline(circle(11, 6.5, 4.8), circle(20, 6.5, 4.8), poly((6.4, 8), (24.6, 8), (15.5, 18.6)))


def star():
    pts = []
    for i in range(10):
        a = -math.pi / 2 + i * math.pi / 5
        r = 10.5 if i % 2 == 0 else 4.3
        pts.append((15.5 + r * math.cos(a), 10.5 + r * math.sin(a)))
    return outline(poly(*pts))


FIGURES = [("Bear", bear), ("Puppy", puppy), ("Cat", cat), ("Bunny", bunny), ("Fish", fish), ("Flower", flower),
           ("House", house), ("Car", car), ("Tree", tree), ("Snowman", snowman), ("Heart", heart), ("Star", star)]


def to_rows(cells):
    return ["".join("#" if (x, y) in cells else "." for x in range(W)) for y in range(H)]


def write_png(path, pages):
    """Preview: every page as 96×20 white-on-black, 6× scaled, with gaps between pages."""
    s, gap = 6, 2
    pw, ph = 96 * s, (H * len(pages) + gap * (len(pages) - 1)) * s
    img = bytearray(pw * ph * 3)
    for p, page in enumerate(pages):
        for y in range(H):
            for x in range(96):
                if page[y][x] != "#":
                    continue
                for yy in range(s):
                    for xx in range(s):
                        o = (((p * (H + gap) + y) * s + yy) * pw + x * s + xx) * 3
                        img[o:o + 3] = b"\xff\xff\xff"
    raw = b"".join(b"\0" + bytes(img[r * pw * 3:(r + 1) * pw * 3]) for r in range(ph))
    chunk = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)
    open(path, "wb").write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", pw, ph, 8, 2, 0, 0, 0)) +
                           chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def main():
    figs = [(name, to_rows(f())) for name, f in FIGURES]
    pages = [["".join(figs[i + k][1][y] for k in range(3)) for y in range(H)] for i in range(0, len(figs), 3)]
    out = ["package io.github.edname.ledmatrix.ui", "",
           "// Generated by tools/make_outlines.py – do not edit by hand.", "",
           "/** Colouring-book figures, each 32×20 cells; '#' = outline. Three of them make one 96×20 page. */",
           "object Outlines {", "    const val FIGURE_W = %d" % W, "    const val FIGURE_H = %d" % H, "",
           "    val FIGURES: List<Pair<String, List<String>>> = listOf("]
    for name, rows in figs:
        out.append('        "%s" to listOf(' % name)
        out += ['            "%s",' % r for r in rows]
        out.append("        ),")
    out += ["    )", "}", ""]
    open(KT, "w").write("\n".join(out))
    if len(sys.argv) > 1:
        write_png(sys.argv[1], pages)
    print("wrote", KT, "-", len(figs), "figures,", len(pages), "pages")


if __name__ == "__main__":
    main()
