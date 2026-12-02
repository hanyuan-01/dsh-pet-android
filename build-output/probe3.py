# -*- coding: utf-8 -*-
import io, os
out = io.open(r'D:\dsh-pet\android-port\build-output\probe3.txt', 'w', encoding='utf-8')
roots = [r'D:\dsh-pet\dsh-pet-standalone-webm-chat\_internal\pet\context_menus',
         r'D:\dsh-pet\_extract\dis2']
for n in ['表演一个', '其他动画']:
    out.write('=== %s ===\n' % n)
    hits = 0
    for r in roots:
        if not os.path.isdir(r):
            continue
        for dp, dn, fn in os.walk(r):
            for f in fn:
                p = os.path.join(dp, f)
                try:
                    t = io.open(p, encoding='utf-8', errors='replace').read()
                except Exception:
                    continue
                for i, line in enumerate(t.splitlines(), 1):
                    if n in line:
                        hits += 1
                        if hits <= 8:
                            out.write('  %s:%d: %s\n' % (p.replace('D:\\dsh-pet\\', ''), i, line.strip()[:200]))
    if hits == 0:
        out.write('  (none)\n')
    out.write('\n')
out.close()
print('ok')
