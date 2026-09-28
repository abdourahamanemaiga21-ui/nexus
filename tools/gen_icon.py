#!/usr/bin/env python3
"""Generate Nexus launcher icons (neon purple ring on deep black) as PNGs.

Pure stdlib: writes RGBA PNGs with zlib. Run once; outputs are committed."""
import math
import os
import struct
import zlib

BG = (10, 10, 15, 255)        # deep black  #0A0A0F
RING = (157, 78, 255, 255)    # neon purple #9D4EFF
RING_DIM = (107, 47, 179, 255)  # dim purple #6B2FB3
CORE = (157, 78, 255, 255)

def chunk(tag, data):
    c = struct.pack(">I", len(data)) + tag + data
    return c + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

def write_png(path, w, h, pixel_fn):
    raw = b""
    for y in range(h):
        raw += b"\x00" + b"".join(bytes(pixel_fn(x, y)) for x in range(w))
    png = (b"\x89PNG\r\n\x1a\n"
           + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
           + chunk(b"IDAT", zlib.compress(raw, 9))
           + chunk(b"IEND", b""))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(png)

def nexus_pixel(x, y, size):
    cx = cy = (size - 1) / 2
    d = math.hypot(x - cx, y - cy)
    r = size / 2
    if d > r:                       # outside circle: transparent
        return (0, 0, 0, 0)
    if d > r * 0.78:                # outer ring: neon purple
        return RING
    if d > r * 0.62:                # ring gap: dim purple
        return RING_DIM
    if d < r * 0.30:                # central core
        return CORE
    return BG

SIZES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}

for dpi, s in SIZES.items():
    base = f"/root/nexus/app/src/main/res/mipmap-{dpi}"
    write_png(f"{base}/ic_launcher.png", s, s, lambda x, y, s=s: nexus_pixel(x, y, s))
    write_png(f"{base}/ic_launcher_round.png", s, s, lambda x, y, s=s: nexus_pixel(x, y, s))

print("icons generated")
