"""Capture two device screenshots as raw PNG and diff the pet's window rect.

PowerShell's `>` redirect mangles binary output (UnidentifiedImageError), so the
capture must go through subprocess stdout captured in Python.
"""

import json
import re
import subprocess
import sys

from PIL import Image, ImageChops

ADB = r"D:\dsh-pet\_toolchain\android-sdk\platform-tools\adb.exe"
BASE = r"D:\dsh-pet\android-port\build-output"


def adb(*a):
    return subprocess.run([ADB] + list(a), capture_output=True).stdout


def shot(path):
    data = adb("exec-out", "screencap", "-p")
    open(path, "wb").write(data)
    return Image.open(path).convert("RGB")


def main():
    clip = sys.argv[1] if len(sys.argv) > 1 else "idle/待机呼吸休闲"
    adb("logcat", "-c")
    adb("shell", "am", "broadcast", "-a", "com.dshpet.action.PLAY_CLIP",
        "-n", "com.dshpet/.service.PetActionReceiver", "--es", "clip_id", clip)
    import time
    time.sleep(0.5)
    log = adb("logcat", "-d", "-s", "PetService:*").decode("utf-8", "replace")
    m = None
    for line in log.splitlines():
        if "PLAYCLIP ok id=" + clip in line:
            m = re.search(r"win=(\d+)x(\d+) at (-?\d+),(-?\d+)", log)
    if not m:
        print("no PLAYCLIP line for", clip)
        print(log[-800:])
        return
    x, y, w, h = int(m.group(3)), int(m.group(4)), int(m.group(1)), int(m.group(2))

    a = shot(BASE + r"\_s1.png")
    time.sleep(0.30)
    b = shot(BASE + r"\_s2.png")
    ca = a.crop((x, y, x + w, y + h))
    cb = b.crop((x, y, x + w, y + h))
    ca.save(BASE + r"\_crop.png")
    d = ImageChops.difference(ca, cb)
    changed = sum(1 for p in d.convert("L").getdata() if p > 6)
    print("rect", (x, y, w, h))
    print("changed pixels between frames:", changed, "of", w * h)
    px = ca.load()
    for yy in range(0, h, max(1, h // 22)):
        row = ""
        for xx in range(0, w, max(1, w // 46)):
            r, g, bl = px[xx, yy]
            if r + g + bl < 100:
                row += " "
            elif bl > 110 and bl > r + 20:
                row += "@"
            elif r > 150 and g > 140 and bl < 200:
                row += "#"
            else:
                row += "."
        print(row)
    json.dump({"clip": clip, "rect": [x, y, w, h], "changed": changed},
              open(BASE + r"\render_diff.json", "w", encoding="utf-8"),
              ensure_ascii=False, indent=1)


if __name__ == "__main__":
    main()
