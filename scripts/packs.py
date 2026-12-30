#!/usr/bin/env python3
"""Write the app's list of language packs (assets/packs.json) from Telegram's published models.   scripts/packs.py

Each pack's languages are read from the head of the model file itself, so a code here is always one the engine accepts.
The address is pinned to one commit and every file has its sha256, so a phone never opens a pack that is not Telegram's."""
import json, struct, urllib.request, zlib
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
REPO = "TelegramMessenger/TinyASR"; OUT = Path(__file__).resolve().parent.parent / "android/app/src/main/assets/packs.json"
get = lambda u, **h: urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": "keymic-packs", **h}), timeout=60).read()  # noqa: E731
sha = json.loads(get(f"https://huggingface.co/api/models/{REPO}"))["sha"]
tree = json.loads(get(f"https://huggingface.co/api/models/{REPO}/tree/{sha}/models"))
base = f"https://huggingface.co/{REPO}/resolve/{sha}/models/"


def langs(name):
    b = zlib.decompressobj(31).decompress(get(base + name, Range="bytes=0-65535")); p = 4; cfg = {}; txt = {}
    assert b[:3] == b"TZF" and b[3] >= 51, (name, b[:4])
    def u32():
        nonlocal p; p += 4; return struct.unpack_from("<I", b, p - 4)[0]
    def s():
        nonlocal p; n = struct.unpack_from("<H", b, p)[0]; p += 2 + n; return b[p - n:p].decode()
    for _ in range(u32()): k = s(); cfg[k] = u32()
    for _ in range(u32()): k = s(); txt[k] = s()
    return [txt[f"lang.{i}"] for i in range(cfg["n_langs"])]


files = [f for f in tree if f["path"].endswith(".tzf.gz")]
with ThreadPoolExecutor(6) as ex: found = list(ex.map(lambda f: langs(f["path"].split("/")[-1]), files))
packs = [{"id": f["path"].split("/")[-1][:-7], "size": f["size"], "sha256": f["lfs"]["oid"], "langs": l} for f, l in zip(files, found)]
OUT.write_text(json.dumps({"base": base, "packs": packs}, separators=(",", ":")) + "\n")
print(len(packs), "packs", len({x for p in packs for x in p["langs"]}), "languages", sum(p["size"] for p in packs) // 10**6, "MB")
for p in packs: print(p["id"], p["langs"])
