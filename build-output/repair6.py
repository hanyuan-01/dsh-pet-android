import re, sys

SRC = r'D:\dsh-pet\android-port\app\src\main\java\com\dshpet\service\PetService.kt'
DEX = r'D:\dsh-pet\android-port\build-output\dex_strings.txt'
sys.stdout.reconfigure(encoding='utf-8')

strings = [s for s in open(DEX, encoding='utf-8').read().split('\n') if s]
raw = open(SRC, 'rb').read()
txt = raw.decode('utf-8', 'surrogateescape')
lines = txt.split('\n')
BAD = '\uFFFD'


def is_bad(ch):
    return 0xDC80 <= ord(ch) <= 0xDCFF


def norm(line):
    return ''.join(BAD if is_bad(c) else c for c in line)


def good_segments(shown, min_len=2):
    segs = []
    i, n = 0, len(shown)
    while i < n:
        if shown[i] == BAD:
            j = i
            while j < n and (shown[j] == BAD or shown[j] == '?'):
                j += 1
            i = j
        else:
            j = i
            while j < n and shown[j] != BAD:
                j += 1
            segs.append(shown[i:j])
            i = j
    return segs


def contains_all(cand, segs):
    pos = 0
    for s in segs:
        k = cand.find(s, pos)
        if k < 0:
            return None
        pos = k + len(s)
    return True


for idx, line in enumerate(lines):
    if not any(is_bad(c) for c in line):
        continue
    shown = norm(line)
    segs = good_segments(shown)
    # keep only CJK-bearing segments: they identify the literal
    cjk = [s for s in segs if any('\u4e00' <= c <= '\u9fff' for c in s)]
    if not cjk:
        print('NO-CJK', idx + 1, repr(shown))
        continue
    hits = [s for s in strings if contains_all(s, cjk)]
    hits.sort(key=lambda s: -sum(len(c) for c in cjk) - len(s) * 0.001)
    print('---', idx + 1, 'segs=%r' % (cjk,))
    for h in hits[:4]:
        print('     cand', repr(h))
    if not hits:
        print('     NONE')
