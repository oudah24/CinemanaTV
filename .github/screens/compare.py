"""Compares the new screens with the approved ones (the "baseline" branch) and writes CHANGES.md and diff pictures.

usage: python3 compare.py <new screens dir> <baseline dir> <out dir>
A pixel counts as changed when one of its colours moved by more than TOLERANCE (of 255): anti-aliasing noise stays
below it. A screen counts as changed when more than MIN_SHARE of its pixels did. Writes <out>/CHANGES.md (a table,
the most changed first) and <out>/diff/<name>.png: the approved screen in grey, the changed pixels in magenta.
"""
import os
import sys
from PIL import Image, ImageChops

TOLERANCE = 24          # of 255, in any of red, green, blue
MIN_SHARE = 0.02        # % of the screen's pixels


def changed_mask(a, b):
    d = ImageChops.difference(a, b)
    r, g, bl = d.split()
    most = ImageChops.lighter(ImageChops.lighter(r, g), bl)
    return most.point(lambda v: 255 if v > TOLERANCE else 0)


def main(new_dir, base_dir, out_dir):
    os.makedirs(os.path.join(out_dir, "diff"), exist_ok=True)
    def pngs(d):
        out = {}
        for root, dirs, files in os.walk(d):
            dirs[:] = [x for x in dirs if x not in ("diff", "results", ".git")]   # (a run's own diff pictures aren't screens)
            for f in files:
                if f.endswith(".png"):
                    p = os.path.join(root, f)
                    out[os.path.relpath(p, d)] = p
        return out
    new, base = pngs(new_dir), pngs(base_dir) if os.path.isdir(base_dir) else {}
    rows, same = [], []
    for name in sorted(new):
        if name not in base:
            rows.append((float("inf"), name, "new (no approved screen yet)"))
            continue
        a = Image.open(base[name]).convert("RGB")
        b = Image.open(new[name]).convert("RGB")
        if a.size != b.size:
            rows.append((100.0, name, f"size {a.size[0]}×{a.size[1]} → {b.size[0]}×{b.size[1]}"))
            continue
        mask = changed_mask(a, b)
        share = mask.histogram()[255] * 100.0 / (a.size[0] * a.size[1])
        if share <= MIN_SHARE:
            same.append(name)
            continue
        grey = a.convert("L").point(lambda v: v // 3).convert("RGB")
        magenta = Image.new("RGB", a.size, (255, 0, 200))
        diff = Image.composite(magenta, grey, mask)
        diff.thumbnail((960, 540))
        out = os.path.join(out_dir, "diff", name)
        os.makedirs(os.path.dirname(out), exist_ok=True)
        diff.save(out)
        rows.append((share, name, f"{share:.2f} % of the pixels"))
    gone = sorted(set(base) - set(new))
    rows.sort(key=lambda r: -r[0])
    with open(os.path.join(out_dir, "CHANGES.md"), "w", encoding="utf-8") as f:
        f.write("# Screens compared with the approved ones\n\n")
        if not base:
            f.write("No approved screens yet (branch \"baseline\"): nothing to compare.\n")
            return
        f.write(f"{len(rows)} changed or new, {len(same)} the same, {len(gone)} no longer drawn "
                f"(a pixel changed: a colour moved by more than {TOLERANCE}/255; a screen changed: over {MIN_SHARE} %).\n\n")
        if rows:
            f.write("| Screen | Change | Diff |\n|---|---|---|\n")
            for share, name, what in rows:
                link = f"[diff](diff/{name})" if share != float("inf") and not what.startswith("size") else ""
                f.write(f"| {name} | {what} | {link} |\n")
        if gone:
            f.write("\nNo longer drawn: " + ", ".join(gone) + "\n")


if __name__ == "__main__":
    main(*sys.argv[1:4])
