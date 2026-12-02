from PIL import Image
import sys

im = Image.open(sys.argv[1]).convert('RGB')
w, h = im.size
px = im.load()
x0, y0, x1, y1 = int(sys.argv[2]), int(sys.argv[3]), int(sys.argv[4]), int(sys.argv[5])
x1 = min(x1, w); y1 = min(y1, h)
col_mid = (x0 + x1) // 2  # sample a narrow vertical strip at the text start

rows = []
for y in range(y0, y1):
    n = 0
    for x in range(x0, x1, 1):
        r, g, b = px[x, y]
        if r > 200 and g > 200 and b > 200:
            n += 1
    rows.append((y, n))

bands = []
s = None
for y, n in rows:
    if n > 3 and s is None:
        s = y
    elif n <= 3 and s is not None:
        if y - s > 1:
            bands.append((s, y - 1))
        s = None
if s is not None:
    bands.append((s, y1 - 1))

print(f'text bands ({len(bands)}):')
for i, (a, b) in enumerate(bands):
    print(f'  row{i}: y {a}..{b} mid={(a + b) // 2} h={b - a + 1}')