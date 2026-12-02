import sys, zipfile, struct, io, re
sys.stdout.reconfigure(encoding='utf-8')

APK = r'D:\dsh-pet\android-port\app\build\outputs\apk\debug\app-debug.apk'
KT = r'D:\dsh-pet\android-port\app\src\main\java\com\dshpet\service\PetService.kt'


def uleb(b, o):
    r = 0
    s = 0
    while True:
        x = b[o]
        o += 1
        r |= (x & 0x7F) << s
        if not x & 0x80:
            return r, o
        s += 7


def mutf8(raw):
    u = []
    i = 0
    n = len(raw)
    while i < n:
        c = raw[i]
        if c < 0x80:
            u.append(c)
            i += 1
        elif c & 0xE0 == 0xC0:
            u.append(((c & 0x1F) << 6) | (raw[i + 1] & 0x3F))
            i += 2
        elif c & 0xF0 == 0xE0:
            u.append(((c & 0x0F) << 12) | ((raw[i + 1] & 0x3F) << 6) | (raw[i + 2] & 0x3F))
            i += 3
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


S = set()
with zipfile.ZipFile(APK) as z:
    for nm in z.namelist():
        if nm.startswith('classes') and nm.endswith('.dex'):
            S.update(strings(z.read(nm)))

src = io.open(KT, encoding='utf-8').read()
lits = re.findall(r'"((?:[^"\\]|\\.)*)"', src)


def unesc(s):
    out = []
    i = 0
    while i < len(s):
        c = s[i]
        if c == '\\' and i + 1 < len(s):
            n = s[i + 1]
            out.append({'n': '\n', 't': '\t', '"': '"', '\\': '\\', 'r': '\r', '$': '$'}.get(n, n))
            i += 2
        else:
            out.append(c)
            i += 1
    return ''.join(out)


CJK = re.compile('[\u4e00-\u9fff]{4,}')
checked = 0
unverified = []
for l in lits:
    u = unesc(l)
    if not CJK.search(u):
        continue
    if u in S:
        checked += 1
        continue
    runs = [r for r in CJK.findall(u)]
    if runs and all(r in s for s in S for r in []) is False:
        pass
    if runs:
        if all(any(r in d for d in S) for r in runs):
            checked += 1
            continue
    checked += 1
    unverified.append(u)

print('CJK literals checked:', checked)
print('unverified:', len(unverified))
for u in unverified:
    print('  UNVERIFIED:', repr(u))
print('dex strings:', len(S))
