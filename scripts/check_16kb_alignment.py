#!/usr/bin/env python3
"""Checks that every native library in Ufuq's APKs works on 16 KB page-size devices.

Android 15+ devices may use 16 KB memory pages. An ELF file whose LOAD segments are aligned to less
than 16 KB (0x4000) can't be loaded there. youtubedl-android also ships libraries inside
`lib*.zip.so` archives that it unpacks at runtime (Python modules, FFmpeg's codec libraries), so
those are checked too.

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
    """Returns the alignment of each LOAD segment, or None if data is not an ELF file."""
    if data[:4] != b"\x7fELF":
        return None
    is64 = data[4] == 2
    if not is64:
        # 16 KB pages exist only on 64-bit devices, so 32-bit libraries (armeabi-v7a) don't matter.
        return []
    endian = "<" if data[5] == 1 else ">"
    if is64:
        phoff, = struct.unpack_from(endian + "Q", data, 0x20)
        phentsize, phnum = struct.unpack_from(endian + "HH", data, 0x36)
    else:
        phoff, = struct.unpack_from(endian + "I", data, 0x1C)
        phentsize, phnum = struct.unpack_from(endian + "HH", data, 0x2A)
    aligns = []
    for i in range(phnum):
        offset = phoff + i * phentsize
        p_type, = struct.unpack_from(endian + "I", data, offset)
        if p_type != PT_LOAD:
            continue
        if is64:
            p_align, = struct.unpack_from(endian + "Q", data, offset + 0x30)
        else:
            p_align, = struct.unpack_from(endian + "I", data, offset + 0x1C)
        aligns.append(p_align)
    return aligns


def check_apk(path):
    """Yields (library, smallest LOAD alignment) for every ELF file in the APK."""
    with zipfile.ZipFile(path) as apk:
        for name in apk.namelist():
            if not name.startswith("lib/"):
                continue
            data = apk.read(name)
            aligns = load_alignments(data)
            if aligns:
                yield name, min(aligns)
            elif name.endswith(".zip.so"):
                with zipfile.ZipFile(io.BytesIO(data)) as inner:
                    for member in inner.namelist():
                        member_aligns = load_alignments(inner.read(member))
                        if member_aligns:
                            yield f"{name}!/{member}", min(member_aligns)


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
    print(f"Checked {checked} native libraries in {len(apks)} APK(s).")
    for apk, items in failures.items():
        print(f"\n{apk}: {len(items)} not 16 KB aligned")
        for library, align in items[:MAX_LISTED]:
            print(f"  {library}  (LOAD align 0x{align:x})")
        if len(items) > MAX_LISTED:
            print(f"  ... and {len(items) - MAX_LISTED} more")
    if not failures:
        print("All are 16 KB aligned.")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
