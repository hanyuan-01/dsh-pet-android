import sys, re, io
sys.stdout.reconfigure(encoding='utf-8')

BAD = r'D:\dsh-pet\android-port\build-output\PetService.broken.kt'
STR = r'D:\dsh-pet\android-port\build-output\dex_strings.txt'
OUT = r'D:\dsh-pet\android-port\build-output\repair_report.txt'

b = open(BAD, 'rb').read()
t = b.decode('utf-8', 'surrogateescape')


def is_bad(c):
    return 0xDC80 <= ord(c) <= 0xDCFF


# marker char for a damaged run
GAP = '\x01'

# rebuild text replacing each bad run with GAP
out = []
i = 0
n = len(t)
while i < n:
    if is_bad(t[i]):
        while i < n and is_bad(t[i]):
            i += 1
        out.append(GAP)
    else:
        out.append(t[i])
        i += 1
t2 = ''.join(out)

dex = []
seen = set()
for line in io.open(STR, encoding='utf-8'):
    s = line.rstrip('\n')
    if s and s not in seen:
        seen.add(s)
        dex.append(s)

lines = t2.split('\n')
badidx = [i for i, l in enumerate(lines) if GAP in l]

rep = io.open(OUT, 'w', encoding='utf-8')
rep.write('total lines %d, bad lines %d, dex strings %d\n' % (len(lines), len(badidx), len(dex)))

CJK = re.compile(r'[\u3000-\u9fff\uff00-\uffef]')


def chunks(s):
    return [c for c in s.split(GAP) if c]


for idx in badidx:
    line = lines[idx]
    cs = chunks(line)
    # longest chunk containing CJK
    cjk = [c for c in cs if CJK.search(c)]
    key = max(cjk, key=len) if cjk else (max(cs, key=len) if cs else '')
    key = key.strip()
    rep.write('\n=== line %d ===\n' % (idx + 1))
    rep.write('BROKEN: %s\n' % line)
    if len(key) < 2:
        rep.write('KEY TOO SHORT: %r\n' % key)
        continue
    # try progressively shorter keys
    cands = []
    k = key
    while len(k) >= 2 and not cands:
        cands = [d for d in dex if k in d]
        if not cands:
            k = k[:-1]
    if not cands:
        rep.write('KEY: %s  -> NO CANDIDATE\n' % key)
        continue
    # score by how many other chunks appear in order
    def score(d):
        pos = -1
        hit = 0
        for c in cs:
            p = d.find(c, pos + 1)
            if p > pos:
                pos = p
                hit += len(c)
        return (hit, len(d))
    cands.sort(key=score, reverse=True)
    rep.write('KEY: %s  (%d candidates)\n' % (key, len(cands)))
    for d in cands[:4]:
        rep.write('   CAND: %s\n' % d[:200])

rep.close()
print('written', OUT)
