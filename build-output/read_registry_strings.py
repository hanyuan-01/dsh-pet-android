# -*- coding: utf-8 -*-
"""Load pet.context_menus.registry's code object and dump its strings as UTF-8.

The dis2/*.txt dumps were produced through a GBK console, so their Chinese is
mojibake. The .pyc in _extract/pyc3 holds the original str objects, so decode
from there instead of trusting the dump text.
"""
import io
import marshal
import sys

src = r'D:\dsh-pet\_extract\pyc3\pet.context_menus.registry.pyc'
out = r'D:\dsh-pet\android-port\build-output\registry_strings.txt'

data = io.open(src, 'rb').read()
# skip the 16-byte pyc header (magic, flags, mtime, size)
code = marshal.loads(data[16:])

seen = []
def walk(co, depth=0):
    if depth > 6:
        return
    for c in co.co_consts:
        if isinstance(c, str):
            seen.append(c)
        elif hasattr(c, 'co_consts'):
            walk(c, depth + 1)
        elif isinstance(c, tuple):
            for t in c:
                if isinstance(t, str):
                    seen.append(t)

walk(code)
io.open(out, 'w', encoding='utf-8').write("\n".join(seen))
print("strings:", len(seen))
