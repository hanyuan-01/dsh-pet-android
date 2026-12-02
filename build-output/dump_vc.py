# -*- coding: utf-8 -*-
"""Dump the code objects of pet.voice_chime with source-ish detail (names only)."""
import io, marshal, dis, sys

src = r'D:\dsh-pet\_extract\pyc3\pet.voice_chime.pyc'
out = r'D:\dsh-pet\android-port\build-output\vc_funcs.txt'

data = io.open(src, 'rb').read()
code = marshal.loads(data[16:])

lines = []
def walk(co, depth=0):
    lines.append("%s=== %s" % ("  " * depth, co.co_name))
    for c in co.co_consts:
        if isinstance(c, str) and len(c) < 200:
            lines.append("%s  S=%r" % ("  " * depth, c))
        elif isinstance(c, tuple):
            for t in c:
                if isinstance(t, str) and len(t) < 120:
                    lines.append("%s  T=%r" % ("  " * depth, t))
    for c in co.co_consts:
        if hasattr(c, 'co_consts'):
            walk(c, depth + 1)

walk(code)
io.open(out, 'w', encoding='utf-8').write("\n".join(lines))
print("lines:", len(lines))
