#!/usr/bin/env python3
"""Copy the pen sounds of upstream as mono files, which halves their size.

Usage: make-sounds.py <upstream sounds directory> <output directory>
Needs only the standard library.
"""

import array
import pathlib
import sys
import wave

source, target = map(pathlib.Path, sys.argv[1:3])
target.mkdir(parents=True, exist_ok=True)
for path in sorted(source.glob("*/*.wav")):
    if path.parent.name == "originals":
        continue
    with wave.open(str(path)) as reader:
        channels, width, rate, count = reader.getparams()[:4]
        samples = array.array("h", reader.readframes(count))
    if width != 2:
        sys.exit(f"{path}: expected 16 bit")
    if channels == 2:
        samples = array.array("h", ((a + b) // 2 for a, b in zip(samples[::2], samples[1::2])))
    with wave.open(str(target / path.name), "wb") as writer:
        writer.setparams((1, 2, rate, len(samples), "NONE", "not compressed"))
        writer.writeframes(samples.tobytes())
