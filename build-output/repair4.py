import re, sys

SRC = r'D:\dsh-pet\android-port\app\src\main\java\com\dshpet\service\PetService.kt'
DEX = r'D:\dsh-pet\android-port\build-output\dex_strings.txt'
OUT = r'D:\dsh-pet\android-port\build-output\PetService.repaired.kt'
sys.stdout.reconfigure(encoding='utf-8')

strings = [s for s in open(DEX, encoding='utf-8').read().split('\n') if s]
raw = open(SRC, 'rb').read()
txt = raw.decode('utf-8', 'surrogateescape')
lines = txt.split('\n')


def is_bad(ch):
    return 0xDC80 <= ord(ch) <= 0xDCFF


def clean(line):
    return ''.join('\uFFFD' if is_bad(c) else c for c in line)


BROKEN = '\uFFFD'
by_len = {}
for s in strings:
    by_len.setdefault(len(s), []).append(s)

stats = {'literal': 0, 'line': 0}
unresolved = []
newlines = []


def fix_text_damage(text):
    """Repair a damaged span that is pure text (a literal or a comment).

    Returns (fixed_text, ok). The span may be a whole string literal, a whole
    comment, or a fragment; we match its good chunks against dex strings.
    """
    shown = clean(text)
    if BROKEN not in shown:
        return shown, True
    segs = []
    i, n = 0, len(shown)
    while i < n:
        if shown[i] == BROKEN:
            j = i
            while j < n and (shown[j] == BROKEN or shown[j] == '?'):
                j += 1
            segs.append(('B', shown[i:j]))
            i = j
        else:
            j = i
            while j < n and shown[j] != BROKEN:
                j += 1
            segs.append(('T', shown[i:j]))
            i = j
    good = ''.join(s for k, s in segs if k == 'T')
    bad_len = sum(len(s) for k, s in segs if k == 'B')
    pat = ''.join(
        re.escape(s) if k == 'T' else '(.{1,5})' for k, s in segs
    )
    try:
        rx = re.compile('^' + pat + '$')
    except re.error:
        return shown, False
    # A literal may be a fragment of a longer dex string (concatenation),
    # so also allow it to match the prefix/suffix of a dex string.
    lo = len(good) + bad_len
    for ln in range(lo, lo + 5):
        for cand in by_len.get(ln, ()):
            if rx.match(cand):
                return cand, True
    # fragment match: drop the wildcard at the ends
    if segs and segs[0][0] == 'B':
        tail = ''.join(re.escape(s) if k == 'T' else '(.{1,5})' for k, s in segs[1:])
        try:
            rx2 = re.compile('^(.{1,5})' + tail + '$')
        except re.error:
            rx2 = None
        if rx2:
            plen = len(segs[0][1])
            for ln in range(lo, lo + 5):
                for cand in by_len.get(ln, ()):
                    m = rx2.match(cand)
                    if m:
                        return m.group(1) + cand[len(m.group(1)):], True
    return shown, False


for idx, line in enumerate(lines):
    if not any(is_bad(c) for c in line):
        continue
    shown = clean(line)

    # Case A: the whole line is (damaged) text - comment or a lone literal.
    stripped = shown.strip()
    probe = stripped.lstrip('/').lstrip('*').strip()
    fixed, ok = fix_text_damage(shown)
    if ok and BROKEN not in clean(fixed):
        # verify the fixed line is plausibly a real line from the build:
        # a comment keeps its '//' or '*', a literal keeps its quotes.
        if stripped.startswith('//') or stripped.startswith('*') or stripped.startswith('"'):
            lines[idx] = fixed
            stats['line'] += 1
            continue

    # Case B: locate each quoted literal containing damage and repair it.
    out = []
    pos = 0
    line_fixed = False
    while True:
        q1 = shown.find('"', pos)
        if q1 < 0:
            out.append(shown[pos:])
            break
        q2 = shown.find('"', q1 + 1)
        while q2 > 0 and shown[q2 - 1] == '\\':
            q2 = shown.find('"', q2 + 1)
        if q2 < 0:
            out.append(shown[pos:])
            break
        out.append(shown[pos:q1 + 1])
        lit = shown[q1 + 1:q2]
        if BROKEN in lit:
            fixed, ok = fix_text_damage(lit)
            if ok:
                out.append(fixed)
                line_fixed = True
            else:
                out.append(lit)
                unresolved.append((idx, 'literal', lit))
        else:
            out.append(lit)
        out.append('"')
        pos = q2 + 1
    rebuilt = ''.join(out)
    if line_fixed and BROKEN not in rebuilt:
        lines[idx] = rebuilt
        stats['literal'] += 1
    else:
        # comment damage outside literals
        fixed, ok = fix_text_damage(rebuilt)
        if ok and BROKEN not in clean(fixed):
            lines[idx] = fixed
            stats['literal'] += 1
        else:
            lines[idx] = rebuilt
            unresolved.append((idx, 'line', rebuilt))

print('fixed:', stats)
print('unresolved:', len(unresolved))
for idx, kind, txt_ in unresolved[:40]:
    print('UNRES', idx + 1, kind, repr(clean(txt_)))

out = '\n'.join(lines)
left = [j + 1 for j, l in enumerate(out.split('\n')) if BROKEN in clean(l)]
print('lines still broken:', left)
open(OUT, 'w', encoding='utf-8', newline='\n').write(out)
print('wrote', OUT, len(out), 'chars')
