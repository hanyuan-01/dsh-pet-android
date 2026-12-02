import sys, io, zipfile, struct
sys.stdout.reconfigure(encoding='utf-8')

APK = r'D:\dsh-pet\android-port\app\build\outputs\apk\debug\app-debug.apk'
OUT = r'D:\dsh-pet\android-port\build-output\dex_escaped.txt'


def uleb(b, o):
    r = 0
    s = 0
    while True:
        x = b[o]
        o += 1
        r |= (x & 0x7F) << s
        if not (x & 0x80):
            return r, o
        s += 7


def strings(data):
    if data[:4] != b'dex\n':
        return []
    n, = struct.unpack('<I', data[0x38:0x3C])
    off, = struct.unpack('<I', data[0x3C:0x40])
    out = []
    for i in range(n):
        o, = struct.unpack('<I', data[off + i * 4: off + i * 4 + 4])
        ln, p = uleb(data, o)
        end = data.index(b'\x00', p)
        raw = data[p:end]
        try:
            s = raw.decode('utf-8', 'replace')
        except Exception:
            s = ''
        out.append(s)
    return out


def esc(s):
    o = []
    for c in s:
        if c == '\\':
            o.append('\\\\')
        elif c == '\n':
            o.append('\\n')
        elif c == '\r':
            o.append('\\r')
        elif c == '\t':
            o.append('\\t')
        elif c == '"':
            o.append('\\"')
        elif c == '\ufffd':
            continue
        else:
            o.append(c)
    return ''.join(o)


all_s = []
with zipfile.ZipFile(APK) as z:
    names = sorted(x for x in z.namelist() if x.startswith('classes') and x.endswith('.dex'))
    for nm in names:
        all_s.extend(strings(z.read(nm)))

seen = set()
uniq = []
for s in all_s:
    if s and s not in seen:
        seen.add(s)
        uniq.append(s)

with io.open(OUT, 'w', encoding='utf-8', newline='\n') as f:
    for s in uniq:
        f.write(esc(s) + '\n')

print('dex files', len(names), 'strings', len(all_s), 'unique', len(uniq), '->', OUT)
