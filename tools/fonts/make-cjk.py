#!/usr/bin/env python3
"""Make the Chinese, Japanese and Korean fonts in engine/crates/ink-text/fonts.

Downloads Noto Sans CJK 2.004 from the official repository and removes what the app does not use:
hints, vertical and proportional variants, and characters of other scripts. Needs fontTools.

Usage: make-cjk.py <directory for the downloads>
"""

import hashlib
import pathlib
import sys
import urllib.request

from fontTools import subset
from fontTools.ttLib import TTFont

SOURCE = "https://raw.githubusercontent.com/notofonts/noto-cjk/Sans2.004"
OUT = pathlib.Path(__file__).resolve().parents[2] / "engine/crates/ink-text/fonts"
FONTS = {"sc": "SimplifiedChinese", "jp": "Japanese", "kr": "Korean"}
COMMON = [
    (0x20, 0x7E), (0xA0, 0xFF), (0x2000, 0x206F), (0x20A0, 0x20CF), (0x2100, 0x214F),
    (0x2190, 0x22FF), (0x2460, 0x257F), (0x25A0, 0x26FF), (0x2E80, 0x2FDF), (0x3000, 0x303F),
    (0x3190, 0x31EF), (0x3200, 0x4DBF), (0x4E00, 0x9FFF), (0xF900, 0xFAFF), (0xFE30, 0xFE4F),
    (0xFF00, 0xFFEF), (0x20000, 0x323AF),
]
OWN = {
    "sc": [(0x3100, 0x312F)],
    "jp": [(0x3040, 0x30FF), (0x31F0, 0x31FF), (0x1AFF0, 0x1B16F)],
    "kr": [(0x1100, 0x11FF), (0x3130, 0x318F), (0xA960, 0xA97F), (0xAC00, 0xD7FF)],
}

cache = pathlib.Path(sys.argv[1])
cache.mkdir(parents=True, exist_ok=True)
sha = lambda path: hashlib.sha256(path.read_bytes()).hexdigest()
for name, url in [("LICENSE", f"{SOURCE}/LICENSE")] + [
    (f"NotoSansCJK{s}-Regular.otf", f"{SOURCE}/Sans/OTF/{folder}/NotoSansCJK{s}-Regular.otf")
    for s, folder in FONTS.items()
]:
    if not (cache / name).exists():
        urllib.request.urlretrieve(url, cache / name)
# Symbols the emoji font has must look the same whether or not a CJK font is loaded
emoji = set(TTFont(OUT / "NotoEmoji-Regular.ttf").getBestCmap()) - set(range(0x100))
for script in FONTS:
    options = subset.Options()
    options.hinting = False
    options.layout_features = ["ccmp", "kern", "liga", "calt", "mark", "mkmk", "ljmo", "vjmo", "tjmo"]
    options.name_IDs = ["*"]
    options.name_languages = [0x409]
    options.notdef_outline = True
    source = cache / f"NotoSansCJK{script}-Regular.otf"
    font = subset.load_font(str(source), options)
    if script == "sc":
        for i in (0, 7, 13, 14):
            print("name", i, font["name"].getDebugName(i))
    covered = font.getBestCmap()
    wanted = [c for a, b in COMMON + OWN[script] for c in range(a, b + 1) if c in covered and c not in emoji]
    subsetter = subset.Subsetter(options)
    subsetter.populate(unicodes=wanted)
    subsetter.subset(font)
    # Which changes were made, as the licence of modified fonts suggests
    font["name"].setName(f"Subset of {source.name} 2.004, made for Rnote Web", 10, 3, 1, 0x409)
    target = OUT / f"NotoSansCJK{script}-Regular.ttf"
    subset.save_font(font, str(target), options)
    print(target.name, target.stat().st_size, "bytes,", len(wanted), "characters")
    print("  source", sha(source))
    print("  subset", sha(target))
