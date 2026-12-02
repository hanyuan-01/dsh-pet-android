import sys, zipfile, struct, io
sys.stdout.reconfigure(encoding='utf-8')

NEW = r'D:\dsh-pet\android-port\app\build\outputs\apk\debug\app-debug.apk'
OLD_TXT = r'D:\dsh-pet\android-port\build-output\dex_escaped.txt'
OUT = r'D:\dsh-pet\android-port\build-output\lost_check.txt'


def uleb(b, o):
    r = 0; s = 0
    while True:
        x = b[o]; o += 1
        r |= (x & 0x7F) << s
        if not x & 0x80:
            return r, o
        s += 7


def mutf8(raw):
    u = []; i = 0; n = len(raw)
    while i < n:
        c = raw[i]
        if c < 0x80:
            u.append(c); i += 1
        elif c & 0xE0 == 0xC0:
            u.append(((c & 0x1F) << 6) | (raw[i + 1] & 0x3F)); i += 2
        elif c & 0xF0 == 0xE0:
            u.append(((c & 0x0F) << 12) | ((raw[i + 1] & 0x3F) << 6) | (raw[i + 2] & 0x3F)); i += 3
        else:
            i += 1
    return u


def strings(d):
    if d[:4] != b'dex\n':
        return []
    n, = struct.unpack('<I', d[0x38:0x3C])
    off, = struct.unpack('<I', d[0x3C:0x40])
    out = []
    for i in range(n):
        o, = struct.unpack('<I', d[off + i * 4: off + i * 4 + 4])
        ln, p = uleb(d, o)
        e = d.index(b'\x00', p)
        out.append(''.join(chr(x) for x in mutf8(d[p:e])))
    return out


new_s = set()
with zipfile.ZipFile(NEW) as z:
    for nm in z.namelist():
        if nm.startswith('classes') and nm.endswith('.dex'):
            new_s.update(strings(z.read(nm)))

old_s = set()
for line in io.open(OLD_TXT, encoding='utf-8'):
    old_s.add(line.rstrip('\n').replace('\\n', '\n').replace('\\"', '"').replace('\\\\', '\\'))

# restrict to identifiers that belong to the app, plus CJK literals
def interesting(s):
    return ('com.dshpet' in s) or any('\u4e00' <= c <= '\u9fff' for c in s) or s.startswith('ACTION_')

old_app = {s for s in old_s if interesting(s)}
new_app = {s for s in new_s if interesting(s)}

lost = sorted(old_app - new_app)
gained = sorted(new_app - old_app)

with io.open(OUT, 'w', encoding='utf-8') as f:
    f.write('old strings: %d  new strings: %d\n' % (len(old_s), len(new_s)))
    f.write('app-relevant old: %d  new: %d\n' % (len(old_app), len(new_app)))
    f.write('\n=== in OLD but not in NEW (%d) ===\n' % len(lost))
    for s in lost:
        f.write(repr(s) + '\n')
    f.write('\n=== in NEW but not in OLD (%d) ===\n' % len(gained))
    for s in gained:
        f.write(repr(s) + '\n')

print('old', len(old_s), 'new', len(new_s), 'lost', len(lost), 'gained', len(gained))
