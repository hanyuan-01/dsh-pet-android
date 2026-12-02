# -*- coding: utf-8 -*-
"""Convert the desktop pet's lossless WebP frame sequences into Android assets.

Source (read-only):
  <src>/characters/shenshen/frameseq/<category>/<clip>.g<hash>/f_0001..f_0242.webp
Each frame is 640x360 RGBA lossless WebP; f_0242 duplicates f_0001 (loop aid).

Output:
  <port>/app/src/main/assets/pet/<clip_id>/f_0001..f_0241.webp
  <port>/app/src/main/assets/pet/clips.json
  <port>/app/src/main/assets/sounds/...

The pet is drawn on a phone at roughly 0.7x of the 640x360 canvas, so frames are
stored at 0.8x of the alpha union bbox: still above the on-screen pixel size at
the default scale, but ~35% smaller than a full-resolution crop.
"""

import json
import multiprocessing as mp
import os
import shutil
import struct
import sys
import time

import numpy as np
from PIL import Image

SRC = r"D:\dsh-pet\dsh-pet-standalone-webm-chat\_internal\assets"
FRAMESEQ = os.path.join(SRC, "characters", "shenshen", "frameseq")
SOUNDS_SRC = os.path.join(SRC, "sounds")

PORT = r"D:\dsh-pet\android-port"
ASSETS = os.path.join(PORT, "app", "src", "main", "assets")
PET_OUT = os.path.join(ASSETS, "pet")
SOUNDS_OUT = os.path.join(ASSETS, "sounds")

SRC_W, SRC_H = 640, 360
FPS = 24
FRAMES = 241
ALPHA_T = 8
PAD = 6
OUT_SCALE = 0.8
QUALITY = 82
METHOD = 6

CLIPS = [
    ("click_proud", "click", "\u70b9\u51fb\u56de\u5e94-\u50b2\u5a07\u751f\u6c14.g6b7176b98408"),
    ("click_wave", "click", "\u70b9\u51fb\u56de\u5e94-\u5143\u6c14\u6325\u624b.g48cd729ccdcf"),
    ("click_shy", "click", "\u70b9\u51fb\u56de\u5e94-\u5bb3\u7f9e\u60ca\u8bb6.ga04968bbc46d"),
    ("click_joy", "click", "\u70b9\u51fb\u56de\u5e94-\u5f00\u5fc3\u8dc3\u52a8.g86dcb0c3dd7b"),
    ("click_tickle", "click", "\u70b9\u51fb\u56de\u5e94-\u6320\u75d2\u54af\u54af\u7b11.gf228279219f4"),
    ("drag", "drag", "\u88ab\u9f20\u6807\u62d6\u62fd\u60ac\u7a7a\u53cd\u9988.g31373a860266"),
    ("idle", "idle", "\u5f85\u673a\u547c\u5438\u4f11\u95f2.gdeb965d05a85"),
    ("run_left", "move", "\u5de6\u8f6c\u5954\u8dd1.g79882aedd7b7"),
    ("float_step", "move", "\u6f02\u6d6e\u8e0f\u6b65.g7dee1c14672f"),
    ("crab_walk", "move", "\u8783\u87f9\u8d70\u8def.g5696b0878be3"),
    ("look_around", "turn", "\u4e1c\u5f20\u897f\u671b.ga20ed02ccc5e"),
]


def frame_path(clip_dir, i):
    return os.path.join(clip_dir, "f_%04d.webp" % i)


def clip_dir_for(category, dirname):
    """Resolve a clip directory: frameseq/<category>/<dirname>."""
    return os.path.join(FRAMESEQ, category, dirname)


def union_bbox():
    """Union alpha bbox across every clip, sampled every 4th frame then verified."""
    x0 = y0 = 10 ** 9
    x1 = y1 = -1
    for _cid, _cat, dirname in CLIPS:
        d = clip_dir_for(_cat, dirname)
        for i in range(1, FRAMES + 1, 4):
            p = frame_path(d, i)
            if not os.path.exists(p):
                continue
            a = np.array(Image.open(p).convert("RGBA"))[:, :, 3]
            ys, xs = np.nonzero(a > ALPHA_T)
            if xs.size == 0:
                continue
            x0 = min(x0, int(xs.min())); x1 = max(x1, int(xs.max()))
            y0 = min(y0, int(ys.min())); y1 = max(y1, int(ys.max()))
    return x0, y0, x1 + 1, y1 + 1


