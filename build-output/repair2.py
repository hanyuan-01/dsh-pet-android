import re, sys

SRC = r'D:\dsh-pet\android-port\app\src\main\java\com\dshpet\service\PetService.kt'
DEX = r'D:\dsh-pet\android-port\build-output\dex_strings.txt'
sys.stdout.reconfigure(encoding='utf-8')

strings = [s for s in open(DEX, encoding='utf-8').read().split('\n') if s]
raw = open(SRC, 'rb').read()
txt = raw.decode('utf-8', 'surrogateescape')
lines = txt.split('\n')


def is_bad(ch):
    return 0xDC80 <= ord(ch) <= 0xDCFF


def clean(line):
    return ''.join('\uFFFD' if is_bad(c) else c for c in line)


# Build an index of dex strings by their (length) for fast narrowing
by_len = {}
for s in strings:
    by_len.setdefault(len(s), []).append(s)

BROKEN = '\uFFFD'
repaired = 0
unresolved = []

for idx, line in enumerate(lines):
    if not any(is_bad(c) for c in line):
        continue
    shown = clean(line)
    # Split the line into alternating good segments and damaged runs.
    segs = []
    i = 0
    n = len(shown)
    while i < n:
        if shown[i] == BROKEN:
            j = i
            while j < n and (shown[j] == BROKEN or shown[j] == '?'):
                j += 1
            segs.append(('BAD', shown[i:j]))
            i = j
        else:
            j = i
            while j < n and shown[j] != BROKEN:
                j += 1
            segs.append(('OK', shown[i:j]))
            i = j

    ok_segs = [s for k, s in segs if k == 'OK']
    if not ok_segs:
        unresolved.append((idx, shown, 'all-damaged'))
        continue

    # Candidate dex strings must CONTAIN every good segment, in order,
    # and have the right overall length range.
    bad_len = sum(len(s) for k, s in segs if k == 'BAD')
    good_len = sum(len(s) for k, s in segs if k == 'OK')
    lo, hi = good_len + bad_len, good_len + bad_len + 4

    pat = ''.join(
        re.escape(s) if k == 'OK' else '(.{1,5})' for k, s in segs
    )
    try:
        rx = re.compile('^' + pat + '$')
    except re.error:
        unresolved.append((idx, shown, 'regex'))
        continue

    best = None
    for ln in range(lo, hi + 1):
        for cand in by_len.get(ln, ()):
            if rx.match(cand):
                if best is None or len(cand) < len(best):
                    best = cand
    if best:
        lines[idx] = best
        repaired += 1
    else:
        unresolved.append((idx, shown, 'no-match'))

print('repaired', repaired, 'unresolved', len(unresolved))
for idx, shown, why in unresolved:
    print('UNRESOLVED', idx + 1, why, repr(shown))

out = '\n'.join(lines)
bad = [j + 1 for j, l in enumerate(out.split('\n')) if any(is_bad(c) for c in l)]
print('remaining broken lines:', bad)
