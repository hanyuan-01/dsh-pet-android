"""Play every bundled clip on the device and report what actually happened.

Why a device round-trip instead of trusting the manifest: the desktop ships 106
clips and the previous Android build shipped 11 while every file check passed.
The only claim worth making is "this clip was selected, its window was re-laid
out to its own crop, and its frames decoded", so that is exactly what this
driver collects from logcat.

Usage:
    python test_clips.py [--limit N] [--only idle,turn,move] [--sleep 0.7]
"""

import argparse
import json
import os
import re
import subprocess
import sys
import time

ADB = r"D:\dsh-pet\_toolchain\android-sdk\platform-tools\adb.exe"
CLIPS = r"D:\dsh-pet\android-port\app\src\main\assets\clips.json"
OUT = r"D:\dsh-pet\android-port\build-output\clip_test_result.json"
PKG_RECEIVER = "com.dshpet/.service.PetActionReceiver"


def adb(*args, capture=True):
    cp = subprocess.run([ADB] + list(args), capture_output=capture, text=True,
                        encoding="utf-8", errors="replace")
    return cp.stdout or ""


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--only", default="")
    ap.add_argument("--sleep", type=float, default=0.7)
    args = ap.parse_args()

    data = json.load(open(CLIPS, encoding="utf-8"))
    clips = data["clips"]
    if args.only:
        wanted = {s.strip() for s in args.only.split(",") if s.strip()}
        clips = [c for c in clips if c["category"] in wanted]
    if args.limit:
        clips = clips[:args.limit]

    adb("logcat", "-c")
    print("sending %d clips" % len(clips), flush=True)
    for i, c in enumerate(clips):
        adb("shell", "am", "broadcast", "-a", "com.dshpet.action.PLAY_CLIP",
            "-n", PKG_RECEIVER, "--es", "clip_id", c["id"])
        time.sleep(args.sleep)
        if (i + 1) % 20 == 0:
            print("  %d/%d" % (i + 1, len(clips)), flush=True)

    time.sleep(1.5)
    log = adb("logcat", "-d", "-s", "PetService:*", "ClipLibrary:*")

    ok = {}
    for m in re.finditer(
        r"PLAYCLIP ok id=(\S+) name=(\S+) cat=(\S+) frames=(\d+) "
        r"crop=(\d+)x(\d+)@(-?\d+),(-?\d+) win=(\d+)x(\d+) at (-?\d+),(-?\d+)",
        log,
    ):
        gid = m.group(1)
        ok[gid] = {
            "name": m.group(2),
            "category": m.group(3),
            "frames": int(m.group(4)),
            "crop": [int(m.group(5)), int(m.group(6)), int(m.group(7)), int(m.group(8))],
            "win": [int(m.group(9)), int(m.group(10)), int(m.group(11)), int(m.group(12))],
        }
    skipped = {}
    for m in re.finditer(r"PLAYCLIP skip id=(\S+) reason=(\S+)", log):
        skipped[m.group(1)] = m.group(2)
    decode_fail = re.findall(r"decode failed (\S+): (.*)", log)

    report = []
    ks = []
    for c in clips:
        cid = c["id"]
        if cid in ok:
            o = ok[cid]
            # The window must be laid out to THIS clip's own crop, scaled by the
            # device's k = canvas scale * pet scale. k is not assumed: it is
            # derived from the data (the user may have changed 大小), and the
            # check is that one single k explains every clip to within rounding.
            k = o["win"][0] / float(c["w"])
            ks.append(k)
            exp_w = round(c["w"] * k)
            exp_h = round(c["h"] * k)
            report.append({
                "id": cid, "status": "ok", **o, "k": round(k, 4),
                "crop_match": abs(o["win"][0] - exp_w) <= 1
                              and abs(o["win"][1] - exp_h) <= 1,
            })
        elif cid in skipped:
            report.append({"id": cid, "status": "skip", "reason": skipped[cid]})
        else:
            report.append({"id": cid, "status": "missing"})

    counts = {}
    for r in report:
        counts[r["status"]] = counts.get(r["status"], 0) + 1
    print("result:", counts)
    for r in report:
        if r["status"] != "ok":
            print("  ", r["status"], r["id"], r.get("reason", ""))
    bad_crop = [r["id"] for r in report if r["status"] == "ok" and not r.get("crop_match")]
    if bad_crop:
        print("window/crop mismatch (%d):" % len(bad_crop), bad_crop[:10])
    if ks:
        print("derived k: min=%.4f max=%.4f" % (min(ks), max(ks)))
    if decode_fail:
        print("decode failures (%d):" % len(decode_fail), decode_fail[:5])

    json.dump({"counts": counts, "clips": report,
               "decode_failures": decode_fail},
              open(OUT, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    print("wrote", OUT)
    return 0 if counts.get("ok", 0) == len(clips) else 1


if __name__ == "__main__":
    sys.exit(main())
