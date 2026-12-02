from PIL import Image
import sys

im = Image.open(sys.argv[1]).convert('RGB')
w, h = im.size
px = im.load()
for y in range(860, 2160, 20):
    row = ''.join('#' if sum(px[x, y]) < 220 else '.' for x in range(220, 1080, 40))
    print(f'{y}: {row}  {px[300, y]} {px[640, y]} {px[1000, y]}')