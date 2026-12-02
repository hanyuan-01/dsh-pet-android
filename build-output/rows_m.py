# -*- coding: utf-8 -*-
"""Profile menu panel row geometry from a screenshot.

Rows are height 125 px at this emulator's density (scroll region starts at
panel top + 6dp padding → every action row is dp(10)+text+dp(10) ≈ 125 px of
pitch with separators adding ~62 px). This script slices the panel into
candidate rows and reports, per row, the count of light pixels and their band
midpoint, so a caller can pick the exact row to tap.

Usage: rows_m.py <image> <panel_x> <panel_y> <panel_w> <panel_h> <start_row_px> <pitch>
"""
import sys
from PIL import Image

path = sys.argv[1]
PX, PY, PW, PH = int(sys.argv[2]), int(sys.argv[3]), int(sys.argv[4]), int(sys.argv[5])
start = int(sys.argv[6]) if len(sys.argv) > 6 else 0
pitch = int(sys.argv[7]) if len(sys.argv) > 7 else 125

im = Image.open(path).convert("RGB")
W, H = im.size
X0 = max(0, PX)
Y0 = max(0, PY)
X1 = min(W, PX + PW)
Y1 = min(H, PY + PH)
px = im.load()

print("image %dx%d  panel x=%d y=%d w=%d h=%d  rows pitch=%d start=%d" % (W, H, PX, PY, PW, PH, pitch, start))
for i in range(0, (Y1 - Y0) // pitch + 1):
    y0 = Y0 + start + i * pitch
    y1 = min(Y1, y0 + pitch - 1)
    if y1 <= y0:
        break
    light = 0
    mid_acc = 0
    mid_cnt = 0
    for y in range(y0, y1 + 1):
        for x in range(X0, X1):
            r, g, b = px[x, y]
            if r > 190 and g > 190 and b > 190:
                light += 1
                mid_acc += y
                mid_cnt += 1
    if light > 0:
        print("  row %2d: y %d..%d  light=%d  text_mid=%.0f" % (i, y0, y1, light, mid_acc / mid_cnt))
    else:
        print("  row %2d: y %d..%d  light=%d" % (i, y0, y1, light))