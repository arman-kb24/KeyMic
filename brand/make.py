#!/usr/bin/env python3
"""KeyMic's mark in every icon file, from this one folder.   brand/make.py  |  brand/make.py --check

The mark is the product: a keyboard's body whose top edge swells up into a tab, and the microphone stands in the tab.
Drawn on Android's 108 field, all of it inside the circle of 33 around the middle that no launcher cuts."""
import json, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
C = json.loads((ROOT / "brand/brand.json").read_text())["colors"]
# the keyboard's body with its swell, one unbroken line
BODY = ("M33,62 C37,62 39.5,60 39.5,56 L39.5,42 C39.5,34 45.5,28.5 54,28.5 C62.5,28.5 68.5,34 68.5,42 L68.5,56 "
        "C68.5,60 71,62 75,62 C77.5,62 79,63.5 79,66 L79,69 C79,73.5 75.5,76 71.5,76 L36.5,76 C32.5,76 29,73.5 29,69 L29,66 C29,63.5 30.5,62 33,62 Z")
MIC = "M54,51.5c2.6,0 4.6,-2.1 4.6,-4.6v-7.3c0,-2.6 -2,-4.6 -4.6,-4.6s-4.6,2 -4.6,4.6v7.3C49.4,49.4 51.4,51.5 54,51.5z"
CUP = "M45.8,46.4c0,4.6 3.7,8.2 8.2,8.2s8.2,-3.6 8.2,-8.2 M54,54.8 V59"
KEYS = "".join(f"M{x},{66.6}h4.2v3.6h-4.2z" for x in (37.4, 45.0, 58.8, 66.4)) + "M52,66.6h4v3.6h-4z"
HEAD = '<?xml version="1.0" encoding="utf-8"?>\n<!-- provenance: package com.android.application (written by brand/make.py) -->\n'
NS = 'xmlns:android="http://schemas.android.com/apk/res/android"'
V = f'<vector {NS} android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">\n'


def mark(body, ink):
    fill = lambda d, c: f'    <path android:fillColor="{c}" android:pathData="{d}"/>\n'
    cup = f'    <path android:strokeColor="{ink}" android:strokeWidth="2.6" android:strokeLineCap="round" android:fillColor="#00000000" android:pathData="{CUP}"/>\n'
    return fill(BODY, body) + fill(MIC, ink) + cup + fill(KEYS, ink)


def mono():  # one tint only: the microphone and the keys are cut out of the body
    cut = f'    <path android:fillColor="#FFFFFF" android:fillType="evenOdd" android:pathData="{BODY} {MIC} {KEYS}"/>\n'
    return cut


R = "android/app/src/main/res/"
FILES = {
    R + "drawable/ic_bg.xml": HEAD + V + f'    <path android:fillColor="{C["ground"]}" android:pathData="M0,0h108v108h-108z"/>\n</vector>\n',
    R + "drawable/ic_fg.xml": HEAD + V + mark(C["body"], C["key"]) + "</vector>\n",
    R + "drawable/ic_mono.xml": HEAD + V + mono() + "</vector>\n",
    R + "mipmap-anydpi-v26/ic_launcher.xml": HEAD + f'<adaptive-icon {NS}>\n    <background android:drawable="@drawable/ic_bg" />\n    <foreground android:drawable="@drawable/ic_fg" />\n    <monochrome android:drawable="@drawable/ic_mono" />\n</adaptive-icon>\n',
}
if "--check" in sys.argv:
    bad = [f for f, t in FILES.items() if not (ROOT / f).is_file() or (ROOT / f).read_text() != t]
    print("not today's drawing: " + ", ".join(bad) if bad else "icons current"); sys.exit(bool(bad))
for f, t in FILES.items():
    (ROOT / f).parent.mkdir(parents=True, exist_ok=True); (ROOT / f).write_text(t)
svg = f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108"><path fill="{C["ground"]}" d="M0,0h108v108h-108z"/><path fill="{C["body"]}" d="{BODY}"/><path fill="{C["key"]}" d="{MIC}{KEYS}"/><path fill="none" stroke="{C["key"]}" stroke-width="2.6" stroke-linecap="round" d="{CUP}"/></svg>'
(ROOT / "brand/icon.svg").write_text(svg)
