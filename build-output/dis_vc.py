# -*- coding: utf-8 -*-
"""Disassemble specific functions from pet.voice_chime to recover hour->period mapping."""
import io, marshal, dis, sys

src = r'D:\dsh-pet\_extract\pyc3\pet.voice_chime.pyc'
out = r'D:\dsh-pet\android-port\build-output\vc_dis.txt'

data = io.open(src, 'rb').read()
code = marshal.loads(data[16:])

targets = {'build_chime_text', 'build_chime_bubble', 'build_quote', 'chime_text',
           'build_chime_sentence', 'build_bubble_sentence', 'period_name', '_period'}

buf = []
def walk(co, depth=0):
    if co.co_name in targets:
        buf.append("=== %s ===" % co.co_name)
        io2 = io.StringIO()
        dis.dis(co, file=io2, depth=0)
        buf.append(io2.getvalue())
    for c in co.co_consts:
        if hasattr(c, 'co_consts'):
            walk(c, depth + 1)

walk(code)
io.open(out, 'w', encoding='utf-8').write("\n".join(buf))
print("found:", len(buf))
print([b.split('\n')[0] for b in buf if b.startswith('===')])
