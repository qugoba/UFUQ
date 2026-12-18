#!/usr/bin/env python3
"""Checks that every native library in Ufuq's APKs works on 16 KB page-size devices.

Android 15+ devices may use 16 KB memory pages. An ELF file whose LOAD segments are aligned to less
than 16 KB (0x4000) can't be loaded there. youtubedl-android also ships libraries inside
`lib*.zip.so` archives that it unpacks at runtime (Python modules, FFmpeg's codec libraries), so
those are checked too. Only 64-bit libraries are checked: 16 KB devices are 64-bit.

There are no exceptions: any unaligned 64-bit library fails the check. youtubedl-android's own
4 KB-aligned libwebp libraries are replaced at build time (app/build.gradle.kts, docs/SPEC.md).

Usage: python scripts/check_16kb_alignment.py app/build/outputs/apk/debug/*.apk
Exit code 0 when everything is aligned, 1 otherwise.
"""
import io
import struct
import sys
import zipfile
from collections import defaultdict

PAGE_16K = 0x4000
PT_LOAD = 1
MAX_LISTED = 20

def load_alignments(data: bytes):
    """Returns the alignment of each LOAD segment, [] for 32-bit ELF, or None if not an ELF file."""
    if data[:4] != b"\x7fELF":
        return None
    if data[4] != 2:
        return []  # 32-bit (armeabi-v7a): irrelevant for 16 KB pages.
    endian = "<" if data[5] == 1 else ">"
    phoff, = struct.unpack_from(endian + "Q", data, 0x20)
    phentsize, phnum = struct.unpack_from(endian + "HH", data, 0x36)
    aligns = []
    for i in range(phnum):
        offset = phoff + i * phentsize
        p_type, = struct.unpack_from(endian + "I", data, offset)
        if p_type == PT_LOAD:
            p_align, = struct.unpack_from(endian + "Q", data, offset + 0x30)
            aligns.append(p_align)
    return aligns


def check_apk(path):
    """Yields (library, smallest LOAD alignment) for every 64-bit ELF file in the APK."""
    with zipfile.ZipFile(path) as apk:
        for name in apk.namelist():
            if not name.startswith("lib/"):
                continue
            data = apk.read(name)
            aligns = load_alignments(data)
            if aligns:
                yield name, min(aligns)
            elif aligns is None and name.endswith(".zip.so"):
                with zipfile.ZipFile(io.BytesIO(data)) as inner:
                    for member in inner.namelist():
                        member_aligns = load_alignments(inner.read(member))
                        if member_aligns:
                            yield f"{name}!/{member}", min(member_aligns)


def print_list(title, items):
    print(title)
    for library, align in items[:MAX_LISTED]:
        print(f"  {library}  (LOAD align 0x{align:x})")
    if len(items) > MAX_LISTED:
        print(f"  ... and {len(items) - MAX_LISTED} more")


def main(apks):
    if not apks:
        print(__doc__)
        return 2
    failures = defaultdict(list)
    checked = 0
    for apk in apks:
        for library, align in check_apk(apk):
            checked += 1
            if align < PAGE_16K:
                failures[apk].append((library, align))
    print(f"Checked {checked} 64-bit native libraries in {len(apks)} APK(s).")
    for apk, items in failures.items():
        print_list(f"\n{apk}: {len(items)} NOT 16 KB aligned", items)
    if failures:
        print("\nFAILED: some libraries are not 16 KB aligned.")
        return 1
    print("\nOK: every 64-bit library is 16 KB aligned.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
