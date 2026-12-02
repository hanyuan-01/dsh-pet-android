import re, sys
xml = open(sys.argv[1], encoding='utf-8').read()
nodes = re.findall(r'<node[^>]*text="([^"]*)"[^>]*class="([^"]*)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
for t, c, x0, y0, x1, y1 in nodes:
    x0, y0, x1, y1 = map(int, (x0, y0, x1, y1))
    if t.strip():
        print(f'{t!r:34} {c.split(".")[-1]:16} [{x0},{y0}][{x1},{y1}]')