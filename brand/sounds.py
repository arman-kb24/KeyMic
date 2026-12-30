#!/usr/bin/env python3
"""Draw the two short sounds of the key: rising when it starts to listen, falling when it stops.   brand/sounds.py"""
import math, struct, wave
from pathlib import Path
OUT = Path(__file__).resolve().parent.parent / "android/app/src/main/res/raw"; R = 48000
for name, notes in (("on", (659.26, 987.77)), ("off", (880.0, 587.33))):
    n = int(R * 0.21); x = [0.0] * n
    for k, f in enumerate(notes):
        a = int(R * 0.065 * k)
        for i in range(a, n):
            t = (i - a) / R; env = min(1, t / 0.004) * math.exp(-t * 26)
            x[i] += env * (math.sin(2 * math.pi * f * t) + 0.18 * math.sin(4 * math.pi * f * t))
    top = max(map(abs, x)); fade = int(R * 0.02)
    x = [v / top * 0.42 * min(1, (n - i) / fade) for i, v in enumerate(x)]
    with wave.open(str(OUT / f"{name}.wav"), "wb") as w: w.setnchannels(1); w.setsampwidth(2); w.setframerate(R); w.writeframes(b"".join(struct.pack("<h", int(v * 32767)) for v in x))
