from PIL import Image
import sys

im = Image.open(sys.argv[1]).convert('RGB')
w, h = im.size
px = im.load()

if len(sys.argv) >= 5:
    x0, y0, x1, y1 = int(sys.argv[2]), int(sys.argv[3]), int(sys.argv[4]), int(sys.argv[5])
else:
    x0, y0, x1, y1 = 216, 860, 1080, 2150
x1 = min(x1, w)
y1 = min(y1, h)

rows = []
for y in range(y0, y1):
    n = 0
    for x in range(x0, x1, 2):
        r, g, b = px[x, y]
        if r > 200 and g > 200 and b > 200:
            n += 1
    rows.append((y, n))

bands = []
s = None
for y, n in rows:
    if n > 0 and s is None:
        s = y
    elif n == 0 and s is not None:
        if y - s > 2:
            bands.append((s, y - 1))
        s = None
if s is not None:
    bands.append((s, y1 - 1))

print(f'light text bands ({len(bands)}) in region {x0},{y0}-{x1},{y1}:')
for i, (a, b) in enumerate(bands):
    mid = (a + b) // 2
    print(f'  row{i}: y {a}..{b} mid={mid} h={b - a + 1}')