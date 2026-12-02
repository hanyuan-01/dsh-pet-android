# -*- coding: utf-8 -*-
"""Benchmark WebP encoder settings on a sample frame to find a practical speed/quality point."""
import io
import os
import time

from PIL import Image

SRC = os.path.join(
    r"D:\dsh-pet\dsh-pet-standalone-webm-chat\_internal\assets\characters"
    r"\shenshen\frameseq\idle",
    "\u5f85\u673a\u547c\u5438\u4f11\u95f2.gdeb965d05a85",
    "f_0001.webp",
)

im = Image.open(SRC).convert("RGBA")
print("size", im.size)

for lossless, q, m in [(True, 100, 6), (True, 100, 4), (False, 88, 6), (False, 88, 4), (False, 88, 2)]:
    t = time.time()
    buf = io.BytesIO()
    im.save(buf, "WEBP", lossless=lossless, quality=q, method=m)
    dt = time.time() - t
    print("lossless=%s q=%s method=%s: %.2fs %d bytes" % (lossless, q, m, dt, len(buf.getvalue())))
