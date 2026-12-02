"""Per-clip render proof: the pet is visible on screen AND its frames advance.

Selection alone (`PLAYCLIP ok`) does not prove a bitmap reached the screen, so for
every clip this captures two screenshots ~300 ms apart, crops the pet window rect
reported by the service, and requires:
  - visible  : enough pixels differ from the window's dominant background colour
  - animated : enough pixels change between the two shots
Anything covering the screen (a system dialog, a permission prompt) invalidates the
measurement, so the driver forces HOME first and reports the resumed activity.
"""

import argparse
import json
import re
import subprocess
import sys
import time

from PIL import Image, ImageChops

ADB = r"D:\dsh-pet\_toolchain\android-sdk\platform-tools\adb.exe"
BASE = r"D:\dsh-pet\android-port\build-output"
CLIPS = r"D:\dsh-pet\android-port\app\src\main\assets\clips.json"
OUT = BASE + r"\render_check.json"
RECEIVER = "com.dshpet/.service.PetActionReceiver"


def adb(*a):
    return subprocess.run([ADB] + list(a), capture_output=True).stdout


def shot(path):
    open(path, "wb").write(adb("exec-out", "screencap", "-p"))
    return Image.open(path).convert("RGB")


def resumed():
    out = adb("shell", "dumpsys", "activity", "activities").decode("utf-8", "replace")
    for line in out.splitlines():
        if "mResumedActivity" in line:
            return line.split()[2] if len(line.split()) > 2 else line.strip()
    return "?"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--only", default="")
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--min-visible", type=float, default=0.01)
    ap.add_argument("--min-changed", type=int, default=50)
    args = ap.parse_args()

    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    time.sleep(1.2)
    where = resumed()
    print("resumed:", where)

    data = json.load(open(CLIPS, encoding="utf-8"))
    clips = data["clips"]
    if args.only:
        want = {s.strip() for s in args.only.split(",") if s.strip()}
        clips = [c for c in clips if c["category"] in want]
    if args.limit:
        clips = clips[:args.limit]

    results = []
    for c in clips:
        cid = c["id"]
        adb("logcat", "-c")
        adb("shell", "am", "broadcast", "-a", "com.dshpet.action.PLAY_CLIP",
            "-n", RECEIVER, "--es", "clip_id", cid)
        time.sleep(0.45)
        log = adb("logcat", "-d", "-s", "PetService:*").decode("utf-8", "replace")
        if ("PLAYCLIP ok id=" + cid) not in log:
            results.append({"id": cid, "status": "skip"})
            continue
        m = re.search(r"win=(\d+)x(\d+) at (-?\d+),(-?\d+)", log)
        if not m:
            results.append({"id": cid, "status": "no-rect"})
            continue
        x, y, w, h = int(m.group(3)), int(m.group(4)), int(m.group(1)), int(m.group(2))
        box = (max(0, x), max(0, y), min(1080, x + w), min(2280, y + h))
        a = shot(BASE + r"\_s1.png")
        time.sleep(0.30)
        b = shot(BASE + r"\_s2.png")
        ca, cb = a.crop(box), b.crop(box)
        pw = list(ca.getdata())
        from collections import Counter
        bg = Counter(pw).most_common(1)[0][0]
        visible = sum(1 for p in pw if p != bg)
        changed = sum(1 for v in ImageChops.difference(ca, cb).convert("L").getdata() if v > 6)
        ratio = visible / float(len(pw))
        ok = ratio >= args.min_visible and changed >= args.min_changed
        results.append({"id": cid, "status": "pass" if ok else "fail",
                        "rect": list(box), "visible": visible, "changed": changed,
                        "ratio": round(ratio, 4)})
        print("%-30s vis=%.3f chg=%-5d %s" %
              (cid[:30], ratio, changed, "OK" if ok else "<-- FAIL"), flush=True)

    fails = [r for r in results if r["status"] == "fail"]
    skips = [r for r in results if r["status"] == "skip"]
    print("\npass=%d fail=%d skip=%d total=%d" %
          (sum(1 for r in results if r["status"] == "pass"), len(fails), len(skips), len(results)))
    if fails:
        print("failed:", [r["id"] for r in fails][:10])
    json.dump({"resumed": where, "results": results},
              open(OUT, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    print("wrote", OUT)


if __name__ == "__main__":
    main()
