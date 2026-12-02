import re, sys

SRC = r'D:\dsh-pet\android-port\app\src\main\java\com\dshpet\service\PetService.kt'
DEX = r'D:\dsh-pet\android-port\build-output\dex_strings.txt'
OUT = r'D:\dsh-pet\android-port\build-output\PetService.repaired.kt'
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


# Every damaged character became: 2 invalid bytes (2 surrogates) + '?'.
# So a maximal run of (surrogates, '?') with k '?' means k lost characters.
def split_runs(shown):
    segs = []
    i, n = 0, len(shown)
    while i < n:
        if shown[i] == BAD:
            j = i
            q = 0
            while j < n and (shown[j] == BAD or shown[j] == '?'):
                if shown[j] == '?':
                    q += 1
                j += 1
            segs.append(('LOST', max(1, q)))
            i = j
        else:
            j = i
            while j < n and shown[j] != BAD:
                j += 1
            segs.append(('TEXT', shown[i:j]))
            i = j
    return segs


by_len = {}
for s in strings:
    by_len.setdefault(len(s), []).append(s)

repairs = 0
failed = []


def repair(shown, whole_line):
    """Return repaired text or None."""
    segs = split_runs(shown)
    good_len = sum(len(v) for k, v in segs if k == 'TEXT')
    lost_total = sum(v for k, v in segs if k == 'LOST')
    lo = good_len + lost_total
    hi = good_len + lost_total + 2
    pat = ''.join(
        re.escape(v) if k == 'TEXT' else '(.{%d})' % v for k, v in segs
    )
    try:
        rx = re.compile('^' + pat + '$')
    except re.error:
        return None
    best = None
    for ln in range(lo, hi + 1):
        for cand in by_len.get(ln, ()):
            if rx.match(cand):
                if best is None or len(cand) < len(best):
                    best = cand
    return best


for idx, line in enumerate(lines):
    if not any(is_bad(c) for c in line):
        continue
    shown = norm(line)
    fixed = repair(shown, True)
    if fixed:
        lines[idx] = fixed
        repairs += 1
    else:
        failed.append((idx, shown))

print('repaired whole lines:', repairs)
print('failed:', len(failed))
for idx, shown in failed:
    print('FAIL', idx + 1, repr(shown))

out = '\n'.join(lines)
left = [j + 1 for j, l in enumerate(out.split('\n')) if any(is_bad(c) for c in l)]
print('lines still bad:', left)
open(OUT, 'w', encoding='utf-8', newline='\n').write(out)
