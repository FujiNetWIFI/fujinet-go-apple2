#!/usr/bin/env python3
"""Assert that an APK or a bundle carries none of Apple's ROMs, nor DOS 3.3.

It takes distinctive slices out of each ROM image in a directory (or a .zip in it)
and looks for them in every file of the package, unpacked. AppleWin's own firmware
is free and meant to be there: what a ROM shares with it is not looked for.

usage: no_embedded_roms.py <apk or aab> <rom-dir> [<free firmware>...]
"""

import sys
import zipfile
from pathlib import Path

PROBE = 48
SLICES = 12
SIZES = range(256, 600000)
# as the disk has it, in the text of a machine that sets the high bit
DOS = [bytes(ord(c) | 0x80 for c in t) for t in ("DOS VERSION 3.3", "DISK VOLUME ")] + [
    bytes(ord(c) | 0x80 for c in reversed("DISK VOLUME "))]


def probes(data, free):
    """Slices all over it, varied enough that finding one means something."""
    for variety, most in (20, PROBE // 4), (8, PROBE // 2):         # code, then drawn characters
        good = []
        for start in range(0, len(data) - PROBE + 1, PROBE // 2):
            chunk = data[start:start + PROBE]
            if len(set(chunk)) < variety or max(map(chunk.count, set(chunk))) > most:
                continue
            if not any(chunk in f for f in free):
                good.append(chunk)
        if good:
            break
    step = max(1, len(good) // SLICES)
    return good[::step][:SLICES + 1]


def images(folder):
    for f in sorted(folder.rglob("*")):
        if f.suffix.lower() == ".zip":
            with zipfile.ZipFile(f) as z:
                yield from ((f"{f.name}:{n}", z.read(n)) for n in z.namelist())
        elif f.is_file():
            yield f.name, f.read_bytes()


def main():
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    with zipfile.ZipFile(sys.argv[1]) as z:
        files = {n: z.read(n) for n in z.namelist()}
    free = [Path(f).read_bytes() for f in sys.argv[3:]]

    checked, found, vague = 0, [], []
    for name, data in images(Path(sys.argv[2])):
        if len(data) not in SIZES or data in free:
            continue
        slices = probes(data, free)
        if not slices:
            vague.append(name)
            continue
        checked += 1
        found += [f"{name} in {n}" for n, body in files.items() if any(s in body for s in slices)]
    found += [f"DOS 3.3 in {n}" for n, body in files.items() if any(d in body for d in DOS)]

    for line in found:
        print(f"FAIL: {line}")
    if vague:
        print("not checked (nothing distinctive): " + ", ".join(vague))
    print(f"no_embedded_roms: {checked} ROM images looked for in {len(files)} files, {len(found)} found")
    return 1 if found or checked == 0 else 0


if __name__ == "__main__":
    sys.exit(main())
