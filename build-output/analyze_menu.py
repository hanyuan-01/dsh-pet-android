from PIL import Image
import sys

im = Image.open(sys.argv[1]).convert('RGB')
w, h = im.size
px = im.load()

# Menu panel color is 0xF2FFFFFF (~242,255,255). Find all pixels close to it.
PANEL = (242, 255, 255)
rows = []
for y in range(0, h, 2):
    cnt = 0
    for x in range(0, w, 2):
        r, g, b = px[x, y]
        if abs(r - PANEL[0]) <= 14 and abs(g - PANEL[1]) <= 14 and abs(b - PANEL[2]) <= 14:
            cnt += 1
    rows.append((y, cnt))

# find contiguous vertical bands with many panel pixels
bands = []
start = None
prev = 0
for y, cnt in rows:
    on = cnt > (w // 4)
    if on and start is None:
        start = y
    elif not on and start is not None:
        bands.append((start, y, max(c for _, c in rows[start // 2:y // 2])))
        start = None
if start is not None:
    bands.append((start, h, max(c for _, c in rows[start // 2:])))

for b in bands:
    print(f'band y {b[0]}..{b[1]} maxcol={b[2]}')

# For the main band (largest), find x extents at each y and rows of text
if bands:
    y0, y1, _ = max(bands, key=lambda b: b[1] - b[0])
    print(f'main band {y0}..{y1}')
    # panel x extent at mid
    xs = [x for x in range(0, w, 2) for y in range(y0, y1, 2) if abs(px[x, y][0] - 242) <= 14 and abs(px[x, y][1] - 255) <= 14 and abs(px[x, y][2] - 255) <= 14]
    if xs:
        print('panel x extent', min(xs), max(xs), 'width', max(xs) - min(xs))
    # text rows = rows with many dark pixels within the panel x range
    xl, xr = min(xs), max(xs)
    dark_rows = []
    for y in range(y0, y1):
        d = sum(1 for x in range(xl, xr, 3) if sum(px[x, y][:3]) < 120)
        dark_rows.append((y, d))
    # group into bands
    db = []
    s = None
    for y, d in dark_rows:
        if d > 10 and s is None:
            s = y
        elif d <= 10 and s is not None:
            db.append((s, y))
            s = None
    if s is not None:
        db.append((s, y1))
    for i, (a, b) in enumerate(db):
        print(f'textrow {i}: y {a}..{b} h={b - a}')