from PIL import Image
import sys

im = Image.open(sys.argv[1]).convert('RGB')
w, h = im.size
px = im.load()

# Menu panel bg = 0xEB1B2430 -> alpha-blended on light bg: 0.92*(27,36,48)+0.08*(255,255,255) ~ (45,53,65)
# Accept small tolerance. Also the pet sprite has dark blue/purple body tones, and the wallpaper is light.
PANEL_R, PANEL_G, PANEL_B = 27, 36, 48
def is_panel(x, y):
    r, g, b = px[x, y]
    return (abs(r - PANEL_R) < 28 and abs(g - PANEL_G) < 28 and abs(b - PANEL_B) < 28)

# count panel pixels per row
rows = []
for y in range(h):
    n = sum(1 for x in range(0, w, 2) if is_panel(x, y))
    rows.append(n)

bands = []
s = None
for y, n in enumerate(rows):
    on = n > w // 4
    if on and s is None:
        s = y
    elif not on and s is not None:
        if y - s > 200:
            bands.append((s, y))
        s = None
if s is not None:
    bands.append((s, h))
print('panel bands:', bands)

if bands:
    y0, y1 = max(bands, key=lambda b: b[1] - b[0])
    xs = [x for x in range(w) for yy in range(y0, min(y1, y0 + 50)) if is_panel(x, yy)]
    if xs:
        xl, xr = min(xs), max(xs)
        print('panel x', xl, xr, 'w', xr - xl + 1)
        # light text rows within panel
        textrows = []
        for y in range(y0, y1):
            n = sum(1 for x in range(xl, xr, 2) if sum(px[x, y][:3]) > 550)
            textrows.append((y, n))
        tb = []
        s = None
        for y, n in textrows:
            if n > 15 and s is None:
                s = y
            elif n <= 15 and s is not None:
                tb.append((s, y - 1))
                s = None
        if s is not None:
            tb.append((s, y1))
        for i, (a, b) in enumerate(tb):
            print(f'row {i}: y {a}..{b} mid={(a+b)//2} h={b-a}')