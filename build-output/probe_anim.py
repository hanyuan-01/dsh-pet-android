# -*- coding: utf-8 -*-
import io, re
DIS = r'D:\dsh-pet\android-port\build-output\_olddex\dis.txt'
OUT = r'D:\dsh-pet\android-port\build-output\olddex_anim_menu.txt'
cls = ''
name = ''
grab = False
buf = []
with io.open(DIS, encoding='utf-16-le', errors='replace') as f:
    for line in f:
        s = line.strip()
        if s.startswith('Class descriptor'):
            m = re.search(r"Class descriptor\s*:\s*'(.+)'", s)
            if m: cls = m.group(1)
        elif s.startswith('name') and ':' in s and cls:
            m = re.search(r"name\s*:\s*'(.+)'", s)
            if m: name = m.group(1)
        if cls == 'Lcom/dshpet/service/PetService;' and name == 'onMenuAction' and 'const-string' in s:
            m = re.search(r'const-string v\d+, "(.*?)" //', s)
            if m:
                buf.append(m.group(1))
with io.open(OUT, 'w', encoding='utf-8') as o:
    for i, b in enumerate(buf):
        o.write('%3d %s\n' % (i, b))
print('count', len(buf))
