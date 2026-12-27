#!/usr/bin/env python3
"""
Which parts of the screen leap: most of their change comes in one frame instead of over several. Reads what the
test stand's order "leaps" wrote (the change of every cell of the screen, frame by frame).
Usage: leaps.py FILE [least change] [share of it in one frame] [cells that may: x0,y0,x1,y1 in shares of the screen];
the exit code tells whether there are any.
"""
import sys

name = sys.argv[1]
least = float(sys.argv[2]) if len(sys.argv) > 2 else 8
share = float(sys.argv[3]) if len(sys.argv) > 3 else 0.45
free = [tuple(map(float, a.split(","))) for a in sys.argv[4:]]
rows = open(name).read().split("\n")
cols, high, frames, w, h, before = map(int, rows[0].split())
cells = [[float(v) for v in r.split()] for r in rows[1:1 + cols * high]]
moved, bad = 0, {}
for n, c in enumerate(cells):
    # what was moving already before anything was done is something else (the next line of the song, a beat)
    if max(c[:before]) > 1:
        continue
    c = c[before:]
    total, most = sum(c), max(c)
    moved += total > least
    x, y = n % cols, n // cols
    if any(a <= (x + .5) / cols <= e and b <= (y + .5) / high <= f for a, b, e, f in free):
        continue
    if most >= least and most >= share * total:
        bad.setdefault(c.index(most), []).append((y, x, most, total))
print(f"  changed cells {moved}, leaping {sum(map(len, bad.values()))}")
for f in sorted(bad):
    lines = {}
    for y, x, most, total in bad[f]:
        lines.setdefault(y, []).append((x, most, total))
    print(f"    frame {f}: " + "; ".join(
        f"y {y * h // high} x {','.join(str(x * w // cols) for x, _, _ in v)} ({max(m for _, m, _ in v):.0f} of {max(t for _, _, t in v):.0f})" for y, v in sorted(lines.items())))
sys.exit(1 if bad else 0)
