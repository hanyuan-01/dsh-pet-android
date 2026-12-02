# -*- coding: utf-8 -*-
import io, os
root = r'D:\dsh-pet\android-port\app\src\main'
texts = []
for dp, dn, fn in os.walk(root):
    for f in fn:
        if f.endswith(('.kt', '.xml', '.json')):
            p = os.path.join(dp, f)
            try:
                texts.append((p, io.open(p, encoding='utf-8').read()))
            except Exception:
                pass
out = io.open(r'D:\dsh-pet\android-port\build-output\probe2.txt', 'w', encoding='utf-8')
for n in ['表演', 'SELF_TALKS', '动画分组', 'AnimationGroups', 'hint', 'setHint']:
    out.write('=== %s ===\n' % n)
    hits = 0
    for p, t in texts:
        for i, line in enumerate(t.splitlines(), 1):
            if n in line:
                hits += 1
                if hits <= 14:
                    out.write('  %s:%d: %s\n' % (p.replace(root + os.sep, ''), i, line.strip()[:160]))
    if hits == 0:
        out.write('  (none)\n')
    out.write('\n')
out.close()
print('ok')
