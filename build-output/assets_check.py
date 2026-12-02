import io, os, sys, json
sys.stdout.reconfigure(encoding='utf-8')

SRC = r'D:\dsh-pet\android-port\app\src'
ASSETS = r'D:\dsh-pet\android-port\app\src\main\assets'
OUT = r'D:\dsh-pet\android-port\build-output\assets_report.txt'

bad = []
count = 0
for dirpath, dirnames, filenames in os.walk(SRC):
    for fn in filenames:
        p = os.path.join(dirpath, fn)
        if fn.endswith('.webp') or fn.endswith('.png') or fn.endswith('.jpg'):
            if os.path.getsize(p) == 0:
                bad.append(('EMPTY_IMAGE', p))
            continue
        count += 1
        raw = open(p, 'rb').read()
        if len(raw) == 0:
            bad.append(('EMPTY_FILE', p))
            continue
        if fn.endswith(('.xml', '.json', '.kt', '.txt', '.pro')):
            try:
                t = raw.decode('utf-8')
            except UnicodeDecodeError:
                bad.append(('INVALID_UTF8', p))
                continue
            if '\ufffd' in t or '\x01' in t:
                bad.append(('UFFFD_OR_MARKER', p))

anim = os.path.join(ASSETS, 'anim')
cats = {}
frames = 0
files = 0
if os.path.isdir(anim):
    for cat in sorted(os.listdir(anim)):
        cd = os.path.join(anim, cat)
        if not os.path.isdir(cd):
            continue
        clips = 0
        for clip in sorted(os.listdir(cd)):
            kd = os.path.join(cd, clip)
            if not os.path.isdir(kd):
                continue
            clips += 1
            n = len([f for f in os.listdir(kd) if f.endswith('.webp')])
            frames += n
            files += n
        cats[cat] = clips

data_dir = os.path.join(ASSETS, 'data')
others = {}
for d in ('data', 'sounds'):
    p = os.path.join(ASSETS, d)
    if os.path.isdir(p):
        others[d] = sorted(os.listdir(p))

with io.open(OUT, 'w', encoding='utf-8') as f:
    f.write('text/binary source files checked: %d\n' % count)
    f.write('problems: %d\n' % len(bad))
    for k, p in bad:
        f.write('%s %s\n' % (k, p))
    f.write('\nanim categories:\n')
    for c, n in cats.items():
        f.write('  %-10s %d clips\n' % (c, n))
    f.write('total clips %d, frames %d\n' % (sum(cats.values()), frames))
    f.write('\nother assets:\n')
    for d, ls in others.items():
        f.write('  %s: %s\n' % (d, ', '.join(ls)))

print('checked', count, 'problems', len(bad))
print('clips', sum(cats.values()), 'frames', frames, cats)
