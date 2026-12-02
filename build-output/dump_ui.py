import re
import sys

path = sys.argv[1]
s = open(path, encoding="utf-8", errors="replace").read()
pat = re.compile(r'text="([^"]*)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"')
for m in pat.finditer(s):
    t = m.group(1).strip()
    if not t:
        continue
    x1, y1, x2, y2 = (int(m.group(i)) for i in range(2, 6))
    print(f"{t}  cx={(x1+x2)//2} cy={(y1+y2)//2}  box=({x1},{y1})-({x2},{y2})")
