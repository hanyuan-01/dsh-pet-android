import re, sys, difflib, io

SRC = r'D:\dsh-pet\android-port\app\src\main\java\com\dshpet\service\PetService.kt'
DEX = r'D:\dsh-pet\android-port\build-output\dex_strings.txt'

strings = [s for s in open(DEX, encoding='utf-8').read().split('\n') if s]
sys.stdout.reconfigure(encoding='utf-8')

raw = open(SRC, 'rb').read()
txt = raw.decode('utf-8', 'surrogateescape')
lines = txt.split('\n')


def is_broken(ch):
    return 0xDC80 <= ord(ch) <= 0xDCFF


def norm(line):
    return ''.join('?' if is_broken(c) else c for c in line)


broken_idx = [i for i, l in enumerate(lines) if any(is_broken(c) for c in l)]

# For each broken line, the damaged span is a run of (surrogate bytes + '?').
# Build the "shape": good text with wildcards where the damage is.
def shape(line):
    out = []
    i = 0
    n = len(line)
    while i < n:
        c = line[i]
        if is_broken(c):
            # consume the whole damaged run: surrogates and following '?'s
            j = i
            while j < n and (is_broken(line[j]) or line[j] == '?'):
                j += 1
            out.append(('WILD', line[i:j]))
            i = j
        else:
            out.append(('TEXT', c))
            i += 1
    return out


def regex_for(sh, orig):
    """Regex matching a candidate reconstruction of the damaged line."""
    parts = []
    good_chars = 0
    for kind, val in sh:
        if kind == 'TEXT':
            parts.append(re.escape(val))
            good_chars += 1
        else:
            # A damaged run replaced 1..3 bytes; allow 1..5 chars.
            parts.append('(.{1,5})')
    return ''.join(parts), good_chars


repairs = {}
unresolved = []
for i in broken_idx:
    line = lines[i]
    shown = norm(line)
    sh = shape(line)
    pat, good = regex_for(sh, shown)
    try:
        rx = re.compile('^' + pat + '$')
    except re.error:
        unresolved.append((i, shown))
        continue
    cands = [s for s in strings if len(s) == len(shown) or abs(len(s) - len(shown)) <= 4]
    hits = [s for s in cands if rx.match(s)]
    if len(hits) == 1:
        repairs[i] = hits[0]
    elif len(hits) > 1:
        best = max(hits, key=lambda s: difflib.SequenceMatcher(None, shown, s).ratio())
        repairs[i] = best
        print('AMBIG line', i + 1, 'chose', repr(best), 'from', len(hits))
    else:
        unresolved.append((i, shown))

print('repaired', len(repairs), 'of', len(broken_idx))
for i, s in unresolved:
    print('UNRESOLVED', i + 1, repr(s))

for i, fixed in repairs.items():
    lines[i] = fixed

out = '\n'.join(lines)
# Validate: no surrogates left
bad = [j + 1 for j, l in enumerate(out.split('\n')) if any(is_broken(c) for c in l)]
print('remaining broken lines:', bad)
open(SRC, 'wb').write(out.encode('utf-8'))
print('written', len(out), 'chars')
