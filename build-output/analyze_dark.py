from PIL import Image
import sys

im = Image.open(sys.argv[1]).convert('RGB')
w, h = im.size
px = im.load()

# Dark menu panel 0xEB1B2430 on light wallpaper. Find dominant dark region.
# Scan: pixels where the color is close to (27,36,48) with alpha overlaid -> panel bg ~ (27,36,48) blended.
darks = []
for y in range(0, h, 2):
    cnt = 0
    for x in range(0, w, 2):
        r, g, b = px[x, y]
        if r < 120 and g < 120 and b < 130 and abs(r - g) < 40:
            cnt += 1
    darks.append((y, cnt))
bands = []
start = None
for y, cnt in darks:
    on = cnt > (w // 6)
    if on and start is None:
        start = y
    elif not on and start is not None:
        if y - start > 100:
            bands.append((start, y))
        start = None
if start is not None:
    bands.append((start, h))
print('dark bands:', bands)

# For the widest band, get x extent and text rows (light text on dark)
if bands:
    y0, y1 = max(bands, key=lambda b: b[1] - b[0])
    rows_dark = [c for y, c in darks if y0 <= y <= y1]
    xs = []
    for y in range(y0, y1, 2):
        for x in range(0, w, 2):
            r, g, b = px[x, y]
            if abs(r - 27) < 40 and abs(g - 36) < 40 and abs(b - 48) < 45:
                xs.append(x)
    if xs:
        print('panel x', min(xs), max(xs), 'w', max(xs) - min(xs))
        xl, xr = min(xs), max(xs)
        # light text rows
        tr = []
        for y in range(y0, y1):
            n = sum(1 for x in range(xl, xr, 2) if sum(px[x, y][:3]) > 450)
            tr.append((y, n))
        db = []
        s = None
        for y, n in tr:
            if n > 20 and s is None:
                s = y
            elif n <= 20 and s is not None:
                db.append((s, y))
                s = None
        if s is not None:
            db.append((s, y1))
        for i, (a, b) in enumerate(db):
            print(f'textrow {i}: y {a}..{b} h={b - a} midpoint={ (a + b) // 2 }')