def verify_bbox(rect):
    """Make sure no visible pixel of any clip falls outside the rect."""
    cx0, cy0, cx1, cy1 = rect
    lost = 0
    for _cid, _cat, dirname in CLIPS:
        d = clip_dir_for(_cat, dirname)
        for i in range(1, FRAMES + 1, 3):
            p = frame_path(d, i)
            if not os.path.exists(p):
                continue
            a = np.array(Image.open(p).convert("RGBA"))[:, :, 3]
            ys, xs = np.nonzero(a > ALPHA_T)
            if xs.size == 0:
                continue
            if xs.min() < cx0 or ys.min() < cy0 or xs.max() >= cx1 or ys.max() >= cy1:
                lost += 1
    return lost


def encode_one(job):
    src, dst, rect, size = job
    try:
        im = Image.open(src).convert("RGBA").crop(rect)
        if size:
            im = im.resize(size, Image.LANCZOS)
        im.save(dst, "WEBP", quality=QUALITY, method=METHOD)
        return os.path.getsize(dst)
    except Exception as e:  # noqa: BLE001
        return -1


def main():
    t0 = time.time()
    if not os.path.isdir(FRAMESEQ):
        print("missing source", FRAMESEQ); return 2

    bx0, by0, bx1, by1 = union_bbox()
    if bx1 <= bx0 or by1 <= by0:
        print("ERROR: union bbox is empty — no frames found under", FRAMESEQ)
        return 3
    rect = (max(0, bx0 - PAD), max(0, by0 - PAD),
            min(SRC_W, bx1 + PAD), min(SRC_H, by1 + PAD))
    cw, ch = rect[2] - rect[0], rect[3] - rect[1]
    print("union bbox", (bx0, by0, bx1, by1), "-> crop", rect, "%dx%d" % (cw, ch))
    lost = verify_bbox(rect)
    print("frames with pixels outside crop:", lost)

    out_w = int(round(cw * OUT_SCALE)) & ~1
    out_h = int(round(ch * OUT_SCALE)) & ~1
    print("output frame size %dx%d" % (out_w, out_h))

    jobs = []
    for cid, _cat, dirname in CLIPS:
        d = clip_dir_for(_cat, dirname)
        od = os.path.join(PET_OUT, cid)
        os.makedirs(od, exist_ok=True)
        for i in range(1, FRAMES + 1):
            jobs.append((frame_path(d, i), os.path.join(od, "f_%04d.webp" % i),
                         rect, (out_w, out_h)))
    print("encoding", len(jobs), "frames with", min(16, (os.cpu_count() or 4)), "workers")

    workers = min(16, os.cpu_count() or 4)
    done = 0
    total = 0
    with mp.Pool(workers) as pool:
        for size in pool.imap_unordered(encode_one, jobs, chunksize=8):
            done += 1
            if size > 0:
                total += size
            if done % 250 == 0:
                print("  %d/%d  %.1f MB  %.0fs" % (done, len(jobs), total / 1e6, time.time() - t0))

    meta = {
        "canvas": {"x": rect[0], "y": rect[1], "w": out_w, "h": out_h,
                   "srcW": SRC_W, "srcH": SRC_H},
        "fps": FPS,
        "clips": [
            {"id": cid, "category": cat, "label": dirname.split(".")[0],
             "frames": FRAMES, "dir": cid}
            for cid, cat, dirname in CLIPS
        ],
    }
    with open(os.path.join(PET_OUT, "clips.json"), "w", encoding="utf-8") as f:
        json.dump(meta, f, ensure_ascii=False, indent=2)

    copy_sounds()

    print("done: %d frames, %.1f MB, %.0fs" % (done, total / 1e6, time.time() - t0))
    return 0


def copy_sounds():
    os.makedirs(os.path.join(SOUNDS_OUT, "agent"), exist_ok=True)
    os.makedirs(os.path.join(SOUNDS_OUT, "duck"), exist_ok=True)
    pairs = [
        ("click.wav", "click.wav"),
        (os.path.join("agent", "start.wav"), os.path.join("agent", "start.wav")),
        (os.path.join("agent", "done.wav"), os.path.join("agent", "done.wav")),
        (os.path.join("agent", "error.wav"), os.path.join("agent", "error.wav")),
        (os.path.join("duck", "Ya1.mp3"), os.path.join("duck", "Ya1.mp3")),
        (os.path.join("duck", "Ya2.mp3"), os.path.join("duck", "Ya2.mp3")),
    ]
    for rel, dst in pairs:
        s = os.path.join(SOUNDS_SRC, rel)
        if os.path.exists(s):
            shutil.copy2(s, os.path.join(SOUNDS_OUT, dst))
    print("sounds copied")


if __name__ == "__main__":
    sys.exit(main())
