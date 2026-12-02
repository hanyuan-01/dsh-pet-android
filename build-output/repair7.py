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


def find_runs(shown):
    """[(start, end)] of maximal damaged runs."""
    runs = []
    i, n = 0, len(shown)
    while i < n:
        if shown[i] == BAD:
            j = i
            while j < n and (shown[j] == BAD or shown[j] == '?'):
                j += 1
            runs.append((i, j))
            i = j
        else:
            i += 1
    return runs


def quote_before(s, idx):
    """Index of the opening '"' of the literal containing idx, or None."""
    k = idx - 1
    while k >= 0:
        if s[k] == '"' and (k == 0 or s[k - 1] != '\\'):
            return k
        k -= 1
    return None


def quote_after(s, idx):
    k = idx
    while k < len(s):
        if s[k] == '"' and (k == 0 or s[k - 1] != '\\'):
            return k
        k += 1
    return None


fixes = 0
problems = []

for idx, line in enumerate(lines):
    if not any(is_bad(c) for c in line):
        continue
    shown = norm(line)
    rebuilt = shown
    # repair right-to-left so offsets stay valid
    for (a, b) in reversed(find_runs(shown)):
        q1 = quote_before(rebuilt, a)
        if q1 is None:
            problems.append((idx, 'no-open-quote', rebuilt))
            continue
        prefix = rebuilt[q1 + 1:a]
        q2 = quote_after(rebuilt, b)
        tail = rebuilt[b:q2] if q2 is not None else ''
        cands = [s for s in strings if s.startswith(prefix)]
        pick = None
        if q2 is not None and tail:
            want = [s for s in cands if s.endswith(tail) and len(s) >= len(prefix) + len(tail)]
            if want:
                pick = min(want, key=len)
        if pick is None and cands:
            pick = min(cands, key=len)
        if pick is None:
            problems.append((idx, 'no-cand', 'prefix=%r tail=%r' % (prefix[-14:], tail[:14])))
            continue
        if q2 is not None and tail:
            mid = pick[len(prefix):len(pick) - len(tail)]
        else:
            mid = pick[len(prefix):]
        rebuilt = rebuilt[:a] + mid + rebuilt[b:]
        fixes += 1
    lines[idx] = rebuilt

print('fixes:', fixes, 'problems:', len(problems))
for p in problems[:40]:
    print('PROB', p[0] + 1, p[1], repr(p[2]))

out = '\n'.join(lines)
left = [j + 1 for j, l in enumerate(out.split('\n')) if any(is_bad(c) for c in l)]
print('still bad:', left)
open(OUT, 'w', encoding='utf-8', newline='\n').write(out)
